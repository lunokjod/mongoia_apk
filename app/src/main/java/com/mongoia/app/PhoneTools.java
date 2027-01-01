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
import android.view.accessibility.AccessibilityWindowInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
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
    /* guards LOADED only: executing a tool may sleep, so it must not hold this monitor */
    private static final Object LOADED_LOCK = new Object();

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

        add(new Tool("find_app",
                "Find an installed app from an approximate name: misspellings, voice-transcription errors "
                        + "or partial names (e.g. 'termoux' finds 'Termux'). Returns the closest installed "
                        + "apps with a similarity percentage, so you can call open_app with the exact name. "
                        + "Use it whenever the name the user said is not found or may be wrong.",
                "app aplicacio aplicacion aplicación nom nombre name incorrecte equivocat mal escrit mal escrito "
                        + "semblant paregut similar parecido corregir corretgir corrige correccio corrección "
                        + "error ortografic ortografía typo misspelled fuzzy trobar buscar find closest "
                        + "aproximat aproximado resoldre resolver",
                """
                {"type":"object","properties":{"name":{"type":"string","description":"The app name as the user said it (it may be misspelled)."},"limit":{"type":"integer","description":"Maximum number of matches (1-10, default 5)."}},"required":["name"]}
                """,
                PhoneTools::findApp));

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
                {"type":"object","properties":{"prompt":{"type":"string","description":"Question or instruction about the image (e.g. 'What is in this image?' or 'Read the text on the screen')."},"url":{"type":"string","description":"http(s) URL of the image."},"path":{"type":"string","description":"Path of an image in shared storage (photos, screenshots) or in MongoIA's own storage, or a content:// URI."},"latest":{"type":"string","enum":["screenshot","photo","any"],"description":"Use the latest screenshot, photo or any image on the phone when no url/path is given."},"detail":{"type":"string","enum":["auto","low","high","original"],"description":"Image detail level (default auto)."}},"required":["prompt"]}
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
                        + "If several fields exist, pass `field` with the label/hint of the field to focus it first. "
                        + "If the text ends with a newline (\\n) Enter is sent after writing it (submit/run the command).",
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
                {"type":"object","properties":{"url":{"type":"string","description":"http(s) URL of the image."},"path":{"type":"string","description":"Path of an image in shared storage (photos, screenshots) or in MongoIA's own storage, or a content:// URI."},"latest":{"type":"string","enum":["screenshot","photo","any"],"description":"Instead of url/path: the latest screenshot or photo on the phone."},"caption":{"type":"string","description":"Optional text shown under the image."}}}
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

    public static void resetSession() {
        synchronized (LOADED_LOCK) {
            LOADED.clear();
        }
    }

    /** tools sent to the API: search_tool + the tools already loaded in this session. */
    public static JSONArray toolsForRequest(Context ctx) {
        java.util.Set<String> loaded;
        synchronized (LOADED_LOCK) {
            loaded = new HashSet<>(LOADED);
        }
        JSONArray arr = new JSONArray();
        arr.put(searchToolDef());
        for (Tool t : CATALOG) {
            if (loaded.contains(t.name) && requirementMet(ctx, t)) arr.put(toolDef(t));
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

    public static String execute(Context ctx, String name, String argumentsJson) {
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
        synchronized (LOADED_LOCK) {
            LOADED.add(name);
        }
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
                + "are installed), find an installed app from an approximate or misspelled name (find_app), "
                + "dial numbers, send SMS, open maps, set timers and alarms, change volume "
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
        return "apps/URLs (and finding an app from a wrong name), calls/SMS, maps, alarms/timers, volume, brightness, flashlight, "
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
            synchronized (LOADED_LOCK) {
                LOADED.add(t.name);
            }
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
        String bestPkg = null, bestLabel = null, fuzzyNote = null;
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
            /* the name may be misspelled or wrongly transcribed: look at the closest installed apps
               and open one only when the match is strong and clearly ahead of the rest */
            List<AppMatch> matches = similarApps(ctx, query);
            AppMatch top = matches.isEmpty() ? null : matches.get(0);
            int runnerUp = matches.size() > 1 ? matches.get(1).score : 0;
            if (top != null && top.score >= FUZZY_OPEN_MIN && top.score - runnerUp >= FUZZY_OPEN_MARGIN) {
                bestPkg = top.pkg;
                bestLabel = top.label;
                fuzzyNote = " (no app is literally called '" + query + "': opened the closest match, "
                        + top.score + "% similar)";
            } else {
                StringBuilder sb = new StringBuilder("No app named '").append(query).append("'.");
                if (top != null && top.score >= FUZZY_HINT_MIN) {
                    sb.append(" Closest installed apps: ");
                    for (int i = 0; i < matches.size() && i < 3; i++) {
                        AppMatch m = matches.get(i);
                        if (m.score < FUZZY_HINT_MIN) break;
                        if (i > 0) sb.append(", ");
                        sb.append(m.label).append(" (").append(m.pkg).append(", ")
                                .append(m.score).append("%)");
                    }
                    sb.append(". Call find_app to see more matches, then open_app with the exact name.");
                } else {
                    String list = available.length() > 500
                            ? available.substring(0, 500) + "..." : available.toString();
                    sb.append(" Available apps: ").append(list);
                }
                return sb.toString();
            }
        }
        /* protected apps can still be opened: the protection only blocks reading them */
        Intent launch = pm.getLaunchIntentForPackage(bestPkg);
        if (launch == null) return "Could not open the app " + bestLabel;
        String ok = "App opened: " + bestLabel + (fuzzyNote == null ? "" : fuzzyNote);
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

    /* ---------------- approximate app names (typos, bad voice transcription) ---------------- */

    /* auto-open on a fuzzy match only when it is strong and clearly the best candidate */
    private static final int FUZZY_OPEN_MIN = 80;
    private static final int FUZZY_OPEN_MARGIN = 10;
    private static final int FUZZY_HINT_MIN = 45;

    private static final class AppMatch {
        String pkg;
        String label;
        int score;
    }

    /** Installed launcher apps ordered by similarity to the (possibly wrong) name. */
    private static List<AppMatch> similarApps(Context ctx, String query) {
        String q = norm(query);
        List<AppMatch> out = new ArrayList<>();
        if (q.isEmpty()) return out;
        PackageManager pm = ctx.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(main, 0)) {
            String pkg = ri.activityInfo.packageName;
            if (!seen.add(pkg)) continue;
            String label = String.valueOf(ri.loadLabel(pm));
            int score = appNameScore(norm(label), norm(pkg), q);
            if (score <= 0) continue;
            AppMatch m = new AppMatch();
            m.pkg = pkg;
            m.label = label;
            m.score = score;
            out.add(m);
        }
        Collections.sort(out, (a, b) -> Integer.compare(b.score, a.score));
        return out;
    }

    /* similarity 0..100 between the name the user said and an app label/package */
    private static int appNameScore(String label, String pkg, String q) {
        if (q.isEmpty()) return 0;
        if (label.equals(q) || pkg.equals(q)) return 100;
        String tail = pkg;
        int dot = pkg.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < pkg.length()) tail = pkg.substring(dot + 1);
        int best = Math.max(nameSimilarity(label, q), nameSimilarity(tail, q));
        /* the words of a longer name ("Google Maps" -> "maps") */
        for (String part : label.split("[^a-z0-9]+")) {
            if (part.length() >= 3) best = Math.max(best, nameSimilarity(part, q));
        }
        return best;
    }

    private static int nameSimilarity(String name, String q) {
        if (name.isEmpty() || q.isEmpty()) return 0;
        if (name.equals(q)) return 100;
        if (name.startsWith(q)) return 90;
        if (q.length() >= 3 && name.contains(q)) return 78;
        if (name.length() >= 3 && q.contains(name)) return 74;
        int max = Math.max(name.length(), q.length());
        float ratio = 1f - (float) editDistance(name, q) / (float) max;
        if (ratio < 0.55f) return 0;
        return Math.min(84, Math.round(ratio * 100f));
    }

    /* Damerau-Levenshtein (optimal string alignment): insertions, deletions, substitutions and
       transpositions count as one edit each */
    private static int editDistance(String a, String b) {
        int n = a.length(), m = b.length();
        if (n == 0) return m;
        if (m == 0) return n;
        int[] prev2 = new int[m + 1];
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= m; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                int v = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
                if (i > 1 && j > 1 && ca == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    v = Math.min(v, prev2[j - 2] + 1);
                }
                cur[j] = v;
            }
            int[] recycled = prev2;
            prev2 = prev;
            prev = cur;
            cur = recycled;
        }
        return prev[m];
    }

    /* The find_app tool: closest installed apps for a name that may be wrong */
    private static String findApp(Context ctx, JSONObject args) {
        String query = args.optString("name", "").trim();
        if (query.isEmpty()) return "Error: the app name is required.";
        int limit = Math.max(1, Math.min(10, args.optInt("limit", 5)));
        List<AppMatch> matches = similarApps(ctx, query);
        List<AppMatch> good = new ArrayList<>();
        for (AppMatch m : matches) {
            if (m.score < FUZZY_HINT_MIN) break;
            good.add(m);
            if (good.size() >= limit) break;
        }
        if (good.isEmpty()) {
            return "No installed app looks like '" + query + "'. Use list_apps to see the installed apps.";
        }
        StringBuilder sb = new StringBuilder("Installed apps closest to '").append(query).append("':\n");
        for (AppMatch m : good) {
            sb.append("- ").append(m.label).append(" (").append(m.pkg).append(") — ")
                    .append(m.score).append("% similar")
                    .append(ProtectedApps.isProtected(ctx, m.pkg) ? " [protected]" : "")
                    .append('\n');
        }
        sb.append("Call open_app with the exact name (or package) of the app you want.");
        return sb.toString();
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
        return "Volume (" + streamName + ") set to " + level + "%";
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
        MongoAccessibilityService svc = MongoAccessibilityService.get();
        sb.append("\n- Accessibility service connected: ").append(svc != null ? "yes" : "NO");
        if (svc != null) sb.append(" (").append(imeState(svc)).append(")");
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
            if (lines.size() > limit) sb.append("... and ").append(lines.size() - limit).append(" more elements\n");
            return sb.toString();
        } catch (Exception e) {
            return "Error inspecting the screen: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    /* longest text taken from one node by inspect_screen (terminals, web pages) */
    private static final int MAX_SCREEN_TEXT = 1200;

    private static void collectNodes(Context ctx, AccessibilityNodeInfo node, List<String> lines, int depth) {
        if (node == null || depth > 30 || lines.size() > 200) return;
        if (node.getPackageName() != null
                && ProtectedApps.isProtected(ctx, node.getPackageName().toString())) return;
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        String t = text != null ? text.toString().trim() : "";
        String d = desc != null ? desc.toString().trim() : "";
        if (!t.isEmpty() || !d.isEmpty()) {
            boolean descIsLabel = t.isEmpty();
            String label = descIsLabel ? d : t;
            /* terminals and WebViews expose their whole content as one label: keep the end of it
               (what just happened) with the line breaks visible instead of cutting it at 80 chars */
            if (label.length() > MAX_SCREEN_TEXT) {
                label = "…" + label.substring(label.length() - MAX_SCREEN_TEXT);
            }
            label = label.replace("\r", "").replace("\n", " ⏎ ");
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            StringBuilder line = new StringBuilder(label);
            if (!descIsLabel && !d.isEmpty() && !d.equals(t)) {
                String dd = d.length() > 40 ? d.substring(0, 40) + "…" : d;
                line.append(" [desc: ").append(dd).append("]");
            }
            if (node.isClickable()) line.append(" [clickable]");
            if (node.isEditable() || offersSetText(node)) line.append(" [text field]");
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

    private static String typeText(Context ctx, JSONObject args) {
        if (!DeviceAccess.isAccessibilityEnabled(ctx)) return accessibilityDisabledMessage();
        MongoAccessibilityService svc = accessibilityService();
        if (svc == null) return accessibilityNotConnectedMessage();
        String guard = protectedScreenGuard(ctx, svc);
        if (guard != null) return guard;
        String text = args.optString("text", "");
        String field = args.optString("field", "").trim();
        boolean append = args.has("replace") && !args.optBoolean("replace", true);
        /* a trailing newline means "and then press Enter" */
        boolean submit = false;
        while (text.endsWith("\n") || text.endsWith("\r")) {
            submit = true;
            text = text.substring(0, text.length() - 1);
        }
        if (text.isEmpty() && !append && !submit) return "Error: the text to write is required.";
        try {
            AccessibilityNodeInfo root = svc.getRootInActiveWindow();
            if (root == null) return "Cannot read the current screen (no active window).";

            /* only a newline was given: just press Enter, without touching the field */
            if (text.isEmpty() && submit && !append) {
                return sendEnter(svc, root, "enter") ? "Done: enter"
                        : "Could not send 'enter' (" + NO_ENTER_HINT + ").";
            }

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
            if (target == null || !target.isEditable()) target = findEditableNode(root);
            if (target == null) target = findSetTextNode(root);
            if (target == null) {
                return "No text field found on the current screen (or nothing that accepts text). "
                        + "Open the app you want to write in (or pass 'field' with the field name) "
                        + "and try again. " + imeState(svc) + ".";
            }

            String beforeText = target.getText() == null ? "" : target.getText().toString();
            String beforeScreen = screenFingerprint(root);
            String toWrite = text;
            if (append) toWrite = beforeText + text;
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, toWrite);
            boolean ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
            if (!ok) {
                /* some fields need focus first: click the field and try again */
                AccessibilityNodeInfo clickable = target;
                while (clickable != null && !clickable.isClickable()) clickable = clickable.getParent();
                if (clickable != null) clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
            }
            refreshNode(target);
            boolean onScreen = !beforeScreen.equals(screenFingerprint(svc.getRootInActiveWindow()));
            boolean visible = target.isVisibleToUser();
            /* a field the user cannot see that silently keeps the text (Termux's hidden
               terminal_toolbar_text_input) is not a landing: nothing reached the app */
            boolean landedText = textLanded(target, toWrite, beforeText) && (visible || onScreen);
            if (Diag.on()) {
                Diag.d("type_text target " + target.getPackageName() + " "
                        + target.getClassName() + " id=" + target.getViewIdResourceName()
                        + " editable=" + target.isEditable() + " offersSetText=" + offersSetText(target)
                        + " visible=" + visible + " screenChanged=" + onScreen + " ok=" + ok
                        + " landed=" + landedText);
            }
            if (!ok || !landedText) {
                /* the node took the action but kept its text (terminals, custom views): type
                   it with the soft keyboard instead */
                String before = screenFingerprint(root);
                if (!typeViaKeyboard(svc, toWrite)) {
                    String ime = imeState(svc);
                    return "Could not write the text into the field (" + ime + ")."
                            + (ime.startsWith("keyboard closed")
                            ? " The keyboard is not up: tap the screen (tap_xy) and try again."
                            : "");
                }
                refreshNode(target);
                boolean landed = textLanded(target, toWrite, beforeText)
                        || !before.equals(screenFingerprint(svc.getRootInActiveWindow()));
                String done = landed
                        ? "Typed with the keyboard: " + toWrite
                        : "Sent the keys of the keyboard for: " + toWrite
                          + " (the text could not be confirmed on the screen)";
                if (!submit) return done;
                return sendEnter(svc, root, "enter") ? done + " and Enter sent"
                        : done + " — but Enter could not be sent (" + NO_ENTER_HINT + ")";
            }
            if (!submit) return "Text written: " + toWrite;
            if (sendEnter(svc, root, "enter")) return "Text written and Enter sent: " + toWrite;
            /* last resort: custom fields such as terminals take a newline in the text as Enter */
            Bundle nl = new Bundle();
            nl.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    toWrite + "\n");
            if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, nl)) {
                return "Text written with a trailing newline: " + toWrite;
            }
            return "Text written: " + toWrite + " — but Enter could not be sent ("
                    + NO_ENTER_HINT + ")";
        } catch (Exception e) {
            return "Error writing: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    /* What to tell the model when Enter cannot be delivered */
    private static final String NO_ENTER_HINT =
            "no text field accepted the IME action and no Enter/Search key was found on the keyboard";

    /* Labels of the soft keyboard's Enter / submit key, per language. Some keyboards call it
       "Enter", others use the action of the field ("Send", "Search", "Done", "Go"...). */
    private static final String[] ENTER_KEY_LABELS = {
            "enter", "intro", "entree", "eingabe", "invio", "return", "⏎", "↵", "↲",
            "send", "enviar", "envoyer", "invia", "senden", "done", "fet", "hecho", "termine",
            "fine", "ok", "go", "next", "següent", "seguent", "siguiente", "suivant", "avanti",
            "seguinte", "weiter", "continuar", "submit", "enviar mensaje"
    };
    /* Labels of the soft keyboard's delete/backspace key, per language */
    private static final String[] DELETE_KEY_LABELS = {
            "del", "delete", "backspace", "esborrar", "esborra", "borrar", "borra", "suprimir",
            "supprimer", "effacer", "cancella", "canc", "löschen", "entf", "apagar", "⌫", "⌧"
    };
    private static final String[] SEARCH_KEY_LABELS = {
            "search", "cercar", "buscar", "rechercher", "cerca", "procurar", "suchen",
            "go", "done", "ok", "anar", "ir"
    };

    /*
     * Presses Enter (or Search) on the current screen. There is no public accessibility API that
     * injects a key event, so the order is:
     *  1. the real Enter/Search key of the soft keyboard, which lives in its own window: it is
     *     what a finger would press and the only thing custom views (terminals, WebViews) obey,
     *  2. the IME action of a text field, but only when the field advertises it
     *     (ACTION_IME_ENTER in its action list): performing it blindly returns true and does
     *     nothing in fields without an editor action.
     */
    private static boolean sendEnter(MongoAccessibilityService svc, AccessibilityNodeInfo root, String key) {
        /* right after opening an app the keyboard may still be animating in, so the keyboard key
           is looked for a few times before giving up */
        for (int attempt = 0; attempt < 3; attempt++) {
            if (tapImeKey(svc, key)) return true;
            if (attempt == 0) {
                AccessibilityNodeInfo focus = root == null ? null
                        : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (imeEnter(focus)) return true;
                if (root != null) {
                    AccessibilityNodeInfo any = findEditableNode(root);
                    if (any != null && any != focus && imeEnter(any)) return true;
                }
            }
            if (attempt < 2) {
                try {
                    Thread.sleep(250);
                } catch (InterruptedException e) {
                    break;
                }
            }
        }
        return false;
    }

    private static boolean imeEnter(AccessibilityNodeInfo node) {
        if (node == null || !node.isEditable()) return false;
        if (android.os.Build.VERSION.SDK_INT < 30) return false;
        try {
            int id = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId();
            if (!offersAction(node, id)) return false;
            return node.performAction(id);
        } catch (Exception e) {
            return false;
        }
    }

    /* true when the node lists the given accessibility action (API 21+) */
    private static boolean offersAction(AccessibilityNodeInfo node, int actionId) {
        try {
            for (AccessibilityNodeInfo.AccessibilityAction a : node.getActionList()) {
                if (a != null && a.getId() == actionId) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static boolean offersSetText(AccessibilityNodeInfo node) {
        return offersAction(node,
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT.getId());
    }

    /* first node that can take text: editable or at least advertising ACTION_SET_TEXT
       (custom views such as terminals or WebViews do not report isEditable()) */
    private static AccessibilityNodeInfo findSetTextNode(AccessibilityNodeInfo node) {
        return findTextNode(node, false);
    }

    /* first node that reports isEditable() (terminals and WebViews often do not) */
    private static AccessibilityNodeInfo findEditableNode(AccessibilityNodeInfo node) {
        return findTextNode(node, true);
    }

    private static AccessibilityNodeInfo findTextNode(AccessibilityNodeInfo node, boolean editableOnly) {
        if (node == null) return null;
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(node);
        int visited = 0;
        while (!queue.isEmpty() && visited < 800) {
            AccessibilityNodeInfo n = queue.poll();
            visited++;
            if (n.isEditable() || (!editableOnly && offersSetText(n))) return n;
            for (int i = 0; i < n.getChildCount(); i++) queue.add(n.getChild(i));
        }
        return null;
    }

    /* state of the soft keyboard, for the messages the model reads */
    private static String imeState(MongoAccessibilityService svc) {
        List<AccessibilityWindowInfo> ws = imeWindows(svc);
        if (!ws.isEmpty()) {
            Rect r = new Rect();
            ws.get(0).getBoundsInScreen(r);
            return "keyboard open [" + r.left + "," + r.top + "][" + r.right + "," + r.bottom + "]";
        }
        return "keyboard closed";
    }

    /* the soft keyboard's own windows (TYPE_INPUT_METHOD), or an empty list */
    private static List<AccessibilityWindowInfo> imeWindows(MongoAccessibilityService svc) {
        List<AccessibilityWindowInfo> out = new ArrayList<>();
        try {
            List<AccessibilityWindowInfo> ws = svc.getWindows();
            if (ws == null) return out;
            for (AccessibilityWindowInfo w : ws) {
                if (w != null && w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) out.add(w);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static AccessibilityNodeInfo windowRoot(AccessibilityWindowInfo w) {
        if (w == null) return null;
        try {
            return w.getRoot();
        } catch (Exception e) {
            return null;
        }
    }

    /* Taps a key of the soft keyboard by its label ("a", "space", "shift", "?123"...) */
    private static boolean tapImeKeyByLabel(MongoAccessibilityService svc, String... labels) {
        String[] want = new String[labels.length];
        for (int i = 0; i < labels.length; i++) want[i] = norm(labels[i]);
        for (AccessibilityWindowInfo w : imeWindows(svc)) {
            AccessibilityNodeInfo root = windowRoot(w);
            if (root != null && tapLabeledKey(svc, root, want)) return true;
        }
        return false;
    }

    /*
     * Types the text by tapping the keys of the soft keyboard, one by one: it is the only way
     * into views that accept ACTION_SET_TEXT and stay empty (terminals).
     */
    private static boolean typeViaKeyboard(MongoAccessibilityService svc, String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                if (!tapImeKey(svc, "enter")) return false;
                continue;
            }
            if (c == ' ') {
                if (!tapImeKeyByLabel(svc, "space")) return false;
                continue;
            }
            boolean upper = Character.isUpperCase(c);
            String label = String.valueOf(Character.toLowerCase(c));
            if (upper && !tapImeKeyByLabel(svc, "shift")) return false;
            if (tapImeKeyByLabel(svc, label)) continue;
            /* digits and symbols are on the second page of the keyboard */
            if (!tapImeKeyByLabel(svc, "?123") && !tapImeKeyByLabel(svc, "sym")) return false;
            if (upper && !tapImeKeyByLabel(svc, "shift")) return false;
            if (!tapImeKeyByLabel(svc, label)) return false;
            tapImeKeyByLabel(svc, "abc");
        }
        return true;
    }

    /* true when the field really holds what we set: some views accept ACTION_SET_TEXT and
       stay empty (terminals) */
    /*
     * true when the field really holds what we set. An empty field is a no-op (terminals stop
     * there), and a field that still shows the text it had before did not take the action; if
     * the text changed at all it landed (filters may truncate it, password fields mask it).
     */
    private static boolean textLanded(AccessibilityNodeInfo node, String expected, String before) {
        if (expected.isEmpty()) return true;
        CharSequence cur = node.getText();
        String got = cur == null ? "" : cur.toString();
        if (got.isEmpty()) return false;
        if (got.equals(expected)) return true;
        return !got.equals(before);
    }

    /* reads the node again: the snapshot taken before typing has the old text */
    private static void refreshNode(AccessibilityNodeInfo node) {
        try {
            node.refresh();
        } catch (Exception ignored) {}
    }

    /*
     * Digest of what the screen shows. Terminals and custom views keep the typed text in
     * another view, so the field stays empty: comparing this before and after typing tells
     * whether the keys really went somewhere.
     */
    private static String screenFingerprint(AccessibilityNodeInfo root) {
        if (root == null) return "";
        StringBuilder sb = new StringBuilder();
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        int visited = 0;
        while (!queue.isEmpty() && visited < 400) {
            AccessibilityNodeInfo n = queue.poll();
            visited++;
            if (n == null) continue;
            CharSequence t = n.getText();
            if (t != null) sb.append(t);
            CharSequence d = n.getContentDescription();
            if (d != null) sb.append(d);
            for (int i = 0; i < n.getChildCount(); i++) queue.add(n.getChild(i));
        }
        return sb.length() + ":" + sb.toString().hashCode();
    }

    private static boolean tapImeKey(MongoAccessibilityService svc, String key) {
        String[] labels = "search".equals(key) ? SEARCH_KEY_LABELS : ENTER_KEY_LABELS;
        int screenW = svc.getResources().getDisplayMetrics().widthPixels;
        List<AccessibilityWindowInfo> windows = imeWindows(svc);
        for (AccessibilityWindowInfo w : windows) {
            AccessibilityNodeInfo root = windowRoot(w);
            if (root == null) continue;
            if (tapLabeledKey(svc, root, labels)) return true;
            Rect wb = new Rect();
            w.getBoundsInScreen(wb);
            if (tapCornerKey(svc, root, wb)) return true;
        }
        /* some keyboards draw the keys without exposing nodes at all: a full width keyboard
           has the Enter/Search key in the right end of its bottom row */
        for (AccessibilityWindowInfo w : windows) {
            Rect wb = new Rect();
            w.getBoundsInScreen(wb);
            if (wb.width() > screenW * 0.9f && wb.height() > 0) {
                int x = wb.left + Math.round(wb.width() * 0.90f);
                int y = wb.top + Math.round(wb.height() * 0.90f);
                if (Diag.on()) {
                    Diag.d("keyboard '" + key + "' key tapped by position: " + x + "," + y);
                }
                if (tapGesture(svc, x, y)) return true;
            }
        }
        return false;
    }

    /*
     * The Enter/Search key is the right-most control of the bottom row. When the keys are
     * exposed but without a usable label, the right-most node of that corner is pressed.
     */
    private static boolean tapCornerKey(MongoAccessibilityService svc, AccessibilityNodeInfo root,
                                        Rect win) {
        if (win.width() <= 0 || win.height() <= 0) return false;
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        int visited = 0;
        AccessibilityNodeInfo best = null;
        Rect bestRect = null;
        while (!queue.isEmpty() && visited < 400) {
            AccessibilityNodeInfo n = queue.poll();
            visited++;
            if (n == null) continue;
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.width() > 0 && r.height() > 0
                    && r.left > win.left + win.width() * 0.72f
                    && r.top > win.top + win.height() * 0.72f) {
                if (best == null || r.right > bestRect.right) {
                    best = n;
                    bestRect = r;
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) queue.add(n.getChild(i));
        }
        return best != null && clickNode(svc, best);
    }

    /* Breadth-first search of the keyboard window for a key with one of the given labels */
    private static boolean tapLabeledKey(MongoAccessibilityService svc, AccessibilityNodeInfo root,
                                         String[] labels) {
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        int visited = 0;
        AccessibilityNodeInfo partial = null;
        while (!queue.isEmpty() && visited < 400) {
            AccessibilityNodeInfo n = queue.poll();
            visited++;
            if (n == null) continue;
            String t = n.getText() != null ? norm(n.getText().toString()) : "";
            String d = n.getContentDescription() != null ? norm(n.getContentDescription().toString()) : "";
            for (String l : labels) {
                if (t.equals(l) || d.equals(l)) {
                    if (clickNode(svc, n)) return true;
                }
                if (partial == null && l.length() >= 3) {
                    if (!t.isEmpty() && t.contains(l) && t.length() <= l.length() + 12) partial = n;
                    else if (!d.isEmpty() && d.contains(l) && d.length() <= l.length() + 12) partial = n;
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) queue.add(n.getChild(i));
        }
        return partial != null && clickNode(svc, partial);
    }

    private static boolean clickNode(MongoAccessibilityService svc, AccessibilityNodeInfo node) {
        /* keyboard keys are virtual accessibility nodes: they may expose the click action or
           only their bounds, which is where the finger has to land */
        if (node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        if (r.width() > 0 && r.height() > 0) {
            return tapGesture(svc, (r.left + r.right) / 2, (r.top + r.bottom) / 2);
        }
        return false;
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
                return svc.performGlobalAction(code) ? "Done: " + key : "Could not press " + key;
            }
            AccessibilityNodeInfo root = svc.getRootInActiveWindow();
            if (root == null) return "Cannot read the current screen.";
            if ("delete".equals(key) || "esborrar".equals(key)) {
                AccessibilityNodeInfo focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (focus == null || !focus.isEditable()) {
                    /* many apps (terminals, custom views, WebViews) do not report an input focus
                       or do not mark the view as editable */
                    focus = findEditableNode(root);
                    if (focus == null) focus = findSetTextNode(root);
                }
                if (focus != null && focus.isEditable()) {
                    CharSequence cur = focus.getText();
                    String s = cur != null ? cur.toString() : "";
                    if (!s.isEmpty()) {
                        Bundle b = new Bundle();
                        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                                s.substring(0, s.length() - 1));
                        if (focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) {
                            return "Deleted the last character";
                        }
                    }
                }
                /* the text may live outside the field (terminals): press the keyboard's delete key */
                if (tapImeKeyByLabel(svc, DELETE_KEY_LABELS)) {
                    return "Pressed the delete key of the keyboard";
                }
                return "Could not delete: no editable field is focused and no delete key was found "
                        + "on the keyboard (" + imeState(svc) + ").";
            }
            if ("enter".equals(key) || "search".equals(key)) {
                if (sendEnter(svc, root, key)) return "Done: " + key;
                return "Could not send '" + key + "' (" + NO_ENTER_HINT + "; "
                        + imeState(svc) + ").";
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
            if (visible.size() > limit) sb.append("... and ").append(visible.size() - limit).append(" more\n");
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
        /* deleting the conversation that is on screen must clear the chat as well */
        boolean wasActive = Sessions.isActive(s.id);
        boolean ok = Sessions.delete(ctx, s.id);
        if (!ok) return "Error: could not delete the session " + s.id + ".";
        if (wasActive) MainActivity.selfClearLog();
        return "Session " + s.id + " \"" + title + "\" deleted (first " + Sessions.date(s.created)
                + ", " + Sessions.turns(s) + " turns)"
                + (wasActive ? ". The chat on screen was cleared and the next message starts a "
                        + "new conversation." : ".");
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

    /* Bytes of an image given by URL, local path/content:// URI or the latest screenshot/photo
       on the phone; when it cannot be read, `error` carries the message for the model. */
    private static final class LoadedImage {
        byte[] bytes;
        String name = "";
        String error;
    }

    private static LoadedImage loadImage(Context ctx, String url, String path, String latest) {
        LoadedImage img = new LoadedImage();
        try {
            if (!url.isEmpty()) {
                img.bytes = downloadImage(url);
                if (img.bytes == null) {
                    img.error = "Error: could not download the image from the URL.";
                    return img;
                }
                img.name = url;
            } else {
                Uri uri;
                if (!path.isEmpty()) {
                    if (path.startsWith("content://")) {
                        /* MediaStore and file providers: the system only grants what the app may read */
                        uri = Uri.parse(path);
                    } else {
                        String file = path.startsWith("file://") ? Uri.parse(path).getPath() : path;
                        if (file == null || !isAllowedImagePath(ctx, file)) {
                            img.error = "Error: the path is not allowed. A local image can only be read "
                                    + "from the app's own storage (assistant screenshot, images shown in the "
                                    + "chat) or from shared storage (photos and screenshots), or as a "
                                    + "content:// URI. Use url= for a web image or latest= for the newest "
                                    + "screenshot/photo.";
                            return img;
                        }
                        uri = Uri.fromFile(new File(file));
                    }
                } else {
                    String kind = latest.isEmpty() ? "any" : latest;
                    if (!hasImageReadPermission(ctx)) {
                        /* asked now, on the UI thread, instead of at app start */
                        MainActivity.requestImagesPermission();
                        img.error = "Error: missing permission to read images from the phone. MongoIA "
                                + "has just asked the user to grant the photos/storage permission: "
                                + "ask the user to accept it and try again.";
                        return img;
                    }
                    uri = latestImageUri(ctx, kind);
                    if (uri == null) {
                        img.error = "No image found (" + kind + ") on the phone.";
                        return img;
                    }
                }
                img.bytes = readImageUri(ctx, uri);
                if (img.bytes == null) {
                    img.error = "Error: could not read the image.";
                    return img;
                }
                img.name = uri.getLastPathSegment() != null ? uri.getLastPathSegment() : "image";
            }
        } catch (SecurityException se) {
            img.error = "Error: missing permission to read the image ("
                    + se.getClass().getSimpleName() + ").";
            return img;
        } catch (Exception e) {
            img.error = "Error reading the image: " + e.getClass().getSimpleName() + ": " + e.getMessage();
            return img;
        }
        if (img.bytes.length == 0) {
            img.error = "Error: the image is empty.";
            return img;
        }
        if (img.bytes.length > MAX_IMAGE_BYTES) {
            img.error = "Error: the image is too large (max 32 MiB).";
            return img;
        }
        return img;
    }

    /*
     * Local paths are only accepted inside the app's own storage (the assistant screenshot and
     * the images shown in the chat) and inside shared storage the user can see (photos,
     * screenshots). Anything else - the private data of other apps, system paths - is refused:
     * whatever is read here can be sent to the vision API.
     */
    private static boolean isAllowedImagePath(Context ctx, String path) {
        try {
            String canonical = new File(path).getCanonicalPath();
            String[] roots = {
                    ctx.getCacheDir().getCanonicalPath(),
                    ctx.getFilesDir().getCanonicalPath(),
                    android.os.Environment.getExternalStorageDirectory().getCanonicalPath()
            };
            for (String root : roots) {
                if (canonical.equals(root) || canonical.startsWith(root + File.separator)) return true;
            }
        } catch (Exception ignored) {}
        return false;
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

        LoadedImage img = loadImage(ctx, url, path, latest);
        if (img.error != null) return img.error;
        if (detectImageMime(img.bytes) == null) {
            return "Error: the file is not a JPEG, PNG, GIF or WebP image.";
        }

        ImagePreviewListener listener = imageListener;
        if (listener == null) return "Error: the chat is not available to show the image.";
        try {
            listener.onImage(img.bytes, caption);
        } catch (Exception e) {
            return "Error showing the image: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        return "Image shown to the user in the chat (" + img.name + "). Tap it to open it.";
    }

    private static String analyzeImage(Context ctx, JSONObject args) {
        String prompt = args.optString("prompt", "").trim();
        if (prompt.isEmpty()) prompt = "Describe this image in detail.";
        String url = args.optString("url", "").trim();
        String path = args.optString("path", "").trim();
        String latest = args.optString("latest", "").trim().toLowerCase(Locale.ROOT);
        String detail = args.optString("detail", "auto").trim().toLowerCase(Locale.ROOT);
        if (!detail.matches("auto|low|high|original")) detail = "auto";

        LoadedImage img = loadImage(ctx, url, path, latest);
        if (img.error != null) return img.error;
        String mime = detectImageMime(img.bytes);
        if (mime == null) {
            return "Error: the file is not a JPEG, PNG, GIF or WebP image supported by DeepSeek.";
        }

        /* show the image thumbnail in the chat */
        ImagePreviewListener listener = imageListener;
        if (listener != null) {
            try {
                listener.onImage(img.bytes, "");
            } catch (Exception ignored) {}
        }

        try {
            String answer = DeepSeekClient.visionSync(ctx, prompt, img.bytes, mime, detail);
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
