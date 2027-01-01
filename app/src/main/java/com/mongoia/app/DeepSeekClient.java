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
    /* consecutive identical tool calls (same name, arguments and result) that abort the turn */
    private static final int REPEAT_LIMIT = 3;

    /* Maximum tool rounds, configurable in Settings; falls back to the default if empty or invalid */
    static int maxToolRounds(Context ctx) {
        String v = ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                .getString(PREF_MAX_TOOL_ROUNDS, "");
        try {
            int n = Integer.parseInt(v == null ? "" : v.trim());
            if (n > 0) return n;
        } catch (NumberFormatException ignored) { }
        return DEFAULT_MAX_TOOL_ROUNDS;
    }

    private static final String SYSTEM_PROMPT =
            "You are a helpful assistant. Always answer in the language indicated below (the one chosen "
            + "in the app Settings) and keep it short: a sentence or two, or a few short lines when that "
            + "is clearer. Do not extend yourself. "
            + "Every user message is preceded by a 'latest_reminder' entry with the date, weekday, location, "
            + "platform and language, and carries an origin tag: if it is 'audio (transcribed voice)' the user is speaking to you "
            + "and your answer will be read aloud, so write plain speech (no lists, no symbols, no Markdown); if it is "
            + "'text typed in the box' the user is writing and you may use Markdown (short lists, bold, code, links) as long as "
            + "it stays brief. "
            + "You can control the user's phone with tools. At first you only have search_tool, which searches the "
            + "phone tool catalog (open apps and URLs, list installed apps, find an app from an "
            + "approximate or misspelled name, dial, SMS, maps, "
            + "alarms, timers, volume, brightness, flashlight, settings, media, camera, device "
            + "status, and with accessibility: global actions like back/home/recents/notifications, "
            + "inspect the screen, tap by text, type text into fields (type_text), press enter, "
            + "read and clear notifications), understand images (analyze_image: URL, path, latest screenshot "
            + "or photo) and show an image to the user in the chat (show_image: URL, path or latest "
            + "screenshot/photo; tapping it opens the file). When the user "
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

    /* Sessions of previous runs are on disk (see Sessions); this one starts clean on every app start */
    public static void resetHistory() {
        Sessions.reset();
        PhoneTools.resetSession();
    }

    /* The language chosen in Settings (voice & interface) is the one the answer must be in */
    private static String languageRule(Context ctx) {
        String code = ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                .getString("lang", "ca-ES");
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

    private static int languageIndex(String code) {
        String lc = code == null ? "" : code.toLowerCase(java.util.Locale.ROOT);
        for (int i = 0; i < REMINDER_CODES.length; i++) {
            if (lc.startsWith(REMINDER_CODES[i])) return i;
        }
        return 2; /* English */
    }

    /**
     * "date,weekday,location,platform,language" for the latest_reminder message that goes
     * right before the user message (date, GPS and language from the app Settings).
     */
    private static String latestReminder(Context ctx, String location) {
        String code = ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                .getString("lang", "ca-ES");
        int li = languageIndex(code);
        java.util.Calendar cal = java.util.Calendar.getInstance();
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
        final String key = apiKey(ctx);
        final Context appCtx = ctx.getApplicationContext();
        CHAT_POOL.execute(() -> {
            try {
                if (key == null || key.isEmpty()) {
                    cb.onError("DeepSeek API key is missing");
                    return;
                }

                /* conversation history (context accumulated in this session) */
                Sessions.Session session = Sessions.active();
                JSONArray history = new JSONArray();
                synchronized (session) {
                    for (int i = 0; i < session.messages.length(); i++) {
                        history.put(session.messages.getJSONObject(i));
                    }
                }

                JSONArray messages = new JSONArray();
                JSONObject sys = new JSONObject();
                sys.put("role", "system");
                sys.put("content", SYSTEM_PROMPT + languageRule(appCtx));
                messages.put(sys);
                JSONArray window = historyWindow(history);
                for (int i = 0; i < window.length(); i++) messages.put(window.getJSONObject(i));
                int turnStart = messages.length();

                String now = new java.text.SimpleDateFormat("HH:mm",
                        java.util.Locale.getDefault()).format(new java.util.Date());
                /* date, weekday, location, platform and language travel in the latest_reminder */
                String meta = "[time: " + now + " | origin: "
                        + (fromVoice ? "audio (transcribed voice)" : "text typed in the box")
                        + "]";
                if (fromVoice) {
                    meta += " [mode: voice — answer to be listened to, no lists or symbols]";
                } else {
                    meta += " [mode: text — you may use text formatting]";
                }
                /* what was on screen when the app was invoked as the phone's assistant */
                String screen = AssistContext.takeDescription();
                if (!screen.isEmpty()) meta += " [screen context: " + screen + "]";

                JSONObject reminder = new JSONObject();
                reminder.put("role", "latest_reminder");
                reminder.put("content", latestReminder(appCtx, location));
                messages.put(reminder);

                JSONObject user = new JSONObject();
                user.put("role", "user");
                user.put("content", meta + "\n" + prompt);
                messages.put(user);

                /* the conversation title is only asked on the first request of a session
                   (https://api-docs.deepseek.com/guides/conversation_title/) */
                boolean wantTitle;
                synchronized (session) {
                    wantTitle = session.title.isEmpty();
                }
                ChatOutcome outcome = runToolLoop(key, appCtx, messages, wantTitle, cb);

                /* save the whole turn (question, tool calls and answer) into the session; the
                   history it went with may have been trimmed for the request, so the full one
                   that is on disk is kept */
                JSONArray next = new JSONArray();
                for (int i = 0; i < history.length(); i++) next.put(history.getJSONObject(i));
                for (int i = turnStart; i < messages.length(); i++) next.put(messages.get(i));
                Sessions.commit(appCtx, session, next, prompt, outcome.title);
                /* read_session switches the conversation to the session it has read */
                Sessions.applyPendingResume(appCtx);

                cb.onResult(outcome.reply);
            } catch (Exception e) {
                cb.onError(e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        });
    }

    /* characters of history sent to the model on every request (the oldest turns are dropped) */
    private static final int HISTORY_MAX_CHARS = 24000;

    /*
     * History as it is sent to the API: only the newest latest_reminder travels (the old ones
     * carry dates and places that are no longer true) and the oldest turns are dropped once
     * the budget is exceeded. Cutting always resumes at a 'user' message, so an assistant
     * message with tool_calls never travels without its tool results.
     */
    private static JSONArray historyWindow(JSONArray history) {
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

    private static int messageChars(JSONObject m) {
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
                                           boolean wantTitle, Callback cb) throws Exception {
        ChatOutcome outcome = new ChatOutcome();
        int maxRounds = maxToolRounds(ctx);
        String lastCall = null;
        String lastResult = null;
        int repeats = 0;
        for (int round = 0; round <= maxRounds; round++) {
            JSONObject body = new JSONObject();
            body.put("model", MODEL);
            body.put("messages", messages);
            body.put("stream", true);
            body.put("thinking", new JSONObject().put("type", "disabled"));
            body.put("tools", PhoneTools.toolsForRequest(ctx));
            /* title only on the very first request of the conversation */
            if (wantTitle && round == 0) body.put("title", new JSONObject().put("enabled", true));

            RoundResult r = streamRound(CHAT_ENDPOINT, key, body, cb);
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
    private static RoundResult streamRound(String endpoint, String key, JSONObject body, Callback cb)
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

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code + ": " + readAll(conn.getErrorStream()));
            }

            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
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
        } finally {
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
