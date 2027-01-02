package com.mongoia.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Chat sessions stored on disk (filesDir/sessions/<id>.json).
 * A session takes its title from the user's first message and keeps the time of
 * its first and last message, so the assistant can list, search and resume
 * previous conversations.
 *
 * The session in use is remembered in the preferences (`active_session`): it is resumed on
 * the next start (app restart or update) with {@link #resumeLast}, and only Back starts a
 * new conversation ({@link #reset(Context)}).
 */
public final class Sessions {

    private static final String DIR = "sessions";
    private static final int MAX_SESSIONS = 100;
    private static final int TITLE_MAX = 60;
    /* the chat log of a session is capped (chars and entries) so the session file cannot grow
       without bound: the newest entries that fit are kept */
    static final int MAX_LOG_CHARS = 60_000;
    static final int MAX_LOG_ENTRIES = 300;
    private static final String PREFS = "mongoia";
    private static final String PREF_ACTIVE = "active_session";

    public static final class Session {
        public String id = "";
        public String title = "";
        public long created;
        public long updated;
        public JSONArray messages = new JSONArray();
        /* pending task list of this conversation: [{"text":…,"done":…}, …]; it lives and dies
           with the session (a new session starts with no tasks and an old one brings its own) */
        public JSONArray todo = new JSONArray();
        /* what the chat on screen showed, entry by entry (questions, answers, tool lines, file
           cards, images, formulas): it is NOT what goes to the API (that is `messages`), it is
           what makes a restored conversation look exactly as it was when it was created */
        public JSONArray log = new JSONArray();
        /* deleted while a request was still running: its commit must not write it back */
        boolean deleted;
    }

    private static Session active;
    private static String pendingResumeId;

    private Sessions() {}

    /* --------------------------- active session --------------------------- */

    /** Session in use; it is not written to disk until the first message. */
    public static synchronized Session active() {
        if (active == null) active = new Session();
        return active;
    }

    /** Starts a clean conversation (the previous one is already on disk). */
    public static synchronized void reset() {
        active = new Session();
        pendingResumeId = null;
    }

    /** Starts a clean conversation (Back) and forgets the previous one for the next start. */
    public static synchronized void reset(Context ctx) {
        reset();
        if (ctx != null) rememberActive(ctx, "");
    }

    /**
     * Session to go on with when the app starts (restart or update): the one that was in use
     * (remembered in the preferences), or an empty one when the user had pressed Back and the
     * new conversation was not started yet. The first start after this was added (no stored
     * id) picks the newest session on disk.
     */
    public static synchronized Session resumeLast(Context ctx) {
        if (active != null) return active;
        if (ctx != null) {
            android.content.SharedPreferences prefs =
                    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            if (prefs.contains(PREF_ACTIVE)) {
                String id = prefs.getString(PREF_ACTIVE, "");
                Session s = id.isEmpty() ? null : find(ctx, id);
                active = s != null ? s : new Session();
                return active;
            }
            List<Session> all = all(ctx);
            active = all.isEmpty() ? new Session() : all.get(0);
            return active;
        }
        active = new Session();
        return active;
    }

    /** Remembers the session in use, so the next start resumes it. Empty = a new session. */
    private static void rememberActive(Context ctx, String id) {
        if (ctx == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(PREF_ACTIVE, id == null ? "" : id).apply();
    }

    /* test hook: drops the in-memory session, as a fresh process would */
    static synchronized void forgetActive() {
        active = null;
        pendingResumeId = null;
    }

    /**
     * Stores the turn in its session: date of the first message, date of the last one and the
     * file. The title is the one synthesized by the model (conversation_title) when it came
     * with the first answer; otherwise the first user message is used.
     */
    public static synchronized void commit(Context ctx, Session s, JSONArray messages,
                                           String firstPrompt, String synthesizedTitle) {
        if (s.deleted) return;
        long now = System.currentTimeMillis();
        if (s.id.isEmpty()) {
            s.id = freeId(ctx, now);
            s.created = now;
        }
        s.messages = messages;
        if (s.title.isEmpty()) {
            String t = synthesizedTitle == null ? "" : synthesizedTitle.replaceAll("\\s+", " ").trim();
            s.title = t.isEmpty() ? title(firstPrompt) : limit(t);
        }
        s.updated = now;
        save(ctx, s);
        rememberActive(ctx, s.id);
    }

    /*
     * Session id = creation time. The file name is the id, so two sessions created in the same
     * millisecond would overwrite each other: the time is bumped until the name is free (the
     * session keeps its real `created` date).
     */
    private static String freeId(Context ctx, long now) {
        return freeId(dir(ctx), now);
    }

    static String freeId(File dir, long now) {
        long id = now;
        File f = new File(dir, id + ".json");
        while (f.exists()) {
            id++;
            f = new File(dir, id + ".json");
        }
        return String.valueOf(id);
    }

    /**
     * Fingerprint of the last "prompt" entry of a chat log (null when the log has none): the
     * line that says which prompt the model was running. The next request only shows a new line
     * when the fingerprint it builds is different.
     */
    static String lastPromptFingerprint(JSONArray log) {
        if (log == null) return null;
        for (int i = log.length() - 1; i >= 0; i--) {
            JSONObject e = log.optJSONObject(i);
            if (e != null && "prompt".equals(e.optString("t", ""))) return e.optString("h", "");
        }
        return null;
    }

    /** Appends one entry to the chat log of the session in use (thread-safe). */
    public static synchronized void logAdd(JSONObject entry) {
        if (entry == null) return;
        Session s = active();
        if (s.log == null) s.log = new JSONArray();
        s.log.put(entry);
        s.log = trimLog(s.log, MAX_LOG_CHARS, MAX_LOG_ENTRIES);
    }

    /**
     * The newest entries of a chat log that fit the budget (chars and count): the log saved
     * with the session never grows without bound. The newest entry is always kept, even when
     * it alone is bigger than maxChars.
     */
    static JSONArray trimLog(JSONArray log, int maxChars, int maxEntries) {
        if (log == null) return new JSONArray();
        int n = log.length();
        int total = 0;
        int start = n;
        for (int i = n - 1; i >= 0; i--) {
            JSONObject e = log.optJSONObject(i);
            int size = e == null ? 0 : e.toString().length();
            if (start < n && (total + size > maxChars || n - i > maxEntries)) break;
            total += size;
            start = i;
        }
        if (start == 0) return log;
        JSONArray out = new JSONArray();
        for (int i = start; i < n; i++) out.put(log.opt(i));
        return out;
    }

    /** true when the session in use is the given one. */
    public static synchronized boolean isActive(String id) {
        return active != null && active.id.equals(id);
    }

    /** read_session makes the session it reads the active one; applied after the turn is saved. */
    public static synchronized void requestResume(String id) {
        pendingResumeId = id;
    }

    public static synchronized void applyPendingResume(Context ctx) {
        if (pendingResumeId == null) return;
        Session s = find(ctx, pendingResumeId);
        pendingResumeId = null;
        if (s != null) {
            active = s;
            rememberActive(ctx, s.id);
        }
    }

    /**
     * Writes the session in use again (its task list changed) when it already has a file; the
     * dates are left as they were, so editing tasks does not reorder the sessions list. A
     * session without a file yet is written by its next commit, which carries the tasks too.
     */
    public static synchronized void saveActive(Context ctx) {
        if (ctx == null || active == null || active.id.isEmpty() || active.deleted) return;
        save(ctx, active);
    }

    /* ------------------------------ storage ------------------------------ */

    private static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), DIR);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static void save(Context ctx, Session s) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", s.id);
            o.put("title", s.title);
            o.put("created", s.created);
            o.put("updated", s.updated);
            o.put("messages", s.messages);
            o.put("todo", s.todo == null ? new JSONArray() : s.todo);
            o.put("log", s.log == null ? new JSONArray()
                    : trimLog(s.log, MAX_LOG_CHARS, MAX_LOG_ENTRIES));
            File f = new File(dir(ctx), s.id + ".json");
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(o.toString().getBytes(StandardCharsets.UTF_8));
            }
            prune(ctx);
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "session save failed: " + e);
        }
    }

    private static void prune(Context ctx) {
        File[] files = dir(ctx).listFiles((d, n) -> n.endsWith(".json"));
        if (files == null || files.length <= MAX_SESSIONS) return;
        /* the order is the `updated` time written inside each session: the file's lastModified
           changes when the files are copied or restored, and ordering by it could delete the
           newest conversations */
        java.util.Arrays.sort(files, java.util.Comparator.comparingLong(Sessions::updatedOf));
        for (int i = 0; i < files.length - MAX_SESSIONS; i++) files[i].delete();
    }

    /*
     * `updated` of a session file. Only the head of the file is read (the field is written
     * right after id/title/created, before the messages), so pruning 100 sessions does not mean
     * parsing 100 full transcripts; if it is not there the whole file is parsed, and the file
     * time is the last resort.
     */
    static long updatedOf(File f) {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[4096];
            int n = fis.read(buf);
            if (n > 0) {
                String head = new String(buf, 0, n, StandardCharsets.UTF_8);
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("\"updated\"\\s*:\\s*(\\d+)").matcher(head);
                if (m.find()) return Long.parseLong(m.group(1));
            }
        } catch (Exception ignored) {}
        try {
            return new JSONObject(readText(f)).optLong("updated", f.lastModified());
        } catch (Exception e) {
            return f.lastModified();
        }
    }

    /* java.nio.file.Files is API 26+ and the app supports API 24 */
    private static String readText(File f) throws java.io.IOException {
        try (FileInputStream fis = new FileInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** All stored sessions, newest first. */
    public static List<Session> all(Context ctx) {
        List<Session> out = new ArrayList<>();
        File[] files = dir(ctx).listFiles((d, n) -> n.endsWith(".json"));
        if (files == null) return out;
        for (File f : files) {
            try {
                JSONObject o = new JSONObject(readText(f));
                Session s = new Session();
                s.id = o.optString("id", f.getName().replace(".json", ""));
                s.title = o.optString("title", "");
                s.created = o.optLong("created", 0);
                s.updated = o.optLong("updated", 0);
                JSONArray msgs = o.optJSONArray("messages");
                if (msgs != null) s.messages = msgs;
                JSONArray todo = o.optJSONArray("todo");
                if (todo != null) s.todo = todo;
                JSONArray log = o.optJSONArray("log");
                if (log != null) s.log = log;
                out.add(s);
            } catch (Exception ignored) {
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.updated, a.updated));
        return out;
    }

    /** Deletes a stored session. If it is the one in use, the conversation starts a new one. */
    public static synchronized boolean delete(Context ctx, String id) {
        if (id == null || id.isEmpty()) return false;
        File f = new File(dir(ctx), id + ".json");
        boolean ok = f.exists() && f.delete();
        if (ok && active != null && id.equals(active.id)) {
            active.deleted = true;
            active = null;
            rememberActive(ctx, "");
        }
        if (id.equals(pendingResumeId)) pendingResumeId = null;
        return ok;
    }

    public static Session find(Context ctx, String id) {
        if (id == null || id.isEmpty()) return null;
        for (Session s : all(ctx)) {
            if (s.id.equals(id)) return s;
        }
        return null;
    }

    /** Finds a session by a date prefix of its first message (e.g. "2027-01-01"). */
    public static Session findByDay(Context ctx, String day) {
        if (day == null || day.length() < 8) return null;
        for (Session s : all(ctx)) {
            if (date(s.created).startsWith(day)) return s;
        }
        return null;
    }

    /* ----------------------------- formatting ----------------------------- */

    public static String date(long ms) {
        if (ms <= 0) return "?";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(ms));
    }

    static String title(String prompt) {
        return limit(prompt == null ? "" : prompt.replaceAll("\\s+", " ").trim());
    }

    static String limit(String t) {
        if (t.length() > TITLE_MAX) t = t.substring(0, TITLE_MAX - 1).trim() + "…";
        return t;
    }

    /** Number of user messages (turns) of the session. */
    public static int turns(Session s) {
        int n = 0;
        for (int i = 0; i < s.messages.length(); i++) {
            JSONObject m = s.messages.optJSONObject(i);
            if (m != null && "user".equals(m.optString("role"))) n++;
        }
        return n;
    }

    /** Readable transcript: question and answer lines, without tool traffic. */
    public static String transcript(Session s, int maxChars) {
        StringBuilder sb = new StringBuilder();
        int total = 0;
        for (int i = 0; i < s.messages.length(); i++) {
            JSONObject m = s.messages.optJSONObject(i);
            if (m == null) continue;
            String role = m.optString("role", "");
            if (!"user".equals(role) && !"assistant".equals(role)) continue;
            String content = m.optString("content", "");
            if ("user".equals(role)) content = stripMeta(content);
            content = content.trim();
            if (content.isEmpty()) continue;
            String line = ("user".equals(role) ? "User: " : "Assistant: ") + content + "\n";
            if (total + line.length() > maxChars) {
                sb.append("… (truncated)\n");
                break;
            }
            sb.append(line);
            total += line.length();
        }
        return sb.toString().trim();
    }

    /** Removes the "[time: … | origin: …]" prefix added to the user messages. */
    static String stripMeta(String content) {
        String c = content == null ? "" : content;
        int nl = c.indexOf('\n');
        if (nl > 0 && c.charAt(0) == '[') c = c.substring(nl + 1);
        return c;
    }

    /* ------------------------------- search ------------------------------- */

    static String norm(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        return n.toLowerCase(Locale.ROOT);
    }

    /*
     * Position of the (normalised) query inside the original text. Normalising may change the
     * length of the text (accents are stripped, some characters lowercase into two), so the
     * match is looked for in the normalised copy while a map keeps the source index of every
     * normalised character: the snippet is cut from the original text at the right place.
     */
    static int[] normalizedSpan(String text, String query) {
        if (query.isEmpty()) return null;
        StringBuilder sb = new StringBuilder(text.length());
        /* A character can normalise to more than two characters (some scripts, ligatures), so
           the map grows on demand: with a fixed text.length() * 2 + 2 array the positions
           after a long expansion were never recorded and the snippet was cut at the wrong
           place. */
        int[] map = new int[text.length() + 2];
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            String piece = norm(String.valueOf(text.charAt(i)));
            if (n + piece.length() > map.length) {
                map = Arrays.copyOf(map, Math.max(map.length * 2, n + piece.length()));
            }
            for (int k = 0; k < piece.length(); k++) map[n++] = i;
            sb.append(piece);
        }
        int at = sb.indexOf(query);
        if (at < 0) return null;
        int endNorm = at + query.length() - 1;
        int startSrc = map[at];
        int endSrc = Math.min(text.length(), map[endNorm] + 1);
        return new int[]{startSrc, endSrc};
    }

    /** Lines of the session matching the (normalised) query, up to maxSnippets. */
    public static List<String> matches(Session s, String query, int maxSnippets) {
        List<String> out = new ArrayList<>();
        if (norm(s.title).contains(query)) out.add("title: " + s.title);
        for (int i = 0; i < s.messages.length() && out.size() < maxSnippets; i++) {
            JSONObject m = s.messages.optJSONObject(i);
            if (m == null) continue;
            String role = m.optString("role", "");
            if (!"user".equals(role) && !"assistant".equals(role)) continue;
            String content = m.optString("content", "");
            if ("user".equals(role)) content = stripMeta(content);
            String text = content.replaceAll("\\s+", " ").trim();
            int[] span = normalizedSpan(text, query);
            if (span == null) continue;
            int from = Math.max(0, span[0] - 60);
            int to = Math.min(text.length(), span[1] + 60);
            out.add(("user".equals(role) ? "user: " : "assistant: ")
                    + (from > 0 ? "…" : "") + text.substring(from, to)
                    + (to < text.length() ? "…" : ""));
        }
        return out;
    }
}
