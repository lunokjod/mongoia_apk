package com.mongoia.app;

import android.content.Context;

import org.json.JSONObject;

/**
 * One short line for the chat log describing what the assistant is doing, in words a
 * non-technical user understands ("Obrir Calculadora" instead of "open_app {app: Calculadora}").
 * Calls to search_tool are not an action of the assistant: they return null (not shown).
 */
public final class ToolChat {

    private static final int MAX_TEXT = 40;

    private ToolChat() {}

    /** Friendly line for the chat, or null when the call must not be shown. */
    public static String describe(Context ctx, String name, String arguments) {
        if (name == null || "search_tool".equals(name)) return null;
        JSONObject a;
        try {
            a = (arguments == null || arguments.trim().isEmpty())
                    ? new JSONObject() : new JSONObject(arguments);
        } catch (Exception e) {
            a = new JSONObject();
        }

        switch (name) {
            case "open_app":
                return ctx.getString(R.string.tc_open_app, appLabel(ctx, a.optString("app")));
            case "list_apps": {
                String q = a.optString("query", "").trim();
                return q.isEmpty() ? ctx.getString(R.string.tc_list_apps)
                        : ctx.getString(R.string.tc_list_apps_query, cut(q));
            }
            case "find_app":
                return ctx.getString(R.string.tc_find_app, cut(a.optString("name")));
            case "open_url":
                return ctx.getString(R.string.tc_open_url);
            case "dial_number":
                return ctx.getString(R.string.tc_dial, a.optString("number"));
            case "send_sms":
                return ctx.getString(R.string.tc_sms, a.optString("number"));
            case "navigate_to":
                return ctx.getString(R.string.tc_navigate, cut(a.optString("destination")));
            case "set_timer":
                return ctx.getString(R.string.tc_timer, duration(a.optInt("seconds", 0)));
            case "set_alarm":
                return ctx.getString(R.string.tc_alarm,
                        String.format(java.util.Locale.US, "%02d:%02d",
                                a.optInt("hour", 0), a.optInt("minutes", 0)));
            case "set_volume":
                return ctx.getString(R.string.tc_volume, a.optInt("level", 0));
            case "set_brightness":
                return ctx.getString(R.string.tc_brightness, a.optInt("level", 0));
            case "toggle_flashlight":
                return ctx.getString(a.optBoolean("on", true)
                        ? R.string.tc_flashlight_on : R.string.tc_flashlight_off);
            case "open_settings":
                return ctx.getString(R.string.tc_settings);
            case "media_control":
                switch (a.optString("action", "")) {
                    case "next": return ctx.getString(R.string.tc_media_next);
                    case "previous": return ctx.getString(R.string.tc_media_previous);
                    case "stop": return ctx.getString(R.string.tc_media_stop);
                    default: return ctx.getString(R.string.tc_media_play_pause);
                }
            case "cast_list":
                return ctx.getString(R.string.tc_cast_list);
            case "cast_connect":
                return ctx.getString(R.string.tc_cast_connect, cut(a.optString("device")));
            case "cast_disconnect":
                return ctx.getString(R.string.tc_cast_disconnect);
            case "cast_play":
                return ctx.getString(R.string.tc_cast_play, cut(a.optString("title", a.optString("url"))));
            case "cast_control":
                return ctx.getString(R.string.tc_cast_control, castAction(ctx, a.optString("action", "")));
            case "cast_status":
                return ctx.getString(R.string.tc_cast_status);
            case "open_camera":
                return ctx.getString(R.string.tc_camera);
            case "analyze_image":
                return ctx.getString(R.string.tc_analyze_image);
            case "get_device_status":
                return ctx.getString(R.string.tc_device_status);
            case "get_accessibility_status":
                return ctx.getString(R.string.tc_access_status);
            case "accessibility_action":
                return accessibility(ctx, a.optString("action", ""));
            case "inspect_screen":
                return ctx.getString(R.string.tc_inspect_screen);
            case "tap_text":
                return ctx.getString(R.string.tc_tap_text, cut(a.optString("text")));
            case "tap_xy":
                return ctx.getString(R.string.tc_tap_screen);
            case "type_text":
                return ctx.getString(R.string.tc_type_text, cut(a.optString("text")));
            case "press_key":
                return ctx.getString(R.string.tc_press_key, key(ctx, a.optString("key", "")));
            case "read_notifications":
                return ctx.getString(R.string.tc_read_notifications);
            case "clear_notifications":
                return ctx.getString(R.string.tc_clear_notifications);
            case "app_background":
                return ctx.getString(a.optBoolean("close", false)
                        ? R.string.tc_app_close : R.string.tc_app_background);
            case "app_foreground":
                return ctx.getString(R.string.tc_app_foreground);
            case "web_search":
                return ctx.getString(R.string.tc_web_search, cut(a.optString("query")));
            case "web_fetch":
                return ctx.getString(R.string.tc_web_fetch);
            case "show_image":
                return ctx.getString(R.string.tc_show_image);
            case "show_formula":
                return ctx.getString(R.string.tc_show_formula);
            case "write_file":
                return ctx.getString(R.string.tc_write_file);
            case "read_file":
                return ctx.getString(R.string.tc_read_file);
            case "append_file":
                return ctx.getString(R.string.tc_append_file);
            case "trunc_file":
                return ctx.getString(R.string.tc_trunc_file);
            case "remove_file":
                return ctx.getString(R.string.tc_remove_file);
            case "list_files":
                return ctx.getString(R.string.tc_list_files);
            case "show_file":
                return ctx.getString(R.string.tc_show_file);
            case "list_sessions":
                return ctx.getString(R.string.tc_list_sessions);
            case "read_session":
                return ctx.getString(R.string.tc_read_session);
            case "search_sessions":
                return ctx.getString(R.string.tc_search_sessions, cut(a.optString("query")));
            case "delete_session":
                return ctx.getString(R.string.tc_delete_session);
            case "set_todo_list":
                return ctx.getString(R.string.tc_set_todo_list);
            case "update_todo_list":
                return ctx.getString(R.string.tc_update_todo_list);
            case "ask_user": {
                String q = cut(a.optString("question"));
                return q.isEmpty() ? ctx.getString(R.string.tc_ask_user)
                        : ctx.getString(R.string.tc_ask_user_q, q);
            }
            case "list_skills":
                return ctx.getString(R.string.tc_list_skills);
            case "load_skill":
                return ctx.getString(R.string.tc_load_skill, appLabel(ctx, a.optString("skill")));
            default:
                return ctx.getString(R.string.tc_other);
        }
    }

    private static String accessibility(Context ctx, String action) {
        switch (action) {
            case "back": return ctx.getString(R.string.tc_a11y_back);
            case "home": return ctx.getString(R.string.tc_a11y_home);
            case "recents": return ctx.getString(R.string.tc_a11y_recents);
            case "notifications": return ctx.getString(R.string.tc_a11y_notifications);
            case "quick_settings": return ctx.getString(R.string.tc_a11y_quick_settings);
            case "lock_screen": return ctx.getString(R.string.tc_a11y_lock);
            case "screenshot": return ctx.getString(R.string.tc_a11y_screenshot);
            case "power_dialog": return ctx.getString(R.string.tc_a11y_power);
            case "split_screen": return ctx.getString(R.string.tc_a11y_split);
            default: return ctx.getString(R.string.tc_other);
        }
    }

    private static String castAction(Context ctx, String action) {
        switch (action == null ? "" : action.toLowerCase(java.util.Locale.ROOT)) {
            case "play": case "resume": return ctx.getString(R.string.tc_cast_action_play);
            case "pause": return ctx.getString(R.string.tc_cast_action_pause);
            case "stop": return ctx.getString(R.string.tc_cast_action_stop);
            case "mute": return ctx.getString(R.string.tc_cast_action_mute);
            case "unmute": return ctx.getString(R.string.tc_cast_action_unmute);
            case "seek": return ctx.getString(R.string.tc_cast_action_seek);
            case "volume": return ctx.getString(R.string.tc_cast_action_volume);
            default: return ctx.getString(R.string.tc_other);
        }
    }

    private static String key(Context ctx, String key) {
        switch (key) {
            case "enter": return ctx.getString(R.string.tc_key_enter);
            case "search": return ctx.getString(R.string.tc_key_search);
            case "delete": return ctx.getString(R.string.tc_key_delete);
            case "back": return ctx.getString(R.string.tc_a11y_back);
            case "home": return ctx.getString(R.string.tc_a11y_home);
            case "recents": return ctx.getString(R.string.tc_a11y_recents);
            default: return ctx.getString(R.string.tc_other);
        }
    }

    /* "5 min" / "30 s" for the timer */
    private static String duration(int seconds) {
        if (seconds <= 0) return "0 s";
        if (seconds >= 60 && seconds % 60 == 0) return (seconds / 60) + " min";
        if (seconds > 90) return String.format(java.util.Locale.US, "%d min %d s",
                seconds / 60, seconds % 60);
        return seconds + " s";
    }

    /* the app may come as a package name: show the name the user sees in the launcher */
    private static String appLabel(Context ctx, String app) {
        if (app == null || app.isEmpty()) return "?";
        try {
            android.content.pm.ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(app, 0);
            CharSequence label = ai.loadLabel(ctx.getPackageManager());
            if (label != null && label.length() > 0) return label.toString();
        } catch (Exception ignored) {}
        return cut(app);
    }

    private static String cut(String value) {
        if (value == null) return "";
        String v = value.replaceAll("\\s+", " ").trim();
        return v.length() > MAX_TEXT ? v.substring(0, MAX_TEXT) + "…" : v;
    }
}
