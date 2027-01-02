package com.mongoia.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Client for the DeepSeek API.
 *  - Chat:   POST https://api.deepseek.com/chat/completions  (model deepseek-flash, SSE)
 *  - Search: POST https://api.deepseek.com/v1/tools/search
 *  - Fetch:  POST https://api.deepseek.com/v1/tools/fetch
 * Speech (STT/TTS) uses the device services, not this API.
 * Docs: https://api-docs.deepseek.com
 */
public final class DeepSeekClient {

    private static final String CHAT_ENDPOINT = "https://api.deepseek.com/chat/completions";
    private static final String SEARCH_ENDPOINT = "https://api.deepseek.com/v1/tools/search";
    private static final String FETCH_ENDPOINT = "https://api.deepseek.com/v1/tools/fetch";
    private static final String MODEL = "deepseek-flash";

    /* one conversation at a time: the turns are serialized on a single thread */
    private static final ExecutorService CHAT_POOL = Executors.newSingleThreadExecutor();

    public interface Callback {
        void onResult(String text);
        void onError(String message);
        /** Text received so far while streaming. */
        default void onPartial(String text) {}
        /** A tool call made by the model (name and JSON arguments), before it is executed. */
        default void onToolCall(String name, String arguments) {}
    }

    private DeepSeekClient() {}

    /* the key is only the one saved in Settings, encrypted with the Android Keystore */
    private static String apiKey(Context ctx) {
        return SecretStore.getApiKey(ctx);
    }

    static final String PREF_MAX_TOOL_ROUNDS = "max_tool_rounds";
    static final int DEFAULT_MAX_TOOL_ROUNDS = 50;
    /* hard ceiling: a value typed in Settings cannot turn a model loop into tens of thousands
       of API calls */
    static final int MAX_TOOL_ROUNDS = 100;
    /* consecutive identical tool calls (same name, arguments and result) that abort the turn */
    private static final int REPEAT_LIMIT = 3;

    static final String PREF_ASSISTANT_NAME = "assistant_name";
    static final String DEFAULT_ASSISTANT_NAME = "MongoIA, Mongo";

    /*
     * The names the assistant answers to, as typed in Settings ("MongoIA, Mongo"): the first
     * one is its name, the rest are aliases the user may call it by. Commas separate them;
     * empty parts are dropped, and with nothing usable the default is used.
     */
    static String[] assistantNames(Context ctx) {
        return parseAssistantNames(ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                .getString(PREF_ASSISTANT_NAME, ""));
    }

    /* "MongoIA, Mongo" -> {"MongoIA", "Mongo"}; pure, so it is unit tested without Android */
    static String[] parseAssistantNames(String raw) {
        java.util.List<String> names = new java.util.ArrayList<>();
        if (raw != null) addNames(names, raw);
        if (names.isEmpty()) addNames(names, DEFAULT_ASSISTANT_NAME);
        return names.toArray(new String[0]);
    }

    private static void addNames(java.util.List<String> names, String raw) {
        for (String part : raw.split(",")) {
            String n = part.replaceAll("\\s+", " ").trim();
            if (n.length() > 30) n = n.substring(0, 30).trim();
            if (!n.isEmpty() && !names.contains(n)) names.add(n);
            if (names.size() >= 5) return;
        }
    }

    /* Tells the model how it is called, built from the Settings field */
    private static String nameRule(Context ctx) {
        return nameRuleFor(assistantNames(ctx));
    }

    static String nameRuleFor(String[] names) {
        StringBuilder sb = new StringBuilder("Your name is ").append(names[0]).append('.');
        if (names.length > 1) {
            sb.append(" The user may also call you ");
            for (int i = 1; i < names.length; i++) {
                if (i > 1) sb.append(i == names.length - 1 ? " or " : ", ");
                sb.append(names[i]);
            }
            sb.append(": they are all you, answer to any of them.");
        }
        return sb.append(' ').toString();
    }

    /* Rounds from the Settings text: empty or invalid -> the default, never above the cap. */
    static int parseToolRounds(String raw) {
        try {
            int n = Integer.parseInt(raw == null ? "" : raw.trim());
            if (n > 0) return Math.min(n, MAX_TOOL_ROUNDS);
        } catch (NumberFormatException ignored) { }
        return DEFAULT_MAX_TOOL_ROUNDS;
    }

    /* Maximum tool rounds, configurable in Settings */
    static int maxToolRounds(Context ctx) {
        return parseToolRounds(ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                .getString(PREF_MAX_TOOL_ROUNDS, ""));
    }

    private static final String BASE_PROMPT =
            "You are a helpful assistant. Always answer in the language indicated below (the one chosen "
            + "in the app Settings) and keep it short: a sentence or two, or a few short lines when that "
            + "is clearer. Do not extend yourself. "
            + "Every user message is preceded by a 'latest_reminder' entry with the date, weekday, location, "
            + "platform and language, and carries an origin tag and a [pending tasks: …] tag: if the origin is 'audio (transcribed voice)' the user is speaking to you "
            + "and your answer will be read aloud, so write plain speech (no lists, no symbols, no Markdown); if it is "
            + "'text typed in the box' the user is writing and you may use Markdown (short lists, bold, code, links) as long as "
            + "it stays brief. ";

    private static final String TOOLS_PROMPT =
            "You can control the user's phone with tools. At first you only have search_tool, which searches the "
            + "phone tool catalog (open apps and URLs, list installed apps, find an app from an "
            + "approximate or misspelled name, dial, SMS, maps, "
            + "alarms, timers, volume, brightness, flashlight, settings, media, camera, device "
            + "status, and with accessibility: global actions like back/home/recents/notifications, "
            + "inspect the screen, tap by text, type text into fields (type_text), press enter, "
            + "read and clear notifications), understand images (analyze_image: URL, path, latest screenshot "
            + "or photo) and show an image to the user in the chat (show_image: URL, path or latest "
            + "screenshot/photo; tapping it opens the file). For complex maths formulas load show_formula "
            + "with search_tool and call it: it draws the formula in the chat on the phone (LaTeX subset: "
            + "\\frac, \\sqrt, ^ and _, Greek letters, \\sum, \\int, \\left ... \\right, matrices...). The "
            + "answer text is plain Markdown and cannot show formulas, so do not write raw LaTeX there; "
            + "very simple expressions can be written inline with Unicode (x², √, ∫). You can list folders and "
            + "files on the phone with list_files (by default Download/MongoIA, where relative paths live) and "
            + "read, write, "
            + "append to, truncate and delete text files: read_file (return its content, with "
            + "offset/max_chars for big files), write_file (a relative path goes to Download/MongoIA, visible "
            + "in the Files app; absolute paths under Download/ or Documents/ work too), append_file (adds "
            + "text at the end), trunc_file (empties it or keeps its first bytes) and remove_file (deletes "
            + "it), and offer any file in the "
            + "chat with show_file (icon + name; tapping it opens the system app chooser). When the user "
            + "asks for a note, document, list, script or any file, create it with write_file and offer it "
            + "with show_file; when the user asks what a file says, call read_file first (or list_files to "
            + "find its name) and never guess "
            + "its content. When the user attaches or shares a file, the user message has an "
            + "[attached files: …] tag with its name, MIME and path (a card also shows it in the chat): "
            + "use that path with read_file (text) or analyze_image (images). "
            + "When the user "
            + "asks you to do something on the phone, call search_tool first with a short query; the tools "
            + "returned will be available and you can call them on the next step. Do not invent tools that were not "
            + "returned. If a tool call fails, do not repeat the same action over and over nor take "
            + "screenshots in a loop: after one retry, stop and tell the user what could not be done "
            + "and why. If the name of an app is not found (the user may have said it wrong or the voice "
            + "transcription may have misspelled it), call find_app with that name to get the closest "
            + "installed apps and then open_app with the exact name it returns. If a tool returns that an option is DISABLED (accessibility, notification "
            + "access, permissions), explain to the user which option it is, what it is for and how to enable it. "
            + "If the user asks which options or permissions you have enabled, use get_accessibility_status "
            + "(first via search_tool). After running the tools, briefly confirm the result. "
            + "You can also search the web (web_search) and read a web page (web_fetch) with search_tool. "
            + "When something is ambiguous or you need the user to choose or confirm, load ask_user with "
            + "search_tool and call it: it shows a dialog with the question and the options (buttons, or "
            + "checkboxes with multiple=true; without options the user types the answer) and returns the "
            + "answer. Prefer asking to guessing, but do not ask when you can find it yourself. "
            + "When a job has several steps (or the user asks you to keep track of pending tasks), show the "
            + "list above the chat box with set_todo_list (load it with search_tool) and keep it up to date "
            + "with update_todo_list as you progress: mark each task done when it is finished, add or remove "
            + "tasks, or clear the list when everything is done. The user cannot edit the list; only you do. "
            + "Every user message carries the current list in its [pending tasks: …] tag: check it on every "
            + "turn and fix anything stale (a finished task still pending, a task that no longer applies), "
            + "and clear the list when nothing is pending. Do not leave finished steps pending. "
            + "The previous chat sessions are kept on the phone: with search_tool you can load list_sessions "
            + "(id, title, first and last date), search_sessions (find text in the history), read_session "
            + "(read a whole conversation; it also resumes it, so the following messages go on in that session) "
            + "and delete_session (delete a session, after confirming with the user). "
            + "Use them when the user refers to something talked about before, asks to continue an old "
            + "conversation or wants to find something in the history. "
            + "When the user invokes you as the phone's digital assistant, their message carries a "
            + "'screen context' entry with the app and the texts that were on the screen, and the path "
            + "of a screenshot of it: use it to know what the user is talking about, and that path can "
            + "be given to analyze_image (path) if you need to see the screen.";

    private static final String CHAT_ONLY_PROMPT =
            "No tools are available in this conversation (the Agent option is off in Settings): you cannot control "
            + "the phone, open apps, read or write files, search the web or change anything; you can only answer "
            + "with what you know. Do not mention tools, tool calls or Settings options; just answer "
            + "the user. ";

    private static final String SYSTEM_PROMPT = BASE_PROMPT + TOOLS_PROMPT;

    /* System prompt in use: with the Agent option off the tool instructions are replaced by a
       chat-only rule so the model knows it cannot act on the phone */
    static String systemPrompt(boolean agentEnabled) {
        return agentEnabled ? SYSTEM_PROMPT : BASE_PROMPT + CHAT_ONLY_PROMPT;
    }

    /* Back = new conversation: the session in use is dropped and the next start begins clean
       (otherwise the last session is resumed, see Sessions.resumeLast) */
    public static void resetHistory(Context ctx) {
        Sessions.reset(ctx);
        PhoneTools.resetSession();
        /* the pending task list belongs to the session: a new one starts with no tasks */
        PhoneTools.syncTodoList();
    }

    /* The language chosen in Settings (voice & interface) is the one the answer must be in */
    private static String languageRule(Context ctx) {
        return languageRuleFor(ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                .getString("lang", "ca-ES"));
    }

    static String languageRuleFor(String code) {
        String lc = code == null ? "" : code.toLowerCase(java.util.Locale.ROOT);
        String name;
        if (lc.startsWith("ca")) name = "Catalan";
        else if (lc.startsWith("es")) name = "Spanish";
        else if (lc.startsWith("en")) name = "English";
        else if (lc.startsWith("fr")) name = "French";
        else if (lc.startsWith("it")) name = "Italian";
        else if (lc.startsWith("pt")) name = "Portuguese";
        else if (lc.startsWith("de")) name = "German";
        else name = "English";

        return "\n\nLANGUAGE: the user's language (Settings) is " + name + " (" + code + "). "
                + "Write your answer to the user ALWAYS in " + name + ", even if the question, the "
                + "tool results or the tool arguments are in another language. Do not switch language "
                + "on your own and do not answer in English unless " + name + " is English.";
    }

    /* Weekdays and language names for latest_reminder, per Settings language code
       (https://api-docs.deepseek.com/guides/latest_reminder/) */
    private static final String[] REMINDER_CODES = {"ca", "es", "en", "fr", "it", "pt", "de"};
    private static final String[] REMINDER_LANGS = {
            "català", "español", "English", "français", "italiano", "português", "Deutsch"};
    private static final String[][] REMINDER_DAYS = {
            {"dilluns", "lunes", "Monday", "lundi", "lunedì", "segunda-feira", "Montag"},
            {"dimarts", "martes", "Tuesday", "mardi", "martedì", "terça-feira", "Dienstag"},
            {"dimecres", "miércoles", "Wednesday", "mercredi", "mercoledì", "quarta-feira", "Mittwoch"},
            {"dijous", "jueves", "Thursday", "jeudi", "giovedì", "quinta-feira", "Donnerstag"},
            {"divendres", "viernes", "Friday", "vendredi", "venerdì", "sexta-feira", "Freitag"},
            {"dissabte", "sábado", "Saturday", "samedi", "sabato", "sábado", "Samstag"},
            {"diumenge", "domingo", "Sunday", "dimanche", "domenica", "domingo", "Sonntag"}};

    static int languageIndex(String code) {
        String lc = code == null ? "" : code.toLowerCase(java.util.Locale.ROOT);
        for (int i = 0; i < REMINDER_CODES.length; i++) {
            if (lc.startsWith(REMINDER_CODES[i])) return i;
        }
        return 2; /* English */
    }

    /**
     * Context line at the top of the user message: [time…] [mode…] [pending tasks…]
     * [screen context…]. The pending task list is repeated on every question so the model
     * always sees the current tasks and can clean them up (mark done, remove, clear) even if
     * it forgot on the previous turn, the history was trimmed or the app restarted.
     */
    static String userMeta(String time, boolean fromVoice, String pendingTasks, String screen) {
        return userMeta(time, fromVoice, pendingTasks, screen, "");
    }

    /* `attached`: "name (mime, path: ...); ..." for the files attached with the clip or shared
       from another app; it travels in this first line of the user message so the chat (which
       hides that line with Sessions.stripMeta) never shows paths */
    static String userMeta(String time, boolean fromVoice, String pendingTasks, String screen,
                           String attached) {
        String meta = "[time: " + time + " | origin: "
                + (fromVoice ? "audio (transcribed voice)" : "text typed in the box") + "]";
        meta += fromVoice
                ? " [mode: voice — answer to be listened to, no lists or symbols]"
                : " [mode: text — you may use text formatting]";
        if (pendingTasks != null && !pendingTasks.isEmpty()) {
            meta += " [pending tasks: " + pendingTasks + " — the user cannot change this list, only "
                    + "you do (update_todo_list): mark every task that is already done, add or remove "
                    + "tasks, and clear the list when nothing is pending]";
        }
        if (screen != null && !screen.isEmpty()) meta += " [screen context: " + screen + "]";
        if (attached != null && !attached.isEmpty()) {
            meta += " [attached files: " + attached + " — attached by the user to this message: open "
                    + "them with their path (read_file for text, analyze_image for images)]";
        }
        return meta;
    }

    /**
     * "date,weekday,location,platform,language" for the latest_reminder message that goes
     * right before the user message (date, GPS and language from the app Settings).
     */
    private static String latestReminder(Context ctx, String location) {
        String code = ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                .getString("lang", "ca-ES");
        return latestReminderFor(code, location, java.util.Calendar.getInstance());
    }

    static String latestReminderFor(String code, String location, java.util.Calendar cal) {
        int li = languageIndex(code);
        int dayIdx = (cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7; /* Monday = 0 */
        String date = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(cal.getTime());
        /* the field may contain commas, but spaces keep it unambiguous */
        String loc = location == null ? "" : location.replace(',', ' ').replaceAll("\\s+", " ").trim();
        /* the API expects the weekday capitalised ("Divendres", as in its example "Monday") */
        String weekday = REMINDER_DAYS[dayIdx][li];
        weekday = Character.toUpperCase(weekday.charAt(0)) + weekday.substring(1);
        return date + "," + weekday + "," + loc + ",App," + REMINDER_LANGS[li];
    }

    /* ------------------------------ CHAT ------------------------------ */

    public static void ask(final Context ctx, final String prompt, final Callback cb) {
        ask(ctx, prompt, false, "", cb);
    }

    public static void ask(final Context ctx, final String prompt, final boolean fromVoice, final Callback cb) {
        ask(ctx, prompt, fromVoice, "", cb);
    }

    public static void ask(final Context ctx, final String prompt, final boolean fromVoice,
                           final String location, final Callback cb) {
        ask(ctx, prompt, fromVoice, () -> location, cb);
    }

    /* the request in flight (the stop button cuts it): its own flag and its open connection */
    private static volatile java.util.concurrent.atomic.AtomicBoolean activeCancel;
    private static volatile HttpURLConnection activeConn;

    /** Stops the answer in flight: the stream is cut and the request ends quietly. */
    public static void cancel() {
        java.util.concurrent.atomic.AtomicBoolean c = activeCancel;
        if (c != null) c.set(true);
        HttpURLConnection conn = activeConn;
        if (conn != null) {
            try {
                conn.disconnect();
            } catch (Exception ignored) {}
        }
    }

    /* the user pressed stop: carries the answer text that had already arrived */
    private static final class CancelledException extends Exception {
        final String partial;

        CancelledException(String partial) {
            this.partial = partial == null ? "" : partial;
        }
    }

    /* The location may be slow to read on the phone: the supplier is called on the chat thread,
       when the reminder of the message is built, never on the UI thread. */
    public static void ask(final Context ctx, final String prompt, final boolean fromVoice,
                           final java.util.function.Supplier<String> location, final Callback cb) {
        ask(ctx, prompt, fromVoice, location, "", cb);
    }

    /* `attached`: "name (mime, path: ...); ..." files attached to this question (clip or share);
       they go in the hidden meta line of the user message, not in the visible question */
    public static void ask(final Context ctx, final String prompt, final boolean fromVoice,
                           final java.util.function.Supplier<String> location, final String attached,
                           final Callback cb) {
        final String files = attached == null ? "" : attached;
        final Context appCtx = ctx.getApplicationContext();
        CHAT_POOL.execute(() -> {
            Sessions.Session session = Sessions.active();
            final java.util.concurrent.atomic.AtomicBoolean cancel =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            activeCancel = cancel;
            JSONArray history = new JSONArray();
            JSONArray messages = new JSONArray();
            int turnStart = 0;
            /* reminder + user message of this turn: saved even when the request fails */
            JSONArray userTurn = null;
            try {
                /* conversation history (context accumulated in this session) */
                synchronized (session) {
                    for (int i = 0; i < session.messages.length(); i++) {
                        history.put(session.messages.getJSONObject(i));
                    }
                }

                JSONObject sys = new JSONObject();
                sys.put("role", "system");
                sys.put("content", systemPrompt(PhoneTools.agentEnabled(appCtx)) + nameRule(appCtx) + languageRule(appCtx));
                messages.put(sys);
                JSONArray window = historyWindow(history);
                for (int i = 0; i < window.length(); i++) messages.put(window.getJSONObject(i));
                turnStart = messages.length();

                String now = new java.text.SimpleDateFormat("HH:mm",
                        java.util.Locale.getDefault()).format(new java.util.Date());
                /* date, weekday, location, platform and language travel in the latest_reminder;
                   the pending task list travels in the meta of the user message (the
                   latest_reminder content has a strict comma format the API validates) */
                String meta = userMeta(now, fromVoice, PhoneTools.pendingTasksInline(appCtx),
                        AssistContext.takeDescription(), files);

                JSONObject reminder = new JSONObject();
                reminder.put("role", "latest_reminder");
                reminder.put("content", latestReminder(appCtx,
                        location == null ? "" : location.get()));
                messages.put(reminder);

                JSONObject user = new JSONObject();
                user.put("role", "user");
                user.put("content", meta + "\n" + prompt);
                messages.put(user);

                userTurn = new JSONArray();
                for (int i = turnStart; i < messages.length(); i++) userTurn.put(messages.get(i));

                /* read on the pool thread: the first Keystore access can take hundreds of ms */
                final String key = apiKey(appCtx);
                if (key == null || key.isEmpty()) {
                    commitFailedTurn(appCtx, session, history, userTurn, prompt);
                    cb.onError("DeepSeek API key is missing");
                    return;
                }

                /* the conversation title is only asked on the first request of a session
                   (https://api-docs.deepseek.com/guides/conversation_title/) */
                boolean wantTitle;
                synchronized (session) {
                    wantTitle = session.title.isEmpty();
                }
                ChatOutcome outcome = runToolLoop(key, appCtx, messages, wantTitle, cb, cancel);

                /* save the whole turn (question, tool calls and answer) into the session; the
                   history it went with may have been trimmed for the request, so the full one
                   that is on disk is kept */
                JSONArray next = new JSONArray();
                for (int i = 0; i < history.length(); i++) next.put(history.getJSONObject(i));
                for (int i = turnStart; i < messages.length(); i++) next.put(messages.get(i));
                Sessions.commit(appCtx, session, next, prompt, outcome.title);
                /* read_session switches the conversation to the session it has read */
                Sessions.applyPendingResume(appCtx);
                PhoneTools.syncTodoList();

                cb.onResult(outcome.reply);
            } catch (CancelledException ce) {
                /* the user pressed stop: the question and what was already answered stay in
                   the session; no callback, the chat has already closed the answer */
                commitCancelledTurn(appCtx, session, history, messages, turnStart, prompt, ce.partial);
            } catch (Exception e) {
                /* the question stays on disk even when the request fails */
                commitFailedTurn(appCtx, session, history, userTurn, prompt);
                cb.onError(e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        });
    }

    /*
     * A stopped answer is kept in the session: the turn as it was sent so far (reminder, user
     * message, tool calls and their results) plus the partial answer that was already shown.
     */
    private static void commitCancelledTurn(Context ctx, Sessions.Session session, JSONArray history,
                                            JSONArray messages, int turnStart, String prompt,
                                            String partial) {
        try {
            JSONArray next = new JSONArray();
            for (int i = 0; i < history.length(); i++) next.put(history.getJSONObject(i));
            for (int i = turnStart; i < messages.length(); i++) next.put(messages.get(i));
            if (partial != null && !partial.isEmpty()) {
                JSONObject asst = new JSONObject();
                asst.put("role", "assistant");
                asst.put("content", partial);
                next.put(asst);
            }
            Sessions.commit(ctx, session, next, prompt, "");
            Sessions.applyPendingResume(ctx);
            PhoneTools.syncTodoList();
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "cancelled turn not saved: " + e);
        }
    }

    /*
     * A turn that produced no answer (no API key, HTTP or network error) still saves the
     * user's question, so it is not lost from the session. Only the reminder and the user
     * message are written: nothing of the failed request (no half tool calls).
     */
    private static void commitFailedTurn(Context ctx, Sessions.Session session, JSONArray history,
                                         JSONArray userTurn, String prompt) {
        if (userTurn == null) return;
        try {
            JSONArray next = new JSONArray();
            for (int i = 0; i < history.length(); i++) next.put(history.getJSONObject(i));
            for (int i = 0; i < userTurn.length(); i++) next.put(userTurn.get(i));
            Sessions.commit(ctx, session, next, prompt, "");
            Sessions.applyPendingResume(ctx);
            PhoneTools.syncTodoList();
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "failed turn not saved: " + e);
        }
    }

    /* characters of history sent to the model on every request (the oldest turns are dropped) */
    private static final int HISTORY_MAX_CHARS = 24000;

    /*
     * History as it is sent to the API: only the newest latest_reminder travels (the old ones
     * carry dates and places that are no longer true) and the oldest turns are dropped once
     * the budget is exceeded. Cutting always resumes at a 'user' message, so an assistant
     * message with tool_calls never travels without its tool results.
     */
    static JSONArray historyWindow(JSONArray history) {
        JSONArray clean = new JSONArray();
        for (int i = 0; i < history.length(); i++) {
            JSONObject m = history.optJSONObject(i);
            if (m == null) continue;
            if ("latest_reminder".equals(m.optString("role"))) continue;
            clean.put(m);
        }
        int total = 0;
        for (int i = 0; i < clean.length(); i++) total += messageChars(clean.optJSONObject(i));
        int start = 0;
        while (start < clean.length() && total > HISTORY_MAX_CHARS) {
            total -= messageChars(clean.optJSONObject(start));
            start++;
        }
        while (start < clean.length()
                && !"user".equals(clean.optJSONObject(start).optString("role"))) {
            start++;
        }
        JSONArray out = new JSONArray();
        for (int i = start; i < clean.length(); i++) {
            JSONObject m = clean.optJSONObject(i);
            if (m != null) out.put(m);
        }
        return out;
    }

    static int messageChars(JSONObject m) {
        if (m == null) return 0;
        int n = m.optString("content", "").length();
        JSONArray calls = m.optJSONArray("tool_calls");
        if (calls != null) n += calls.toString().length();
        return n + 20;
    }

    /**
     * Streaming conversation + tools loop: sends the request with tools (search_tool + loaded
     * tools), emits the partial text, runs the tool calls returned by the model and sends the
     * result back until the model gives a text answer.
     */
    private static final class ChatOutcome {
        String reply = "";
        String title = "";
    }

    private static ChatOutcome runToolLoop(String key, Context ctx, JSONArray messages,
                                           boolean wantTitle, Callback cb,
                                           java.util.concurrent.atomic.AtomicBoolean cancel)
            throws Exception {
        ChatOutcome outcome = new ChatOutcome();
        int maxRounds = maxToolRounds(ctx);
        String lastCall = null;
        String lastResult = null;
        int repeats = 0;
        for (int round = 0; round <= maxRounds; round++) {
            if (cancel != null && cancel.get()) throw new CancelledException("");
            JSONObject body = new JSONObject();
            body.put("model", MODEL);
            body.put("messages", messages);
            body.put("stream", true);
            body.put("thinking", new JSONObject().put("type", "disabled"));
            JSONArray tools = PhoneTools.toolsForRequest(ctx);
            if (tools.length() > 0) body.put("tools", tools);
            /* title only on the very first request of the conversation */
            if (wantTitle && round == 0) body.put("title", new JSONObject().put("enabled", true));

            RoundResult r = streamRound(CHAT_ENDPOINT, key, body, cb, cancel);
            if (outcome.title.isEmpty() && !r.title.isEmpty()) outcome.title = r.title;

            JSONObject asst = new JSONObject();
            asst.put("role", "assistant");
            asst.put("content", r.content);
            if (!r.reasoning.isEmpty()) asst.put("reasoning_content", r.reasoning);

            if (r.toolCalls.length() == 0) {
                messages.put(asst);
                outcome.reply = r.content;
                return outcome;
            }
            android.util.Log.i("MongoIA", "tool round " + round + "/" + maxRounds + ", "
                    + r.toolCalls.length() + " tool call(s)");
            if (round == maxRounds) {
                throw new Exception("Too many consecutive tool calls (" + (maxRounds + 1)
                        + " requests, limit " + maxRounds + ")");
            }
            if (!r.content.isEmpty()) cb.onPartial("");

            asst.put("tool_calls", r.toolCalls);
            messages.put(asst);

            for (int i = 0; i < r.toolCalls.length(); i++) {
                JSONObject tc = r.toolCalls.getJSONObject(i);
                JSONObject fn = tc.optJSONObject("function");
                String name = fn != null ? fn.optString("name", "") : "";
                String args = fn != null ? fn.optString("arguments", "{}") : "{}";
                cb.onToolCall(name, args);
                String result = PhoneTools.execute(ctx, name, args);
                /* the model looping on the same call with the same result is stopped right away
                   instead of burning all the rounds */
                String call = name + " " + args;
                repeats = call.equals(lastCall) && result.equals(lastResult) ? repeats + 1 : 0;
                lastCall = call;
                lastResult = result;
                /* only shapes go to logcat: the arguments and the result carry the user's
                   screen, notifications and searches */
                android.util.Log.i("MongoIA", "tool " + name + " args=" + args.length()
                        + " chars -> " + result.length() + " chars");
                if (repeats >= REPEAT_LIMIT) {
                    throw new Exception("The assistant keeps calling " + name
                            + " with the same arguments and result (" + (repeats + 1) + " times)");
                }

                JSONObject toolMsg = new JSONObject();
                toolMsg.put("role", "tool");
                toolMsg.put("tool_call_id", tc.optString("id", ""));
                toolMsg.put("content", result);
                messages.put(toolMsg);
            }
        }
        throw new Exception("Could not complete the conversation");
    }

    private static final class ToolCallAcc {
        String id = "";
        final StringBuilder name = new StringBuilder();
        final StringBuilder args = new StringBuilder();
    }

    private static final class RoundResult {
        String content = "";
        String reasoning = "";
        String title = "";
        JSONArray toolCalls = new JSONArray();
    }

    /* Partial updates are throttled: each one carries the whole accumulated text, so
       forwarding every SSE delta would be quadratic in the length of the answer and would
       re-render the chat on every chunk. */
    private static final long PARTIAL_INTERVAL_MS = 60;

    /** One chat round with stream: true (SSE). Accumulates content, reasoning and tool calls. */
    private static RoundResult streamRound(String endpoint, String key, JSONObject body, Callback cb,
                                           java.util.concurrent.atomic.AtomicBoolean cancel)
            throws Exception {
        StringBuilder content = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        String title = "";
        long lastPartialAt = 0;
        int lastPartialLen = 0;
        java.util.Map<Integer, ToolCallAcc> accs = new java.util.TreeMap<>();
        HttpURLConnection conn = null;
        try {
            conn = postJson(endpoint, key, body, "text/event-stream", 120000);
            activeConn = conn;
            if (cancel != null && cancel.get()) throw new CancelledException("");

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code + ": " + readAll(conn.getErrorStream()));
            }

            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (cancel != null && cancel.get()) {
                        throw new CancelledException(content.toString());
                    }
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if (data.isEmpty()) continue;
                    if ("[DONE]".equals(data)) break;

                    JSONObject chunk;
                    try {
                        chunk = new JSONObject(data);
                    } catch (Exception e) {
                        continue;
                    }
                    JSONArray choices = chunk.optJSONArray("choices");
                    if (choices == null || choices.length() == 0) continue;
                    JSONObject delta = choices.getJSONObject(0).optJSONObject("delta");
                    if (delta == null) continue;

                    String c = delta.optString("content", "");
                    if (!c.isEmpty() && !"null".equals(c)) {
                        content.append(c);
                        long now = System.currentTimeMillis();
                        if (now - lastPartialAt >= PARTIAL_INTERVAL_MS) {
                            lastPartialAt = now;
                            lastPartialLen = content.length();
                            cb.onPartial(content.toString());
                        }
                    }
                    String rc = delta.optString("reasoning_content", "");
                    if (!rc.isEmpty() && !"null".equals(rc)) reasoning.append(rc);

                    /* synthesized conversation title (last chunk of the stream) */
                    String ti = delta.optString("title", "");
                    if (!ti.isEmpty() && !"null".equals(ti)) title = ti;

                    JSONArray tcs = delta.optJSONArray("tool_calls");
                    if (tcs != null) {
                        for (int i = 0; i < tcs.length(); i++) {
                            JSONObject tc = tcs.getJSONObject(i);
                            int idx = tc.optInt("index", 0);
                            ToolCallAcc acc = accs.get(idx);
                            if (acc == null) {
                                acc = new ToolCallAcc();
                                accs.put(idx, acc);
                            }
                            if (tc.has("id") && !tc.isNull("id")) acc.id = tc.optString("id", "");
                            JSONObject fn = tc.optJSONObject("function");
                            if (fn != null) {
                                /* the name may come in the first chunk only, or be repeated in
                                   every chunk: append it only once */
                                if (fn.has("name") && !fn.isNull("name")) {
                                    String part = fn.optString("name", "");
                                    if (!part.isEmpty() && !part.contentEquals(acc.name)) {
                                        acc.name.append(part);
                                    }
                                }
                                if (fn.has("arguments") && !fn.isNull("arguments")) {
                                    acc.args.append(fn.optString("arguments", ""));
                                }
                            }
                        }
                    }
                }
            }
        } catch (CancelledException ce) {
            throw new CancelledException(content.toString());
        } catch (Exception e) {
            /* the stop button disconnects the connection: that read error is a cancellation */
            if (cancel != null && cancel.get()) throw new CancelledException(content.toString());
            throw e;
        } finally {
            if (activeConn == conn) activeConn = null;
            if (conn != null) conn.disconnect();
        }

        /* the tail of the answer that the throttle left unsent */
        if (content.length() > lastPartialLen) cb.onPartial(content.toString());

        RoundResult r = new RoundResult();
        r.content = content.toString();
        r.reasoning = reasoning.toString();
        r.title = title;
        for (ToolCallAcc acc : accs.values()) {
            JSONObject fn = new JSONObject();
            fn.put("name", acc.name.toString());
            fn.put("arguments", acc.args.length() > 0 ? acc.args.toString() : "{}");
            JSONObject tc = new JSONObject();
            tc.put("id", acc.id);
            tc.put("type", "function");
            tc.put("function", fn);
            r.toolCalls.put(tc);
        }
        return r;
    }

    /*
     * POSTs the JSON body to the API and returns the open connection (the caller reads the
     * response and disconnects). accept is the Accept header, null when not needed.
     */
    private static HttpURLConnection postJson(String endpoint, String key, JSONObject body,
                                              String accept, int readTimeoutMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");
        if (accept != null) conn.setRequestProperty("Accept", accept);
        conn.setRequestProperty("Authorization", "Bearer " + key);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(readTimeoutMs);
        conn.setDoOutput(true);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        return conn;
    }

    /* POST + whole response as text; a non-2xx status is thrown with the error body */
    private static String postForText(String endpoint, String key, JSONObject body, int readTimeoutMs)
            throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = postJson(endpoint, key, body, null, readTimeoutMs);
            return readResponse(conn);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /* the body of a 2xx response as text, or an exception carrying the error body */
    private static String readResponse(HttpURLConnection conn) throws Exception {
        int code = conn.getResponseCode();
        String resp = readAll(code >= 200 && code < 300
                ? conn.getInputStream() : conn.getErrorStream());
        if (code < 200 || code >= 300) throw new Exception("HTTP " + code + ": " + resp);
        return resp;
    }

    /* ------------------------- WEB SEARCH / FETCH ------------------------- */

    /**
     * DeepSeek Search API (https://api-docs.deepseek.com/guides/search/): ranked web results
     * with title, url, summary and, when asked, the page content.
     */
    public static String webSearch(Context ctx, String query, int count, boolean needContent,
                                   String oriQuestion) throws Exception {
        String key = apiKey(ctx);
        if (key == null || key.isEmpty()) throw new Exception("DeepSeek API key is missing");
        if (query == null || query.trim().isEmpty()) throw new Exception("empty query");
        if (count < 1) count = 5;
        if (count > 10) count = 10;

        JSONObject body = new JSONObject();
        body.put("type", "text");
        body.put("query", query.trim());
        body.put("count", count);
        body.put("need_content", needContent);
        if (oriQuestion != null && !oriQuestion.trim().isEmpty()) {
            body.put("ori_question", oriQuestion.trim());
        }

        String resp = postForText(SEARCH_ENDPOINT, key, body, 60000);
        JSONArray results = new JSONObject(resp).optJSONArray("results");
        if (results == null || results.length() == 0) return "No results for '" + query + "'.";

        StringBuilder sb = new StringBuilder();
        sb.append(results.length()).append(" result(s) for \"").append(query).append("\":\n");
        for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.optJSONObject(i);
            if (r == null) continue;
            sb.append(i + 1).append(". ").append(r.optString("title", "(no title)")).append('\n');
            sb.append("   ").append(r.optString("url", "")).append('\n');
            String site = str(r, "site_name");
            String date = str(r, "date");
            if (!site.isEmpty() || !date.isEmpty()) {
                sb.append("   ");
                if (!site.isEmpty()) sb.append("site: ").append(site);
                if (!site.isEmpty() && !date.isEmpty()) sb.append(" | ");
                if (!date.isEmpty()) sb.append("date: ").append(cut(date, 10));
                sb.append('\n');
            }
            String summary = str(r, "summary");
            if (!summary.isEmpty()) {
                sb.append("   ").append(cut(summary.trim(), 600)).append('\n');
            } else {
                String snippet = str(r, "snippet");
                if (!snippet.isEmpty()) {
                    sb.append("   ").append(cut(snippet.trim(), 300)).append('\n');
                }
            }
            if (needContent) {
                String content = str(r, "content");
                if (!content.isEmpty()) {
                    sb.append("   content: ").append(cut(content.trim(), 1200)).append('\n');
                }
            }
        }
        return sb.toString().trim();
    }

    /** DeepSeek Fetch API (https://api-docs.deepseek.com/guides/fetch/): title + Markdown. */
    public static String webFetch(Context ctx, String url) throws Exception {
        String key = apiKey(ctx);
        if (key == null || key.isEmpty()) throw new Exception("DeepSeek API key is missing");
        if (url == null || url.trim().isEmpty()) throw new Exception("empty url");

        JSONObject body = new JSONObject();
        body.put("url", url.trim());

        String resp = postForText(FETCH_ENDPOINT, key, body, 90000);
        JSONObject json = new JSONObject(resp);
        String title = str(json, "title");
        String content = str(json, "content");
        StringBuilder sb = new StringBuilder();
        if (!title.isEmpty()) sb.append("# ").append(title).append("\n\n");
        sb.append(cut(content.trim(), 12000));
        return sb.toString().trim();
    }

    /* some fields of the search API come as the string "null" (JSONObject.optString also turns a
       JSON null into "null"), so both are read as an empty string here */
    private static String str(JSONObject o, String key) {
        String v = o.optString(key, "");
        return "null".equals(v) ? "" : v;
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    /* ------------------------------ VISION ---------------------------- */

    /**
     * Calls DeepSeek's vision model (deepseek-flash accepts images) with an image and a
     * prompt. Synchronous: called from the tools thread (PhoneTools).
     * Docs: https://api-docs.deepseek.com/guides/vision/
     */
    public static String visionSync(Context ctx, String prompt, byte[] imageBytes, String mime, String detail)
            throws Exception {
        String key = apiKey(ctx);
        if (key == null || key.isEmpty()) throw new Exception("DeepSeek API key is missing");
        String b64 = android.util.Base64.encodeToString(imageBytes, android.util.Base64.NO_WRAP);

        JSONObject user = new JSONObject();
        user.put("role", "user");
        JSONArray content = new JSONArray();
        JSONObject textPart = new JSONObject();
        textPart.put("type", "text");
        textPart.put("text", prompt);
        content.put(textPart);
        JSONObject imgPart = new JSONObject();
        imgPart.put("type", "image_url");
        JSONObject imageUrl = new JSONObject();
        imageUrl.put("url", "data:" + mime + ";base64," + b64);
        if (detail != null && !detail.isEmpty()) imageUrl.put("detail", detail);
        imgPart.put("image_url", imageUrl);
        content.put(imgPart);
        user.put("content", content);

        JSONArray messages = new JSONArray();
        messages.put(user);

        JSONObject body = new JSONObject();
        body.put("model", MODEL);
        body.put("messages", messages);
        body.put("stream", false);
        body.put("thinking", new JSONObject().put("type", "disabled"));

        String resp = postForText(CHAT_ENDPOINT, key, body, 120000);
        JSONObject json = new JSONObject(resp);
        JSONArray choices = json.optJSONArray("choices");
        if (choices == null || choices.length() == 0) throw new Exception("Empty response from the model");
        JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
        return msg != null ? msg.optString("content", "") : "";
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }
}
