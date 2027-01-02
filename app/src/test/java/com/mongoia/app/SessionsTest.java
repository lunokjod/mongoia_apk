package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.List;

/** Session helpers: normalisation, search spans, transcript and snippets (no Android involved). */
public class SessionsTest {

    private static JSONObject m(String role, String content) throws Exception {
        return new JSONObject().put("role", role).put("content", content);
    }

    private static Sessions.Session session(JSONObject... messages) {
        Sessions.Session s = new Sessions.Session();
        s.messages = new JSONArray();
        for (JSONObject o : messages) s.messages.put(o);
        return s;
    }

    /* ------------------------------ norm ------------------------------ */

    @Test
    public void normLowercasesAndStripsAccents() {
        assertEquals("hola", Sessions.norm("HOLA"));
        assertEquals("mon", Sessions.norm("món"));
        assertEquals("aixo es una prova", Sessions.norm("Això és una prova"));
        assertEquals("catala", Sessions.norm("Català"));
        assertEquals("uber", Sessions.norm("Über"));
        assertEquals("", Sessions.norm(""));
        assertEquals("", Sessions.norm(null));
    }

    @Test
    public void normKeepsSpacesAndPunctuation() {
        assertEquals("hola, que tal?", Sessions.norm("Hola, què tal?"));
    }

    /* ------------------------------ chat log ------------------------------ */

    @Test
    public void logEntriesGoToTheActiveSessionAndResetClearsThem() throws Exception {
        Sessions.reset();
        Sessions.logAdd(new JSONObject().put("t", "q").put("s", "hola"));
        Sessions.logAdd(new JSONObject().put("t", "file").put("n", "a.txt").put("u", "content://x"));
        Sessions.logAdd(null);
        assertEquals(2, Sessions.active().log.length());
        assertEquals("hola", Sessions.active().log.getJSONObject(0).getString("s"));
        assertEquals("file", Sessions.active().log.getJSONObject(1).getString("t"));

        Sessions.reset();   /* a new session starts with an empty chat log */
        assertEquals(0, Sessions.active().log.length());
        Sessions.logAdd(new JSONObject().put("t", "q").put("s", "altra"));
        assertEquals(1, Sessions.active().log.length());
        Sessions.reset();
    }

    @Test
    public void logAddKeepsTheLogCapped() throws Exception {
        Sessions.reset();
        for (int i = 0; i < Sessions.MAX_LOG_ENTRIES + 50; i++) {
            Sessions.logAdd(new JSONObject().put("t", "q").put("s", "e" + i));
        }
        assertEquals(Sessions.MAX_LOG_ENTRIES, Sessions.active().log.length());
        assertEquals("e50", Sessions.active().log.getJSONObject(0).getString("s"));
        Sessions.reset();
    }

    @Test
    public void trimLogKeepsTheNewestEntriesThatFitTheBudget() throws Exception {
        JSONArray log = new JSONArray();
        for (int i = 0; i < 10; i++) log.put(new JSONObject().put("t", "q").put("s", "entry " + i));

        JSONArray all = Sessions.trimLog(log, 100_000, 10);
        assertEquals(10, all.length());
        assertEquals("entry 0", all.getJSONObject(0).getString("s"));

        JSONArray newest5 = Sessions.trimLog(log, 100_000, 5);
        assertEquals(5, newest5.length());
        assertEquals("entry 5", newest5.getJSONObject(0).getString("s"));
        assertEquals("entry 9", newest5.getJSONObject(4).getString("s"));

        /* the newest entry is always kept, even when it alone goes over the char budget */
        JSONArray tiny = Sessions.trimLog(log, 1, 100);
        assertEquals(1, tiny.length());
        assertEquals("entry 9", tiny.getJSONObject(0).getString("s"));

        assertEquals(0, Sessions.trimLog(null, 100, 10).length());
    }

    /* ------------------------------ stripMeta ------------------------------ */

    @Test
    public void stripMetaRemovesThePrefixLine() {
        assertEquals("obre l'app",
                Sessions.stripMeta("[time: 23:50 | origin: audio (transcribed voice)]\nobre l'app"));
        assertEquals("hola", Sessions.stripMeta("[time: 10:00 | origin: text typed in the box]\nhola"));
    }

    @Test
    public void stripMetaHidesTheAttachedFilesTagFromTheChat() {
        String meta = DeepSeekClient.userMeta("10:05", false, "", "",
                "notes.txt (text/plain, path: /cache/shared/notes.txt)");
        assertEquals("què diu el fitxer?", Sessions.stripMeta(meta + "\nquè diu el fitxer?"));
        assertEquals("", Sessions.stripMeta(meta + "\n"));
    }

    @Test
    public void stripMetaLeavesPlainTextAlone() {
        assertEquals("hola", Sessions.stripMeta("hola"));
        assertEquals("", Sessions.stripMeta(null));
        assertEquals("", Sessions.stripMeta(""));
        /* a '[' without a newline is not the metadata line */
        assertEquals("[sense salt]", Sessions.stripMeta("[sense salt]"));
    }

    /* ------------------------------ title / limit ------------------------------ */

    @Test
    public void titleCollapsesWhitespace() {
        assertEquals("hola món", Sessions.title("  hola   \n món  "));
        assertEquals("", Sessions.title("   "));
        assertEquals("", Sessions.title(null));
    }

    @Test
    public void titleIsCutAtSixtyCharacters() {
        String longText = "x".repeat(200);
        String t = Sessions.title(longText);
        assertEquals(60, t.length());
        assertTrue(t.endsWith("…"));
        assertEquals(59, t.replace("…", "").length());
    }

    @Test
    public void shortTitleIsNotCut() {
        String s = "una pregunta curta";
        assertEquals(s, Sessions.title(s));
    }

    /* ------------------------------ date ------------------------------ */

    @Test
    public void date() {
        assertEquals("?", Sessions.date(0));
        assertEquals("?", Sessions.date(-5));
        /* the format is fixed, the time zone is not */
        String d = Sessions.date(1800000000000L);
        assertTrue(d, d.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"));
    }

    /* ------------------------------ turns ------------------------------ */

    @Test
    public void turnsCountUserMessagesOnly() throws Exception {
        Sessions.Session s = session(
                m("latest_reminder", "x"),
                m("user", "u1"),
                m("assistant", "a1"),
                m("tool", "t"),
                m("user", "u2"),
                m("assistant", "a2"));
        assertEquals(2, Sessions.turns(s));
        assertEquals(0, Sessions.turns(new Sessions.Session()));
    }

    /* ------------------------------ transcript ------------------------------ */

    @Test
    public void transcriptHasUserAndAssistantLinesOnly() throws Exception {
        Sessions.Session s = session(
                m("latest_reminder", "2027-01-01,Divendres,,App,català"),
                m("user", "[time: 10:00 | origin: text typed in the box]\nHola"),
                m("assistant", "Hola, com estàs?"),
                m("tool", "resultat d'una eina"),
                m("assistant", ""),
                m("user", "[time: 10:01 | origin: audio (transcribed voice)]\nAdeu"));
        String t = Sessions.transcript(s, 12000);
        assertEquals("User: Hola\nAssistant: Hola, com estàs?\nUser: Adeu", t);
        assertFalse(t.contains("resultat d'una eina"));
        assertFalse(t.contains("[time:"));
    }

    @Test
    public void transcriptIsTruncatedWhenTooLong() throws Exception {
        Sessions.Session s = session(
                m("user", "a".repeat(100)),
                m("assistant", "b".repeat(100)),
                m("user", "c".repeat(100)));
        String t = Sessions.transcript(s, 150);
        assertTrue(t.endsWith("… (truncated)"));
        assertTrue(t.length() < 200);
    }

    /* ------------------------------ search spans ------------------------------ */

    @Test
    public void spanOfAnExactMatch() {
        String text = "hola món";
        int[] span = Sessions.normalizedSpan(text, "mon");
        assertNotNull(span);
        assertEquals(5, span[0]);
        assertEquals(8, span[1]);
        assertEquals("món", text.substring(span[0], span[1]));
    }

    @Test
    public void spanOfAWordWithAccents() {
        String text = "La muntanya de Montserrat és gran";
        int[] span = Sessions.normalizedSpan(text, Sessions.norm("montserrat"));
        assertNotNull(span);
        assertEquals("Montserrat", text.substring(span[0], span[1]));
    }

    @Test
    public void noMatchAndEmptyQuery() {
        assertNull(Sessions.normalizedSpan("hola", "adeu"));
        assertNull(Sessions.normalizedSpan("hola", ""));
    }

    @Test
    public void spanSurvivesCharactersThatExpandToThree() {
        /* U+AC01 normalises to three characters: with a fixed size index map the positions
           stopped being recorded and the snippet was cut in the wrong place */
        String text = "\uAC01".repeat(20) + " FIN aquí";
        int[] span = Sessions.normalizedSpan(text, Sessions.norm("aquí"));
        assertNotNull(span);
        assertEquals("aquí", text.substring(span[0], span[1]));
    }

    @Test
    public void spanAtTheStartAndAtTheEnd() {
        String text = "inici final";
        int[] a = Sessions.normalizedSpan(text, "inici");
        assertNotNull(a);
        assertEquals(0, a[0]);
        assertEquals(5, a[1]);
        int[] b = Sessions.normalizedSpan(text, "final");
        assertNotNull(b);
        assertEquals(6, b[0]);
        assertEquals(11, b[1]);
    }

    /* ------------------------------ matches ------------------------------ */

    @Test
    public void matchesTitleAndMessages() throws Exception {
        Sessions.Session s = session(
                m("user", "[time: 10:00 | origin: text typed in the box]\nAnem a la muntanya"),
                m("assistant", "Bona idea, la muntanya és maca"),
                m("tool", "muntanya dins d'una eina"));
        List<String> hits = Sessions.matches(s, Sessions.norm("muntanya"), 5);
        assertEquals(2, hits.size());
        assertTrue(hits.get(0).startsWith("user: "));
        assertEquals("user: Anem a la muntanya", hits.get(0));
        assertEquals("assistant: Bona idea, la muntanya és maca", hits.get(1));
    }

    @Test
    public void matchesTitleHitComesFirst() throws Exception {
        Sessions.Session s = new Sessions.Session();
        s.title = "Pregunta sobre la muntanya";
        s.messages = new JSONArray().put(
                m("user", "[time: 10:00 | origin: x]\nla muntanya és alta"));
        List<String> hits = Sessions.matches(s, Sessions.norm("muntanya"), 5);
        assertEquals(2, hits.size());
        assertEquals("title: Pregunta sobre la muntanya", hits.get(0));
        assertTrue(hits.get(1).startsWith("user: "));
    }

    @Test
    public void matchesRespectTheLimit() throws Exception {
        Sessions.Session s = new Sessions.Session();
        s.title = "muntanya";
        JSONArray msgs = new JSONArray();
        for (int i = 0; i < 10; i++) msgs.put(m("user", "[time: 10:00 | origin: x]\nmuntanya " + i));
        s.messages = msgs;
        assertEquals(1, Sessions.matches(s, "muntanya", 1).size());
        assertEquals(3, Sessions.matches(s, "muntanya", 3).size());
    }

    @Test
    public void matchesAddsEllipsisAroundALongLine() throws Exception {
        String filler = "x".repeat(200);
        Sessions.Session s = session(
                m("user", "[time: 10:00 | origin: text]\n" + filler + " muntanya " + filler));
        List<String> hits = Sessions.matches(s, Sessions.norm("muntanya"), 5);
        assertEquals(1, hits.size());
        assertTrue(hits.get(0).startsWith("user: …"));
        assertTrue(hits.get(0).endsWith("…"));
        assertTrue(hits.get(0).contains("muntanya"));
        assertTrue(hits.get(0).length() < 160);
    }

    @Test
    public void matchesFindsAccentsAndCaseInsensitively() throws Exception {
        Sessions.Session s = session(
                m("user", "[time: 10:00 | origin: text]\nEl MÓN és gran"));
        assertEquals(1, Sessions.matches(s, Sessions.norm("MON"), 5).size());
        assertTrue(Sessions.matches(s, Sessions.norm("mon"), 5).get(0).contains("MÓN"));
    }

    /* ------------------------------ session files ------------------------------ */

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void updatedOfReadsTheStoredTime() throws Exception {
        java.io.File f = tmp.newFile("1000.json");
        write(f, "{\"id\":\"1000\",\"title\":\"Hola\",\"created\":1000,"
                + "\"updated\":1700000005000,\"messages\":[]}");
        f.setLastModified(1234567890000L);
        assertEquals(1700000005000L, Sessions.updatedOf(f));
    }

    @Test
    public void updatedOfFallsBackToTheFileTime() throws Exception {
        java.io.File f = tmp.newFile("1001.json");
        write(f, "{\"id\":\"1001\"}");
        f.setLastModified(555000L);
        assertEquals(555000L, Sessions.updatedOf(f));
    }

    @Test
    public void updatedOfSurvivesBrokenJson() throws Exception {
        java.io.File f = tmp.newFile("1002.json");
        write(f, "no és json");
        f.setLastModified(777000L);
        assertEquals(777000L, Sessions.updatedOf(f));
    }

    @Test
    public void freeIdIsTheTimestampWhenItIsFree() throws Exception {
        java.io.File dir = tmp.newFolder("sessions");
        assertEquals("1000", Sessions.freeId(dir, 1000));
    }

    @Test
    public void freeIdSkipsTakenNames() throws Exception {
        java.io.File dir = tmp.newFolder("sessions2");
        assertTrue(new java.io.File(dir, "1000.json").createNewFile());
        assertEquals("1001", Sessions.freeId(dir, 1000));
        assertTrue(new java.io.File(dir, "1001.json").createNewFile());
        assertEquals("1002", Sessions.freeId(dir, 1000));
        assertEquals("1002", Sessions.freeId(dir, 1002));
    }

    private static void write(java.io.File f, String content) throws Exception {
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
            fos.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    @Test
    public void matchesNothing() throws Exception {
        Sessions.Session s = session(m("user", "[time: 10:00 | origin: text]\nhola"));
        assertTrue(Sessions.matches(s, "inexistent", 5).isEmpty());
    }

    @Test
    public void lastPromptFingerprintReturnsTheNewestPromptLine() throws Exception {
        org.json.JSONArray log = new org.json.JSONArray()
                .put(new org.json.JSONObject().put("t", "q").put("s", "hola"))
                .put(new org.json.JSONObject().put("t", "prompt").put("s", "Prompt: main")
                        .put("h", "aaaaaaaa"))
                .put(new org.json.JSONObject().put("t", "tool").put("n", "open_app").put("a", "{}"))
                .put(new org.json.JSONObject().put("t", "prompt").put("s", "Prompt: main + Android")
                        .put("h", "bbbbbbbb"));
        assertEquals("bbbbbbbb", Sessions.lastPromptFingerprint(log));
        /* a log without a prompt line (or no log at all) has none */
        assertNull(Sessions.lastPromptFingerprint(
                new org.json.JSONArray().put(new org.json.JSONObject().put("t", "q"))));
        assertNull(Sessions.lastPromptFingerprint(null));
    }
}
