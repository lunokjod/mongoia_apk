package com.mongoia.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** Pure logic of the DeepSeek client: Settings parsing, prompt rules and the history window. */
public class DeepSeekClientTest {

    /* ------------------------------ max tool rounds ------------------------------ */

    @Test
    public void roundsValidNumbers() {
        assertEquals(1, DeepSeekClient.parseToolRounds("1"));
        assertEquals(50, DeepSeekClient.parseToolRounds("50"));
        assertEquals(100, DeepSeekClient.parseToolRounds("100"));
        assertEquals(7, DeepSeekClient.parseToolRounds(" 7 "));
    }

    @Test
    public void roundsAreCapped() {
        assertEquals(DeepSeekClient.MAX_TOOL_ROUNDS, DeepSeekClient.parseToolRounds("101"));
        assertEquals(DeepSeekClient.MAX_TOOL_ROUNDS, DeepSeekClient.parseToolRounds("999999999"));
    }

    @Test
    public void roundsInvalidFallBackToDefault() {
        assertEquals(DeepSeekClient.DEFAULT_MAX_TOOL_ROUNDS, DeepSeekClient.parseToolRounds(""));
        assertEquals(DeepSeekClient.DEFAULT_MAX_TOOL_ROUNDS, DeepSeekClient.parseToolRounds(null));
        assertEquals(DeepSeekClient.DEFAULT_MAX_TOOL_ROUNDS, DeepSeekClient.parseToolRounds("0"));
        assertEquals(DeepSeekClient.DEFAULT_MAX_TOOL_ROUNDS, DeepSeekClient.parseToolRounds("-5"));
        assertEquals(DeepSeekClient.DEFAULT_MAX_TOOL_ROUNDS, DeepSeekClient.parseToolRounds("abc"));
        assertEquals(DeepSeekClient.DEFAULT_MAX_TOOL_ROUNDS,
                DeepSeekClient.parseToolRounds("2147483648")); /* over Integer.MAX_VALUE */
    }

    /* ------------------------------ assistant names ------------------------------ */

    @Test
    public void namesDefaultWhenEmpty() {
        assertArrayEquals(new String[]{"MongoIA", "Mongo"}, DeepSeekClient.parseAssistantNames(""));
        assertArrayEquals(new String[]{"MongoIA", "Mongo"}, DeepSeekClient.parseAssistantNames(null));
        assertArrayEquals(new String[]{"MongoIA", "Mongo"}, DeepSeekClient.parseAssistantNames("  , ,  "));
    }

    @Test
    public void namesAreSplitTrimmedAndDeduplicated() {
        assertArrayEquals(new String[]{"Jarvis", "Friday"},
                DeepSeekClient.parseAssistantNames("  Jarvis ,  Friday ,, Jarvis "));
        assertArrayEquals(new String[]{"Jarvis"}, DeepSeekClient.parseAssistantNames("Jarvis"));
        assertArrayEquals(new String[]{"a b", "c"},
                DeepSeekClient.parseAssistantNames("a   b,c"));
    }

    @Test
    public void namesAreCapped() {
        assertEquals(5, DeepSeekClient.parseAssistantNames("a,b,c,d,e,f,g").length);
        assertEquals(30, DeepSeekClient.parseAssistantNames("X".repeat(40))[0].length());
    }

    @Test
    public void nameRuleSingleName() {
        assertEquals("Your name is Jarvis. ", DeepSeekClient.nameRuleFor(new String[]{"Jarvis"}));
    }

    @Test
    public void nameRuleWithAliases() {
        assertEquals("Your name is MongoIA. The user may also call you Mongo: "
                        + "they are all you, answer to any of them. ",
                DeepSeekClient.nameRuleFor(new String[]{"MongoIA", "Mongo"}));
        assertEquals("Your name is A. The user may also call you B or C: "
                        + "they are all you, answer to any of them. ",
                DeepSeekClient.nameRuleFor(new String[]{"A", "B", "C"}));
        assertEquals("Your name is A. The user may also call you B, C or D: "
                        + "they are all you, answer to any of them. ",
                DeepSeekClient.nameRuleFor(new String[]{"A", "B", "C", "D"}));
    }

    /* ------------------------------ latest_reminder ------------------------------ */

    @Test
    public void languageIndex() {
        assertEquals(0, DeepSeekClient.languageIndex("ca-ES"));
        assertEquals(1, DeepSeekClient.languageIndex("es-ES"));
        assertEquals(2, DeepSeekClient.languageIndex("en-US"));
        assertEquals(3, DeepSeekClient.languageIndex("fr-FR"));
        assertEquals(4, DeepSeekClient.languageIndex("it-IT"));
        assertEquals(5, DeepSeekClient.languageIndex("pt-PT"));
        assertEquals(6, DeepSeekClient.languageIndex("de-DE"));
        assertEquals(0, DeepSeekClient.languageIndex("CA-es"));
        assertEquals(0, DeepSeekClient.languageIndex("ca"));
        assertEquals(2, DeepSeekClient.languageIndex("ru-RU")); /* unknown -> English */
        assertEquals(2, DeepSeekClient.languageIndex(null));
        assertEquals(2, DeepSeekClient.languageIndex(""));
    }

    @Test
    public void latestReminderCatalan() {
        java.util.Calendar cal = day(2027, java.util.Calendar.JANUARY, 1); /* Friday */
        assertEquals("2027-01-01,Divendres,,App,català",
                DeepSeekClient.latestReminderFor("ca-ES", "", cal));
    }

    @Test
    public void latestReminderOtherLanguages() {
        java.util.Calendar cal = day(2027, java.util.Calendar.JANUARY, 1);
        assertEquals("2027-01-01,Viernes,,App,español",
                DeepSeekClient.latestReminderFor("es-ES", "", cal));
        assertEquals("2027-01-01,Friday,,App,English",
                DeepSeekClient.latestReminderFor("en-US", "", cal));
        assertEquals("2027-01-01,Vendredi,,App,français",
                DeepSeekClient.latestReminderFor("fr-FR", "", cal));
        assertEquals("2027-01-01,Venerdì,,App,italiano",
                DeepSeekClient.latestReminderFor("it-IT", "", cal));
        assertEquals("2027-01-01,Sexta-feira,,App,português",
                DeepSeekClient.latestReminderFor("pt-PT", "", cal));
        assertEquals("2027-01-01,Freitag,,App,Deutsch",
                DeepSeekClient.latestReminderFor("de-DE", "", cal));
        /* unknown language falls back to English */
        assertEquals("2027-01-01,Friday,,App,English",
                DeepSeekClient.latestReminderFor("ru-RU", "", cal));
    }

    @Test
    public void latestReminderWeekdays() {
        /* Monday = first day of the reminder week */
        java.util.Calendar mon = day(2027, java.util.Calendar.JANUARY, 4);
        assertEquals("2027-01-04,Dilluns,,App,català",
                DeepSeekClient.latestReminderFor("ca-ES", "", mon));
        java.util.Calendar sun = day(2027, java.util.Calendar.JANUARY, 10);
        assertEquals("2027-01-10,Diumenge,,App,català",
                DeepSeekClient.latestReminderFor("ca-ES", "", sun));
    }

    @Test
    public void latestReminderLocationCommasBecomeSpaces() {
        java.util.Calendar cal = day(2027, java.util.Calendar.JANUARY, 1);
        assertEquals("2027-01-01,Divendres,41.413 2.149,App,català",
                DeepSeekClient.latestReminderFor("ca-ES", "41.413, 2.149", cal));
        assertEquals("2027-01-01,Divendres,,App,català",
                DeepSeekClient.latestReminderFor("ca-ES", null, cal));
        assertEquals("2027-01-01,Divendres,,App,català",
                DeepSeekClient.latestReminderFor("ca-ES", "   ", cal));
    }

    /* ------------------------------ user message meta ------------------------------ */

    @Test
    public void userMetaCarriesTimeModeAndOrigin() {
        String voice = DeepSeekClient.userMeta("10:05", true, "", "");
        assertTrue(voice, voice.startsWith("[time: 10:05 | origin: audio (transcribed voice)]"));
        assertTrue(voice, voice.contains("[mode: voice"));
        assertFalse(voice, voice.contains("pending tasks"));

        String typed = DeepSeekClient.userMeta("10:05", false, null, null);
        assertTrue(typed, typed.contains("origin: text typed in the box"));
        assertTrue(typed, typed.contains("[mode: text"));
    }

    @Test
    public void userMetaRemindsThePendingTasksAndThatOnlyTheModelEditsThem() {
        String meta = DeepSeekClient.userMeta("10:05", false, "1. [ ] A; 2. [x] B", "");
        assertTrue(meta, meta.contains("[pending tasks: 1. [ ] A; 2. [x] B"));
        assertTrue(meta, meta.contains("update_todo_list"));
        assertTrue(meta, meta.contains("user cannot change this list"));
    }

    @Test
    public void userMetaKeepsTheScreenContextAtTheEnd() {
        String meta = DeepSeekClient.userMeta("10:05", false, "1. [ ] A", "app \"Chrome\" | on screen: hola");
        assertTrue(meta, meta.contains("[screen context: app \"Chrome\" | on screen: hola]"));
        assertTrue(meta, meta.indexOf("pending tasks") < meta.indexOf("screen context"));
    }

    @Test
    public void userMetaCarriesTheAttachedFilesTag() {
        String meta = DeepSeekClient.userMeta("10:05", false, "", "",
                "foto.jpg (image/jpeg, path: /cache/shared/foto.jpg)");
        assertTrue(meta, meta.contains(
                "[attached files: foto.jpg (image/jpeg, path: /cache/shared/foto.jpg)"));
        assertTrue(meta, meta.contains("read_file"));
        assertTrue(meta, meta.contains("analyze_image"));
        assertFalse(DeepSeekClient.userMeta("10:05", false, "", "").contains("attached files"));
        assertFalse(DeepSeekClient.userMeta("10:05", false, "", "", "").contains("attached files"));
    }

    private static java.util.Calendar day(int year, int month, int dayOfMonth) {
        java.util.Calendar cal = new java.util.GregorianCalendar(
                java.util.TimeZone.getTimeZone("UTC"));
        cal.clear();
        cal.set(year, month, dayOfMonth);
        return cal;
    }

    /* ------------------------------ language rule ------------------------------ */

    @Test
    public void languageRuleNames() {
        assertTrue(DeepSeekClient.languageRuleFor("ca-ES").contains("is Catalan (ca-ES)"));
        assertTrue(DeepSeekClient.languageRuleFor("es-ES").contains("is Spanish (es-ES)"));
        assertTrue(DeepSeekClient.languageRuleFor("en-US").contains("is English (en-US)"));
        assertTrue(DeepSeekClient.languageRuleFor("fr-FR").contains("is French (fr-FR)"));
        assertTrue(DeepSeekClient.languageRuleFor("it-IT").contains("is Italian (it-IT)"));
        assertTrue(DeepSeekClient.languageRuleFor("pt-PT").contains("is Portuguese (pt-PT)"));
        assertTrue(DeepSeekClient.languageRuleFor("de-DE").contains("is German (de-DE)"));
        assertTrue(DeepSeekClient.languageRuleFor("xx-XX").contains("is English (xx-XX)"));
        assertTrue(DeepSeekClient.languageRuleFor(null).contains("is English"));
    }

    @Test
    public void languageRuleTellsTheModelToAlwaysAnswerInThatLanguage() {
        String rule = DeepSeekClient.languageRuleFor("ca-ES");
        assertTrue(rule.contains("Write your answer to the user ALWAYS in Catalan"));
        assertTrue(rule.contains("Do not switch language"));
    }

    /* ------------------------------ history window ------------------------------ */

    private static JSONObject msg(String role, String content) throws Exception {
        return new JSONObject().put("role", role).put("content", content);
    }

    @Test
    public void messageChars() throws Exception {
        assertEquals(20, DeepSeekClient.messageChars(msg("user", "")));
        assertEquals(23, DeepSeekClient.messageChars(msg("user", "abc")));
        assertEquals(0, DeepSeekClient.messageChars(null));
    }

    @Test
    public void messageCharsCountsToolCalls() throws Exception {
        JSONObject m = msg("assistant", "");
        m.put("tool_calls", new JSONArray().put(new JSONObject().put("id", "1")));
        assertTrue(DeepSeekClient.messageChars(m) > 20);
    }

    @Test
    public void oldRemindersAreDropped() throws Exception {
        JSONArray history = new JSONArray();
        history.put(msg("latest_reminder", "2027-01-01,Divendres,,App,català"));
        history.put(msg("user", "hola"));
        history.put(msg("assistant", "què tal"));
        history.put(msg("latest_reminder", "2027-01-02,Dissabte,,App,català"));

        JSONArray out = DeepSeekClient.historyWindow(history);
        assertEquals(2, out.length());
        assertEquals("user", out.getJSONObject(0).getString("role"));
        assertEquals("assistant", out.getJSONObject(1).getString("role"));
    }

    @Test
    public void shortHistoryTravelsWhole() throws Exception {
        JSONArray history = new JSONArray();
        history.put(msg("user", "q1"));
        history.put(msg("assistant", "a1"));
        history.put(msg("user", "q2"));
        history.put(msg("assistant", "a2"));
        assertEquals(4, DeepSeekClient.historyWindow(history).length());
    }

    @Test
    public void emptyHistory() {
        assertEquals(0, DeepSeekClient.historyWindow(new JSONArray()).length());
    }

    @Test
    public void longHistoryIsTrimmedFromTheFront() throws Exception {
        JSONArray history = new JSONArray();
        for (int i = 0; i < 30; i++) {
            history.put(msg("user", "pregunta " + i + " " + "x".repeat(1000)));
            history.put(msg("assistant", "resposta " + i + " " + "y".repeat(1000)));
        }
        JSONArray out = DeepSeekClient.historyWindow(history);
        assertTrue(out.length() < history.length());
        assertEquals("user", out.getJSONObject(0).getString("role"));
        int total = 0;
        for (int i = 0; i < out.length(); i++) {
            total += DeepSeekClient.messageChars(out.getJSONObject(i));
        }
        assertTrue("window is still over the budget: " + total, total <= 24000);
        assertEquals("assistant", out.getJSONObject(out.length() - 1).getString("role"));
        assertTrue(out.getJSONObject(out.length() - 1).getString("content").startsWith("resposta 29"));
    }

    @Test
    public void trimmingNeverStartsInsideAToolBlock() throws Exception {
        /* the first message alone is over the budget: it is dropped and the window must start
           at the next 'user', not at the assistant's tool_calls nor at its tool result */
        JSONArray history = new JSONArray();
        history.put(msg("user", "z".repeat(30000)));
        JSONObject call = msg("assistant", "");
        call.put("tool_calls", new JSONArray().put(new JSONObject().put("id", "c1")));
        history.put(call);
        history.put(msg("tool", "resultat"));
        history.put(msg("user", "pregunta nova"));
        history.put(msg("assistant", "resposta nova"));

        JSONArray out = DeepSeekClient.historyWindow(history);
        assertEquals(2, out.length());
        assertEquals("user", out.getJSONObject(0).getString("role"));
        assertEquals("pregunta nova", out.getJSONObject(0).getString("content"));
        assertEquals("resposta nova", out.getJSONObject(1).getString("content"));
    }

    @Test
    public void remindersDoNotCountTowardsTheBudget() throws Exception {
        JSONArray history = new JSONArray();
        for (int i = 0; i < 10; i++) {
            history.put(msg("latest_reminder", "r".repeat(5000)));
            history.put(msg("user", "u" + i));
            history.put(msg("assistant", "a" + i));
        }
        /* 10 * 5000 chars of reminders would be way over the budget if they counted */
        JSONArray out = DeepSeekClient.historyWindow(history);
        assertEquals(20, out.length());
        assertFalse(out.toString().contains("latest_reminder"));
    }

    /* the prompt lives in the Markdown files of assets/prompt (read from the APK at runtime):
       the tests read the same files from the source tree */
    private static final java.nio.file.Path PROMPT_DIR = java.nio.file.Paths.get("src/main/assets/prompt");

    private static String readPrompt(String name) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(PROMPT_DIR.resolve(name)),
                java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String mainLayer(boolean agentOn) throws Exception {
        return Prompts.composeMain(readPrompt("main.md"), agentOn);
    }

    @Test
    public void systemPromptHidesTheToolsWhenAgentIsOff() throws Exception {
        String withTools = mainLayer(true);
        assertTrue(withTools.contains("search_tool"));
        assertFalse(withTools.contains("No tools are available"));

        String chatOnly = mainLayer(false);
        assertFalse(chatOnly.contains("search_tool"));
        assertFalse(chatOnly.contains("You can control the user's phone with tools"));
        assertTrue(chatOnly.contains("No tools are available"));
        /* the base instructions (language, briefing, reminders) stay in both */
        assertTrue(chatOnly.contains("You are a helpful assistant"));
        assertTrue(chatOnly.contains("latest_reminder"));
        assertTrue(chatOnly.contains("it stays brief"));
    }

    @Test
    public void systemPromptCarriesTheRulesLearnedFromTheSessions() throws Exception {
        String p = mainLayer(true);
        /* only claim what a tool confirmed, and check the date of a latest= image */
        assertTrue(p.contains("Only state that something is done when the tool result confirms it"));
        assertTrue(p.contains("latest=photo"));
        assertTrue(p.contains("from a moment ago"));
        /* protected apps cannot be guessed */
        assertTrue(p.contains("Settings > Protected apps"));
        assertTrue(p.contains("unless a tool said so"));
        /* a failing call is not tried forever */
        assertTrue(p.contains("after two identical failures stop"));
        /* fields are focused with type_text field= instead of tapping them */
        assertTrue(p.contains("prefer type_text with field="));
        /* wait for the screen a tool just opened before tapping it */
        assertTrue(p.contains("wait a moment"));
    }

    @Test
    public void systemPromptExplainsEveryTagOfTheUserMessage() throws Exception {
        String p = mainLayer(true);
        assertTrue(p.contains("[time: HH:mm | origin: …]"));
        assertTrue(p.contains("[mode: voice — …]"));
        assertTrue(p.contains("[mode: text — …]"));
        assertTrue(p.contains("[pending tasks: …]"));
        assertTrue(p.contains("[screen context: …]"));
        assertTrue(p.contains("[attached files: …]"));
        /* voice answers are spoken aloud */
        assertTrue(p.contains("do not read URLs, paths, ids or code aloud"));
    }

    @Test
    public void systemPromptStaysWithinItsBudget() throws Exception {
        java.util.Map<String, String> vars = new java.util.HashMap<>();
        vars.put("android_version", "15");
        vars.put("sdk", "35");
        vars.put("manufacturer", "Xiaomi");
        vars.put("model", "2312DRAABG");
        String layers = mainLayer(true) + "\n\n" + Prompts.fill(readPrompt("android.md"), vars);
        String sys = layers + " " + DeepSeekClient.nameRuleFor(new String[]{"MongoIA", "Mongo"})
                + DeepSeekClient.languageRuleFor("ca-ES");
        assertTrue("main layer is " + mainLayer(true).length() + " chars", mainLayer(true).length() < 5500);
        assertTrue("system prompt is " + sys.length() + " chars", sys.length() < 8000);
        assertTrue("chat-only prompt is " + mainLayer(false).length() + " chars",
                mainLayer(false).length() < 2500);
    }
}
