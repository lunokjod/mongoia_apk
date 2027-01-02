package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * One test per tool call that needs the phone's Context: the intents are recorded instead of
 * opened, and nothing that would change the user's data is left behind.
 */
@RunWith(AndroidJUnit4.class)
public class ToolCallsInstrumentedTest {

    /* a Context that records the intents the tools start instead of opening screens or apps */
    private static final class RecordingContext extends ContextWrapper {
        final List<Intent> started = new ArrayList<>();

        RecordingContext(Context base) {
            super(base);
        }

        @Override
        public void startActivity(Intent intent) {
            started.add(new Intent(intent));
        }

        @Override
        public void startActivity(Intent intent, Bundle options) {
            started.add(new Intent(intent));
        }
    }

    /* 1x1 transparent PNG: enough for the image helpers (they check the signature and read it) */
    private static final String TINY_PNG_BASE64 =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==";

    private Context ctx;
    private RecordingContext rec;
    private final List<String> createdSessions = new ArrayList<>();

    @Before
    public void setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        rec = new RecordingContext(ctx);
        PhoneTools.resetSession();
        Sessions.reset();
    }

    @After
    public void tearDown() {
        PhoneTools.setImageListener(null);
        PhoneTools.resetSession();
        for (String id : createdSessions) {
            if (Sessions.find(ctx, id) != null) Sessions.delete(ctx, id);
        }
        createdSessions.clear();
        Sessions.reset();
    }

    private String call(String name, String args) {
        return PhoneTools.execute(rec, name, args);
    }

    /* ------------------------------ apps ------------------------------ */

    @Test
    public void listAppsListsTheInstalledApps() {
        String all = call("list_apps", "{}");
        assertTrue(all, all.startsWith("Apps found (") || all.equals("No apps found."));

        String filtered = call("list_apps", "{\"query\":\"mongoia\"}");
        assertTrue(filtered, filtered.contains("com.mongoia.app"));
    }

    @Test
    public void openAppOpensAnInstalledAppAndReportsUnknownOnes() {
        String unknown = call("open_app", "{\"app\":\"qqqxxzzz\"}");
        assertTrue(unknown, unknown.startsWith("No app named 'qqqxxzzz'."));
        assertTrue("an unknown app must not start anything", rec.started.isEmpty());

        String opened = call("open_app", "{\"app\":\"com.mongoia.app\"}");
        assertTrue(opened, opened.startsWith("App opened: "));
        assertTrue(opened, opened.contains("com.mongoia.app"));
        assertEquals(1, rec.started.size());
        assertNotNull(rec.started.get(0).getComponent());
        assertEquals("com.mongoia.app", rec.started.get(0).getComponent().getPackageName());
    }

    @Test
    public void findAppFindsAMatchAndReportsUnknownNames() {
        String none = call("find_app", "{\"name\":\"qqqxxzzz\"}");
        assertTrue(none, none.startsWith("No installed app looks like 'qqqxxzzz'."));

        String found = call("find_app", "{\"name\":\"mongoia\"}");
        assertTrue(found, found.contains("com.mongoia.app"));
        assertTrue(found, found.contains("100% similar"));
    }

    /* ------------------------------ intents (recorded, not opened) ------------------------------ */

    @Test
    public void openUrlNormalisesAndRecordsTheIntent() {
        assertEquals("URL opened: https://example.com",
                call("open_url", "{\"url\":\"example.com\"}"));
        assertEquals(Intent.ACTION_VIEW, rec.started.get(0).getAction());
        assertEquals("https://example.com", rec.started.get(0).getDataString());
    }

    @Test
    public void dialNumberRecordsTheDialIntent() {
        String out = call("dial_number", "{\"number\":\"123456\"}");
        assertTrue(out, out.startsWith("Dialer opened with number 123456"));
        assertEquals(Intent.ACTION_DIAL, rec.started.get(0).getAction());
        assertEquals("tel:123456", rec.started.get(0).getDataString());
    }

    @Test
    public void sendSmsRecordsTheDraft() {
        String out = call("send_sms", "{\"number\":\"123456\",\"text\":\"hola\"}");
        assertTrue(out, out.startsWith("Message drafted for 123456"));
        Intent i = rec.started.get(0);
        assertEquals(Intent.ACTION_SENDTO, i.getAction());
        assertEquals("smsto:123456", i.getDataString());
        assertEquals("hola", i.getStringExtra("sms_body"));
    }

    @Test
    public void navigateToRecordsTheMapIntent() {
        assertEquals("Map opened: Barcelona", call("navigate_to", "{\"destination\":\"Barcelona\"}"));
        Intent i = rec.started.get(0);
        assertEquals(Intent.ACTION_VIEW, i.getAction());
        assertEquals("geo:0,0?q=Barcelona", i.getDataString());
    }

    @Test
    public void setTimerRecordsTheClockIntent() {
        assertEquals("Timer started: 30 seconds",
                call("set_timer", "{\"seconds\":30,\"label\":\"Pasta\"}"));
        Intent i = rec.started.get(0);
        assertEquals(AlarmClock.ACTION_SET_TIMER, i.getAction());
        assertEquals(30, i.getIntExtra(AlarmClock.EXTRA_LENGTH, -1));
        assertEquals("Pasta", i.getStringExtra(AlarmClock.EXTRA_MESSAGE));
    }

    @Test
    public void setAlarmRecordsTheAlarmIntent() {
        assertEquals("Alarm set for 07:30",
                call("set_alarm", "{\"hour\":7,\"minutes\":30,\"label\":\"Despertar\"}"));
        Intent i = rec.started.get(0);
        assertEquals(AlarmClock.ACTION_SET_ALARM, i.getAction());
        assertEquals(7, i.getIntExtra(AlarmClock.EXTRA_HOUR, -1));
        assertEquals(30, i.getIntExtra(AlarmClock.EXTRA_MINUTES, -1));
        assertEquals("Despertar", i.getStringExtra(AlarmClock.EXTRA_MESSAGE));
    }

    @Test
    public void openSettingsMapsThePagesToSystemScreens() {
        assertEquals("Settings opened: wifi", call("open_settings", "{\"page\":\"wifi\"}"));
        assertEquals(Settings.ACTION_WIFI_SETTINGS, rec.started.get(0).getAction());

        assertEquals("Settings opened: zzz", call("open_settings", "{\"page\":\"zzz\"}"));
        assertEquals(Settings.ACTION_SETTINGS, rec.started.get(1).getAction());
    }

    @Test
    public void openCameraStartsTheCameraIntent() {
        assertEquals("Camera opened", call("open_camera", "{}"));
        android.content.Intent started = rec.started.get(0);
        /* the normal camera app (its launcher activity), not the one-shot capture screen that
           ACTION_IMAGE_CAPTURE opens on MIUI/HyperOS without saving the photo */
        assertFalse(String.valueOf(started),
                MediaStore.ACTION_IMAGE_CAPTURE.equals(started.getAction()));
        android.content.pm.ResolveInfo ri = ctx.getPackageManager().resolveActivity(
                new android.content.Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        assertNotNull(ri);
        assertNotNull(ri.activityInfo);
        assertTrue(String.valueOf(started),
                MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA.equals(started.getAction())
                        || ri.activityInfo.packageName.equals(started.getPackage()));
    }

    /* ------------------------------ sound and brightness ------------------------------ */

    @Test
    public void setVolumeKeepsTheSameMusicLevel() {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int before = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        int pct = Math.round(before * 100f / max);
        try {
            assertEquals("Volume (music) set to " + pct + "%",
                    call("set_volume", "{\"stream\":\"music\",\"level\":" + pct + "}"));
            assertEquals(Math.round(max * pct / 100f),
                    am.getStreamVolume(AudioManager.STREAM_MUSIC));
        } finally {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, before, 0);
        }
    }

    @Test
    public void toggleFlashlightOffIsAnswered() {
        String out = call("toggle_flashlight", "{\"on\":false}");
        assertTrue(out, out.equals("Flashlight off") || out.contains("no flashlight"));
    }

    @Test
    public void mediaControlSendsAPlayPauseKey() {
        assertEquals("Media control sent: play_pause", call("media_control", "{}"));
    }

    @Test
    public void setBrightnessWithoutPermissionAsksForIt() {
        if (Settings.System.canWrite(ctx)) {
            int mode = Settings.System.getInt(ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
            int value = Settings.System.getInt(ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, 0);
            try {
                assertEquals("Brightness set to 50%", call("set_brightness", "{\"level\":50}"));
            } finally {
                Settings.System.putInt(ctx.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE, mode);
                Settings.System.putInt(ctx.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS, value);
            }
            return;
        }
        String out = call("set_brightness", "{\"level\":50}");
        assertTrue(out, out.startsWith("No permission to modify system settings"));
        assertEquals(1, rec.started.size());
        assertEquals(Settings.ACTION_MANAGE_WRITE_SETTINGS, rec.started.get(0).getAction());
    }

    /* ------------------------------ device and app ------------------------------ */

    @Test
    public void getDeviceStatusReportsBatteryVolumeAndDevice() {
        String out = call("get_device_status", "{}");
        assertTrue(out, out.startsWith("Battery: "));
        assertTrue(out, out.contains("Music volume: "));
        assertTrue(out, out.contains("Brightness: "));
        assertTrue(out, out.contains("Device: "));
        assertTrue(out, out.contains("Android "));
    }

    @Test
    public void appBackgroundReportsTheTaskMove() {
        assertEquals("MongoIA sent to the background.", call("app_background", "{}"));
    }

    @Test
    public void appForegroundSaysWhetherItCouldComeBack() {
        /* either the exemption is in place (assistant role or overlay permission) or the tool
           answers with what is missing */
        String out = call("app_foreground", "{}");
        assertTrue(out, out.equals(Foreground.NEEDS_PERMISSION)
                || out.equals("MongoIA is back in the foreground, with the chat on screen."));
    }

    /* ------------------------------ sessions ------------------------------ */

    private Sessions.Session commitSession(String prompt, String answer) throws Exception {
        Sessions.Session s = Sessions.active();
        JSONArray messages = new JSONArray()
                .put(new JSONObject().put("role", "user").put("content", prompt))
                .put(new JSONObject().put("role", "assistant").put("content", answer));
        Sessions.commit(ctx, s, messages, prompt, "Titol de prova");
        createdSessions.add(s.id);
        return s;
    }

    @Test
    public void listSessionsShowsTheStoredConversations() throws Exception {
        Sessions.Session s = commitSession("prova llista", "hola tool");
        String out = call("list_sessions", "{}");
        assertTrue(out, out.contains("id=" + s.id));
        assertTrue(out, out.contains("Titol de prova"));
    }

    @Test
    public void readSessionResumesAStoredConversation() throws Exception {
        Sessions.Session s = commitSession("quina hora es", "son les deu");
        String out = call("read_session", "{\"id\":\"" + s.id + "\"}");
        assertTrue(out, out.startsWith("Session " + s.id));
        assertTrue(out, out.contains("resumed"));
        assertTrue(out, out.contains("son les deu"));

        assertEquals("Error: no session 'nope'. Use list_sessions or search_sessions to get a valid id.",
                call("read_session", "{\"id\":\"nope\"}"));
    }

    @Test
    public void deleteSessionDeletesAStoredConversation() throws Exception {
        Sessions.Session s = commitSession("esborra'm", "fet");
        String out = call("delete_session", "{\"id\":\"" + s.id + "\"}");
        assertTrue(out, out.contains("\"Titol de prova\" deleted"));
        assertNull(Sessions.find(ctx, s.id));
        assertTrue(call("delete_session", "{\"id\":\"nope\"}").startsWith("Error: no session 'nope'"));
    }

    @Test
    public void searchSessionsFindsTheTextInStoredConversations() throws Exception {
        Sessions.Session s = commitSession("paraula unica xyzzy_tool", "resposta");
        String out = call("search_sessions", "{\"query\":\"xyzzy_tool\"}");
        assertTrue(out, out.contains("id=" + s.id));

        String none = call("search_sessions", "{\"query\":\"zzqqxx_no_existeix\"}");
        assertTrue(none, none.startsWith("No session matches"));
    }

    /* ------------------------------ files ------------------------------ */

    private File appFile(String name) {
        File dir = new File(ctx.getFilesDir(), "tool_files");
        dir.mkdirs();
        return new File(dir, name);
    }

    private static String json(String path, Object... kv) throws Exception {
        JSONObject o = new JSONObject().put("path", path);
        for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        return o.toString();
    }

    @Test
    public void readFileReadsTextAndSlicesBigFiles() throws Exception {
        File f = appFile("read_test.txt");
        String content = "hola món\nsegona línia";
        String path = f.getAbsolutePath();
        try {
            call("write_file", json(path, "content", content));
            assertEquals(content, call("read_file", json(path)));

            int len = content.length();
            String slice = call("read_file", new JSONObject().put("path", path)
                    .put("offset", 5).put("max_chars", 3).toString());
            assertEquals(content.substring(5, 8) + "\n… (characters 5–8 of " + len
                    + "; call read_file again with offset=8 to continue)", slice);
            assertEquals(content.substring(len - 4),
                    call("read_file", new JSONObject().put("path", path)
                            .put("offset", len - 4).toString()));
            assertTrue(call("read_file", new JSONObject().put("path", path)
                    .put("offset", len + 1).toString()).contains("past the end"));
            assertTrue(call("read_file", json(path + ".nope"))
                    .contains("does not exist or cannot be read"));

            File bin = appFile("bin_test.dat");
            try (FileOutputStream fos = new FileOutputStream(bin)) {
                fos.write(new byte[]{1, 2, 0, 3, 4});
            }
            assertTrue(call("read_file", json(bin.getAbsolutePath()))
                    .contains("looks like a binary file"));
            bin.delete();
        } finally {
            f.delete();
            f.getParentFile().delete();
        }
    }

    /* the ZIP formats are covered by DocTextTest on the JVM; this one adds the PDF, which needs
       the library's assets, and the whole path through the tool */
    @Test
    public void readDocumentReadsAPdfAndAPasswordProtectedOne() throws Exception {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(ctx.getApplicationContext());
        File pdf = appFile("doc_test.pdf");
        File locked = appFile("doc_test_locked.pdf");
        try {
            writePdf(pdf, null);
            String text = call("read_document", json(pdf.getAbsolutePath()));
            assertTrue(text, text.contains("Hola PDF"));

            String slice = call("read_document", new JSONObject().put("path", pdf.getAbsolutePath())
                    .put("offset", 0).put("max_chars", 4).toString());
            assertTrue(slice, slice.startsWith("Hola")
                    && slice.contains("call read_document again with offset=4"));

            writePdf(locked, "secret");
            String asked = call("read_document", json(locked.getAbsolutePath()));
            assertTrue(asked, asked.contains("password protected"));
            assertTrue(call("read_document", new JSONObject().put("path", locked.getAbsolutePath())
                    .put("password", "dolent").toString()).contains("password of the PDF is not right"));
            assertTrue(call("read_document", new JSONObject().put("path", locked.getAbsolutePath())
                    .put("password", "secret").toString()).contains("Hola PDF"));

            File txt = appFile("doc_test.txt");
            try (FileOutputStream fos = new FileOutputStream(txt)) {
                fos.write("text".getBytes("UTF-8"));
            }
            assertTrue(call("read_document", json(txt.getAbsolutePath()))
                    .contains("read_document reads PDF, DOCX, ODT and EPUB"));
            txt.delete();
        } finally {
            pdf.delete();
            locked.delete();
            pdf.getParentFile().delete();
        }
    }

    /* a one-page PDF with the text "Hola PDF", protected with the given user password */
    private static void writePdf(File file, String password) throws Exception {
        try (com.tom_roush.pdfbox.pdmodel.PDDocument doc =
                     new com.tom_roush.pdfbox.pdmodel.PDDocument()) {
            com.tom_roush.pdfbox.pdmodel.PDPage page = new com.tom_roush.pdfbox.pdmodel.PDPage();
            doc.addPage(page);
            try (com.tom_roush.pdfbox.pdmodel.PDPageContentStream cs =
                         new com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 12);
                cs.newLineAtOffset(50, 700);
                cs.showText("Hola PDF");
                cs.endText();
            }
            if (password != null) {
                com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission perm =
                        new com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission();
                com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy spp =
                        new com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy(
                                "owner", password, perm);
                spp.setEncryptionKeyLength(128);
                doc.protect(spp);
            }
            doc.save(file);
        }
    }

    @Test
    public void appendFileCreatesAndTruncFileEmpties() throws Exception {
        File f = appFile("append_test.txt");
        String path = f.getAbsolutePath();
        try {
            String out = call("append_file", json(path, "content", "hola"));
            assertTrue(out, out.startsWith("Created " + path));
            assertEquals("hola", call("read_file", json(path)));

            out = call("append_file", json(path, "content", " món"));
            assertTrue(out, out.startsWith("Appended "));
            assertEquals("hola món", call("read_file", json(path)));

            String emptied = call("trunc_file", json(path));
            assertTrue(emptied, emptied.startsWith("Truncated "));
            assertTrue(emptied, emptied.contains("(the file is now empty)"));
            assertEquals(0, f.length());
            assertTrue(call("read_file", json(path)).contains("is empty (0 bytes)"));
        } finally {
            f.delete();
            f.getParentFile().delete();
        }
    }

    @Test
    public void removeFileDeletesAFile() throws Exception {
        File f = appFile("remove_test.txt");
        String path = f.getAbsolutePath();
        call("write_file", json(path, "content", "esborra'm"));
        assertTrue(f.isFile());
        assertEquals("Removed " + path, call("remove_file", json(path)));
        assertFalse(f.exists());
        assertTrue(call("remove_file", json(path)).contains("does not exist"));
        assertTrue(call("remove_file", json(f.getParentFile().getAbsolutePath()))
                .contains("is a directory"));
        f.getParentFile().delete();
    }

    @Test
    public void listFilesListsFoldersAndFiles() throws Exception {
        File dir = new File(ctx.getFilesDir(), "tool_list");
        File sub = new File(dir, "sub");
        dir.mkdirs();
        sub.mkdirs();
        File a = new File(dir, "a.txt");
        File b = new File(dir, "b.txt");
        try (FileOutputStream fos = new FileOutputStream(a)) {
            fos.write("hola!".getBytes("UTF-8"));
        }
        b.createNewFile();
        try {
            String out = call("list_files", json(dir.getAbsolutePath()));
            assertTrue(out, out.startsWith("Files in " + dir.getAbsolutePath() + " (3 entries):"));
            assertTrue(out, out.contains("- sub/ (folder)"));
            assertTrue(out, out.contains("- a.txt (5 bytes)"));
            assertTrue(out, out.contains("- b.txt (0 bytes)"));
            assertTrue("folders come before files", out.indexOf("sub/") < out.indexOf("a.txt"));

            String limited = call("list_files", new JSONObject().put("path", dir.getAbsolutePath())
                    .put("limit", 1).toString());
            assertTrue(limited, limited.contains("... and 2 more"));

            assertTrue(call("list_files", json(sub.getAbsolutePath())).contains("is empty"));
            assertTrue(call("list_files", json(new File(dir, "nope").getAbsolutePath()))
                    .contains("does not exist"));
            assertTrue(call("list_files", json(a.getAbsolutePath())).contains("not a folder"));
        } finally {
            a.delete();
            b.delete();
            sub.delete();
            dir.delete();
        }
    }

    @Test
    public void sharedImageThatIsCutIsRefused() throws Exception {
        File incoming = new File(ctx.getCacheDir(), "cut_src.jpg");
        try (FileOutputStream fos = new FileOutputStream(incoming)) {
            fos.write(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0,
                    0x00, 0x02, 0x00, 0x00, (byte) 0xFF, (byte) 0xDA, 0x00, 0x04, 0x00, 0x00,
                    0x11, 0x22, 0x33, 0x44});
        }
        try {
            PhoneTools.SharedReceipt r = PhoneTools.receiveShared(ctx,
                    android.net.Uri.fromFile(incoming), "image/jpeg");
            assertNull(r.uri);
            assertTrue(String.valueOf(r.error), r.error != null && r.error.contains("arrived incomplete"));
            assertFalse(new File(SharedFileProvider.dir(ctx), "cut_src.jpg").exists());
        } finally {
            incoming.delete();
            new File(SharedFileProvider.dir(ctx), "cut_src.jpg").delete();
        }
    }

    @Test
    public void sharedImageThatIsCompleteIsAccepted() throws Exception {
        File png = new File(ctx.getCacheDir(), "complete_src.png");
        try (FileOutputStream fos = new FileOutputStream(png)) {
            fos.write(Base64.decode(TINY_PNG_BASE64, Base64.DEFAULT));
        }
        new File(SharedFileProvider.dir(ctx), "complete_src.png").delete();
        PhoneTools.SharedReceipt r = PhoneTools.receiveShared(ctx,
                android.net.Uri.fromFile(png), "image/png");
        try {
            assertNull(String.valueOf(r.error), r.error);
            assertEquals("complete_src.png", r.name);
            assertEquals("image/png", r.mime);
            assertTrue(new File(SharedFileProvider.dir(ctx), r.name).isFile());
        } finally {
            png.delete();
            new File(SharedFileProvider.dir(ctx), r.name).delete();
        }
    }

    @Test
    public void sharedFileIsCopiedForTheChat() throws Exception {
        File incoming = new File(ctx.getCacheDir(), "shared_src.txt");
        try (FileOutputStream fos = new FileOutputStream(incoming)) {
            fos.write("hola".getBytes("UTF-8"));
        }
        new File(SharedFileProvider.dir(ctx), "shared_src.txt").delete();
        PhoneTools.SharedReceipt r = PhoneTools.receiveShared(ctx,
                android.net.Uri.fromFile(incoming), "text/plain");
        try {
            assertNull(r.error);
            assertEquals("shared_src.txt", r.name);
            assertEquals("text/plain", r.mime);
            assertEquals(SharedFileProvider.AUTHORITY, r.uri.getAuthority());
            try (java.io.InputStream in = ctx.getContentResolver().openInputStream(r.uri)) {
                assertNotNull(in);
                byte[] buf = new byte[8];
                assertEquals(4, in.read(buf));
                assertEquals("hola", new String(buf, 0, 4, "UTF-8"));
            }
            /* the copy sits where the assistant will read it (cacheDir/shared) */
            File copy = new File(SharedFileProvider.dir(ctx), r.name);
            assertTrue(copy.isFile());
            assertEquals("hola", call("read_file", json(copy.getAbsolutePath())));
        } finally {
            incoming.delete();
            new File(SharedFileProvider.dir(ctx), r.name).delete();
        }
    }

    @Test
    public void fileToolsRoundTripOnSharedStorage() throws Exception {
        String path = "test/tool_roundtrip.txt";
        try {
            String created = call("write_file", json(path, "content", "hola"));
            assertTrue(created, created.startsWith("Created "));
            assertTrue(created, created.contains("tool_roundtrip.txt"));
            assertEquals("hola", call("read_file", json(path)));
            String listing = call("list_files", json("test"));
            assertTrue(listing, listing.contains("tool_roundtrip.txt"));

            String appended = call("append_file", json(path, "content", " mon"));
            assertTrue(appended, appended.startsWith("Appended "));
            assertEquals("hola mon", call("read_file", json(path)));

            String truncated = call("trunc_file", json(path, "bytes", 4));
            assertTrue(truncated, truncated.startsWith("Truncated "));
            assertTrue(truncated, truncated.contains("8 → 4 bytes"));
            assertEquals("hola", call("read_file", json(path)));

            assertTrue(call("trunc_file", json(path, "bytes", 4))
                    .startsWith("Nothing to truncate"));

            assertTrue(call("remove_file", json(path)).startsWith("Removed "));
            assertTrue(call("read_file", json(path))
                    .contains("does not exist or cannot be read"));
            assertTrue(call("remove_file", json(path)).contains("does not exist"));
        } finally {
            PhoneTools.execute(ctx, "remove_file", json(path));
        }
    }

    /* ------------------------------ skills ------------------------------ */

    @Test
    public void listSkillsNamesTheGuidesAndLoadSkillLoadsOne() {
        String list = call("list_skills", "{}");
        assertTrue(list, list.contains("com.google.android.apps.docs"));
        assertTrue(list, list.contains("org.telegram.messenger"));
        assertTrue(list, list.contains("load_skill"));
        assertFalse(list, list.contains("<!--"));

        String loaded = call("load_skill", "{\"skill\":\"telegram\"}");
        assertTrue(loaded, loaded.startsWith("Skill loaded: Telegram (org.telegram.messenger)"));
        assertTrue(loaded, loaded.contains("Search Chats"));

        /* what was loaded with load_skill stays in the system prompt of the next requests */
        assertTrue(DeepSeekClient.systemPrompt(ctx, true, null)
                .contains("# Telegram (org.telegram.messenger) on Android"));
        /* the app layer of the app on screen is not repeated twice (one title, not two) */
        assertEquals(1, count(DeepSeekClient.systemPrompt(ctx, true, "org.telegram.messenger"),
                "# Telegram (org.telegram.messenger) on Android"));
        /* another app on screen: the loaded skill is still there, next to that app's own layer */
        assertEquals(1, count(DeepSeekClient.systemPrompt(ctx, true, "com.google.android.gm"),
                "# Telegram (org.telegram.messenger) on Android"));
        Skills.reset();
        assertFalse(DeepSeekClient.systemPrompt(ctx, true, null)
                .contains("# Telegram (org.telegram.messenger) on Android"));

        /* an app with no skill says which ones exist, and a package works too */
        String none = call("load_skill", "{\"skill\":\"com.example.nothing\"}");
        assertTrue(none, none.startsWith("No skill matches"));
        assertTrue(none, none.contains("com.google.android.gm"));
        String byPackage = call("load_skill", "{\"skill\":\"com.google.android.gm\"}");
        assertTrue(byPackage, byPackage.startsWith("Skill loaded: Gmail (com.google.android.gm)"));
        Skills.reset();
    }

    private static int count(String text, String part) {
        int n = 0;
        int i = 0;
        while ((i = text.indexOf(part, i)) >= 0) {
            n++;
            i += part.length();
        }
        return n;
    }

    /* ------------------------------ images ------------------------------ */

    @Test
    public void showImageOffersALocalImageInTheChat() throws Exception {
        byte[] png = Base64.decode(TINY_PNG_BASE64, Base64.DEFAULT);
        File file = new File(ctx.getCacheDir(), "tool_test.png");
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(png);
        }
        final byte[][] got = new byte[1][];
        final String[] caption = new String[1];
        PhoneTools.setImageListener((bytes, text) -> {
            got[0] = bytes;
            caption[0] = text;
        });
        try {
            String out = call("show_image",
                    "{\"path\":\"" + file.getAbsolutePath() + "\",\"caption\":\"hola\"}");
            assertTrue(out, out.startsWith("Image shown to the user in the chat (tool_test.png)"));
            assertNotNull(got[0]);
            assertEquals(png.length, got[0].length);
            assertEquals("hola", caption[0]);
        } finally {
            PhoneTools.setImageListener(null);
            file.delete();
        }
    }

    /* ------------------------------ Google Cast (Chromecast) ------------------------------ */

    @Test
    public void castToolsAskForTheirArguments() {
        String noDevice = call("cast_connect", "{}");
        assertTrue(noDevice, noDevice.startsWith("Error: the device name is required"));
        String noUrl = call("cast_play", "{}");
        assertTrue(noUrl, noUrl.startsWith("Error: the url of the media to play is required"));
        String noAction = call("cast_control", "{}");
        assertTrue(noAction, noAction.startsWith("Error: the action is required"));
        String seekNoValue = call("cast_control", "{\"action\":\"seek\"}");
        assertTrue(seekNoValue, seekNoValue.startsWith("Error: the action seek needs a value"));
        String volumeNoValue = call("cast_control", "{\"action\":\"volume\"}");
        assertTrue(volumeNoValue, volumeNoValue.startsWith("Error: the action volume needs a value"));
        String cleartext = call("cast_play", "{\"url\":\"http://example.com/a.mp4\"}");
        assertTrue(cleartext, cleartext.startsWith("Error: only https media URLs can be cast"));
    }

    @Test
    public void castToolsAnswerWhenNoChromecastIsConnected() {
        /* without a session the tools say so; with one they act on it (the SDK rejoins a
           receiver that is still running); either way they answer and never crash */
        String status = call("cast_status", "{}");
        assertNotNull(status);
        assertTrue(status, status.startsWith("No Chromecast is connected")
                || status.startsWith("Connected to ") || status.startsWith("Error running cast_status")
                /* no session of ours, but the Cast v2 probe read another device */
                || status.contains("(not connected: read over the network"));
        String pause = call("cast_control", "{\"action\":\"pause\"}");
        assertTrue(pause, pause.startsWith("No Chromecast is connected")
                || pause.startsWith("Paused the playback")
                || pause.startsWith("Nothing is loaded")
                || pause.startsWith("The Chromecast did not answer")
                || pause.startsWith("Error running cast_control"));
        String disconnect = call("cast_disconnect", "{}");
        assertTrue(disconnect, disconnect.startsWith("No Chromecast is connected")
                || disconnect.startsWith("Disconnected from ")
                || disconnect.startsWith("Error running cast_disconnect"));
    }

    @Test
    public void castListFindsTheDevicesOrSaysThereAreNone() {
        String list = call("cast_list", "{}");
        assertTrue(list, list.startsWith("Chromecast devices found:")
                || list.startsWith("No Chromecast devices found")
                || list.startsWith("Error running cast_list"));
    }

    @Test
    public void castContentTypesComeFromTheUrl() {
        assertEquals("audio/mpeg", CastController.contentTypeOf("https://x.test/song.mp3"));
        assertEquals("audio/mpeg", CastController.contentTypeOf("https://x.test/song.mp3?token=1"));
        assertEquals("audio/mp4", CastController.contentTypeOf("https://x.test/song.m4a"));
        assertEquals("audio/ogg", CastController.contentTypeOf("https://x.test/song.ogg"));
        assertEquals("video/webm", CastController.contentTypeOf("https://x.test/clip.WEBM"));
        assertEquals("application/x-mpegURL", CastController.contentTypeOf("https://x.test/live.m3u8"));
        assertEquals("image/jpeg", CastController.contentTypeOf("https://x.test/photo.jpg"));
        assertEquals("video/mp4", CastController.contentTypeOf("https://x.test/clip"));
    }

    @Test
    public void castTitlesComeFromTheRouteDescription() {
        assertEquals("MongoIA prova", CastController.castingTitle("Casting: MongoIA prova"));
        assertEquals("Una peli", CastController.castingTitle("Transmitiendo: Una peli"));
        assertNull(CastController.castingTitle("Chromecast Ultra"));
        assertNull(CastController.castingTitle("Default Media Receiver"));
        assertNull(CastController.castingTitle("Casting: "));
        assertNull(CastController.castingTitle(null));
    }

    @Test
    public void castDeviceIdleOrBusyComesFromTheRouteDescription() {
        /* the model name means nothing is running on the device */
        assertNull(CastController.busyWith("Chromecast Ultra", "Chromecast Ultra"));
        assertNull(CastController.busyWith("Chromecast Ultra", ""));
        /* our own receiver with nothing playing is free to be taken back */
        assertNull(CastController.busyWith("Default Media Receiver", "Chromecast Ultra"));
        /* a media being played, ours or not, and the name of a running app are busy */
        assertEquals("MongoIA prova", CastController.busyWith("Casting: MongoIA prova", "Chromecast Ultra"));
        assertEquals("YouTube", CastController.busyWith("YouTube", "Chromecast Ultra"));
        assertEquals("Google TV", CastController.busyWith("Google TV", "Chromecast Ultra"));
        assertNull(CastController.busyWith(null, "Chromecast Ultra"));
        assertNull(CastController.busyWith("  ", "Chromecast Ultra"));
    }

    @Test
    public void castVolumesComeAsPercentages() {
        assertEquals(0.3d, CastController.volumeFraction(30), 0.0001d);
        assertEquals(1d, CastController.volumeFraction(100), 0.0001d);
        assertEquals(0d, CastController.volumeFraction(0), 0.0001d);
        assertEquals(1d, CastController.volumeFraction(150), 0.0001d);
        assertEquals(0d, CastController.volumeFraction(-5), 0.0001d);
    }

    @Test
    public void castDurationsAreReadable() {
        assertEquals("0:00", CastController.duration(0));
        assertEquals("0:45", CastController.duration(45000));
        assertEquals("3:07", CastController.duration(187000));
        assertEquals("1:01:01", CastController.duration(3661000));
    }
}
