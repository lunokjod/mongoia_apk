package com.mongoia.app;

import static org.junit.Assert.assertEquals;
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
        assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, rec.started.get(0).getAction());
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
}
