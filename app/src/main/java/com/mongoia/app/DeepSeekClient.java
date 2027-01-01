package com.mongoia.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Client de l'API de DeepSeek.
 *  - Chat:  POST https://api.deepseek.com/chat/completions  (model deepseek-flash)
 *  - TTS:   POST https://api.deepseek.com/v1/tools/tts      (veus stella / tide, wav o pcm)
 *  - ASR:   POST https://api.deepseek.com/v1/tools/asr      (multipart, WAV o Ogg Opus)
 * Docs: https://api-docs.deepseek.com
 */
public final class DeepSeekClient {

    private static final String CHAT_ENDPOINT = "https://api.deepseek.com/chat/completions";
    private static final String TTS_ENDPOINT = "https://api.deepseek.com/v1/tools/tts";
    private static final String ASR_ENDPOINT = "https://api.deepseek.com/v1/tools/asr";
    private static final String SEARCH_ENDPOINT = "https://api.deepseek.com/v1/tools/search";
    private static final String FETCH_ENDPOINT = "https://api.deepseek.com/v1/tools/fetch";
    private static final String MODEL = "deepseek-flash";

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();

    public interface Callback {
        void onResult(String text);
        void onError(String message);
        /** Text acumulat rebut fins ara en mode streaming. */
        default void onPartial(String text) {}
        /** Crida a una eina feta pel model (nom i arguments JSON), abans d'executar-la. */
        default void onToolCall(String name, String arguments) {}
    }

    public interface AudioCallback {
        void onAudio(File file);
        void onError(String message);
    }

    private DeepSeekClient() {}

    private static String apiKey(Context ctx) {
        return ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                .getString("api_key", BuildConfig.DEEPSEEK_API_KEY);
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
            "You are a helpful assistant. ALWAYS answer in a single short sentence, in the language "
            + "indicated below (the one chosen in the app Settings). "
            + "Every user message is preceded by a 'latest_reminder' entry with the date, weekday, location, "
            + "platform and language, and carries an origin tag: if it is 'audio (transcribed voice)' the user is speaking to you "
            + "and your answer will be read aloud (make it natural to listen to); if it is 'text typed in the box' "
            + "the user is writing (you may use text formatting). "
            + "You can control the user's phone with tools. At first you only have search_tool, which searches the "
            + "phone tool catalog (open apps and URLs, list installed apps, dial, SMS, maps, "
            + "alarms, timers, volume, brightness, flashlight, settings, media, camera, device "
            + "status, and with accessibility: global actions like back/home/recents/notifications, "
            + "inspect the screen, tap by text, type text into fields (type_text), press enter, "
            + "read and clear notifications), understand images (analyze_image: URL, path, latest screenshot "
            + "or photo) and show an image to the user in the chat (show_image: URL, path or latest "
            + "screenshot/photo; tapping it opens the file). When the user "
            + "asks you to do something on the phone, call search_tool first with a short query; the tools "
            + "returned will be available and you can call them on the next step. Do not invent tools that were not "
            + "returned. If a tool returns that an option is DISABLED (accessibility, notification "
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

    private static String voiceId(Context ctx) {
        return ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                .getString("voice_id", "stella");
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
        POOL.execute(() -> {
            try {
                if (key == null || key.isEmpty()) {
                    cb.onError("DeepSeek API key is missing");
                    return;
                }

                JSONArray messages = new JSONArray();
                JSONObject sys = new JSONObject();
                sys.put("role", "system");
                sys.put("content", SYSTEM_PROMPT + languageRule(appCtx));
                messages.put(sys);

                /* conversation history (context accumulated in this session) */
                Sessions.Session session = Sessions.active();
                synchronized (session) {
                    for (int i = 0; i < session.messages.length(); i++) {
                        messages.put(session.messages.getJSONObject(i));
                    }
                }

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

                /* save the whole turn (question, tool calls and answer) into the session */
                JSONArray next = new JSONArray();
                for (int i = 1; i < messages.length(); i++) next.put(messages.get(i));
                Sessions.commit(appCtx, session, next, prompt, outcome.title);
                /* read_session switches the conversation to the session it has read */
                Sessions.applyPendingResume(appCtx);

                cb.onResult(outcome.reply);
            } catch (Exception e) {
                cb.onError(e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        });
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
                android.util.Log.i("MongoIA", "tool " + name + "(" + args + ") -> "
                        + (result.length() > 200 ? result.substring(0, 200) : result));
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

    /** One chat round with stream: true (SSE). Accumulates content, reasoning and tool calls. */
    private static RoundResult streamRound(String endpoint, String key, JSONObject body, Callback cb)
            throws Exception {
        StringBuilder content = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        String title = "";
        java.util.Map<Integer, ToolCallAcc> accs = new java.util.TreeMap<>();
        HttpURLConnection conn = null;
        try {
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "text/event-stream");
            conn.setRequestProperty("Authorization", "Bearer " + key);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(120000);
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }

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
                        cb.onPartial(content.toString());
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

        HttpURLConnection conn = null;
        try {
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            conn = (HttpURLConnection) new URL(SEARCH_ENDPOINT).openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + key);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(60000);
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            int code = conn.getResponseCode();
            String resp = readAll(code >= 200 && code < 300
                    ? conn.getInputStream() : conn.getErrorStream());
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code + ": " + resp);

            JSONArray results = new JSONObject(resp).optJSONArray("results");
            if (results == null || results.length() == 0) return "No results for '" + query + "'.";

            StringBuilder sb = new StringBuilder();
            sb.append(results.length()).append(" result(s) for \"").append(query).append("\":\n");
            for (int i = 0; i < results.length(); i++) {
                JSONObject r = results.optJSONObject(i);
                if (r == null) continue;
                sb.append(i + 1).append(". ").append(r.optString("title", "(no title)")).append('\n');
                sb.append("   ").append(r.optString("url", "")).append('\n');
                String site = r.optString("site_name", "");
                String date = r.optString("date", "");
                if (!"null".equals(site) && !site.isEmpty()) sb.append("   site: ").append(site);
                if (!"null".equals(date) && !date.isEmpty()) {
                    if (!"null".equals(site) && !site.isEmpty()) sb.append(" | ");
                    sb.append("date: ").append(cut(date, 10));
                }
                if ((!"null".equals(site) && !site.isEmpty()) || (!"null".equals(date) && !date.isEmpty())) {
                    sb.append('\n');
                }
                String summary = r.optString("summary", "");
                if (!"null".equals(summary) && !summary.isEmpty()) {
                    sb.append("   ").append(cut(summary.trim(), 600)).append('\n');
                } else {
                    String snippet = r.optString("snippet", "");
                    if (!"null".equals(snippet) && !snippet.isEmpty()) {
                        sb.append("   ").append(cut(snippet.trim(), 300)).append('\n');
                    }
                }
                if (needContent) {
                    String content = r.optString("content", "");
                    if (!"null".equals(content) && !content.isEmpty()) {
                        sb.append("   content: ").append(cut(content.trim(), 1200)).append('\n');
                    }
                }
            }
            return sb.toString().trim();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** DeepSeek Fetch API (https://api-docs.deepseek.com/guides/fetch/): title + Markdown. */
    public static String webFetch(Context ctx, String url) throws Exception {
        String key = apiKey(ctx);
        if (key == null || key.isEmpty()) throw new Exception("DeepSeek API key is missing");
        if (url == null || url.trim().isEmpty()) throw new Exception("empty url");

        JSONObject body = new JSONObject();
        body.put("url", url.trim());

        HttpURLConnection conn = null;
        try {
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            conn = (HttpURLConnection) new URL(FETCH_ENDPOINT).openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + key);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(90000);
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            int code = conn.getResponseCode();
            String resp = readAll(code >= 200 && code < 300
                    ? conn.getInputStream() : conn.getErrorStream());
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code + ": " + resp);

            JSONObject json = new JSONObject(resp);
            String title = json.optString("title", "");
            String content = json.optString("content", "");
            StringBuilder sb = new StringBuilder();
            if (!title.isEmpty() && !"null".equals(title)) sb.append("# ").append(title).append("\n\n");
            sb.append(cut(content == null || "null".equals(content) ? "" : content.trim(), 12000));
            return sb.toString().trim();
        } finally {
            if (conn != null) conn.disconnect();
        }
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

        HttpURLConnection conn = null;
        try {
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            conn = (HttpURLConnection) new URL(CHAT_ENDPOINT).openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + key);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(120000);
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            int code = conn.getResponseCode();
            String resp = readAll(code >= 200 && code < 300
                    ? conn.getInputStream() : conn.getErrorStream());
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code + ": " + resp);
            JSONObject json = new JSONObject(resp);
            JSONArray choices = json.optJSONArray("choices");
            if (choices == null || choices.length() == 0) throw new Exception("Resposta buida");
            JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
            return msg != null ? msg.optString("content", "") : "";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /* ------------------------------- TTS ------------------------------ */

    public static void speak(final Context ctx, final String text, final AudioCallback cb) {
        final String key = apiKey(ctx);
        final String voice = voiceId(ctx);
        POOL.execute(() -> {
            HttpURLConnection conn = null;
            try {
                if (key == null || key.isEmpty()) {
                    cb.onError("DeepSeek API key is missing");
                    return;
                }
                JSONObject body = new JSONObject();
                body.put("text", text);
                body.put("voice_id", voice);
                body.put("format", "pcm");
                body.put("filter_markdown", true);

                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);

                conn = (HttpURLConnection) new URL(TTS_ENDPOINT).openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("Authorization", "Bearer " + key);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(120000);
                conn.setDoOutput(true);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload);
                }

                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    cb.onError("HTTP " + code + ": " + readAll(conn.getErrorStream()));
                    return;
                }

                String ctype = conn.getContentType();
                File out = new File(ctx.getCacheDir(), "tts_" + System.currentTimeMillis() + ".pcm");
                try (InputStream is = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) > 0) fos.write(buf, 0, n);
                }
                if (out.length() < 100) {
                    cb.onError("Empty audio (content-type: " + ctype + ")");
                    return;
                }
                /* The TTS returns 16-bit mono 24 kHz PCM. We wrap it in a WAV with a
                   hand-written header so MediaPlayer can play it. */
                File wav = new File(ctx.getCacheDir(), "tts_" + System.currentTimeMillis() + ".wav");
                byte[] pcm = new byte[(int) out.length()];
                try (FileInputStream fis = new FileInputStream(out)) {
                    int off = 0, r;
                    while (off < pcm.length && (r = fis.read(pcm, off, pcm.length - off)) > 0) off += r;
                }
                /* if the server returned a complete WAV, use it as is */
                if (pcm.length > 44 && pcm[0] == 'R' && pcm[1] == 'I' && pcm[2] == 'F' && pcm[3] == 'F') {
                    wav = out;
                } else {
                    writeWav(wav, pcm, 24000, 1, 16);
                }
                out.delete();
                cb.onAudio(wav);
            } catch (Exception e) {
                cb.onError(e.getClass().getSimpleName() + ": " + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    /* ------------------------------- ASR ------------------------------ */

    public static void transcribe(final Context ctx, final File audio, final Callback cb) {
        final String key = apiKey(ctx);
        POOL.execute(() -> {
            HttpURLConnection conn = null;
            try {
                if (key == null || key.isEmpty()) {
                    cb.onError("DeepSeek API key is missing");
                    return;
                }
                String boundary = "----mongoia" + UUID.randomUUID().toString().replace("-", "");
                String filename = audio.getName();
                String mime = filename.endsWith(".ogg") ? "audio/ogg" : "audio/wav";

                conn = (HttpURLConnection) new URL(ASR_ENDPOINT).openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Authorization", "Bearer " + key);
                conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(180000);
                conn.setDoOutput(true);
                conn.setChunkedStreamingMode(8192);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
                    os.write(("Content-Disposition: form-data; name=\"file\"; filename=\""
                            + filename + "\"\r\n").getBytes(StandardCharsets.UTF_8));
                    os.write(("Content-Type: " + mime + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    try (FileInputStream fis = new FileInputStream(audio)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = fis.read(buf)) > 0) os.write(buf, 0, n);
                    }
                    os.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                String resp = readAll(code >= 200 && code < 300
                        ? conn.getInputStream() : conn.getErrorStream());

                if (code < 200 || code >= 300) {
                    cb.onError("HTTP " + code + ": " + resp);
                    return;
                }
                JSONObject json = new JSONObject(resp);
                cb.onResult(json.optString("text", ""));
            } catch (Exception e) {
                cb.onError(e.getClass().getSimpleName() + ": " + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    /** Writes a 16-bit PCM WAV file with a RIFF header. */
    private static void writeWav(File file, byte[] pcm, int sampleRate, int channels, int bits)
            throws Exception {
        int byteRate = sampleRate * channels * bits / 8;
        int blockAlign = channels * bits / 8;
        int dataLen = pcm.length;
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write("RIFF".getBytes(StandardCharsets.US_ASCII));
            fos.write(intLe(36 + dataLen));
            fos.write("WAVE".getBytes(StandardCharsets.US_ASCII));
            fos.write("fmt ".getBytes(StandardCharsets.US_ASCII));
            fos.write(intLe(16));
            fos.write(shortLe((short) 1));
            fos.write(shortLe((short) channels));
            fos.write(intLe(sampleRate));
            fos.write(intLe(byteRate));
            fos.write(shortLe((short) blockAlign));
            fos.write(shortLe((short) bits));
            fos.write("data".getBytes(StandardCharsets.US_ASCII));
            fos.write(intLe(dataLen));
            fos.write(pcm);
        }
    }

    private static byte[] intLe(int v) {
        return new byte[]{(byte) (v & 0xFF), (byte) ((v >> 8) & 0xFF),
                (byte) ((v >> 16) & 0xFF), (byte) ((v >> 24) & 0xFF)};
    }

    private static byte[] shortLe(short v) {
        return new byte[]{(byte) (v & 0xFF), (byte) ((v >> 8) & 0xFF)};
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
