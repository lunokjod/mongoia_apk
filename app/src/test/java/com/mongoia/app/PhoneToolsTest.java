package com.mongoia.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.net.InetAddress;

/** Pure helpers of the tool catalog: text normalisation, app-name matching, addresses, MIME. */
public class PhoneToolsTest {

    /* ------------------------------ norm ------------------------------ */

    @Test
    public void normLowercasesAndTrims() {
        assertEquals("whatsapp", PhoneTools.norm("  WhatsApp  "));
        assertEquals("", PhoneTools.norm("   "));
        assertEquals("", PhoneTools.norm(null));
    }

    @Test
    public void normStripsAccents() {
        assertEquals("telefon", PhoneTools.norm("Telèfon"));
        assertEquals("musica", PhoneTools.norm("Música"));
        assertEquals("aixo", PhoneTools.norm("Això"));
    }

    /* ------------------------------ edit distance ------------------------------ */

    @Test
    public void editDistanceBasic() {
        assertEquals(0, PhoneTools.editDistance("", ""));
        assertEquals(0, PhoneTools.editDistance("casa", "casa"));
        assertEquals(4, PhoneTools.editDistance("", "casa"));
        assertEquals(4, PhoneTools.editDistance("casa", ""));
    }

    @Test
    public void editDistanceSingleEdits() {
        assertEquals(1, PhoneTools.editDistance("casa", "cosa"));   /* substitution */
        assertEquals(1, PhoneTools.editDistance("casa", "cassa"));  /* insertion */
        assertEquals(1, PhoneTools.editDistance("cassa", "casa"));  /* deletion */
        assertEquals(1, PhoneTools.editDistance("hola", "hloa"));   /* transposition */
    }

    @Test
    public void editDistanceLongerStrings() {
        assertEquals(3, PhoneTools.editDistance("kitten", "sitting"));
        assertEquals(1, PhoneTools.editDistance("termux", "termx"));
        assertEquals(2, PhoneTools.editDistance("termux", "tmux")); /* 1 deletion + 1 substitution */
    }

    @Test
    public void commonPrefix() {
        assertEquals(0, PhoneTools.commonPrefix("", "abc"));
        assertEquals(0, PhoneTools.commonPrefix("abc", "xyz"));
        assertEquals(3, PhoneTools.commonPrefix("abc", "abcdef"));
        assertEquals(4, PhoneTools.commonPrefix("hola", "hola"));
    }

    /* ------------------------------ app name similarity ------------------------------ */

    @Test
    public void nameSimilarityExactAndPrefixAndContains() {
        assertEquals(100, PhoneTools.nameSimilarity("whatsapp", "whatsapp"));
        assertEquals(90, PhoneTools.nameSimilarity("whatsapp", "whats"));
        assertEquals(78, PhoneTools.nameSimilarity("whatsapp", "sapp"));
        assertEquals(74, PhoneTools.nameSimilarity("whats", "whatsapp"));
    }

    @Test
    public void nameSimilarityTypo() {
        int s = PhoneTools.nameSimilarity("termux", "termoux");
        assertEquals(84, s); /* 6/7 = 0.857 -> 86, capped at 84 */
        assertTrue(PhoneTools.nameSimilarity("youtube", "yotube") >= 80);
    }

    @Test
    public void nameSimilarityTooDifferent() {
        assertEquals(0, PhoneTools.nameSimilarity("abc", "xyz"));
        assertEquals(0, PhoneTools.nameSimilarity("", "abc"));
        assertEquals(0, PhoneTools.nameSimilarity("abc", ""));
    }

    @Test
    public void appNameScoreMatchesLabelPackageAndWords() {
        assertEquals(100, PhoneTools.appNameScore("calculadora", "com.android.calculator", "calculadora"));
        assertEquals(100, PhoneTools.appNameScore("random", "com.android.calculadora", "calculadora"));
        assertEquals(100, PhoneTools.appNameScore("random", "com.x.termux", "termux"));
        assertEquals(100, PhoneTools.appNameScore("google maps", "com.unknown.app", "maps"));
        assertEquals(0, PhoneTools.appNameScore("calculadora", "com.android.calculator", ""));
    }

    @Test
    public void appNameScorePrefersExactMatches() {
        int exact = PhoneTools.appNameScore("whatsapp", "com.whatsapp", "whatsapp");
        int typo = PhoneTools.appNameScore("whatsapp", "com.whatsapp", "whatsap");
        assertEquals(100, exact);
        assertTrue(typo > 0 && typo < exact);
    }

    /* ------------------------------ SSRF guard ------------------------------ */

    private static boolean isPublic(String ip) throws Exception {
        return PhoneTools.isPublicAddress(InetAddress.getByName(ip));
    }

    @Test
    public void publicAddressesAreAllowed() throws Exception {
        assertTrue(isPublic("8.8.8.8"));
        assertTrue(isPublic("1.1.1.1"));
        assertTrue(isPublic("172.32.0.1"));
        assertTrue(isPublic("100.128.0.1"));
        assertTrue(isPublic("2606:4700:4700::1111"));
        assertTrue(isPublic("::ffff:8.8.8.8"));
    }

    @Test
    public void privateAndLocalAddressesAreRefused() throws Exception {
        assertFalse(isPublic("127.0.0.1"));
        assertFalse(isPublic("10.1.2.3"));
        assertFalse(isPublic("192.168.1.1"));
        assertFalse(isPublic("172.16.0.1"));
        assertFalse(isPublic("172.31.255.255"));
        assertFalse(isPublic("169.254.1.1"));
        assertFalse(isPublic("100.64.0.1"));
        assertFalse(isPublic("100.127.0.1"));
        assertFalse(isPublic("0.0.0.0"));
        assertFalse(isPublic("224.0.0.1"));
        assertFalse(isPublic("239.1.1.1"));
        assertFalse(isPublic("255.255.255.255"));
        assertFalse(isPublic("::1"));
        assertFalse(isPublic("::"));
        assertFalse(isPublic("fe80::1"));
        assertFalse(isPublic("fc00::1"));
        assertFalse(isPublic("fd12:3456::1"));
        assertFalse(isPublic("::ffff:192.168.1.1"));
    }

    @Test
    public void isPublicAddressNull() {
        assertFalse(PhoneTools.isPublicAddress(null));
    }

    /* ------------------------------ image MIME ------------------------------ */

    @Test
    public void detectImageMime() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
        byte[] jpg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] gif = {'G', 'I', 'F', '8', '9', 'a', 0, 0, 0, 0, 0, 0};
        byte[] webp = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'};
        byte[] txt = "hola que tal".getBytes();

        assertEquals("image/png", PhoneTools.detectImageMime(png));
        assertEquals("image/jpeg", PhoneTools.detectImageMime(jpg));
        assertEquals("image/gif", PhoneTools.detectImageMime(gif));
        assertEquals("image/webp", PhoneTools.detectImageMime(webp));
        assertNull(PhoneTools.detectImageMime(txt));
        assertNull(PhoneTools.detectImageMime(new byte[2]));
        assertNull(PhoneTools.detectImageMime(null));
    }

    private static byte[] fakeJpeg(boolean withEoi, boolean withThumbnail) {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        b.write(0xFF); b.write(0xD8);                                   /* SOI */
        if (withThumbnail) {                                             /* APP1 with a tiny JPEG */
            b.write(0xFF); b.write(0xE1); b.write(0x00); b.write(0x08);
            b.write(0xFF); b.write(0xD8); b.write(0xFF); b.write(0xD9);
            b.write(0x00); b.write(0x00);
        }
        b.write(0xFF); b.write(0xDA); b.write(0x00); b.write(0x04);       /* SOS, len 4 */
        b.write(0x00); b.write(0x00);
        b.write(0x01); b.write(0x02); b.write(0xFF); b.write(0x00);       /* scan data with 0xFF00 */
        if (withEoi) { b.write(0xFF); b.write(0xD9); }
        return b.toByteArray();
    }

    @Test
    public void imagesMustEndWhereTheyShould() {
        /* JPEG: the EOI has to come after the scan data, not inside an EXIF thumbnail */
        assertTrue(PhoneTools.imageLooksComplete(fakeJpeg(true, false)));
        assertFalse(PhoneTools.imageLooksComplete(fakeJpeg(false, false)));
        assertTrue(PhoneTools.imageLooksComplete(fakeJpeg(true, true)));
        assertFalse(PhoneTools.imageLooksComplete(fakeJpeg(false, true)));

        /* PNG: the IEND chunk closes it */
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0,
                0, 0, 0, 0, 'I', 'E', 'N', 'D', (byte) 0xAE, 0x42, 0x60, (byte) 0x82};
        assertTrue(PhoneTools.imageLooksComplete(png));
        byte[] cutPng = java.util.Arrays.copyOf(png, png.length - 8);
        assertFalse(PhoneTools.imageLooksComplete(cutPng));

        /* GIF: trailer byte 0x3B */
        byte[] gif = {'G', 'I', 'F', '8', '9', 'a', 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x3B};
        assertTrue(PhoneTools.imageLooksComplete(gif));
        assertFalse(PhoneTools.imageLooksComplete(java.util.Arrays.copyOf(gif, gif.length - 1)));

        /* WebP: the RIFF size must fit in the file */
        byte[] webp = {'R', 'I', 'F', 'F', 12, 0, 0, 0, 'W', 'E', 'B', 'P', 0, 0, 0, 0, 0, 0, 0, 0};
        assertTrue(PhoneTools.imageLooksComplete(webp));
        assertFalse(PhoneTools.imageLooksComplete(java.util.Arrays.copyOf(webp, 14)));

        /* anything that is not one of these images passes; null is refused */
        assertTrue(PhoneTools.imageLooksComplete("hola que tal".getBytes()));
        assertFalse(PhoneTools.imageLooksComplete(null));
    }

    /* ------------------------------ ask_user ------------------------------ */

    @Test
    public void askOptionsTrimAndDropsEmptiesAndRepeats() throws Exception {
        org.json.JSONArray arr = new org.json.JSONArray()
                .put("  Barcelona ").put("").put("Girona").put("Barcelona").put("   ");
        assertArrayEquals(new String[]{"Barcelona", "Girona"}, PhoneTools.askOptions(arr));
        assertEquals(0, PhoneTools.askOptions(null).length);
    }

    @Test
    public void askUserResultReturnsTheAnswer() {
        assertEquals("User's answer: Barcelona",
                PhoneTools.askUserResult(new String[]{"Barcelona"}));
    }

    @Test
    public void askUserResultJoinsMultipleAnswers() {
        assertEquals("User's answer: A, C", PhoneTools.askUserResult(new String[]{"A", "C"}));
    }

    @Test
    public void askUserResultSaysWhenTheUserDidNotAnswer() {
        assertTrue(PhoneTools.askUserResult(null).contains("did not answer"));
        assertTrue(PhoneTools.askUserResult(new String[0]).contains("did not answer"));
    }

    /* ------------------------------ task list (todo) ------------------------------ */

    @Before
    public void freshSession() {
        /* the task list lives in the active session: every test starts from a clean one */
        Sessions.reset();
    }

    private static String todo(String name, String args) {
        return PhoneTools.execute(null, name, args);
    }

    @Test
    public void setTodoListReturnsTheNumberedList() {
        String out = todo("set_todo_list", "{\"tasks\":[\"Buy milk\",\"Call mum\"]}");
        assertTrue(out, out.contains("Pending task list (2 tasks)"));
        assertTrue(out, out.contains("1. [ ] Buy milk"));
        assertTrue(out, out.contains("2. [ ] Call mum"));
    }

    @Test
    public void updateTodoListMarksTasksDoneAndPendingAgain() {
        todo("set_todo_list", "{\"tasks\":[\"A\",\"B\",\"C\"]}");
        String done = todo("update_todo_list", "{\"done\":[2]}");
        assertTrue(done, done.contains("2. [x] B"));
        assertTrue(done, done.contains("1. [ ] A"));
        String undone = todo("update_todo_list", "{\"undone\":[2]}");
        assertTrue(undone, undone.contains("2. [ ] B"));
    }

    @Test
    public void updateTodoListAddsAndRemovesUsingThePreviousNumbering() {
        todo("set_todo_list", "{\"tasks\":[\"A\",\"B\"]}");
        String out = todo("update_todo_list", "{\"remove\":[1],\"add\":[\"C\"]}");
        assertFalse(out, out.contains("A"));
        assertTrue(out, out.contains("1. [ ] B"));
        assertTrue(out, out.contains("2. [ ] C"));
    }

    @Test
    public void updateTodoListClearEmptiesAndCanStartANewList() {
        todo("set_todo_list", "{\"tasks\":[\"A\",\"B\"]}");
        String cleared = todo("update_todo_list", "{\"clear\":true,\"done\":[1]}");
        assertTrue(cleared, cleared.contains("empty"));
        assertFalse(cleared, cleared.contains("A"));

        todo("set_todo_list", "{\"tasks\":[\"A\"]}");
        String restarted = todo("update_todo_list", "{\"clear\":true,\"add\":[\"Nova\"]}");
        assertTrue(restarted, restarted.contains("Pending task list (1 task)"));
        assertTrue(restarted, restarted.contains("1. [ ] Nova"));
    }

    @Test
    public void updateTodoListReportsUnknownIndexes() {
        todo("set_todo_list", "{\"tasks\":[\"A\"]}");
        String out = todo("update_todo_list", "{\"done\":[5]}");
        assertTrue(out, out.contains("do not exist: 5"));
        assertTrue(out, out.contains("1. [ ] A"));
    }

    @Test
    public void setTodoListEmptyHidesTheList() {
        todo("set_todo_list", "{\"tasks\":[\"A\"]}");
        String out = todo("set_todo_list", "{\"tasks\":[]}");
        assertTrue(out, out.contains("empty"));
    }

    @Test
    public void updateTodoListWithoutOperationsIsAnError() {
        String out = todo("update_todo_list", "{}");
        assertTrue(out, out.startsWith("Error"));
    }

    @Test
    public void todoTextFormatsDoneAndPending() {
        String out = PhoneTools.todoText(new String[]{"Fer pa", "Trucar"},
                new boolean[]{true, false});
        assertEquals("Pending task list (2 tasks):\n1. [x] Fer pa\n2. [ ] Trucar", out);
        assertTrue(PhoneTools.todoText(new String[0], new boolean[0]).contains("empty"));
    }

    @Test
    public void pendingTasksInlineIsEmptyWithNoListAndListsEveryTask() {
        todo("set_todo_list", "{\"tasks\":[]}");
        assertEquals("", PhoneTools.pendingTasksInline(null));

        todo("set_todo_list", "{\"tasks\":[\"A\",\"B\"]}");
        assertEquals("1. [ ] A; 2. [ ] B", PhoneTools.pendingTasksInline(null));

        todo("update_todo_list", "{\"done\":[2]}");
        assertEquals("1. [ ] A; 2. [x] B", PhoneTools.pendingTasksInline(null));

        todo("update_todo_list", "{\"clear\":true}");
        assertEquals("", PhoneTools.pendingTasksInline(null));
    }

    /* ------------------------------ files (write_file / show_file) ------------------------------ */

    @Test
    public void relativeFilePathsGoToDownloadMongoia() {
        assertEquals("/storage/emulated/0/Download/MongoIA/notes/todo.txt",
                PhoneTools.filePathFor("notes/todo.txt", "/storage/emulated/0"));
        assertEquals("/storage/emulated/0/Download/MongoIA/a.txt",
                PhoneTools.filePathFor("~/a.txt", "/storage/emulated/0"));
    }

    @Test
    public void absoluteAndSdcardPathsAreKept() {
        assertEquals("/storage/emulated/0/Download/x.pdf",
                PhoneTools.filePathFor("/sdcard/Download/x.pdf", "/storage/emulated/0"));
        assertEquals("/storage/emulated/0/Documents/y.txt",
                PhoneTools.filePathFor("/storage/emulated/0/Documents/y.txt", "/storage/emulated/0"));
        assertEquals("/data/local/x", PhoneTools.filePathFor("/data/local/x", "/storage/emulated/0"));
    }

    @Test
    public void relativePathsCannotClimbOutOfTheFolder() {
        try {
            PhoneTools.filePathFor("../secret.txt", "/storage/emulated/0");
            org.junit.Assert.fail(".. must be refused");
        } catch (IllegalArgumentException expected) {
        }
        try {
            PhoneTools.filePathFor("a/../../b.txt", "/storage/emulated/0");
            org.junit.Assert.fail(".. must be refused");
        } catch (IllegalArgumentException expected) {
        }
    }

    /* list_files queries MediaStore with the folder's own RELATIVE_PATH ("Download/MongoIA/"),
       not with the parent's one */
    @Test
    public void folderRelativePathIsTheFoldersOwnPathEndingWithSlash() {
        String ext = "/storage/emulated/0";
        assertEquals("Download/MongoIA/",
                PhoneTools.folderRelativePath(ext, ext + "/Download/MongoIA"));
        assertEquals("Download/", PhoneTools.folderRelativePath(ext, ext + "/Download"));
        assertEquals("Download/MongoIA/sub/",
                PhoneTools.folderRelativePath(ext, ext + "/Download/MongoIA/sub/"));
        assertNull(PhoneTools.folderRelativePath(ext, ext));
        assertNull(PhoneTools.folderRelativePath(ext, "/data/local/x"));
        assertNull(PhoneTools.folderRelativePath(ext, ext + "2/Download"));
        assertNull(PhoneTools.folderRelativePath(null, ext + "/Download"));
        assertNull(PhoneTools.folderRelativePath(ext, null));
    }

    @Test
    public void unknownExtensionIsOctetStream() {
        assertEquals("application/octet-stream", SharedFileProvider.mimeOf("data"));
        assertEquals("application/octet-stream", SharedFileProvider.mimeOf("data.zzzz"));
        assertEquals("application/octet-stream", SharedFileProvider.mimeOf(null));
    }

    @Test
    public void screenshotAndImageNamesAreRecognised() {
        assertTrue(PhoneTools.isScreenshotName("Screenshot_2027-01-02-01-25-30-123_com.android.chrome.jpg"));
        assertTrue(PhoneTools.isScreenshotName("Captura de pantalla 2027-01-02.png"));
        assertTrue(PhoneTools.isScreenshotName("screenshot_123.png"));
        assertFalse(PhoneTools.isScreenshotName("IMG_20270102_012530.jpg"));
        assertFalse(PhoneTools.isScreenshotName(null));

        assertTrue(PhoneTools.isImageName("a.PNG"));
        assertTrue(PhoneTools.isImageName("a.jpeg"));
        assertFalse(PhoneTools.isImageName("doc.pdf"));
        assertFalse(PhoneTools.isImageName("noext"));
        assertFalse(PhoneTools.isImageName(null));
    }

    @Test
    public void writeFileChecksThePathAndTheSizeBeforeTouchingTheDisk() throws Exception {
        assertTrue(PhoneTools.execute(null, "write_file", "{\"content\":\"hola\"}")
                .contains("path is required"));
        assertTrue(PhoneTools.execute(null, "write_file", "{\"path\":\"../x.txt\",\"content\":\"a\"}")
                .contains("invalid path"));
        String big = "x".repeat(200_001);
        String args = new org.json.JSONObject().put("path", "a.txt").put("content", big).toString();
        assertTrue(PhoneTools.execute(null, "write_file", args).contains("too long"));
    }

    @Test
    public void showFileNeedsTheChatAValidPathAndAnExistingFile() {
        PhoneTools.setFileShareListener(null);
        assertTrue(PhoneTools.execute(null, "show_file", "{\"path\":\"x.txt\"}")
                .contains("chat is not available"));
        assertTrue(PhoneTools.execute(null, "show_file", "{\"path\":\"../x.txt\"}")
                .contains("invalid path"));
        assertTrue(PhoneTools.execute(null, "show_file", "{}").contains("path is required"));
    }

    @Test
    public void aNewSessionStartsWithoutTasks() {
        todo("set_todo_list", "{\"tasks\":[\"A\"]}");
        assertEquals("1. [ ] A", PhoneTools.pendingTasksInline(null));

        Sessions.reset();   /* Back = new session: the tasks stay with the old session */
        assertEquals("", PhoneTools.pendingTasksInline(null));
        String out = todo("update_todo_list", "{\"add\":[\"B\"]}");
        assertTrue(out, out.contains("Pending task list (1 task)"));
        assertTrue(out, out.contains("1. [ ] B"));
    }

    /* ------------------------------ Agent / Assistant toggles ------------------------------ */

    @Test
    public void settingsTogglesGateTheTools() {
        /* Agent on + Assistant on: every requirement passes */
        assertTrue(PhoneTools.allowedBySettings(true, true, PhoneTools.REQ_NONE));
        assertTrue(PhoneTools.allowedBySettings(true, true, PhoneTools.REQ_A11Y));
        assertTrue(PhoneTools.allowedBySettings(true, true, PhoneTools.REQ_NOTIF));
        assertTrue(PhoneTools.allowedBySettings(true, true, PhoneTools.REQ_ASSISTANT));

        /* Agent off: no tool at all, not even the plain ones */
        assertFalse(PhoneTools.allowedBySettings(false, true, PhoneTools.REQ_NONE));
        assertFalse(PhoneTools.allowedBySettings(false, true, PhoneTools.REQ_A11Y));
        assertFalse(PhoneTools.allowedBySettings(false, false, PhoneTools.REQ_NONE));

        /* Assistant off: plain tools stay, the assistant-permission ones do not */
        assertTrue(PhoneTools.allowedBySettings(true, false, PhoneTools.REQ_NONE));
        assertFalse(PhoneTools.allowedBySettings(true, false, PhoneTools.REQ_A11Y));
        assertFalse(PhoneTools.allowedBySettings(true, false, PhoneTools.REQ_NOTIF));
        assertFalse(PhoneTools.allowedBySettings(true, false, PhoneTools.REQ_ASSISTANT));
    }

    @Test
    public void theAssistantOnlyToolsAreMarkedAsSuch() {
        /* the tools hidden when Assistant is off: accessibility, notifications and brightness */
        java.util.Map<String, Integer> req = new java.util.HashMap<>();
        for (String name : PhoneTools.toolNames()) {
            req.put(name, PhoneTools.requirementOf(name));
        }
        assertEquals(Integer.valueOf(PhoneTools.REQ_A11Y), req.get("tap_xy"));
        assertEquals(Integer.valueOf(PhoneTools.REQ_A11Y), req.get("inspect_screen"));
        assertEquals(Integer.valueOf(PhoneTools.REQ_NOTIF), req.get("read_notifications"));
        assertEquals(Integer.valueOf(PhoneTools.REQ_ASSISTANT), req.get("set_brightness"));
        assertEquals(Integer.valueOf(PhoneTools.REQ_NONE), req.get("set_volume"));
        assertEquals(Integer.valueOf(PhoneTools.REQ_NONE), req.get("read_file"));
    }

    /* ------------------------------ Foreground ------------------------------ */

    @Test
    public void latestPhotoWaitsForTheCameraOnlyRightAfterOpeningIt() {
        long now = 10_000_000L;
        /* the camera was just opened: latest=photo waits for the new picture */
        assertTrue(PhoneTools.cameraPhotoPending(now, now));
        assertTrue(PhoneTools.cameraPhotoPending(now - 60_000L, now));
        /* opened long ago: the newest photo is answered directly */
        assertFalse(PhoneTools.cameraPhotoPending(now - 600_000L, now));
        /* the camera was never opened, or the clock moved backwards */
        assertFalse(PhoneTools.cameraPhotoPending(0, now));
        assertFalse(PhoneTools.cameraPhotoPending(now + 60_000L, now));
    }


    @Test
    public void foregroundExemptionIsTheAssistantOrTheOverlayPermission() {
        assertTrue(Foreground.canComeToFront(true, false));
        assertTrue(Foreground.canComeToFront(false, true));
        assertTrue(Foreground.canComeToFront(true, true));
        assertFalse(Foreground.canComeToFront(false, false));
        /* without a Context there is nothing to start the activity with */
        assertFalse(Foreground.overlayGranted(null));
        assertFalse(Foreground.bringToFront(null));
    }

    /* ------------------------------ Protected apps filter ------------------------------ */

    @Test
    public void protectedAppsFilterMatchesEveryWordOfTheLabelOrPackage() {
        assertTrue(ProtectedApps.matchesFilter("", "WhatsApp", "com.whatsapp"));
        assertTrue(ProtectedApps.matchesFilter("  ", "WhatsApp", "com.whatsapp"));
        assertTrue(ProtectedApps.matchesFilter("whats", "WhatsApp", "com.whatsapp"));
        /* case and accent insensitive */
        assertTrue(ProtectedApps.matchesFilter("musica", "Música", "com.spotify.music"));
        assertTrue(ProtectedApps.matchesFilter("MÚSICA", "Música", "com.spotify.music"));
        /* every word must appear (label or package) */
        assertTrue(ProtectedApps.matchesFilter("whats app", "WhatsApp", "com.whatsapp"));
        assertTrue(ProtectedApps.matchesFilter("whats com.whats", "WhatsApp", "com.whatsapp"));
        assertFalse(ProtectedApps.matchesFilter("whats app telegram", "WhatsApp", "com.whatsapp"));
        assertFalse(ProtectedApps.matchesFilter("xyz", "WhatsApp", "com.whatsapp"));
        assertTrue(ProtectedApps.matchesFilter("maps", null, "com.google.android.apps.maps"));
        assertTrue(ProtectedApps.matchesFilter("", null, null));
    }
}
