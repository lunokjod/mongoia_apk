package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The tool catalog: search_tool loads tools, only loaded ones travel, errors are clear. */
@RunWith(AndroidJUnit4.class)
public class PhoneToolsInstrumentedTest {

    private Context ctx;

    @Before
    public void setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        PhoneTools.resetSession();
    }

    @After
    public void tearDown() {
        PhoneTools.resetSession();
    }

    private static boolean hasTool(JSONArray arr, String name) {
        for (int i = 0; i < arr.length(); i++) {
            if (name.equals(arr.optJSONObject(i).optJSONObject("function").optString("name"))) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void onlySearchToolTravelsAtFirst() {
        JSONArray tools = PhoneTools.toolsForRequest(ctx);
        assertEquals(1, tools.length());
        assertTrue(hasTool(tools, "search_tool"));
    }

    @Test
    public void searchingLoadsTheToolsFound() {
        String answer = PhoneTools.execute(ctx, "search_tool", "{\"query\":\"volume\"}");
        assertNotNull(answer);
        assertTrue(answer, answer.contains("set_volume"));

        JSONArray tools = PhoneTools.toolsForRequest(ctx);
        assertTrue("set_volume must travel after being loaded", hasTool(tools, "set_volume"));
        assertTrue(hasTool(tools, "search_tool"));
    }

    @Test
    public void resetSessionForgetsTheLoadedTools() {
        PhoneTools.execute(ctx, "search_tool", "{\"query\":\"volume\"}");
        assertTrue(hasTool(PhoneTools.toolsForRequest(ctx), "set_volume"));
        PhoneTools.resetSession();
        assertEquals(1, PhoneTools.toolsForRequest(ctx).length());
    }

    @Test
    public void emptyQueryExplainsTheCategories() {
        String answer = PhoneTools.execute(ctx, "search_tool", "{\"query\":\"\"}");
        assertTrue(answer, answer.contains("Available categories"));
    }

    @Test
    public void unknownToolIsReported() {
        assertEquals("Error: unknown tool: nope",
                PhoneTools.execute(ctx, "nope", "{}"));
    }

    @Test
    public void invalidJsonIsReported() {
        String answer = PhoneTools.execute(ctx, "set_volume", "{no es json");
        assertTrue(answer, answer.startsWith("Error: invalid JSON arguments"));
    }

    @Test
    public void accessibilityStatusHasNoRequirement() {
        String status = PhoneTools.execute(ctx, "get_accessibility_status", "{}");
        assertTrue(status, status.contains("Accessibility"));
        assertTrue(status, status.contains("Notification access"));
        assertFalse(status.trim().isEmpty());
    }

    @Test
    public void everyToolDefinitionHasAValidSchema() {
        /* loading the catalog parses every parameters JSON: searching for something generic
           must not blow up and every definition must be a JSON object with a name */
        JSONArray tools = PhoneTools.toolsForRequest(ctx);
        for (int i = 0; i < tools.length(); i++) {
            org.json.JSONObject fn = tools.optJSONObject(i).optJSONObject("function");
            assertNotNull(fn);
            assertFalse(fn.optString("name").isEmpty());
        }
        assertNotNull(PhoneTools.execute(ctx, "search_tool", "{\"query\":\"app\"}"));
    }

    /* the timer/alarm intents must name a clock app: an implicit intent has two handlers on
       MIUI (its own clock + Google's) and the system chooser is where the timer got lost */
    private void assertExplicitClockIntent(String action) {
        android.content.Intent i = new android.content.Intent(action);
        org.junit.Assume.assumeFalse("no clock app on this device",
                ctx.getPackageManager()
                        .queryIntentActivities(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                        .isEmpty());
        android.content.Intent resolved = PhoneTools.clockIntent(ctx, i);
        assertNotNull("the clock intent must be explicit", resolved.getComponent());
        String name = resolved.getComponent().getClassName();
        assertFalse("must not be the chooser: " + name, name.contains("ResolverActivity"));
        assertFalse("must not be the chooser: " + name, name.contains("ChooserActivity"));
    }

    @Test
    public void timerIntentIsExplicit() {
        assertExplicitClockIntent(android.provider.AlarmClock.ACTION_SET_TIMER);
    }

    @Test
    public void alarmIntentIsExplicit() {
        assertExplicitClockIntent(android.provider.AlarmClock.ACTION_SET_ALARM);
    }

    /* ------------------------------ files in the chat ------------------------------ */

    @Test
    public void writeFileCreatesTheFileAndShowFileOffersItInTheChat() throws Exception {
        final String[] got = new String[3];
        PhoneTools.setFileShareListener((name, mime, uri) -> {
            got[0] = name;
            got[1] = mime;
            got[2] = uri;
        });
        try {
            String written = PhoneTools.execute(ctx, "write_file",
                    "{\"path\":\"test/mongoia_test.txt\",\"content\":\"hola\"}");
            assertTrue(written, written.contains(
                    "/storage/emulated/0/Download/MongoIA/test/mongoia_test.txt"));

            String appended = PhoneTools.execute(ctx, "write_file",
                    "{\"path\":\"test/mongoia_test.txt\",\"content\":\" món\",\"append\":true}");
            assertTrue(appended, appended.startsWith("Appended "));

            String shown = PhoneTools.execute(ctx, "show_file",
                    "{\"path\":\"test/mongoia_test.txt\"}");
            assertTrue(shown, shown.startsWith("File shown in the chat: mongoia_test.txt"));
            assertEquals("mongoia_test.txt", got[0]);
            assertEquals("text/plain", got[1]);
            assertTrue(got[2], got[2].startsWith("content://com.mongoia.app.files/"));
            assertEquals("text/plain", ctx.getContentResolver().getType(android.net.Uri.parse(got[2])));
            try (java.io.InputStream in = ctx.getContentResolver()
                    .openInputStream(android.net.Uri.parse(got[2]))) {
                assertNotNull(in);
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[256];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                assertEquals("hola món", bos.toString("UTF-8"));
            }
        } finally {
            PhoneTools.setFileShareListener(null);
        }
    }

    @Test
    public void showFileReportsAMissingFile() {
        String out = PhoneTools.execute(ctx, "show_file", "{\"path\":\"no/existeix.txt\"}");
        assertTrue(out, out.startsWith("Error:"));
    }

    private static String readText(java.io.File f) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] buf = new byte[256];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        }
        return bos.toString("UTF-8");
    }

    @Test
    public void writeFileInTheAppFolderReplacesAndAppends() throws Exception {
        java.io.File dir = new java.io.File(ctx.getFilesDir(), "test_files");
        dir.mkdirs();
        java.io.File f = new java.io.File(dir, "nota.txt");
        f.delete();
        try {
            org.json.JSONObject args = new org.json.JSONObject();
            args.put("path", f.getAbsolutePath()).put("content", "hola");
            String out = PhoneTools.execute(ctx, "write_file", args.toString());
            assertTrue(out, out.startsWith("Created " + f.getAbsolutePath()));
            assertEquals("hola", readText(f));

            args.put("content", " món").put("append", true);
            out = PhoneTools.execute(ctx, "write_file", args.toString());
            assertTrue(out, out.startsWith("Appended "));
            assertEquals("hola món", readText(f));

            args.put("content", "nou").put("append", false);
            out = PhoneTools.execute(ctx, "write_file", args.toString());
            assertTrue(out, out.startsWith("Wrote "));
            assertEquals("nou", readText(f));

            /* a directory is refused */
            out = PhoneTools.execute(ctx, "write_file",
                    new org.json.JSONObject().put("path", dir.getAbsolutePath())
                            .put("content", "a").toString());
            assertTrue(out, out.contains("is a directory"));
        } finally {
            f.delete();
            dir.delete();
        }
    }

    @Test
    public void showFileOfAnAppFileUsesItsExtensionForMime() throws Exception {
        java.io.File f = new java.io.File(ctx.getFilesDir(), "doc_test.pdf");
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
            fos.write("%PDF-1.4 test".getBytes("UTF-8"));
        }
        final String[] got = new String[3];
        PhoneTools.setFileShareListener((name, mime, uri) -> {
            got[0] = name;
            got[1] = mime;
            got[2] = uri;
        });
        try {
            String out = PhoneTools.execute(ctx, "show_file",
                    new org.json.JSONObject().put("path", f.getAbsolutePath()).toString());
            assertTrue(out, out.startsWith("File shown in the chat: doc_test.pdf"));
            assertEquals("doc_test.pdf", got[0]);
            assertEquals("application/pdf", got[1]);
            assertEquals("application/pdf", ctx.getContentResolver().getType(android.net.Uri.parse(got[2])));
            try (java.io.InputStream in = ctx.getContentResolver()
                    .openInputStream(android.net.Uri.parse(got[2]))) {
                assertNotNull(in);
                byte[] buf = new byte[13];
                assertEquals(13, in.read(buf));
                assertEquals("%PDF-1.4 test", new String(buf, "UTF-8"));
            }
        } finally {
            PhoneTools.setFileShareListener(null);
            f.delete();
        }
    }

    @Test
    public void showFileRefusesAFileTooLargeToOffer() throws Exception {
        java.io.File f = new java.io.File(ctx.getFilesDir(), "gran_test.bin");
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "rw")) {
            raf.setLength(16L * 1024 * 1024 + 1);
        }
        PhoneTools.setFileShareListener((name, mime, uri) -> { });
        try {
            String out = PhoneTools.execute(ctx, "show_file",
                    new org.json.JSONObject().put("path", f.getAbsolutePath()).toString());
            assertTrue(out, out.contains("too large"));
        } finally {
            PhoneTools.setFileShareListener(null);
            f.delete();
        }
    }

    @Test
    public void latestScreenshotPrefersTheAssistantScreenshotWhenItIsNewest() throws Exception {
        java.io.File shot = new java.io.File(ctx.getCacheDir(), "assist_screenshot.png");
        java.io.File backup = new java.io.File(ctx.getCacheDir(), "assist_screenshot.bak");
        boolean had = shot.exists();
        if (had) shot.renameTo(backup);
        try {
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(shot)) {
                fos.write(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0});
            }
            shot.setLastModified(System.currentTimeMillis() + 600_000);
            PhoneTools.LocalImage img = PhoneTools.latestImage(ctx, "screenshot");
            assertNotNull(img);
            assertTrue(String.valueOf(img.uri), img.uri.toString().endsWith("assist_screenshot.png"));
            assertEquals("assist_screenshot.png", img.name);

            /* it is a screenshot: it must never be taken for a photo */
            PhoneTools.LocalImage photo = PhoneTools.latestImage(ctx, "photo");
            assertTrue(photo == null || !photo.uri.toString().endsWith("assist_screenshot.png"));
        } finally {
            shot.delete();
            if (had) backup.renameTo(shot);
            backup.delete();
        }
    }

    @Test
    public void showImageLatestPhotoNeverShowsAnOldPhotoRightAfterOpenCamera() {
        /* the camera is not really opened here (the intent is swallowed), but open_camera marks
           the moment: latest=photo waits for the picture and, when none appears, it says so
           instead of showing an older photo as the new one */
        Context quiet = new android.content.ContextWrapper(ctx) {
            @Override
            public void startActivity(android.content.Intent intent) { }
        };
        assertEquals("Camera opened", PhoneTools.execute(quiet, "open_camera", "{}"));
        String out = PhoneTools.execute(ctx, "show_image", "{\"latest\":\"photo\"}");
        assertFalse(out, out.startsWith("Image shown"));
    }

    @Test
    public void fileChooserIntentOpensTheSystemAppChooserWithReadGrant() {
        android.net.Uri uri = android.net.Uri.parse("content://com.mongoia.app.files/foo.txt");
        android.content.Intent chooser = MainActivity.fileChooserIntent(uri, "text/plain", "foo.txt");
        assertEquals(android.content.Intent.ACTION_CHOOSER, chooser.getAction());
        assertEquals("foo.txt", chooser.getStringExtra(android.content.Intent.EXTRA_TITLE));
        assertTrue((chooser.getFlags() & android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        android.content.Intent view = chooser.getParcelableExtra(android.content.Intent.EXTRA_INTENT);
        assertNotNull(view);
        assertEquals(android.content.Intent.ACTION_VIEW, view.getAction());
        assertEquals(uri, view.getData());
        assertEquals("text/plain", view.getType());
        assertTrue((view.getFlags() & android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);

        /* an unknown type still opens the chooser, with the generic type */
        android.content.Intent any = MainActivity.fileChooserIntent(uri, "", "foo.bin");
        android.content.Intent anyView = any.getParcelableExtra(android.content.Intent.EXTRA_INTENT);
        assertNotNull(anyView);
        assertEquals("*/*", anyView.getType());
    }

    /* ------------------------------ Agent / Assistant toggles ------------------------------ */

    @Test
    public void agentOffHidesEveryToolAndRefusesToExecute() {
        android.content.SharedPreferences prefs =
                ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE);
        boolean oldAgent = prefs.getBoolean(PhoneTools.PREF_AGENT, true);
        boolean oldAssistant = prefs.getBoolean(PhoneTools.PREF_ASSISTANT, true);
        try {
            prefs.edit().putBoolean(PhoneTools.PREF_AGENT, true)
                    .putBoolean(PhoneTools.PREF_ASSISTANT, true).commit();
            assertTrue(PhoneTools.agentEnabled(ctx));
            PhoneTools.resetSession();

            /* with Agent off no tools travel, not even search_tool; Assistant is forced off too */
            prefs.edit().putBoolean(PhoneTools.PREF_AGENT, false)
                    .putBoolean(PhoneTools.PREF_ASSISTANT, true).commit();
            assertFalse(PhoneTools.agentEnabled(ctx));
            assertFalse(PhoneTools.assistantEnabled(ctx));
            assertEquals(0, PhoneTools.toolsForRequest(ctx).length());
            assertTrue(PhoneTools.execute(ctx, "search_tool", "{\"query\":\"volume\"}")
                    .contains("disabled"));
            assertTrue(PhoneTools.execute(ctx, "set_volume", "{\"level\":50}")
                    .contains("disabled"));
        } finally {
            prefs.edit().putBoolean(PhoneTools.PREF_AGENT, oldAgent)
                    .putBoolean(PhoneTools.PREF_ASSISTANT, oldAssistant).commit();
            PhoneTools.resetSession();
        }
    }

    @Test
    public void assistantOffSilentlyHidesThePermissionTools() {
        android.content.SharedPreferences prefs =
                ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE);
        boolean oldAgent = prefs.getBoolean(PhoneTools.PREF_AGENT, true);
        boolean oldAssistant = prefs.getBoolean(PhoneTools.PREF_ASSISTANT, true);
        try {
            prefs.edit().putBoolean(PhoneTools.PREF_AGENT, true)
                    .putBoolean(PhoneTools.PREF_ASSISTANT, false).commit();
            assertFalse(PhoneTools.assistantEnabled(ctx));
            PhoneTools.resetSession();

            /* an accessibility-only tool is not found at all: no "not available" / "enable it" note */
            String none = PhoneTools.execute(ctx, "search_tool", "{\"query\":\"xy\"}");
            assertTrue(none, none.startsWith("No tools found"));
            assertFalse(none, none.contains("DISABLED"));
            assertFalse(none, none.contains("NOT available"));
            String other = PhoneTools.execute(ctx, "search_tool", "{\"query\":\"tap_text\"}");
            assertFalse(other, other.contains("tap_text("));
            assertFalse(other, other.contains("NOTE: related tools"));

            /* and calling it directly is refused without mentioning permissions */
            String refused = PhoneTools.execute(ctx, "tap_xy", "{\"x\":10,\"y\":10}");
            assertTrue(refused, refused.contains("not available"));
            assertFalse(refused, refused.contains("DISABLED"));

            /* a plain tool still works (notifications are hidden, volume is offered) */
            String plain = PhoneTools.execute(ctx, "search_tool", "{\"query\":\"volume\"}");
            assertTrue(plain, plain.contains("set_volume"));
            assertFalse(plain, plain.contains("read_notifications"));

            /* brightness needs Assistant too, even though its Android permission is separate */
            String bright = PhoneTools.execute(ctx, "search_tool", "{\"query\":\"brightness\"}");
            assertFalse(bright, bright.contains("set_brightness"));

            /* once loaded, the assistant tools do not travel in toolsForRequest either */
            PhoneTools.execute(ctx, "search_tool", "{\"query\":\"volume\"}");
            JSONArray tools = PhoneTools.toolsForRequest(ctx);
            assertTrue(hasTool(tools, "set_volume"));
            assertFalse(hasTool(tools, "tap_xy"));
        } finally {
            prefs.edit().putBoolean(PhoneTools.PREF_AGENT, oldAgent)
                    .putBoolean(PhoneTools.PREF_ASSISTANT, oldAssistant).commit();
            PhoneTools.resetSession();
        }
    }
}
