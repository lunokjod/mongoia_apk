package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * One test per tool call of the catalog. These are the ones that can be checked without an
 * Android Context (argument checks, option gating, listeners); the rest live in
 * ToolCallsInstrumentedTest. everyToolCallInTheCatalogHasATest() fails when a new tool is
 * added without a test.
 */
public class ToolCallsTest {

    /* the tools tested here, with no Context needed */
    private static final Set<String> TESTED_HERE = new HashSet<>(Arrays.asList(
            "open_app", "find_app", "open_url", "dial_number", "send_sms", "navigate_to",
            "set_timer", "set_alarm", "set_brightness", "get_accessibility_status",
            "accessibility_action", "inspect_screen", "tap_text", "tap_xy", "type_text", "press_key",
            "read_notifications", "clear_notifications", "web_search", "web_fetch", "show_image",
            "analyze_image", "write_file", "read_file", "read_document", "append_file", "trunc_file",
            "remove_file",
            "list_files", "show_file", "show_formula", "search_sessions",
            "set_todo_list", "update_todo_list", "ask_user", "app_foreground", "list_skills",
            "load_skill"));

    /* the tools tested in ToolCallsInstrumentedTest (they need the phone's Context) */
    private static final Set<String> TESTED_ON_DEVICE = new HashSet<>(Arrays.asList(
            "list_apps", "set_volume", "toggle_flashlight", "open_settings", "media_control",
            "open_camera", "get_device_status", "app_background", "list_sessions", "read_session",
            "delete_session", "cast_list", "cast_connect", "cast_disconnect", "cast_play",
            "cast_control", "cast_status"));

    @Before
    public void setUp() {
        Sessions.reset();
        PhoneTools.setQuestionListener(null);
        PhoneTools.setFormulaListener(null);
        PhoneTools.setFileShareListener(null);
        PhoneTools.setImageListener(null);
    }

    @After
    public void tearDown() {
        PhoneTools.setQuestionListener(null);
        PhoneTools.setFormulaListener(null);
        PhoneTools.setFileShareListener(null);
        PhoneTools.setImageListener(null);
        Sessions.reset();
    }

    private static String call(String name, String args) {
        return PhoneTools.execute(null, name, args);
    }

    /* ------------------------------ apps ------------------------------ */

    @Test
    public void openAppRequiresAnAppName() {
        assertEquals("Error: the app name is required.", call("open_app", "{}"));
    }

    @Test
    public void findAppRequiresAName() {
        assertEquals("Error: the app name is required.", call("find_app", "{}"));
    }

    /* ------------------------------ intents ------------------------------ */

    @Test
    public void openUrlRequiresAUrl() {
        assertEquals("Error: a URL is required.", call("open_url", "{}"));
    }

    @Test
    public void dialNumberRequiresANumber() {
        assertEquals("Error: a phone number is required.", call("dial_number", "{}"));
    }

    @Test
    public void sendSmsRequiresANumber() {
        assertEquals("Error: a phone number is required.", call("send_sms", "{}"));
    }

    @Test
    public void navigateToRequiresADestination() {
        assertEquals("Error: a place or address is required.", call("navigate_to", "{}"));
    }

    @Test
    public void setTimerRequiresAPositiveDuration() {
        assertEquals("Error: a positive duration in seconds is required.", call("set_timer", "{}"));
        assertEquals("Error: a positive duration in seconds is required.",
                call("set_timer", "{\"seconds\":0}"));
        assertEquals("Error: a positive duration in seconds is required.",
                call("set_timer", "{\"seconds\":-5}"));
    }

    @Test
    public void setAlarmRejectsInvalidHourAndMinutes() {
        assertEquals("Error: invalid hour or minutes.", call("set_alarm", "{\"hour\":24}"));
        assertEquals("Error: invalid hour or minutes.", call("set_alarm", "{\"hour\":-1}"));
        assertEquals("Error: invalid hour or minutes.",
                call("set_alarm", "{\"hour\":7,\"minutes\":60}"));
    }

    @Test
    public void setBrightnessAsksForThePermissionWhenItIsNotGranted() {
        /* on the JVM the stub says WRITE_SETTINGS is not granted: the tool asks for it */
        String out = call("set_brightness", "{\"level\":50}");
        assertTrue(out, out.startsWith("No permission to modify system settings"));
    }

    /* ------------------------------ device status ------------------------------ */

    @Test
    public void getAccessibilityStatusReportsEveryOption() {
        String out = call("get_accessibility_status", "{}");
        assertTrue(out, out.contains("Device control options"));
        assertTrue(out, out.contains("Accessibility"));
        assertTrue(out, out.contains("Notification access"));
        assertTrue(out, out.contains("Modify system settings"));
    }

    /* ------------------------------ accessibility tools ------------------------------ */

    @Test
    public void accessibilityActionNeedsTheAccessibilityOption() {
        assertTrue(call("accessibility_action", "{\"action\":\"back\"}")
                .contains("ACCESSIBILITY option is DISABLED"));
    }

    @Test
    public void inspectScreenNeedsTheAccessibilityOption() {
        assertTrue(call("inspect_screen", "{}").contains("ACCESSIBILITY option is DISABLED"));
    }

    @Test
    public void tapTextNeedsTheAccessibilityOption() {
        assertTrue(call("tap_text", "{\"text\":\"hola\"}")
                .contains("ACCESSIBILITY option is DISABLED"));
    }

    @Test
    public void tapXyNeedsTheAccessibilityOption() {
        assertTrue(call("tap_xy", "{\"x\":10,\"y\":20}")
                .contains("ACCESSIBILITY option is DISABLED"));
    }

    @Test
    public void typeTextNeedsTheAccessibilityOption() {
        assertTrue(call("type_text", "{\"text\":\"hola\"}")
                .contains("ACCESSIBILITY option is DISABLED"));
    }

    @Test
    public void pressKeyNeedsTheAccessibilityOption() {
        assertTrue(call("press_key", "{\"key\":\"enter\"}")
                .contains("ACCESSIBILITY option is DISABLED"));
    }

    /* ------------------------------ notifications ------------------------------ */

    @Test
    public void readNotificationsNeedsNotificationAccess() {
        assertTrue(call("read_notifications", "{}")
                .contains("NOTIFICATION ACCESS option is DISABLED"));
    }

    @Test
    public void clearNotificationsNeedsNotificationAccess() {
        assertTrue(call("clear_notifications", "{}")
                .contains("NOTIFICATION ACCESS option is DISABLED"));
    }

    /* ------------------------------ web ------------------------------ */

    @Test
    public void webSearchRequiresAQuery() {
        assertEquals("Error: the query is required.", call("web_search", "{}"));
    }

    @Test
    public void webFetchChecksTheUrl() {
        assertEquals("Error: the url is required.", call("web_fetch", "{}"));
        assertEquals("Error: the url must start with http:// or https://",
                call("web_fetch", "{\"url\":\"ftp://example.com\"}"));
    }

    /* ------------------------------ images ------------------------------ */

    @Test
    public void showImageNeedsASourceAndAnAllowedPath() {
        assertEquals("Error: give a url, a path or latest=screenshot|photo|any.",
                call("show_image", "{}"));
        String out = call("show_image", "{\"path\":\"/etc/hosts\"}");
        assertTrue(out, out.contains("the path is not allowed"));
    }

    @Test
    public void analyzeImageRefusesPathsOutsideTheAllowedFolders() {
        String out = call("analyze_image", "{\"path\":\"/etc/hosts\"}");
        assertTrue(out, out.contains("the path is not allowed"));
    }

    /* ------------------------------ files ------------------------------ */

    @Test
    public void writeFileNeedsAPathAndRejectsEscaping() {
        assertEquals("Error: the path is required.", call("write_file", "{\"content\":\"a\"}"));
        assertEquals("Error: invalid path: ../x.txt",
                call("write_file", "{\"path\":\"../x.txt\",\"content\":\"a\"}"));
    }

    @Test
    public void readFileNeedsAPathAndRefusesInvalidOrMissingFiles() {
        assertEquals("Error: the path is required.", call("read_file", "{}"));
        assertEquals("Error: invalid path: ../x.txt", call("read_file", "{\"path\":\"../x.txt\"}"));
        assertTrue(call("read_file", "{\"path\":\"no-existeix.txt\"}")
                .contains("does not exist or cannot be read"));
    }

    @Test
    public void readDocumentNeedsAPathAndOnlyTakesDocuments() {
        assertEquals("Error: the path is required.", call("read_document", "{}"));
        assertEquals("Error: invalid path: ../x.txt",
                call("read_document", "{\"path\":\"../x.txt\"}"));
        assertTrue(call("read_document", "{\"path\":\"notes.txt\"}")
                .contains("read_document reads PDF, DOCX, ODT and EPUB"));
        assertTrue(call("read_document", "{\"path\":\"no-existeix.pdf\"}")
                .contains("does not exist or cannot be read"));
    }

    @Test
    public void appendFileNeedsAPathAndContent() throws Exception {
        assertEquals("Error: the path is required.", call("append_file", "{\"content\":\"a\"}"));
        assertEquals("Error: the content is required.", call("append_file", "{\"path\":\"a.txt\"}"));
        assertEquals("Error: invalid path: ../x.txt",
                call("append_file", "{\"path\":\"../x.txt\",\"content\":\"a\"}"));
        String big = "x".repeat(200_001);
        String args = new org.json.JSONObject().put("path", "a.txt").put("content", big).toString();
        assertTrue(call("append_file", args).contains("too long"));
    }

    @Test
    public void truncFileNeedsAPathAndAnExistingFile() {
        assertEquals("Error: the path is required.", call("trunc_file", "{}"));
        assertEquals("Error: invalid path: ../x.txt", call("trunc_file", "{\"path\":\"../x.txt\"}"));
        assertTrue(call("trunc_file", "{\"path\":\"no-existeix.txt\"}")
                .contains("does not exist or cannot be read"));
    }

    /* a file over MAX_READ_BYTES (8 MiB) is refused instead of loaded into memory */
    @Test
    public void truncFileRefusesAHugeFile() throws Exception {
        java.io.File big = java.io.File.createTempFile("mongoia_big", ".log");
        try {
            try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(big, "rw")) {
                raf.setLength(8L * 1024 * 1024 + 1);
            }
            String out = call("trunc_file", new org.json.JSONObject()
                    .put("path", big.getAbsolutePath()).put("bytes", 10).toString());
            assertTrue(out, out.contains("is too large to read"));
            assertEquals(8L * 1024 * 1024 + 1, big.length());
        } finally {
            big.delete();
        }
    }

    @Test
    public void removeFileNeedsAPathAndReportsMissingFiles() {
        assertEquals("Error: the path is required.", call("remove_file", "{}"));
        assertEquals("Error: invalid path: ../x.txt", call("remove_file", "{\"path\":\"../x.txt\"}"));
        assertTrue(call("remove_file", "{\"path\":\"no-existeix.txt\"}")
                .contains("does not exist"));
    }

    @Test
    public void listFilesNeedsAValidPathAndReportsMissingFolders() {
        assertEquals("Error: invalid path: ../x.txt", call("list_files", "{\"path\":\"../x.txt\"}"));
        assertTrue(call("list_files", "{}").contains("does not exist"));
        assertTrue(call("list_files", "{\"path\":\"no-existeix\"}").contains("does not exist"));
    }

    @Test
    public void textAndBinaryFilesAreToldApart() {
        assertFalse(PhoneTools.looksBinary("hola món".getBytes()));
        assertFalse(PhoneTools.looksBinary(new byte[0]));
        assertTrue(PhoneTools.looksBinary(new byte[]{'P', 'K', 3, 4, 0, 0}));
        /* a NUL after the first 4 KiB does not make it binary */
        byte[] late = new byte[5000];
        for (int i = 0; i < 4096; i++) late[i] = 'a';
        assertFalse(PhoneTools.looksBinary(late));
    }

    @Test
    public void showFileChecksThePathAndTheChat() {
        PhoneTools.setFileShareListener(null);
        assertEquals("Error: the path is required.", call("show_file", "{}"));
        assertTrue(call("show_file", "{\"path\":\"../x.txt\"}").contains("invalid path"));
        assertTrue(call("show_file", "{\"path\":\"notes.txt\"}").contains("chat is not available"));
    }

    /* ------------------------------ formulas ------------------------------ */

    @Test
    public void showFormulaDrawsInTheChatAndChecksItsInput() {
        assertEquals("Error: the latex is required.", call("show_formula", "{}"));
        String longLatex = "x".repeat(601);
        assertTrue(call("show_formula", "{\"latex\":\"" + longLatex + "\"}")
                .contains("too long"));

        PhoneTools.setFormulaListener(null);
        assertTrue(call("show_formula", "{\"latex\":\"x^2\"}").contains("chat is not available"));

        final String[] shown = new String[1];
        PhoneTools.setFormulaListener(latex -> {
            shown[0] = latex;
            return null;
        });
        assertEquals("Formula drawn in the chat.",
                call("show_formula", "{\"latex\":\"\\\\frac{1}{2}\"}"));
        assertEquals("\\frac{1}{2}", shown[0]);
    }

    /* ------------------------------ sessions ------------------------------ */

    @Test
    public void searchSessionsRequiresAQuery() {
        assertEquals("Error: empty query.", call("search_sessions", "{}"));
    }

    /* ------------------------------ task list ------------------------------ */

    @Test
    public void setTodoListCreatesThePendingTaskList() {
        String out = call("set_todo_list", "{\"tasks\":[\"Comprar pa\",\"Trucar\"]}");
        assertTrue(out, out.contains("Pending task list (2 tasks)"));
        assertTrue(out, out.contains("1. [ ] Comprar pa"));
        assertTrue(out, out.contains("2. [ ] Trucar"));
        assertEquals("1. [ ] Comprar pa; 2. [ ] Trucar", PhoneTools.pendingTasksInline(null));
    }

    @Test
    public void updateTodoListMarksTasksDone() {
        call("set_todo_list", "{\"tasks\":[\"A\",\"B\"]}");
        String out = call("update_todo_list", "{\"done\":[2]}");
        assertTrue(out, out.contains("2. [x] B"));
        assertTrue(out, out.contains("1. [ ] A"));
        assertFalse(out, out.contains("[x] A"));
    }

    /* ------------------------------ ask_user ------------------------------ */

    @Test
    public void askUserShowsTheQuestionAndReturnsTheAnswer() {
        assertEquals("Error: the question is required.", call("ask_user", "{}"));

        PhoneTools.setQuestionListener(null);
        assertTrue(call("ask_user", "{\"question\":\"Hola?\"}").contains("chat is not available"));

        final String[] asked = new String[3];
        PhoneTools.setQuestionListener((question, options, multiple) -> {
            asked[0] = question;
            asked[1] = String.join("|", options);
            asked[2] = String.valueOf(multiple);
            return new String[]{"Sí"};
        });
        String out = call("ask_user",
                "{\"question\":\"Continuar?\",\"options\":[\"Sí\",\"No\"],\"multiple\":true}");
        assertEquals("User's answer: Sí", out);
        assertEquals("Continuar?", asked[0]);
        assertEquals("Sí|No", asked[1]);
        assertEquals("true", asked[2]);
    }

    /* ------------------------------ foreground ------------------------------ */

    @Test
    public void appForegroundExplainsWhatItNeedsWhenItCannotComeToTheFront() {
        /* with no Context (no assistant binding, no overlay permission) there is no exemption */
        assertEquals(Foreground.NEEDS_PERMISSION, call("app_foreground", "{}"));
    }

    /* ------------------------------ skills ------------------------------ */

    @Test
    public void loadSkillNeedsAName() {
        assertEquals("Error: the app name or the package of the skill is required.",
                call("load_skill", "{}"));
        assertEquals("Error: the app name or the package of the skill is required.",
                call("load_skill", "{\"skill\":\"   \"}"));
    }

    @Test
    public void skillsCannotBeReadWithoutThePhoneContext() {
        /* the guides are assets of the APK: with no Context there is nothing to list */
        assertTrue(call("list_skills", "{}").contains("without the app context"));
        assertTrue(call("load_skill", "{\"skill\":\"telegram\"}")
                .contains("without the app context"));
    }

    /* ------------------------------ completeness ------------------------------ */

    @Test
    public void everyToolCallInTheCatalogHasATest() {
        Set<String> catalog = new HashSet<>(PhoneTools.toolNames());
        Set<String> covered = new HashSet<>(TESTED_HERE);
        covered.addAll(TESTED_ON_DEVICE);

        Set<String> missing = new HashSet<>(catalog);
        missing.removeAll(covered);
        assertTrue("tools without a test: " + missing, missing.isEmpty());

        Set<String> stale = new HashSet<>(covered);
        stale.removeAll(catalog);
        assertTrue("tests for tools that are not in the catalog: " + stale, stale.isEmpty());
    }
}
