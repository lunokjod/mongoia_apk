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
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Chat sessions stored on disk (filesDir/sessions/<id>.json), one per app run.
 * A session takes its title from the user's first message and keeps the time of
 * its first and last message, so the assistant can list, search and resume
 * previous conversations.
 */
public final class Sessions {

    private static final String DIR = "sessions";
    private static final int MAX_SESSIONS = 100;
    private static final int TITLE_MAX = 60;

    public static final class Session {
        public String id = "";
        public String title = "";
        public long created;
        public long updated;
        public JSONArray messages = new JSONArray();
        /* deleted while a request was still running: its commit must not write it back */
        boolean deleted;
    }

    private static Session active;
    private static String pendingResumeId;

    private Sessions() {}

    /* --------------------------- active session --------------------------- */

    /** Session of this app run; it is not written to disk until the first message. */
    public static synchronized Session active() {
        if (active == null) active = new Session();
        return active;
    }

    /** Starts a clean conversation (the previous one is already on disk). */
    public static synchronized void reset() {
        active = new Session();
        pendingResumeId = null;
    }

    /**
     * Stores the turn in its session: date of the first message, date of the last one and the
     * file. The title is the one synthesized by the model (conversation_title) when it came
     * with the first answer; otherwise the first user message is used.
     */
    public static void commit(Context ctx, Session s, JSONArray messages, String firstPrompt,
                              String synthesizedTitle) {
        if (s.deleted) return;
        long now = System.currentTimeMillis();
        if (s.id.isEmpty()) {
            s.id = String.valueOf(now);
            s.created = now;
        }
        s.messages = messages;
        if (s.title.isEmpty()) {
            String t = synthesizedTitle == null ? "" : synthesizedTitle.replaceAll("\\s+", " ").trim();
            s.title = t.isEmpty() ? title(firstPrompt) : limit(t);
        }
        s.updated = now;
        save(ctx, s);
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
        if (s != null) active = s;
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
        java.util.Arrays.sort(files, java.util.Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < files.length - MAX_SESSIONS; i++) files[i].delete();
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

    private static String title(String prompt) {
        return limit(prompt == null ? "" : prompt.replaceAll("\\s+", " ").trim());
    }

    private static String limit(String t) {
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
    private static int[] normalizedSpan(String text, String query) {
        if (query.isEmpty()) return null;
        StringBuilder sb = new StringBuilder(text.length());
        int[] map = new int[text.length() * 2 + 2];
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            String piece = norm(String.valueOf(text.charAt(i)));
            for (int k = 0; k < piece.length(); k++) {
                if (n < map.length) map[n] = i;
                n++;
            }
            sb.append(piece);
        }
        int at = sb.indexOf(query);
        if (at < 0) return null;
        int endNorm = at + query.length() - 1;
        int startSrc = map[Math.min(at, map.length - 1)];
        int endSrc = Math.min(text.length(), map[Math.min(endNorm, map.length - 1)] + 1);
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
