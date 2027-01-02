package com.mongoia.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The friendly one-line description of a tool call shown in the chat (ToolChat). */
@RunWith(AndroidJUnit4.class)
public class ToolChatTest {

    private Context ctx;

    @Before
    public void setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    @Test
    public void searchToolIsNotShown() {
        assertNull(ToolChat.describe(ctx, "search_tool", "{\"query\":\"volume\"}"));
        assertNull(ToolChat.describe(ctx, "search_tool", ""));
        assertNull(ToolChat.describe(ctx, null, "{}"));
    }

    @Test
    public void unknownToolFallsBackToSomething() {
        String line = ToolChat.describe(ctx, "this_tool_does_not_exist", "{}");
        assertNotNull(line);
        assertFalse(line.trim().isEmpty());
    }

    @Test
    public void brokenArgumentsDoNotCrash() {
        String line = ToolChat.describe(ctx, "open_app", "not json at all");
        assertNotNull(line);
        String empty = ToolChat.describe(ctx, "open_app", "");
        assertNotNull(empty);
    }

    @Test
    public void openAppShowsTheAppName() {
        String line = ToolChat.describe(ctx, "open_app", "{\"app\":\"Calculadora\"}");
        assertNotNull(line);
        assertTrue(line, line.contains("Calculadora"));
    }

    @Test
    public void openAppTextsAreCutAtFortyCharacters() {
        String longName = "x".repeat(50);
        String line = ToolChat.describe(ctx, "open_app", "{\"app\":\"" + longName + "\"}");
        assertTrue(line, line.contains("x".repeat(40) + "…"));
        assertFalse(line.contains(longName));
    }

    @Test
    public void volumeAndBrightnessShowThePercentage() {
        assertTrue(ToolChat.describe(ctx, "set_volume", "{\"level\":50}").contains("50%"));
        assertTrue(ToolChat.describe(ctx, "set_brightness", "{\"level\":70}").contains("70%"));
    }

    @Test
    public void alarmShowsTheTime() {
        String line = ToolChat.describe(ctx, "set_alarm", "{\"hour\":7,\"minutes\":5}");
        assertTrue(line, line.contains("07:05"));
    }

    @Test
    public void timerShowsTheDuration() {
        assertTrue(ToolChat.describe(ctx, "set_timer", "{\"seconds\":300}").contains("5 min"));
        /* up to 90 s the duration stays in seconds, longer ones get minutes too */
        assertTrue(ToolChat.describe(ctx, "set_timer", "{\"seconds\":90}").contains("90 s"));
        assertTrue(ToolChat.describe(ctx, "set_timer", "{\"seconds\":91}").contains("1 min 31 s"));
        assertTrue(ToolChat.describe(ctx, "set_timer", "{\"seconds\":30}").contains("30 s"));
    }

    @Test
    public void tapTextShowsTheText() {
        String line = ToolChat.describe(ctx, "tap_text", "{\"text\":\"Enviar\"}");
        assertTrue(line, line.contains("Enviar"));
    }

    @Test
    public void flashlightFollowsTheOnFlag() {
        String on = ToolChat.describe(ctx, "toggle_flashlight", "{\"on\":true}");
        String off = ToolChat.describe(ctx, "toggle_flashlight", "{\"on\":false}");
        assertNotNull(on);
        assertNotNull(off);
        assertFalse("on and off must read differently", on.equals(off));
    }

    @Test
    public void accessibilityActionsDifferPerAction() {
        String back = ToolChat.describe(ctx, "accessibility_action", "{\"action\":\"back\"}");
        String home = ToolChat.describe(ctx, "accessibility_action", "{\"action\":\"home\"}");
        assertNotNull(back);
        assertNotNull(home);
        assertFalse(back.equals(home));
        String unknown = ToolChat.describe(ctx, "accessibility_action", "{\"action\":\"whatever\"}");
        assertNotNull(unknown);
    }

    @Test
    public void keysDifferPerKey() {
        String enter = ToolChat.describe(ctx, "press_key", "{\"key\":\"enter\"}");
        String del = ToolChat.describe(ctx, "press_key", "{\"key\":\"delete\"}");
        assertNotNull(enter);
        assertNotNull(del);
        assertFalse(enter.equals(del));
    }

    @Test
    public void appBackgroundDiffersOnClose() {
        String bg = ToolChat.describe(ctx, "app_background", "{\"close\":false}");
        String close = ToolChat.describe(ctx, "app_background", "{\"close\":true}");
        assertNotNull(bg);
        assertNotNull(close);
        assertFalse(bg.equals(close));
    }

    @Test
    public void askUserShowsTheQuestion() {
        String line = ToolChat.describe(ctx, "ask_user", "{\"question\":\"Quina hora vols?\"}");
        assertNotNull(line);
        assertTrue(line, line.contains("Quina hora vols?"));
        String plain = ToolChat.describe(ctx, "ask_user", "{}");
        assertNotNull(plain);
        assertFalse(plain.trim().isEmpty());
    }

    @Test
    public void todoToolsDifferFromEachOther() {
        String set = ToolChat.describe(ctx, "set_todo_list", "{\"tasks\":[\"A\"]}");
        String update = ToolChat.describe(ctx, "update_todo_list", "{\"done\":[1]}");
        assertNotNull(set);
        assertNotNull(update);
        assertFalse(set.equals(update));
    }

    @Test
    public void everyCatalogToolHasALine() {
        /* any tool the model can call must produce a chat line (or null for search_tool) */
        String[] tools = {
                "list_apps", "find_app", "open_url", "dial_number", "send_sms", "navigate_to",
                "set_timer", "set_alarm", "set_volume", "set_brightness", "toggle_flashlight",
                "open_settings", "media_control", "open_camera", "analyze_image",
                "get_device_status", "get_accessibility_status", "accessibility_action",
                "inspect_screen", "tap_text", "tap_xy", "type_text", "press_key",
                "read_notifications", "clear_notifications", "app_background",
                "app_foreground", "web_search",
                "web_fetch", "show_image", "list_sessions", "read_session", "search_sessions",
                "delete_session", "ask_user", "show_formula", "write_file", "read_file",
                "append_file", "trunc_file", "remove_file", "list_files", "show_file",
                "set_todo_list", "update_todo_list", "open_app",
                "cast_list", "cast_connect", "cast_disconnect", "cast_play", "cast_control",
                "cast_status"
        };
        for (String t : tools) {
            String line = ToolChat.describe(ctx, t, "{}");
            assertNotNull("no line for " + t, line);
            assertFalse("empty line for " + t, line.trim().isEmpty());
        }
    }
}
