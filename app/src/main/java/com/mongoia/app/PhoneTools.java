package com.mongoia.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.Notification;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Path;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Phone-control tool catalog.
 * Only search_tool is exposed at first; when the model calls it, the tools matching
 * the query are marked as loaded and become part of the "tools" parameter of the
 * following requests.
 */
public final class PhoneTools {

    private static final String SEARCH_TOOL_NAME = "search_tool";
    private static final int MAX_SEARCH_RESULTS = 5;

    /* tool requirements: if the option is not enabled, the tool is not exposed to the model */
    private static final int REQ_NONE = 0;
    private static final int REQ_A11Y = 1;
    private static final int REQ_NOTIF = 2;

    private interface Handler {
        String run(Context ctx, JSONObject args) throws Exception;
    }

    private static final class Tool {
        final String name;
        final String description;
        final String tags;
        final JSONObject parameters;
        final int requirement;
        final Handler handler;

        Tool(String name, String description, String tags, String parametersJson,
             int requirement, Handler handler) {
            this.name = name;
            this.description = description;
            this.tags = tags;
            try {
                this.parameters = new JSONObject(parametersJson);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            this.requirement = requirement;
            this.handler = handler;
        }

        Tool(String name, String description, String tags, String parametersJson, Handler handler) {
            this(name, description, tags, parametersJson, REQ_NONE, handler);
        }
    }

    private static final List<Tool> CATALOG = new ArrayList<>();
    private static final Map<String, Tool> BY_NAME = new HashMap<>();
    private static final Set<String> LOADED = new HashSet<>();

    private PhoneTools() {}

    static {
        add(new Tool("open_app",
                "Open an application installed on the phone by its name or package. The result says "
                        + "whether the app is controllable by you or PROTECTED (then you can only launch "
                        + "it: its screen, notifications and content cannot be read and it cannot be "
                        + "tapped or typed into).",
                "obrir app aplicacio programa llançar iniciar launch open start",
                """
                {"type":"object","properties":{"app":{"type":"string","description":"App name as the user calls it (e.g. 'WhatsApp', 'Camera', 'Settings') or its package name."}},"required":["app"]}
                """,
                PhoneTools::openApp));

        add(new Tool("list_apps",
                "List the applications installed on the phone, optionally filtered by name or type "
                        + "(e.g. browsers). Apps marked [protected] can only be launched: you cannot "
                        + "read their screen or notifications nor interact with them.",
                "llistar llistar apps aplicacions instal·lades instalades aplicaciones navegadors navegadores browsers chrome firefox quines apps hi ha installed list",
                """
                {"type":"object","properties":{"query":{"type":"string","description":"Optional filter: part of an app name, or a type like 'navegadors'/'browsers'."}}}
                """,
                PhoneTools::listApps));

        add(new Tool("open_url",
                "Open a web page in the default browser.",
                "url web pagina pàgina navegador browser internet obrir link enllac",
                """
                {"type":"object","properties":{"url":{"type":"string","description":"Full URL or domain, e.g. 'google.com'."}},"required":["url"]}
                """,
                PhoneTools::openUrl));

        add(new Tool("dial_number",
                "Open the phone dialer with a number ready to call (the user only has to press the call button).",
                "trucar telefon telèfon phone call dial numero número marcar",
                """
                {"type":"object","properties":{"number":{"type":"string","description":"Phone number to dial, digits only or with + prefix."}},"required":["number"]}
                """,
                PhoneTools::dialNumber));

        add(new Tool("send_sms",
                "Open the messaging app with a draft SMS to a number (the user only has to press send).",
                "sms missatge message texte texto whatsapp enviar escriure",
                """
                {"type":"object","properties":{"number":{"type":"string","description":"Recipient phone number."},"text":{"type":"string","description":"Text of the message."}},"required":["number","text"]}
                """,
                PhoneTools::sendSms));

        add(new Tool("navigate_to",
                "Open the maps app showing a route/location for an address or place name.",
                "mapa maps navegar navegacio navegación navegation ubicacio ubicación location direccio direcció adreca adreça ruta",
                """
                {"type":"object","properties":{"destination":{"type":"string","description":"Address or place name to show/navigate to."}},"required":["destination"]}
                """,
                PhoneTools::navigateTo));

        add(new Tool("set_timer",
                "Start a countdown timer.",
                "temporitzador temporizador timer compte enrere cronometre cuenta atrás compte à rebours",
                """
                {"type":"object","properties":{"seconds":{"type":"integer","description":"Duration of the timer in seconds."},"label":{"type":"string","description":"Optional label for the timer."}},"required":["seconds"]}
                """,
                PhoneTools::setTimer));

        add(new Tool("set_alarm",
                "Set an alarm for a given hour and minute.",
                "alarma alarm despertador despertar wecker alarma",
                """
                {"type":"object","properties":{"hour":{"type":"integer","description":"Hour in 24h format (0-23)."},"minutes":{"type":"integer","description":"Minutes (0-59)."},"label":{"type":"string","description":"Optional label for the alarm."}},"required":["hour","minutes"]}
                """,
                PhoneTools::setAlarm));

        add(new Tool("set_volume",
                "Change the volume of a sound stream to a percentage.",
                "volum volumen volume sonido so sound audio pujar baixar silenci mute",
                """
                {"type":"object","properties":{"level":{"type":"integer","description":"Volume percentage from 0 to 100."},"stream":{"type":"string","enum":["music","ring","alarm","notification","call"],"description":"Which sound stream to change. Default: music."}},"required":["level"]}
                """,
                PhoneTools::setVolume));

        add(new Tool("set_brightness",
                "Change the screen brightness to a percentage.",
                "brillantor brillo brightness pantalla screen display llum luz",
                """
                {"type":"object","properties":{"level":{"type":"integer","description":"Brightness percentage from 0 to 100."}},"required":["level"]}
                """,
                PhoneTools::setBrightness));

        add(new Tool("toggle_flashlight",
                "Turn the phone flashlight/torch on or off.",
                "llanterna linterna lanterna foco torch flashlight light llum luz",
                """
                {"type":"object","properties":{"on":{"type":"boolean","description":"True to turn the flashlight on, false to turn it off."}},"required":["on"]}
                """,
                PhoneTools::toggleFlashlight));

        add(new Tool("open_settings",
                "Open a specific Android settings screen.",
                "configuracio configuración settings ajustes ajusts wifi bluetooth pantalla display so sound audio bateria battery ubicacio location apps aplicacions almacenamiento emmagatzematge seguretat security data fecha accessibility accessibilitat airplane avio nfc about informacio",
                """
                {"type":"object","properties":{"page":{"type":"string","enum":["home","wifi","bluetooth","display","sound","battery","location","apps","storage","security","date","accessibility","airplane","data_usage","nfc","about"],"description":"Settings page to open."}},"required":["page"]}
                """,
                PhoneTools::openSettings));

        add(new Tool("media_control",
                "Control media playback (play/pause, next, previous, stop).",
                "musica música media reproductor play pause reproducir pausa canco cançó song next seguent següent previous anterior stop",
                """
                {"type":"object","properties":{"action":{"type":"string","enum":["play_pause","next","previous","stop"],"description":"Media action to perform."}},"required":["action"]}
                """,
                PhoneTools::mediaControl));

        add(new Tool("open_camera",
                "Open the camera app.",
                "camera càmera camara foto fotos fer una foto selfie",
                """
                {"type":"object","properties":{}}
                """,
                PhoneTools::openCamera));

        add(new Tool("analyze_image",
                "Understand an image using DeepSeek's vision model (deepseek-flash): describe it or answer a question "
                        + "about it. Provide the image as an http(s) URL, a local file path, or use the latest "
                        + "screenshot / photo on the phone when no url or path is given.",
                "imatge imagen image imatges fotos foto foto captura captura pantalla screenshot pantalla screen analitzar analizar analisa vision visio veure mirar descriure descriure imatge llegir texte text imatge ocr que hi ha",
                """
                {"type":"object","properties":{"prompt":{"type":"string","description":"Question or instruction about the image (e.g. 'What is in this image?' or 'Read the text on the screen')."},"url":{"type":"string","description":"http(s) URL of the image."},"path":{"type":"string","description":"Local file path or content:// URI of the image."},"latest":{"type":"string","enum":["screenshot","photo","any"],"description":"Use the latest screenshot, photo or any image on the phone when no url/path is given."},"detail":{"type":"string","enum":["auto","low","high","original"],"description":"Image detail level (default auto)."}},"required":["prompt"]}
                """,
                PhoneTools::analyzeImage));

        add(new Tool("get_device_status",
                "Get the phone status: battery, charging, volume levels, ringer mode, brightness, accessibility/notification access and device model.",
                "estat status estat bateria battery carga volum sono so ringer info informacio dispositiu device modelo model",
                """
                {"type":"object","properties":{}}
                """,
                PhoneTools::getDeviceStatus));

        add(new Tool("get_accessibility_status",
                "Check which phone-control options are enabled or disabled on this device: accessibility service, notification access and modify-settings permission, and how to enable each one.",
                "accessibilitat accesibilidad accessibility estat status permisos permisos notificacions notifications acces access accessos control opcions opciones options habilitar activar deshabilitat deshabilitado",
                """
                {"type":"object","properties":{}}
                """,
                PhoneTools::getAccessibilityStatus));

        add(new Tool("accessibility_action",
                "Perform a global phone action using the accessibility service: back, home, recents, notifications (open notification shade), quick_settings, lock_screen, screenshot, power_dialog, split_screen.",
                "accessibilitat accesibilidad accessibility enrere atras back inici home recent recents notificacions notificaciones notifications panell quick settings configuracio rapida bloquejar lock screenshot captura pantalla split pantalla",
                """
                {"type":"object","properties":{"action":{"type":"string","enum":["back","home","recents","notifications","quick_settings","lock_screen","screenshot","power_dialog","split_screen"],"description":"Global action to perform."}},"required":["action"]}
                """,
                REQ_A11Y, PhoneTools::accessibilityAction));

        add(new Tool("inspect_screen",
                "Read the current screen: list the visible texts, buttons and elements of the active app window, indicating if they are clickable/editable and their center coordinates.",
                "inspeccionar inspect pantalla screen llegir llegir pantalla text textos botons buttons elements finestra finestra actual ui contingut pantalla",
                """
                {"type":"object","properties":{}}
                """,
                REQ_A11Y, PhoneTools::inspectScreen));

        add(new Tool("tap_text",
                "Tap/click a visible element on the current screen matching the given text (button, link, option, text field...).",
                "tocar clicar click tap text text boto boton opcio enllac link premer pulsar seleccionar",
                """
                {"type":"object","properties":{"text":{"type":"string","description":"Text or content description of the element to tap."}},"required":["text"]}
                """,
                REQ_A11Y, PhoneTools::tapText));

        add(new Tool("tap_xy",
                "Tap the screen at the given screen pixel coordinates (x, y).",
                "tocar tap click clicar coordenades xy punter pantalla",
                """
                {"type":"object","properties":{"x":{"type":"integer","description":"X coordinate in screen pixels."},"y":{"type":"integer","description":"Y coordinate in screen pixels."}},"required":["x","y"]}
                """,
                REQ_A11Y, PhoneTools::tapXy));

        add(new Tool("type_text",
                "Write text into a text field of the app that is currently on screen (WhatsApp, Notes, browser...). "
                        + "If several fields exist, pass `field` with the label/hint of the field to focus it first.",
                "escriure escribir escribir texto type text escriure text camp camp de text input teclear posar text enviar missatge escriure dins app",
                """
                {"type":"object","properties":{"text":{"type":"string","description":"Text to write into the field."},"field":{"type":"string","description":"Optional: label or hint of the text field to focus before writing."},"replace":{"type":"boolean","description":"If true, replaces existing text (default) instead of appending."}},"required":["text"]}
                """,
                REQ_A11Y, PhoneTools::typeText));

        add(new Tool("press_key",
                "Press a key on the current screen: enter (send/submit in the focused field), search, delete (remove last character), back, home, recents.",
                "premer pulsar enter enviar submit search buscar esborrar borrar delete back enrere home recents tecla",
                """
                {"type":"object","properties":{"key":{"type":"string","enum":["enter","search","delete","back","home","recents"],"description":"Key to press."}},"required":["key"]}
                """,
                REQ_A11Y, PhoneTools::pressKey));

        add(new Tool("read_notifications",
                "Read the phone's active notifications: app, title and text of each one.",
                "notificacions notificaciones notifications llegir llegir notificacions avisos alertes alertas",
                """
                {"type":"object","properties":{}}
                """,
                REQ_NOTIF, PhoneTools::readNotifications));

        add(new Tool("clear_notifications",
                "Dismiss/clear all active notifications.",
                "notificacions notificaciones notifications esborrar netejar eliminar clear dismiss treure",
                """
                {"type":"object","properties":{}}
                """,
                REQ_NOTIF, PhoneTools::clearNotifications));

        add(new Tool("app_background",
                "Send MongoIA itself to the background (like pressing Home) so the user can keep using the "
                        + "phone, or close it. The conversation and the assistant keep working either way.",
                "segon pla segonplano background minimitzar ocultar sortir tancar tanca close minimize app mongoia",
                """
                {"type":"object","properties":{"close":{"type":"boolean","description":"false (default) sends MongoIA to the background; true closes it."}}}
                """,
                PhoneTools::appBackground));

        add(new Tool("web_search",
                "Search the web (DeepSeek Search): returns ranked results with title, URL, site, "
                        + "date and a summary; optionally the page content.",
                "cercar buscar internet web cerca search google noticies news informacio actualitat "
                        + "investigar wikipedia qui quant quan on",
                """
                {"type":"object","properties":{"query":{"type":"string","description":"What to search for (supports operators like site: and quoted phrases)."},"count":{"type":"integer","description":"Number of results (1-10, default 5)."},"need_content":{"type":"boolean","description":"Also return the page content of each result (default false)."}},"required":["query"]}
                """,
                PhoneTools::webSearch));

        add(new Tool("web_fetch",
                "Fetch a web page and return its title and content as Markdown.",
                "llegir pagina web llegir url fetch obrir enllac contingut article wiki noticia",
                """
                {"type":"object","properties":{"url":{"type":"string","description":"HTTP or HTTPS URL of the page."}},"required":["url"]}
                """,
                PhoneTools::webFetch));

        add(new Tool("show_image",
                "Show an image to the user in the chat: a picture from the internet (url), a file on the "
                        + "phone (path / content:// URI) or the latest screenshot/photo. The thumbnail is "
                        + "displayed in the conversation and tapping it opens the full image in the phone's "
                        + "viewer. It does not analyse the image (use analyze_image for that).",
                "mostrar ensenyar imatge imatges foto fotos captura pantalla screenshot mostrar imatge show display image picture photo veure",
                """
                {"type":"object","properties":{"url":{"type":"string","description":"http(s) URL of the image."},"path":{"type":"string","description":"Local path or content:// URI of the image."},"latest":{"type":"string","enum":["screenshot","photo","any"],"description":"Instead of url/path: the latest screenshot or photo on the phone."},"caption":{"type":"string","description":"Optional text shown under the image."}}}
                """,
                PhoneTools::showImage));

        add(new Tool("list_sessions",
                "List the previous chat sessions kept on the phone: id, title (taken from the user's first "
                        + "message), date of the first and of the last message and number of turns, newest first.",
                "sessions sessio converses historial historics anteriors llistar llistar sessions recuperar reprendre chats list",
                """
                {"type":"object","properties":{"limit":{"type":"integer","description":"Maximum number of sessions to return (default 20)."}}}
                """,
                PhoneTools::listSessions));

        add(new Tool("read_session",
                "Read the transcript of a previous chat session. Reading a session also resumes it: the "
                        + "following messages go on in that session, so the user can continue that conversation.",
                "llegir sessio historial conversa anterior reprendre continuar transcripcio read resume transcript",
                """
                {"type":"object","properties":{"id":{"type":"string","description":"Session id (from list_sessions/search_sessions) or the date of its first message, e.g. 2027-01-01."}},"required":["id"]}
                """,
                PhoneTools::readSession));

        add(new Tool("delete_session",
                "Delete a previous chat session (it cannot be undone). Accepts the session id from "
                        + "list_sessions/search_sessions or the date of its first message.",
                "esborrar eliminar borrar suprimeix treure sessio conversa xat historial delete remove session chat",
                """
                {"type":"object","properties":{"id":{"type":"string","description":"Session id (from list_sessions/search_sessions) or the date of its first message, e.g. 2027-01-01."}},"required":["id"]}
                """,
                PhoneTools::deleteSession));

        add(new Tool("search_sessions",
                "Search text in the previous chat sessions (titles and messages) and return the matching "
                        + "sessions with a snippet of each hit.",
                "cercar buscar busca trobar cerca search historial sessions converses anteriors recordes",
                """
                {"type":"object","properties":{"query":{"type":"string","description":"Words to look for (case and accents are ignored)."},"limit":{"type":"integer","description":"Maximum number of sessions to return (default 5)."}},"required":["query"]}
                """,
                PhoneTools::searchSessions));
    }

    private static void add(Tool t) {
        CATALOG.add(t);
        BY_NAME.put(t.name, t);
    }

    /* ------------------------- API for DeepSeekClient ------------------------- */

    public static synchronized void resetSession() {
        LOADED.clear();
    }

    /** tools sent to the API: search_tool + the tools already loaded in this session. */
    public static synchronized JSONArray toolsForRequest(Context ctx) {
        JSONArray arr = new JSONArray();
        arr.put(searchToolDef());
        for (Tool t : CATALOG) {
            if (LOADED.contains(t.name) && requirementMet(ctx, t)) arr.put(toolDef(t));
        }
        return arr;
    }

    /* the app on screen, either from the active window or from the last window event */
    private static String foregroundPackage(MongoAccessibilityService svc) {
        try {
            AccessibilityNodeInfo root = svc.getRootInActiveWindow();
            if (root != null && root.getPackageName() != null) {
                return root.getPackageName().toString();
            }
        } catch (Exception ignored) {}
        return MongoAccessibilityService.foregroundPackage();
    }

    /* blocks any interaction/read when the app on screen is protected */
    private static String protectedScreenGuard(Context ctx, MongoAccessibilityService svc) {
        String pkg = foregroundPackage(svc);
        if (ProtectedApps.isProtected(ctx, pkg)) return ProtectedApps.blockedMessage(ctx, pkg);
        return null;
    }

    private static boolean requirementMet(Context ctx, Tool t) {
        switch (t.requirement) {
            case REQ_A11Y:
                return DeviceAccess.isAccessibilityEnabled(ctx);
            case REQ_NOTIF:
                return DeviceAccess.isNotificationAccessEnabled(ctx);
            default:
                return true;
        }
    }

    private static String requirementDisabledMessage(Tool t) {
        if (t.requirement == REQ_A11Y) return accessibilityDisabledMessage();
        if (t.requirement == REQ_NOTIF) return notificationsDisabledMessage();
        return "";
    }

    public static synchronized String execute(Context ctx, String name, String argumentsJson) {
        JSONObject args;
        try {
            args = (argumentsJson == null || argumentsJson.trim().isEmpty())
                    ? new JSONObject() : new JSONObject(argumentsJson);
        } catch (Exception e) {
            return "Error: invalid JSON arguments: " + argumentsJson;
        }

        if (SEARCH_TOOL_NAME.equals(name)) {
            return searchAndLoad(ctx, args.optString("query", ""));
        }

        Tool t = BY_NAME.get(name);
        if (t == null) return "Error: unknown tool: " + name;
        if (!requirementMet(ctx, t)) return requirementDisabledMessage(t);
        LOADED.add(name);
        try {
            return t.handler.run(ctx, args);
        } catch (Exception e) {
            return "Error running " + name + ": " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    /* ------------------------------- Definicions ------------------------------- */

    private static JSONObject searchToolDef() {
        String description = "Search the phone-control tool catalog to discover tools you can call. "
                + "The phone can be controlled: open apps and URLs, list installed apps (e.g. which browsers "
                + "are installed), dial numbers, send SMS, open maps, set timers and alarms, change volume "
                + "and brightness, toggle the flashlight, open settings pages (wifi, bluetooth, display, "
                + "sound...), control media playback, open the camera, read device status and, with the "
                + "accessibility service enabled, perform global actions (back, home, recents, notification "
                + "shade, quick settings, lock, screenshot), inspect the screen, tap by text, WRITE TEXT into "
                + "fields (type_text), press enter/search/delete, and read or "
                + "clear notifications. You can also check which control options are enabled or disabled "
                + "(accessibility, notification access) and how to enable them, consult the previous chat "
                + "sessions kept on the phone (list them, search text in them, read/resume one or delete one), and show "
                + "images to the user in the chat (show_image: URL, file or latest screenshot/photo), and search the "
                + "web or fetch a web page (web_search, web_fetch). "
                + "Call this tool first with a short "
                + "query describing the action; the matching tools are returned and become available for you to "
                + "call afterwards.";
        return def(SEARCH_TOOL_NAME, description,
                """
                {"type":"object","properties":{"query":{"type":"string","description":"Short keywords describing what the user wants to do on the phone (e.g. 'obrir app', 'alarma', 'llanterna', 'volum', 'wifi')."}},"required":["query"]}
                """);
    }

    private static JSONObject toolDef(Tool t) {
        return def(t.name, t.description, t.parameters.toString());
    }

    private static JSONObject def(String name, String description, String parametersJson) {
        try {
            JSONObject fn = new JSONObject();
            fn.put("name", name);
            fn.put("description", description);
            fn.put("parameters", new JSONObject(parametersJson));
            JSONObject t = new JSONObject();
            t.put("type", "function");
            t.put("function", fn);
            return t;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String catalogSummary() {
        return "apps/URLs, calls/SMS, maps, alarms/timers, volume, brightness, flashlight, "
                + "settings (wifi, bluetooth...), media, camera, device status, "
                + "accessibility (global actions, inspect screen, tap by text, type text), notifications, "
                + "previous chat sessions (list, read/resume, search and delete), images (show to the user, analyze), "
                + "web search and page fetching (web_search, web_fetch), and sending MongoIA itself to the "
                + "background (app_background)";
    }

    /* --------------------------------- Cerca --------------------------------- */

    private static String searchAndLoad(Context ctx, String query) {
        String q = norm(query);
        if (q.isEmpty()) {
            return "A query is required. Available categories: " + catalogSummary();
        }
        String[] tokens = q.split("[^a-z0-9]+");
        List<Tool> matches = new ArrayList<>();
        List<Integer> scores = new ArrayList<>();
        List<Tool> blocked = new ArrayList<>();
        for (Tool t : CATALOG) {
            int score = scoreTool(t, q, tokens);
            if (score <= 0) continue;
            if (requirementMet(ctx, t)) {
                matches.add(t);
                scores.add(score);
            } else {
                blocked.add(t);
            }
        }
        if (matches.isEmpty()) {
            if (!blocked.isEmpty()) {
                return "The related tools are NOT available because the required option is disabled. "
                        + requirementDisabledMessage(blocked.get(0))
                        + " They have not been loaded, so you cannot call them until the user enables it.";
            }
            return "No tools found for \"" + query + "\". Available categories: " + catalogSummary();
        }
        for (int i = 0; i < matches.size(); i++) {
            for (int j = i + 1; j < matches.size(); j++) {
                if (scores.get(j) > scores.get(i)) {
                    Collections.swap(matches, i, j);
                    Collections.swap(scores, i, j);
                }
            }
        }
        StringBuilder sb = new StringBuilder("Tools found and now available to call:\n");
        int n = Math.min(MAX_SEARCH_RESULTS, matches.size());
        for (int i = 0; i < n; i++) {
            Tool t = matches.get(i);
            LOADED.add(t.name);
            sb.append("- ").append(signature(t)).append(" — ").append(t.description).append("\n");
        }
        if (!blocked.isEmpty()) {
            sb.append("\nNOTE: related tools are NOT available because an option must be enabled first: ")
                    .append(requirementDisabledMessage(blocked.get(0)));
        }
        return sb.toString();
    }

    private static int scoreTool(Tool t, String q, String[] tokens) {
        String name = norm(t.name).replace('_', ' ');
        String tags = norm(t.tags);
        String desc = norm(t.description);
        int score = 0;
        for (String tok : tokens) {
            if (tok.length() < 2) continue;
            if (name.contains(tok)) score += 4;
            if (tags.contains(tok)) score += 3;
            if (desc.contains(tok)) score += 1;
        }
        if (q.length() >= 3 && (tags.contains(q) || name.contains(q))) score += 2;
        return score;
    }

    private static String signature(Tool t) {
        StringBuilder sb = new StringBuilder(t.name).append("(");
        JSONObject props = t.parameters.optJSONObject("properties");
        JSONArray required = t.parameters.optJSONArray("required");
        if (props != null) {
            Iterator<String> it = props.keys();
            boolean first = true;
            while (it.hasNext()) {
                String key = it.next();
                JSONObject p = props.optJSONObject(key);
                if (!first) sb.append(", ");
                first = false;
                sb.append(key).append(": ").append(p != null ? p.optString("type", "string") : "string");
                if (required == null || !requiredHas(required, key)) sb.append("?");
            }
        }
        return sb.append(")").toString();
    }

    private static boolean requiredHas(JSONArray required, String key) {
        for (int i = 0; i < required.length(); i++) {
            if (key.equals(required.optString(i))) return true;
        }
        return false;
    }

    private static String norm(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        return n.toLowerCase(Locale.ROOT).trim();
    }

    /* --------------------------------- Eines --------------------------------- */

    private static String start(Context ctx, Intent intent, String ok) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(intent);
            return ok;
        } catch (Exception e) {
            return "Error: could not open (" + e.getClass().getSimpleName() + ")";
        }
    }

    private static String openApp(Context ctx, JSONObject args) {
        String query = args.optString("app", "").trim();
        if (query.isEmpty()) return "Error: the app name is required.";
        PackageManager pm = ctx.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
        String q = norm(query);
        String bestPkg = null, bestLabel = null;
        int bestScore = 0;
        StringBuilder available = new StringBuilder();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : apps) {
            String pkg = ri.activityInfo.packageName;
            String label = String.valueOf(ri.loadLabel(pm));
            if (seen.add(pkg)) {
                if (available.length() > 0) available.append(", ");
                available.append(label);
            }
            String nl = norm(label);
            String np = norm(pkg);
            int score = 0;
            if (nl.equals(q) || np.equals(q)) score = 100;
            else if (nl.startsWith(q) || np.endsWith("." + q)) score = 80;
            else if (nl.contains(q)) score = 60;
            else if (q.contains(nl) && nl.length() >= 3) score = 50;
            else if (!q.contains(" ") && np.contains(q)) score = 40;
            else if (commonPrefix(nl, q) >= 5 && commonPrefix(nl, q) >= 0.6f * Math.min(nl.length(), q.length()))
                score = 45;
            if (score > bestScore) {
                bestScore = score;
                bestPkg = pkg;
                bestLabel = label;
            }
        }
        if (bestPkg == null) {
            if (q.contains("configuraci") || q.contains("settings") || q.contains("ajust")) {
                return start(ctx, new Intent(Settings.ACTION_SETTINGS), "Opened: Settings");
            }
            String list = available.length() > 500 ? available.substring(0, 500) + "..." : available.toString();
            return "No app named '" + query + "'. Available apps: " + list;
        }
        /* protected apps can still be opened: the protection only blocks reading them */
        Intent launch = pm.getLaunchIntentForPackage(bestPkg);
        if (launch == null) return "Could not open the app " + bestLabel;
        String ok = "App opened: " + bestLabel;
        if (ProtectedApps.isProtected(ctx, bestPkg)) {
            ok += " (" + bestPkg + ") — PROTECTED: you can only launch it. Its screen, its "
                    + "notifications and its content cannot be read, it cannot be captured and you "
                    + "cannot tap or type into it; do not try to inspect or control it. Tell the user "
                    + "that this app is protected.";
        } else {
            ok += " (" + bestPkg + ") — controllable: you can inspect its screen and interact with it.";
        }
        return start(ctx, launch, ok);
    }

    private static int commonPrefix(String a, String b) {
        int n = Math.min(a.length(), b.length());
        int i = 0;
        while (i < n && a.charAt(i) == b.charAt(i)) i++;
        return i;
    }

    private static final String[] BROWSER_HINTS = {
            "chrome", "firefox", "brave", "edge", "opera", "browser", "navegador", "internet",
            "duckduckgo", "vivaldi", "ecosia", "kiwi", "mull", "fennec", "bromite", "cromite", "yandex"
    };

    private static String listApps(Context ctx, JSONObject args) {
        String query = args.optString("query", "").trim();
        String q = norm(query);
        boolean browserFilter = q.contains("navegador") || q.contains("browser");
        PackageManager pm = ctx.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
        Set<String> seen = new HashSet<>();
        List<String> names = new ArrayList<>();
        for (ResolveInfo ri : apps) {
            String pkg = ri.activityInfo.packageName;
            if (!seen.add(pkg)) continue;
            /* protected apps are listed too: they can be launched, just not read */
            String label = String.valueOf(ri.loadLabel(pm));
            String nl = norm(label);
            String np = norm(pkg);
            if (browserFilter) {
                boolean isBrowser = false;
                for (String hint : BROWSER_HINTS) {
                    if (np.contains(hint) || nl.contains(hint)) {
                        isBrowser = true;
                        break;
                    }
                }
                if (!isBrowser) continue;
            } else if (!q.isEmpty() && !nl.contains(q) && !np.contains(q)) {
                continue;
            }
            names.add(label + " (" + pkg + ")" + (ProtectedApps.isProtected(ctx, pkg) ? " [protected]" : ""));
        }
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        if (names.isEmpty()) {
            return query.isEmpty() ? "No apps found." : "No app matches '" + query + "'.";
        }
        StringBuilder sb = new StringBuilder("Apps found (").append(names.size()).append("): ");
        int limit = Math.min(names.size(), 60);
        for (int i = 0; i < limit; i++) {
            if (i > 0) sb.append(", ");
            sb.append(names.get(i));
        }
        return sb.toString();
    }

    private static String openUrl(Context ctx, JSONObject args) {
        String url = args.optString("url", "").trim();
        if (url.isEmpty()) return "Error: a URL is required.";
        if (!url.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) url = "https://" + url;
        return start(ctx, new Intent(Intent.ACTION_VIEW, Uri.parse(url)), "URL opened: " + url);
    }

    private static String dialNumber(Context ctx, JSONObject args) {
        String number = args.optString("number", "").trim();
        if (number.isEmpty()) return "Error: a phone number is required.";
        return start(ctx,
                new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))),
                "Dialer opened with number " + number + " (the user only has to press call)");
    }

    private static String sendSms(Context ctx, JSONObject args) {
        String number = args.optString("number", "").trim();
        if (number.isEmpty()) return "Error: a phone number is required.";
        String text = args.optString("text", "");
        Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)));
        i.putExtra("sms_body", text);
        return start(ctx, i, "Message drafted for " + number + " (the user has to press send)");
    }

    private static String navigateTo(Context ctx, JSONObject args) {
        String dest = args.optString("destination", "").trim();
        if (dest.isEmpty()) return "Error: a place or address is required.";
        return start(ctx,
                new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(dest))),
                "Map opened: " + dest);
    }

    private static String setTimer(Context ctx, JSONObject args) {
        int seconds = args.optInt("seconds", 0);
        if (seconds <= 0) return "Error: a positive duration in seconds is required.";
        Intent i = new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        String label = args.optString("label", "");
        if (!label.isEmpty()) i.putExtra(AlarmClock.EXTRA_MESSAGE, label);
        return start(ctx, i, "Timer started: " + seconds + " seconds");
    }

    private static String setAlarm(Context ctx, JSONObject args) {
        int hour = args.optInt("hour", -1);
        int minutes = args.optInt("minutes", 0);
        if (hour < 0 || hour > 23 || minutes < 0 || minutes > 59) {
            return "Error: invalid hour or minutes.";
        }
        Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, minutes)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        String label = args.optString("label", "");
        if (!label.isEmpty()) i.putExtra(AlarmClock.EXTRA_MESSAGE, label);
        return start(ctx, i, String.format(Locale.US, "Alarm set for %02d:%02d", hour, minutes));
    }

    private static String setVolume(Context ctx, JSONObject args) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return "Error: audio service not available.";
        String streamName = args.optString("stream", "music").toLowerCase(Locale.ROOT);
        int streamId;
        switch (streamName) {
            case "ring":
            case "ringtone":
                streamId = AudioManager.STREAM_RING;
                break;
            case "alarm":
                streamId = AudioManager.STREAM_ALARM;
                break;
            case "notification":
                streamId = AudioManager.STREAM_NOTIFICATION;
                break;
            case "call":
            case "voice":
                streamId = AudioManager.STREAM_VOICE_CALL;
                break;
            default:
                streamId = AudioManager.STREAM_MUSIC;
                streamName = "music";
                break;
        }
        int level = Math.max(0, Math.min(100, args.optInt("level", 0)));
        int max = am.getStreamMaxVolume(streamId);
        int index = Math.round(max * level / 100f);
        try {
            am.setStreamVolume(streamId, index, 0);
        } catch (SecurityException e) {
            return "Error: no permission to change the volume.";
        }
        return "Volume (" + streamName + ") al " + level + "%";
    }

    private static String setBrightness(Context ctx, JSONObject args) {
        if (!Settings.System.canWrite(ctx)) {
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        Uri.parse("package:" + ctx.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            } catch (Exception ignored) {}
            return "No permission to modify system settings; I opened the screen to grant it. "
                    + "Ask the user to allow modifying system settings and try again.";
        }
        int level = Math.max(0, Math.min(100, args.optInt("level", 50)));
        int value = Math.round(level * 255 / 100f);
        try {
            Settings.System.putInt(ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, value);
        } catch (Exception e) {
            return "Error: could not change the brightness (" + e.getClass().getSimpleName() + ")";
        }
        return "Brightness set to " + level + "%";
    }

    private static String toggleFlashlight(Context ctx, JSONObject args) throws Exception {
        boolean on = args.optBoolean("on", false);
        CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
        if (cm == null) return "Error: camera not available.";
        String cameraId = null;
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            Boolean hasFlash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
            if (hasFlash != null && hasFlash
                    && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                cameraId = id;
                break;
            }
        }
        if (cameraId == null) return "This device has no flashlight.";
        cm.setTorchMode(cameraId, on);
        return on ? "Flashlight on" : "Flashlight off";
    }

    private static String openSettings(Context ctx, JSONObject args) {
        String page = norm(args.optString("page", "home")).replace(' ', '_');
        String action;
        switch (page) {
            case "wifi": case "xarxa": case "internet": action = Settings.ACTION_WIFI_SETTINGS; break;
            case "bluetooth": action = Settings.ACTION_BLUETOOTH_SETTINGS; break;
            case "display": case "pantalla": case "brillantor": action = Settings.ACTION_DISPLAY_SETTINGS; break;
            case "sound": case "so": case "audio": action = Settings.ACTION_SOUND_SETTINGS; break;
            case "battery": case "bateria": action = Settings.ACTION_BATTERY_SAVER_SETTINGS; break;
            case "location": case "ubicacio": action = Settings.ACTION_LOCATION_SOURCE_SETTINGS; break;
            case "apps": case "aplicacions": action = Settings.ACTION_APPLICATION_SETTINGS; break;
            case "storage": case "emmagatzematge": action = Settings.ACTION_INTERNAL_STORAGE_SETTINGS; break;
            case "security": case "seguretat": action = Settings.ACTION_SECURITY_SETTINGS; break;
            case "date": case "data": action = Settings.ACTION_DATE_SETTINGS; break;
            case "accessibility": case "accessibilitat": action = Settings.ACTION_ACCESSIBILITY_SETTINGS; break;
            case "notification_access": case "notificacions": case "acces_notificacions":
                action = Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS; break;
            case "airplane": case "aeri": case "avio": action = Settings.ACTION_AIRPLANE_MODE_SETTINGS; break;
            case "data_usage": case "dades": action = Settings.ACTION_DATA_USAGE_SETTINGS; break;
            case "nfc": action = Settings.ACTION_NFC_SETTINGS; break;
            case "about": case "informacio": action = Settings.ACTION_DEVICE_INFO_SETTINGS; break;
            default: action = Settings.ACTION_SETTINGS; break;
        }
        return start(ctx, new Intent(action), "Settings opened: " + page);
    }

    private static String mediaControl(Context ctx, JSONObject args) {
        String action = args.optString("action", "play_pause").toLowerCase(Locale.ROOT);
        int keyCode;
        switch (action) {
            case "next": keyCode = KeyEvent.KEYCODE_MEDIA_NEXT; break;
            case "previous": case "prev": keyCode = KeyEvent.KEYCODE_MEDIA_PREVIOUS; break;
            case "stop": keyCode = KeyEvent.KEYCODE_MEDIA_STOP; break;
            default: keyCode = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE; action = "play_pause"; break;
        }
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return "Error: audio service not available.";
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
        return "Media control sent: " + action;
    }

    private static String openCamera(Context ctx, JSONObject args) {
        return start(ctx, new Intent(MediaStore.ACTION_IMAGE_CAPTURE), "Camera opened");
    }

    private static String getDeviceStatus(Context ctx, JSONObject args) {
        StringBuilder sb = new StringBuilder();
        BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
        int battery = bm != null ? bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) : -1;
        boolean charging = false;
        try {
            Intent batteryIntent = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (batteryIntent != null) {
                int status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL;
            }
        } catch (Exception ignored) {}
        sb.append("Battery: ").append(battery).append("%").append(charging ? " (charging)" : "");

        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            sb.append(" | Music volume: ").append(volumePct(am, AudioManager.STREAM_MUSIC)).append("%");
            sb.append(", ring: ").append(volumePct(am, AudioManager.STREAM_RING)).append("%");
            int ringer = am.getRingerMode();
            sb.append(" | Ringer mode: ")
                    .append(ringer == AudioManager.RINGER_MODE_SILENT ? "silent"
                            : ringer == AudioManager.RINGER_MODE_VIBRATE ? "vibrate" : "normal");
        }
        try {
            int br = Settings.System.getInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
            sb.append(" | Brightness: ").append(Math.round(br * 100 / 255f)).append("%");
        } catch (Exception ignored) {}
        sb.append(" | Accessibility: ")
                .append(DeviceAccess.isAccessibilityEnabled(ctx) ? "enabled" : "disabled");
        sb.append(" | Notification access: ")
                .append(DeviceAccess.isNotificationAccessEnabled(ctx) ? "enabled" : "disabled");
        sb.append(" | Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                .append(" (Android ").append(Build.VERSION.RELEASE).append(")");
        return sb.toString();
    }

    /* --------------------------- Accessibilitat --------------------------- */

    private static final String A11Y_ENABLE_HOWTO =
            "Settings > Accessibility > Downloaded apps > MongoIA > enable 'MongoIA'";
    private static final String NOTIF_ENABLE_HOWTO =
            "Settings > Notifications > Notification access > MongoIA > enable it";

    private static String accessibilityDisabledMessage() {
        return "MongoIA's ACCESSIBILITY option is DISABLED, so I cannot control or inspect "
                + "the phone. To enable it: " + A11Y_ENABLE_HOWTO + ". "
                + "You can open the screen with open_settings(page=\"accessibility\") so the user can enable it.";
    }

    /* The service instance may take a moment to connect after the option is enabled */
    private static MongoAccessibilityService accessibilityService() {
        for (int i = 0; i < 10; i++) {
            MongoAccessibilityService svc = MongoAccessibilityService.get();
            if (svc != null) return svc;
            try { Thread.sleep(150); } catch (InterruptedException e) { break; }
        }
        return MongoAccessibilityService.get();
    }

    private static String accessibilityNotConnectedMessage() {
        return "MongoIA's ACCESSIBILITY option is ENABLED but the service is not connected right now, "
                + "so I cannot control the phone yet. Turn the option off and on again (" + A11Y_ENABLE_HOWTO
                + ") and try again.";
    }

    private static String notificationsDisabledMessage() {
        return "MongoIA's NOTIFICATION ACCESS option is DISABLED, so I cannot read or clear "
                + "notifications. To enable it: " + NOTIF_ENABLE_HOWTO + ". "
                + "You can open the screen with open_settings(page=\"notification_access\") so the user can enable it.";
    }

    private static String getAccessibilityStatus(Context ctx, JSONObject args) {
        boolean a11y = DeviceAccess.isAccessibilityEnabled(ctx);
        boolean notif = DeviceAccess.isNotificationAccessEnabled(ctx);
        boolean writeSettings = DeviceAccess.canWriteSettings(ctx);
        StringBuilder sb = new StringBuilder("Device control options:\n");
        sb.append("- Accessibility (global actions: back/home/recents/notifications, inspect screen, tap by text): ")
                .append(a11y ? "ENABLED" : "DISABLED");
        if (!a11y) sb.append(" — to enable it: ").append(A11Y_ENABLE_HOWTO);
        sb.append("\n- Notification access (read and clear active notifications): ")
                .append(notif ? "ENABLED" : "DISABLED");
        if (!notif) sb.append(" — to enable it: ").append(NOTIF_ENABLE_HOWTO);
        sb.append("\n- Modify system settings (brightness): ")
                .append(writeSettings ? "GRANTED" : "NOT GRANTED (requested from set_brightness)");
        return sb.toString();
    }

    private static String accessibilityAction(Context ctx, JSONObject args) {
        if (!DeviceAccess.isAccessibilityEnabled(ctx)) return accessibilityDisabledMessage();
        MongoAccessibilityService svc = accessibilityService();
        if (svc == null) return accessibilityNotConnectedMessage();
        String action = args.optString("action", "").toLowerCase(Locale.ROOT);
        int code;
        switch (action) {
            case "back": code = AccessibilityService.GLOBAL_ACTION_BACK; break;
            case "home": code = AccessibilityService.GLOBAL_ACTION_HOME; break;
            case "recents": case "recent": code = AccessibilityService.GLOBAL_ACTION_RECENTS; break;
            case "notifications": case "notification_shade": case "notificacions":
                code = AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS; break;
            case "quick_settings": case "configuracio_rapida":
                code = AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS; break;
            case "power_dialog": code = AccessibilityService.GLOBAL_ACTION_POWER_DIALOG; break;
            case "split_screen": code = AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN; break;
            case "lock_screen":
                if (Build.VERSION.SDK_INT < 28) return "Error: lock_screen requires Android 9 or higher.";
                code = AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN;
                break;
            case "screenshot":
                if (Build.VERSION.SDK_INT < 28) return "Error: screenshot requires Android 9 or higher.";
                code = AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT;
                break;
            default:
                return "Error: unknown action '" + action + "'. Actions: back, home, recents, notifications, "
                        + "quick_settings, lock_screen, screenshot, power_dialog, split_screen.";
        }
        if (code == AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) {
            String guard = protectedScreenGuard(ctx, svc);
            if (guard != null) return guard;
        }
        /* our own back must not be taken for the user's "new conversation" gesture */
        if (code == AccessibilityService.GLOBAL_ACTION_BACK) MongoAccessibilityService.noteSelfBack();
        boolean ok = svc.performGlobalAction(code);
        return ok ? "Action done: " + action : "Could not perform the action: " + action;
    }

    private static String inspectScreen(Context ctx, JSONObject args) {
        if (!DeviceAccess.isAccessibilityEnabled(ctx)) return accessibilityDisabledMessage();
        MongoAccessibilityService svc = accessibilityService();
        if (svc == null) return accessibilityNotConnectedMessage();
        try {
            String guard = protectedScreenGuard(ctx, svc);
            if (guard != null) return guard;
            AccessibilityNodeInfo root = svc.getRootInActiveWindow();
            if (root == null) return "Cannot read the current screen (no active window).";
            String pkg = root.getPackageName() != null ? root.getPackageName().toString() : "?";
            List<String> lines = new ArrayList<>();
            collectNodes(ctx, root, lines, 0);
            if (lines.isEmpty()) return "The current screen (" + pkg + ") has no readable texts.";
            StringBuilder sb = new StringBuilder("Current screen (").append(pkg).append("):\n");
            int limit = Math.min(lines.size(), 60);
            for (int i = 0; i < limit; i++) sb.append("- ").append(lines.get(i)).append("\n");
            if (lines.size() > limit) sb.append("... i ").append(lines.size() - limit).append(" more elements\n");
            return sb.toString();
        } catch (Exception e) {
            return "Error inspecting the screen: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    private static void collectNodes(Context ctx, AccessibilityNodeInfo node, List<String> lines, int depth) {
        if (node == null || depth > 30 || lines.size() > 200) return;
        if (node.getPackageName() != null
                && ProtectedApps.isProtected(ctx, node.getPackageName().toString())) return;
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        String t = text != null ? text.toString().trim() : "";
        String d = desc != null ? desc.toString().trim() : "";
        if (!t.isEmpty() || !d.isEmpty()) {
            String label = !t.isEmpty() ? t : d;
            if (label.length() > 80) label = label.substring(0, 80) + "…";
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            StringBuilder line = new StringBuilder(label);
            if (!d.isEmpty() && !d.equals(t)) {
                String dd = d.length() > 40 ? d.substring(0, 40) + "…" : d;
                line.append(" [desc: ").append(dd).append("]");
            }
            if (node.isClickable()) line.append(" [clickable]");
            if (node.isEditable()) line.append(" [text field]");
            line.append(" @").append((r.left + r.right) / 2).append(',')
                    .append((r.top + r.bottom) / 2);
            lines.add(line.toString());
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectNodes(ctx, node.getChild(i), lines, depth + 1);
        }
    }

    private static String tapText(Context ctx, JSONObject args) {
        if (!DeviceAccess.isAccessibilityEnabled(ctx)) return accessibilityDisabledMessage();
        MongoAccessibilityService svc = accessibilityService();
        if (svc == null) return accessibilityNotConnectedMessage();
        String query = args.optString("text", "").trim();
        if (query.isEmpty()) return "Error: the element text is required.";
        try {
            String guard = protectedScreenGuard(ctx, svc);
            if (guard != null) return guard;
            AccessibilityNodeInfo root = svc.getRootInActiveWindow();
            if (root == null) return "Cannot read the current screen.";
            String q = norm(query);
            AccessibilityNodeInfo exact = null, partial = null;
            ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
            queue.add(root);
            int visited = 0;
            while (!queue.isEmpty() && visited < 600) {
                AccessibilityNodeInfo n = queue.poll();
                visited++;
                String t = n.getText() != null ? norm(n.getText().toString()) : "";
                String d = n.getContentDescription() != null ? norm(n.getContentDescription().toString()) : "";
                if (t.equals(q) || d.equals(q)) {
                    exact = n;
                    break;
                }
                if (partial == null && ((!t.isEmpty() && t.contains(q)) || (!d.isEmpty() && d.contains(q)))) {
                    partial = n;
                }
                for (int i = 0; i < n.getChildCount(); i++) queue.add(n.getChild(i));
            }
            AccessibilityNodeInfo target = exact != null ? exact : partial;
            if (target == null) {
                return "No element found with text '" + query
                        + "'. Use inspect_screen to see the texts on the screen.";
            }
            AccessibilityNodeInfo clickable = target;
            while (clickable != null && !clickable.isClickable()) clickable = clickable.getParent();
            boolean done = clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            if (!done) {
                Rect r = new Rect();
                target.getBoundsInScreen(r);
                if (r.width() > 0 && r.height() > 0) {
                    done = tapGesture(svc, (r.left + r.right) / 2, (r.top + r.bottom) / 2);
                }
            }
            return done ? "Done: tapped '" + query + "'" : "Could not tap element '" + query + "'.";
        } catch (Exception e) {
            return "Error tapping: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    private static String tapXy(Context ctx, JSONObject args) {
        if (!DeviceAccess.isAccessibilityEnabled(ctx)) return accessibilityDisabledMessage();
        MongoAccessibilityService svc = accessibilityService();
        if (svc == null) return accessibilityNotConnectedMessage();
        int x = args.optInt("x", -1);
        int y = args.optInt("y", -1);
        if (x < 0 || y < 0) return "Error: invalid coordinates.";
        String guard = protectedScreenGuard(ctx, svc);
        if (guard != null) return guard;
        return tapGesture(svc, x, y)
                ? "Done: tapped at (" + x + ", " + y + ")"
                : "Could not tap at (" + x + ", " + y + ").";
    }

    private static boolean tapGesture(AccessibilityService svc, int x, int y) {
        try {
            Path path = new Path();
            path.moveTo(x, y);
            GestureDescription.StrokeDescription stroke =
                    new GestureDescription.StrokeDescription(path, 0, 50);
            GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
            return svc.dispatchGesture(gesture, null, null);
        } catch (Exception e) {
            return false;
        }
    }

    /* --------------------------- Escriure text --------------------------- */

    private static AccessibilityNodeInfo findEditable(AccessibilityNodeInfo node, String query) {
        if (node == null) return null;
        String q = norm(query);
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(node);
        int visited = 0;
        while (!queue.isEmpty() && visited < 800) {
            AccessibilityNodeInfo n = queue.poll();
            visited++;
            if (n.isEditable()) {
                String t = n.getText() != null ? norm(n.getText().toString()) : "";
                String d = n.getContentDescription() != null ? norm(n.getContentDescription().toString()) : "";
                String h = "";
                if (android.os.Build.VERSION.SDK_INT >= 26 && n.getHintText() != null) {
                    h = norm(n.getHintText().toString());
                }
                if (t.contains(q) || d.contains(q) || h.contains(q)) return n;
            }
            for (int i = 0; i < n.getChildCount(); i++) queue.add(n.getChild(i));
        }
        return null;
    }

    private static AccessibilityNodeInfo findAnyEditable(AccessibilityNodeInfo node) {
        if (node == null) return null;
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(node);
        int visited = 0;
        while (!queue.isEmpty() && visited < 800) {
            AccessibilityNodeInfo n = queue.poll();
            visited++;
            if (n.isEditable()) return n;
            for (int i = 0; i < n.getChildCount(); i++) queue.add(n.getChild(i));
        }
        return null;
    }

    private static String typeText(Context ctx, JSONObject args) {
        if (!DeviceAccess.isAccessibilityEnabled(ctx)) return accessibilityDisabledMessage();
        MongoAccessibilityService svc = accessibilityService();
        if (svc == null) return accessibilityNotConnectedMessage();
        String guard = protectedScreenGuard(ctx, svc);
        if (guard != null) return guard;
        String text = args.optString("text", "");
        String field = args.optString("field", "").trim();
        boolean append = args.has("replace") && !args.optBoolean("replace", true);
        if (text.isEmpty() && !append) return "Error: the text to write is required.";
        try {
            AccessibilityNodeInfo root = svc.getRootInActiveWindow();
            if (root == null) return "Cannot read the current screen (no active window).";

            AccessibilityNodeInfo target = null;
            if (!field.isEmpty()) {
                target = findEditable(root, field);
                if (target != null) {
                    AccessibilityNodeInfo clickable = target;
                    while (clickable != null && !clickable.isClickable()) clickable = clickable.getParent();
                    if (clickable != null) clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                }
            }
            if (target == null) target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (target == null || !target.isEditable()) target = findAnyEditable(root);
            if (target == null) {
                return "No text field found on the current screen. Open the app you want to write in "
                        + "(or pass 'field' with the field name) and try again.";
            }

            String toWrite = text;
            if (append) {
                CharSequence cur = target.getText();
                toWrite = (cur != null ? cur.toString() : "") + text;
            }
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, toWrite);
            boolean ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
            if (!ok) {
                /* alguns camps necessiten focus primer: cliquem i reintentem */
                AccessibilityNodeInfo clickable = target;
                while (clickable != null && !clickable.isClickable()) clickable = clickable.getParent();
                if (clickable != null) clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
            }
            return ok ? "Text written: " + toWrite : "Could not write the text into the field.";
        } catch (Exception e) {
            return "Error writing: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    private static String pressKey(Context ctx, JSONObject args) {
        if (!DeviceAccess.isAccessibilityEnabled(ctx)) return accessibilityDisabledMessage();
        MongoAccessibilityService svc = accessibilityService();
        if (svc == null) return accessibilityNotConnectedMessage();
        String guard = protectedScreenGuard(ctx, svc);
        if (guard != null) return guard;
        String key = args.optString("key", "").toLowerCase(Locale.ROOT);
        try {
            if ("back".equals(key) || "home".equals(key) || "recents".equals(key)) {
                int code = "back".equals(key) ? AccessibilityService.GLOBAL_ACTION_BACK
                        : "home".equals(key) ? AccessibilityService.GLOBAL_ACTION_HOME
                        : AccessibilityService.GLOBAL_ACTION_RECENTS;
                return svc.performGlobalAction(code) ? "Fet: " + key : "Could not press " + key;
            }
            AccessibilityNodeInfo root = svc.getRootInActiveWindow();
            if (root == null) return "Cannot read the current screen.";
            AccessibilityNodeInfo focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if ("delete".equals(key) || "esborrar".equals(key)) {
                if (focus == null || !focus.isEditable()) return "No text field is focused.";
                CharSequence cur = focus.getText();
                String s = cur != null ? cur.toString() : "";
                if (s.isEmpty()) return "The field is already empty.";
                Bundle b = new Bundle();
                b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        s.substring(0, s.length() - 1));
                boolean ok = focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
                return ok ? "Deleted the last character" : "Could not delete.";
            }
            if (focus == null) {
                return "No text field focused for '" + key + "'.";
            }
            if ("enter".equals(key) || "search".equals(key)) {
                boolean ok = false;
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    ok = focus.performAction(
                            AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
                }
                if (!ok) ok = focus.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                return ok ? "Fet: " + key : "Could not send with '" + key + "'.";
            }
            return "Error: unknown key '" + key + "'. Keys: enter, search, delete, back, home, recents.";
        } catch (Exception e) {
            return "Error pressing key: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    private static String readNotifications(Context ctx, JSONObject args) {
        if (!DeviceAccess.isNotificationAccessEnabled(ctx)) return notificationsDisabledMessage();
        MongoNotificationListener listener = MongoNotificationListener.get();
        if (listener == null) {
            return "Notification access is enabled but the service is still connecting; try again.";
        }
        try {
            StatusBarNotification[] nodes = listener.getActiveNotifications();
            if (nodes == null || nodes.length == 0) return "No active notifications.";
            PackageManager pm = ctx.getPackageManager();
            List<StatusBarNotification> visible = new ArrayList<>();
            for (StatusBarNotification sbn : nodes) {
                if (ProtectedApps.isProtected(ctx, sbn.getPackageName())) continue;
                visible.add(sbn);
            }
            if (visible.isEmpty()) return "No active notifications.";
            StringBuilder sb = new StringBuilder("Active notifications (").append(visible.size()).append("):\n");
            int limit = Math.min(visible.size(), 25);
            for (int i = 0; i < limit; i++) {
                StatusBarNotification sbn = visible.get(i);
                String app = sbn.getPackageName();
                try {
                    CharSequence label = pm.getApplicationLabel(pm.getApplicationInfo(app, 0));
                    if (label != null) app = label.toString();
                } catch (Exception ignored) {}
                Bundle extras = sbn.getNotification().extras;
                String title = extras != null ? charOrNull(extras.getCharSequence(Notification.EXTRA_TITLE)) : null;
                String text = extras != null ? charOrNull(extras.getCharSequence(Notification.EXTRA_TEXT)) : null;
                if (title == null && text == null && extras != null) {
                    CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
                    if (lines != null && lines.length > 0) text = charOrNull(lines[0]);
                }
                sb.append("- [").append(app).append("]");
                if (title != null) sb.append(" ").append(title);
                if (text != null) sb.append(": ").append(text);
                sb.append("\n");
            }
            if (visible.size() > limit) sb.append("... i ").append(visible.size() - limit).append(" more\n");
            return sb.toString();
        } catch (Exception e) {
            return "Error reading notifications: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    private static String charOrNull(CharSequence cs) {
        if (cs == null) return null;
        String s = cs.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static String clearNotifications(Context ctx, JSONObject args) {
        if (!DeviceAccess.isNotificationAccessEnabled(ctx)) return notificationsDisabledMessage();
        MongoNotificationListener listener = MongoNotificationListener.get();
        if (listener == null) {
            return "Notification access is enabled but the service is still connecting; try again.";
        }
        try {
            StatusBarNotification[] nodes = listener.getActiveNotifications();
            int count = 0;
            if (nodes != null) {
                for (StatusBarNotification sbn : nodes) {
                    if (ctx.getPackageName().equals(sbn.getPackageName())) continue;
                    if (ProtectedApps.isProtected(ctx, sbn.getPackageName())) continue;
                    listener.cancelNotification(sbn.getKey());
                    count++;
                }
            }
            return "Notifications cleared: " + count;
        } catch (Exception e) {
            return "Error clearing notifications: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    private static int volumePct(AudioManager am, int stream) {
        int max = Math.max(1, am.getStreamMaxVolume(stream));
        return Math.round(am.getStreamVolume(stream) * 100f / max);
    }

    /* ----------------------------- Sessions ----------------------------- */

    private static String listSessions(Context ctx, JSONObject args) {
        int limit = Math.max(1, Math.min(50, args.optInt("limit", 20)));
        List<Sessions.Session> all = Sessions.all(ctx);
        if (all.isEmpty()) return "No previous sessions.";
        int n = Math.min(limit, all.size());
        StringBuilder sb = new StringBuilder();
        sb.append(all.size()).append(" session(s), newest first:\n");
        for (int i = 0; i < n; i++) {
            Sessions.Session s = all.get(i);
            sb.append("- id=").append(s.id)
                    .append(" | first=").append(Sessions.date(s.created))
                    .append(" | last=").append(Sessions.date(s.updated))
                    .append(" | turns=").append(Sessions.turns(s))
                    .append(" | title: ").append(s.title.isEmpty() ? "(untitled)" : s.title)
                    .append('\n');
        }
        return sb.toString().trim();
    }

    private static String readSession(Context ctx, JSONObject args) {
        String id = args.optString("id", "").trim();
        Sessions.Session s = Sessions.find(ctx, id);
        if (s == null) s = Sessions.findByDay(ctx, id);
        if (s == null) {
            return "Error: no session '" + id + "'. Use list_sessions or search_sessions to get a valid id.";
        }
        Sessions.requestResume(s.id);
        String body = Sessions.transcript(s, 12000);
        return "Session " + s.id + " \"" + (s.title.isEmpty() ? "(untitled)" : s.title) + "\" resumed"
                + " (first " + Sessions.date(s.created) + ", last " + Sessions.date(s.updated)
                + ", " + Sessions.turns(s) + " turns):\n" + (body.isEmpty() ? "(empty)" : body);
    }

    private static String deleteSession(Context ctx, JSONObject args) {
        String id = args.optString("id", "").trim();
        Sessions.Session s = Sessions.find(ctx, id);
        if (s == null) s = Sessions.findByDay(ctx, id);
        if (s == null) {
            return "Error: no session '" + id + "'. Use list_sessions or search_sessions to get a valid id.";
        }
        String title = s.title.isEmpty() ? "(untitled)" : s.title;
        boolean ok = Sessions.delete(ctx, s.id);
        if (!ok) return "Error: could not delete the session " + s.id + ".";
        return "Session " + s.id + " \"" + title + "\" deleted (first " + Sessions.date(s.created)
                + ", " + Sessions.turns(s) + " turns).";
    }

    private static String searchSessions(Context ctx, JSONObject args) {
        String raw = args.optString("query", "").trim();
        String q = Sessions.norm(raw);
        if (q.isEmpty()) return "Error: empty query.";
        int limit = Math.max(1, Math.min(20, args.optInt("limit", 5)));
        StringBuilder sb = new StringBuilder();
        int found = 0;
        for (Sessions.Session s : Sessions.all(ctx)) {
            if (found >= limit) break;
            List<String> hits = Sessions.matches(s, q, 3);
            if (hits.isEmpty()) continue;
            found++;
            sb.append("- id=").append(s.id)
                    .append(" | first=").append(Sessions.date(s.created))
                    .append(" | last=").append(Sessions.date(s.updated))
                    .append(" | title: ").append(s.title.isEmpty() ? "(untitled)" : s.title)
                    .append('\n');
            for (String h : hits) sb.append("    ").append(h).append('\n');
        }
        if (found == 0) return "No session matches '" + raw + "'.";
        return sb.toString().trim();
    }

    /* ----------------------------- Web --------------------------------- */

    private static String appBackground(Context ctx, JSONObject args) {
        boolean close = args.optBoolean("close", false);
        MainActivity.selfTaskAction(close);
        return close ? "MongoIA closed." : "MongoIA sent to the background.";
    }

    private static String webSearch(Context ctx, JSONObject args) {
        String query = args.optString("query", "").trim();
        if (query.isEmpty()) return "Error: the query is required.";
        int count = args.optInt("count", 5);
        boolean needContent = args.optBoolean("need_content", false);
        try {
            return DeepSeekClient.webSearch(ctx, query, count, needContent, null);
        } catch (Exception e) {
            return "Error searching the web: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    private static String webFetch(Context ctx, JSONObject args) {
        String url = args.optString("url", "").trim();
        if (url.isEmpty()) return "Error: the url is required.";
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return "Error: the url must start with http:// or https://";
        }
        try {
            String text = DeepSeekClient.webFetch(ctx, url);
            return text.isEmpty() ? "The page returned no content." : text;
        } catch (Exception e) {
            return "Error fetching the page: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    /* ----------------------------- Images (vision) ----------------------------- */

    private static final int MAX_IMAGE_BYTES = 32 * 1024 * 1024;

    /** Notifies the UI when an image has to be shown in the chat (analyze_image or show_image). */
    public interface ImagePreviewListener {
        void onImage(byte[] imageBytes, String caption);
    }

    private static volatile ImagePreviewListener imageListener;

    public static void setImageListener(ImagePreviewListener listener) {
        imageListener = listener;
    }

    /* Shows an image to the user (no vision model involved); tapping it opens the file */
    private static String showImage(Context ctx, JSONObject args) {
        String url = args.optString("url", "").trim();
        String path = args.optString("path", "").trim();
        String latest = args.optString("latest", "").trim().toLowerCase(Locale.ROOT);
        String caption = args.optString("caption", "").trim();
        if (url.isEmpty() && path.isEmpty() && latest.isEmpty()) {
            return "Error: give a url, a path or latest=screenshot|photo|any.";
        }

        String name = "";
        byte[] imgBytes;
        try {
            if (!url.isEmpty()) {
                imgBytes = downloadImage(url);
                if (imgBytes == null) return "Error: could not download the image from the URL.";
                name = url;
            } else {
                Uri uri;
                if (!path.isEmpty()) {
                    uri = path.startsWith("content://") ? Uri.parse(path) : Uri.fromFile(new File(path));
                } else {
                    if (!hasImageReadPermission(ctx)) {
                        return "Error: missing permission to read images from the phone. Grant the "
                                + "photos/storage access permission to MongoIA (it is requested when the app starts).";
                    }
                    uri = latestImageUri(ctx, latest.isEmpty() ? "any" : latest);
                    if (uri == null) return "No image found (" + (latest.isEmpty() ? "any" : latest) + ") on the phone.";
                }
                imgBytes = readImageUri(ctx, uri);
                if (imgBytes == null) return "Error: could not read the image.";
                name = uri.getLastPathSegment() != null ? uri.getLastPathSegment() : "image";
            }
        } catch (SecurityException se) {
            return "Error: missing permission to read the image (" + se.getClass().getSimpleName() + ").";
        } catch (Exception e) {
            return "Error reading the image: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }

        if (imgBytes == null || imgBytes.length == 0) return "Error: the image is empty.";
        if (imgBytes.length > MAX_IMAGE_BYTES) return "Error: the image is too large (max 32 MiB).";
        if (detectImageMime(imgBytes) == null) {
            return "Error: the file is not a JPEG, PNG, GIF or WebP image.";
        }

        ImagePreviewListener listener = imageListener;
        if (listener == null) return "Error: the chat is not available to show the image.";
        try {
            listener.onImage(imgBytes, caption);
        } catch (Exception e) {
            return "Error showing the image: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        return "Image shown to the user in the chat (" + name + "). Tap it to open it.";
    }

    private static String analyzeImage(Context ctx, JSONObject args) {
        String prompt = args.optString("prompt", "").trim();
        if (prompt.isEmpty()) prompt = "Describe this image in detail.";
        String url = args.optString("url", "").trim();
        String path = args.optString("path", "").trim();
        String latest = args.optString("latest", "").trim().toLowerCase(Locale.ROOT);
        String detail = args.optString("detail", "auto").trim().toLowerCase(Locale.ROOT);
        if (!detail.matches("auto|low|high|original")) detail = "auto";

        byte[] imgBytes;
        try {
            if (!url.isEmpty()) {
                imgBytes = downloadImage(url);
                if (imgBytes == null) return "Error: could not download the image from the URL.";
            } else {
                Uri uri;
                if (!path.isEmpty()) {
                    uri = path.startsWith("content://") ? Uri.parse(path) : Uri.fromFile(new File(path));
                } else {
                    if (!hasImageReadPermission(ctx)) {
                        return "Error: missing permission to read images from the phone. Grant the "
                                + "photos/storage access permission to MongoIA (it is requested when the app starts).";
                    }
                    uri = latestImageUri(ctx, latest.isEmpty() ? "any" : latest);
                    if (uri == null) return "No image found (" + (latest.isEmpty() ? "any" : latest) + ") on the phone.";
                }
                imgBytes = readImageUri(ctx, uri);
                if (imgBytes == null) return "Error: could not read the image.";
            }
        } catch (SecurityException se) {
            return "Error: missing permission to read the image (" + se.getClass().getSimpleName() + ").";
        } catch (Exception e) {
            return "Error reading the image: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }

        if (imgBytes == null || imgBytes.length == 0) return "Error: the image is empty.";
        if (imgBytes.length > MAX_IMAGE_BYTES) return "Error: the image is too large (max 32 MiB).";
        String mime = detectImageMime(imgBytes);
        if (mime == null) return "Error: the file is not a JPEG, PNG, GIF or WebP image supported by DeepSeek.";

        /* show the image thumbnail in the chat */
        ImagePreviewListener listener = imageListener;
        if (listener != null) {
            try {
                listener.onImage(imgBytes, "");
            } catch (Exception ignored) {}
        }

        try {
            String answer = DeepSeekClient.visionSync(ctx, prompt, imgBytes, mime, detail);
            return answer != null && !answer.trim().isEmpty() ? answer.trim() : "The model returned no answer.";
        } catch (Exception e) {
            return "Error calling the vision model: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    private static boolean hasImageReadPermission(Context ctx) {
        String perm = Build.VERSION.SDK_INT >= 33
                ? "android.permission.READ_MEDIA_IMAGES"
                : android.Manifest.permission.READ_EXTERNAL_STORAGE;
        return ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private static Uri latestImageUri(Context ctx, String kind) {
        Uri base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String[] proj = {MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME};
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(base, proj, null, null,
                    MediaStore.Images.Media.DATE_ADDED + " DESC");
            if (c == null) return null;
            int idCol = c.getColumnIndex(MediaStore.Images.Media._ID);
            int nameCol = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME);
            int scanned = 0;
            while (c.moveToNext() && scanned < 80) {
                scanned++;
                String name = nameCol >= 0 && !c.isNull(nameCol)
                        ? c.getString(nameCol).toLowerCase(Locale.ROOT) : "";
                boolean isShot = name.contains("screenshot") || name.contains("captura")
                        || name.contains("capture");
                if ("screenshot".equals(kind) && !isShot) continue;
                if ("photo".equals(kind) && isShot) continue;
                return ContentUris.withAppendedId(base, c.getLong(idCol));
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    private static byte[] readImageUri(Context ctx, Uri uri) throws Exception {
        if ("file".equals(uri.getScheme())) {
            String p = uri.getPath();
            if (p == null) return null;
            try (FileInputStream fis = new FileInputStream(new File(p))) {
                return readUpTo(fis, MAX_IMAGE_BYTES + 1);
            }
        }
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            return readUpTo(is, MAX_IMAGE_BYTES + 1);
        }
    }

    private static byte[] downloadImage(String url) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            try (InputStream is = conn.getInputStream()) {
                return readUpTo(is, MAX_IMAGE_BYTES + 1);
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static byte[] readUpTo(InputStream is, int max) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) {
            bos.write(buf, 0, n);
            if (bos.size() > max) return null;
        }
        return bos.toByteArray();
    }

    /* MIME from magic bytes (DeepSeek detects the format from the content, not the name) */
    static String detectImageMime(byte[] b) {
        if (b == null || b.length < 12) return null;
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "image/jpeg";
        if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') return "image/gif";
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
        return null;
    }
}
