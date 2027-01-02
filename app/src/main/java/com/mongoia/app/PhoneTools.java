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
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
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
    static final int REQ_NONE = 0;
    static final int REQ_A11Y = 1;
    static final int REQ_NOTIF = 2;
    /* needs the Assistant option (a special permission) but checks it in its own handler */
    static final int REQ_ASSISTANT = 3;

    /* Settings toggles (preferences "mongoia"): Agent is the master switch of every tool call;
       Assistant allows the tools that need Android's assistant permissions (accessibility,
       notification access, modify system settings) */
    static final String PREF_AGENT = "agent_enabled";
    static final String PREF_ASSISTANT = "assistant_enabled";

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
                REQ_ASSISTANT, PhoneTools::setBrightness));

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

        add(new Tool("cast_list",
                "List the Chromecast / Google Cast devices on the same Wi-Fi network, with their "
                        + "name and whether one is connected. Use it before cast_connect, or when "
                        + "the user asks which television or speaker can be cast to.",
                "cast chromecast cromo tv televisio televisió television pantalla screen emetre emitir "
                        + "transmetre retransmetre dispositius dispositivos google cast llistar",
                """
                {"type":"object","properties":{}}
                """,
                PhoneTools::castList));

        add(new Tool("cast_connect",
                "Connect to a Chromecast device (the name comes from cast_list; a part of the name "
                        + "is enough). Once connected, cast_play sends media to it and cast_control "
                        + "drives the playback. If another app is casting to the device the tool "
                        + "refuses and says what is playing: a Chromecast runs one receiver app at "
                        + "a time, so taking the device over STOPS that app and its playback. To "
                        + "pause or seek what is already playing there, use cast_control without "
                        + "connecting. Never pass force=true on your own: ask the user first "
                        + "(ask_user) and only call it again with force=true when they say yes.",
                "cast chromecast connect connectar enllacar enllaçar emparellar tv televisio televisió "
                        + "pantalla connect to device",
                """
                {"type":"object","properties":{"device":{"type":"string","description":"Name of the Chromecast device as shown by cast_list."},"force":{"type":"boolean","description":"Take the device over even if another app is casting to it. That app and its playback stop. Only with the user's explicit yes."}},"required":["device"]}
                """,
                PhoneTools::castConnect));

        add(new Tool("cast_disconnect",
                "Disconnect from the Chromecast; what was playing on the television carries on "
                        + "(use cast_control stop to stop it).",
                "cast chromecast desconnectar disconnect desenllacar tallar aturar sortir",
                """
                {"type":"object","properties":{}}
                """,
                PhoneTools::castDisconnect));

        add(new Tool("cast_play",
                "Play a media on the connected Chromecast: an https URL, or the path of a file of "
                        + "the phone (Download/MongoIA/... or /sdcard/...). A file of the phone is "
                        + "served by a small web server that only lives while it plays (its folder, "
                        + "on the Wi-Fi address and a random port, with an unguessable path), so "
                        + "the Chromecast can fetch it; the server stops with cast_control stop "
                        + "or cast_disconnect. The title is what the television shows, as the user "
                        + "wants it; when none is given the title, artist, album, track and year are "
                        + "read from the tags of the file (ID3, MP4 atoms...).",
                "cast chromecast reproduir play posar engegar video vídeo pelicula pel·lícula musica música "
                        + "youtube stream tv televisio televisió emetre",
                """
                {"type":"object","properties":{"url":{"type":"string","description":"https URL of the media, or the path of a file of the phone (e.g. Download/MongoIA/song.mp3)."},"title":{"type":"string","description":"Optional title shown on the television, whatever the user wants."},"content_type":{"type":"string","description":"Optional MIME type (e.g. video/mp4, audio/mpeg); guessed from the URL or the extension when missing."}},"required":["url"]}
                """,
                PhoneTools::castPlay));

        add(new Tool("cast_control",
                "Control what is playing on a Chromecast: play, pause, stop, mute, unmute, seek "
                        + "(value in seconds) or volume (value 0-100). It works with or without a "
                        + "connection: with a session of MongoIA it drives our playback, and with "
                        + "none it sends the command to the app that is already playing on the "
                        + "device (pause, seek... without stopping it: no need to connect).",
                "cast chromecast pausa pausar pause play reproduir stop aturar mute silenci volume "
                        + "seek saltar endavant enrere segons",
                """
                {"type":"object","properties":{"action":{"type":"string","enum":["play","pause","stop","mute","unmute","seek","volume"],"description":"What to do."},"value":{"type":"number","description":"Seconds for seek, 0-100 for volume."},"device":{"type":"string","description":"Optional: the Chromecast to send it to when MongoIA has no session (the one in cast_list)."}},"required":["action"]}
                """,
                PhoneTools::castControl));

        add(new Tool("cast_status",
                "What the Chromecast is doing: the connected device, its volume, the state (playing, "
                        + "paused, buffering), the title and the position of what is playing. It also "
                        + "works with no connection: it reads what another app is playing on a known "
                        + "device (title, state, position, duration) without interrupting it, so use "
                        + "it to answer questions about the television instead of connecting.",
                "cast chromecast estat estado state que reprodueix que sona que suena quan queda "
                        + "volum duracio durada posicio posició",
                """
                {"type":"object","properties":{}}
                """,
                PhoneTools::castStatus));

        add(new Tool("open_camera",
                "Open the camera app (the normal camera: the pictures it takes are saved to the "
                        + "gallery). To take a photo: open_camera, wait a moment, inspect_screen, "
                        + "tap_text 'Shutter button', wait a couple of seconds, then "
                        + "show_image(latest='photo') (it waits for the picture that was just "
                        + "taken and fails when none was saved instead of showing an old one).",
                "camera càmera camara foto fotos fer una foto selfie",
                """
                {"type":"object","properties":{}}
                """,
                PhoneTools::openCamera));

        add(new Tool("analyze_image",
                "Understand an image using DeepSeek's vision model (deepseek-flash): describe it or answer a question "
                        + "about it. Provide the image as an https:// URL, a local file path, or use the latest "
                        + "screenshot / photo on the phone when no url or path is given.",
                "imatge imagen image imatges fotos foto foto captura captura pantalla screenshot pantalla screen analitzar analizar analisa vision visio veure mirar descriure descriure imatge llegir texte text imatge ocr que hi ha",
                """
                {"type":"object","properties":{"prompt":{"type":"string","description":"Question or instruction about the image (e.g. 'What is in this image?' or 'Read the text on the screen')."},"url":{"type":"string","description":"https:// URL of the image."},"path":{"type":"string","description":"Path of an image in shared storage (photos, screenshots) or in MongoIA's own storage, or a content:// URI."},"latest":{"type":"string","enum":["screenshot","photo","any"],"description":"Use the latest screenshot, photo or any image on the phone when no url/path is given. screenshot = the newest screen capture: the assistant's invocation screenshot or the screenshots folder, whichever is newer."},"detail":{"type":"string","enum":["auto","low","high","original"],"description":"Image detail level (default auto)."}},"required":["prompt"]}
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
                "Perform a global phone action using the accessibility service: back, home, recents, notifications (open notification shade), quick_settings, lock_screen, screenshot, power_dialog, split_screen. screenshot waits for the file and returns its path: pass that path to analyze_image or show_image.",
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

        add(new Tool("app_foreground",
                "Bring MongoIA itself back to the foreground (undo app_background) so the user sees "
                        + "the chat again. It only works when MongoIA is the phone's digital assistant "
                        + "or has the 'Display over other apps' permission.",
                "primer pla primerplano foreground tornar tornar a mongoia mostrar recuperar obrir "
                        + "finestra front sortir del fons amagar invers",
                """
                {"type":"object","properties":{}}
                """,
                PhoneTools::appForeground));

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
                {"type":"object","properties":{"url":{"type":"string","description":"https:// URL of the image."},"path":{"type":"string","description":"Path of an image in shared storage (photos, screenshots) or in MongoIA's own storage, or a content:// URI."},"latest":{"type":"string","enum":["screenshot","photo","any"],"description":"Instead of url/path: the latest screenshot or photo on the phone. screenshot = the newest screen capture: the assistant's invocation screenshot or the screenshots folder, whichever is newer."},"caption":{"type":"string","description":"Optional text shown under the image."}}}
                """,
                PhoneTools::showImage));

        add(new Tool("write_file",
                "Write a text file on the phone and return its path. A relative path (e.g. "
                        + "'notes/todo.txt') is saved in the shared Download/MongoIA folder, visible in the "
                        + "Files app and to other apps; an absolute path under /sdcard/Download/... or "
                        + "/sdcard/Documents/... goes to that folder (on Android 10+ through MediaStore, "
                        + "replacing a file with the same name); paths inside MongoIA's own folders are "
                        + "written directly. The file is replaced unless append=true. Max 200000 characters.",
                "escriure escriure arxiu arxius fitxer fitxers crear guardar desar salvar file write "
                        + "save create text txt notes nota notes document document",
                """
                {"type":"object","properties":{"path":{"type":"string","description":"File path: relative to Download/MongoIA (e.g. 'notes/todo.txt') or absolute (e.g. '/sdcard/Download/foo.txt')."},"content":{"type":"string","description":"Text to write (UTF-8)."},"append":{"type":"boolean","description":"true appends to an existing file instead of replacing it."}},"required":["path","content"]}
                """,
                PhoneTools::writeFile));

        add(new Tool("read_file",
                "Read a text file on the phone and return its content. Same paths as write_file: a "
                        + "relative path is looked up in Download/MongoIA ('notes/todo.txt'), an absolute "
                        + "path (/sdcard/... included) as given. Returns the whole text, or a slice when "
                        + "offset / max_chars are given (a note at the end tells the next offset when it "
                        + "is cut). Text files only, max 8 MiB; for a PDF, DOCX, ODT or EPUB use "
                        + "read_document.",
                "llegir llegir arxiu arxius fitxer fitxers contingut text notes llegir fitxer mostrar "
                        + "contingut read file content cat view show text txt notes",
                """
                {"type":"object","properties":{"path":{"type":"string","description":"File path: relative to Download/MongoIA (e.g. 'notes/todo.txt') or absolute (e.g. '/sdcard/Download/foo.txt')."},"offset":{"type":"integer","description":"Character offset to start reading from (default 0)."},"max_chars":{"type":"integer","description":"Maximum number of characters to return (default 20000, max 200000)."}},"required":["path"]}
                """,
                PhoneTools::readFile));

        add(new Tool("read_document",
                "Read the text of a document on the phone: PDF, DOCX (Word), ODT (LibreOffice/Writer) "
                        + "and EPUB. Tables come out with a tab between the cells. Same paths as "
                        + "read_file: a relative path is looked up in Download/MongoIA ('contracte.pdf'), "
                        + "an absolute path (/sdcard/... included) as given. Returns the whole text, or a "
                        + "slice when offset / max_chars are given (a note at the end tells the next "
                        + "offset when it is cut). Max 32 MiB. A scanned PDF without a text layer has no "
                        + "text to return.",
                "llegir document documents pdf docx word odt odt writer llibre llibres epub ebook "
                        + "contracte informe factura text extreure llegir document read document pdf "
                        + "docx odt epub file text extract",
                """
                {"type":"object","properties":{"path":{"type":"string","description":"File path: relative to Download/MongoIA (e.g. 'contracte.pdf') or absolute (e.g. '/sdcard/Download/contract.pdf')."},"offset":{"type":"integer","description":"Character offset to start reading from (default 0)."},"max_chars":{"type":"integer","description":"Maximum number of characters to return (default 20000, max 200000)."},"password":{"type":"string","description":"Password of a protected PDF, only when the user gave it."}},"required":["path"]}
                """,
                PhoneTools::readDocument));

        add(new Tool("append_file",
                "Append text to the end of a file on the phone (the file is created if it does not "
                        + "exist yet). Same paths as write_file: relative to Download/MongoIA or absolute. "
                        + "Max 200000 characters.",
                "afegir agregar append afegir text arxiu fitxer al final append file add write afegir "
                        + "contingut",
                """
                {"type":"object","properties":{"path":{"type":"string","description":"File path: relative to Download/MongoIA (e.g. 'notes/todo.txt') or absolute (e.g. '/sdcard/Download/foo.txt')."},"content":{"type":"string","description":"Text to append (UTF-8)."}},"required":["path","content"]}
                """,
                PhoneTools::appendFile));

        add(new Tool("trunc_file",
                "Truncate a file on the phone: by default empties it (0 bytes); with bytes=N keeps only "
                        + "the first N bytes. Same paths as write_file. The file must exist.",
                "truncar retallar tallar buidar esborrar contingut truncate trunc file empty clear "
                        + "wipe cut shorten buidar fitxer",
                """
                {"type":"object","properties":{"path":{"type":"string","description":"File path: relative to Download/MongoIA or absolute."},"bytes":{"type":"integer","description":"Bytes to keep from the start (default 0: the file is emptied)."}},"required":["path"]}
                """,
                PhoneTools::truncFile));

        add(new Tool("remove_file",
                "Delete a file on the phone (not folders). Same paths as write_file. On Android 10+ "
                        + "MongoIA can only delete files it created in the shared storage.",
                "esborrar eliminar borrar remove delete fitxer arxiu file unlink esborrar fitxer "
                        + "suprimir borrar",
                """
                {"type":"object","properties":{"path":{"type":"string","description":"File path: relative to Download/MongoIA or absolute."}},"required":["path"]}
                """,
                PhoneTools::removeFile));

        add(new Tool("list_files",
                "List the files and folders of a folder on the phone (name and size). The default "
                        + "folder is Download/MongoIA, where write_file saves relative paths. Relative "
                        + "paths are looked up in Download/MongoIA ('' for the folder itself), absolute "
                        + "paths as given. Use it before read_file/analyze_image when the file name is "
                        + "not known.",
                "llistar llistar fitxers arxius carpeta directori contingut quins fitxers hi ha list "
                        + "files folder directory ls dir browse",
                """
                {"type":"object","properties":{"path":{"type":"string","description":"Folder to list: relative to Download/MongoIA (default: that folder) or absolute (e.g. '/sdcard/Download')."},"limit":{"type":"integer","description":"Maximum number of entries to return (default 100)."}}}
                """,
                PhoneTools::listFiles));

        add(new Tool("show_file",
                "Show a file from the phone in the chat as an attachment (file icon + name); tapping it "
                        + "opens the system dialog to choose which app opens it. Use it to offer a file "
                        + "created with write_file or any readable file on the phone. Relative paths are "
                        + "looked up in Download/MongoIA, absolute paths (/sdcard/... included) as given.",
                "mostrar ensenyar arxiu arxius fitxer fitxers document documents adjunt adjuntar obrir "
                        + "file files show open attach attachment download",
                """
                {"type":"object","properties":{"path":{"type":"string","description":"File path: relative to Download/MongoIA or absolute (e.g. '/sdcard/Download/foo.pdf')."}},"required":["path"]}
                """,
                PhoneTools::showFile));

        add(new Tool("show_formula",
                "Draw a maths formula in the chat, rendered on the phone (no internet, nothing leaves "
                        + "the device). LaTeX subset: \\frac{a}{b}, \\sqrt{x} and \\sqrt[n]{x}, ^ and _ "
                        + "super/subscripts, Greek letters (\\alpha, \\Omega...), common symbols (\\times, "
                        + "\\leq, \\sum, \\int, \\infty, \\partial, arrows...), function names (\\sin, \\log), "
                        + "\\text{...}, \\left ... \\right delimiters and matrix / pmatrix / bmatrix / "
                        + "vmatrix / Bmatrix environments. Use it for complex formulas: the answer text "
                        + "only supports plain Markdown, so LaTeX written there shows as raw text.",
                "formula formule formulas formule equacio equació ecuación equation math latex matematicas "
                        + "matematiques matematiques dibuixar mostrar render equation frac arrel sqrt integral "
                        + "sumatoria suma fraccio",
                """
                {"type":"object","properties":{"latex":{"type":"string","description":"The formula in the supported LaTeX subset."}},"required":["latex"]}
                """,
                PhoneTools::showFormula));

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

        add(new Tool("set_todo_list",
                "Create the pending task list shown to the user in a panel just above the chat text box. "
                        + "Each task appears with a checkbox; use update_todo_list to mark tasks done or "
                        + "pending, add or remove tasks, or clear the list. Use it to show the steps of a "
                        + "multi-step job and keep the user informed of the progress. An empty array "
                        + "removes the list.",
                "tasques tareas todo to-do tasks llista lista list pendents pendientes pending crear crear "
                        + "mostrar plan pla passos pasos checklist afers quefer",
                """
                {"type":"object","properties":{"tasks":{"type":"array","items":{"type":"string"},"description":"The tasks, in order (replaces any previous list)."}},"required":["tasks"]}
                """,
                PhoneTools::setTodoList));

        add(new Tool("update_todo_list",
                "Modify the pending task list shown to the user above the chat text box: mark tasks "
                        + "completed (done) or pending again (undone), remove tasks, add new tasks at the end, "
                        + "or delete the whole list (clear). Task indexes are 1-based and refer to the list "
                        + "as it was before this call (the numbering returned by the last set_todo_list / "
                        + "update_todo_list). Returns the resulting list.",
                "tasques tareas todo tasks llista lista pendents marcar completar completada feta fet "
                        + "desmarcar pendent afegir treure esborrar eliminar llista sencera buidar clear "
                        + "remove add done undone complete uncheck status progress actualitzar update modify",
                """
                {"type":"object","properties":{"done":{"type":"array","items":{"type":"integer"},"description":"1-based indexes of tasks to mark completed."},"undone":{"type":"array","items":{"type":"integer"},"description":"1-based indexes of tasks to mark pending again."},"remove":{"type":"array","items":{"type":"integer"},"description":"1-based indexes of tasks to remove from the list."},"add":{"type":"array","items":{"type":"string"},"description":"New tasks to add at the end of the list."},"clear":{"type":"boolean","description":"true deletes the whole list (done/undone/remove are ignored; combine with add to start a new list)."}}}
                """,
                PhoneTools::updateTodoList));

        add(new Tool("ask_user",
                "Ask the user a question and let them answer by tapping: the dialog shows the question "
                        + "and one element per option — buttons when a single option can be chosen (one tap "
                        + "answers), checkboxes plus a confirm button when multiple=true. Without options "
                        + "the user types a free answer. Use it to clarify something, confirm a risky action "
                        + "or let the user pick between alternatives instead of guessing. Blocks until the "
                        + "user answers or cancels; the result is the answer or that the user did not answer.",
                "preguntar pregunta usuari usuaria opcions triar escollir questionari enquesta aclarir "
                        + "confirmar dialog dialeg botons caselles radial ask user question options choices "
                        + "choose pick confirm clarify survey prompt dialog buttons checkbox radio",
                """
                {"type":"object","properties":{"question":{"type":"string","description":"The question, short and clear, in the user's language."},"options":{"type":"array","items":{"type":"string"},"description":"Answer options: buttons for a single choice, checkboxes when multiple=true. Omit for a free-text answer."},"multiple":{"type":"boolean","description":"true: several options can be selected (checkboxes); false (default): only one (buttons)."}},"required":["question"]}
                """,
                PhoneTools::askUser));

        add(new Tool("list_skills",
                "List the skills of this phone: the detailed guides (one per app) that tell you how to "
                        + "work in that app on this device. Use it to know what you can do with an app "
                        + "before promising something, and to see which guides load_skill can load. The "
                        + "skill of the app on screen is already applied to you.",
                "skills habilitats llistar llista guies guia manuals manual disponibles apps aplicacions "
                        + "que saps fer que saps saber coneixes coneixements skills list which guides",
                """
                {"type":"object","properties":{}}
                """,
                PhoneTools::listSkills));

        add(new Tool("load_skill",
                "Load the full guide (skill) of an app so you can work in it with precision: its "
                        + "screens, labels, steps and traps. The skill of the app that is on screen is "
                        + "applied automatically; use this one for any other app (call list_skills to see "
                        + "them, then give the app name or the package). The skill stays in your "
                        + "instructions for the rest of the conversation.",
                "skill habilitat carregar carrega carregar guia guies apren aprendre saber com es fa "
                        + "load guide learn how to use app aplicació",
                """
                {"type":"object","properties":{"skill":{"type":"string","description":"App name or package of the skill, e.g. 'Google Drive' or 'com.google.android.apps.docs'."}},"required":["skill"]}
                """,
                PhoneTools::loadSkill));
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
        /* the skills loaded with load_skill belong to the session too */
        Skills.reset();
    }

    /** tools sent to the API: search_tool + the tools already loaded in this session. */
    public static JSONArray toolsForRequest(Context ctx) {
        JSONArray arr = new JSONArray();
        if (!agentEnabled(ctx)) return arr;
        java.util.Set<String> loaded;
        synchronized (LOADED_LOCK) {
            loaded = new HashSet<>(LOADED);
        }
        arr.put(searchToolDef());
        for (Tool t : CATALOG) {
            if (loaded.contains(t.name) && requirementMet(ctx, t)) arr.put(toolDef(t));
        }
        return arr;
    }

    /* every tool name in the catalog, in order (the tests check every one has a test) */
    static List<String> toolNames() {
        List<String> names = new ArrayList<>();
        for (Tool t : CATALOG) names.add(t.name);
        return names;
    }

    /* the requirement of a catalog tool (-1 if the name is unknown) */
    static int requirementOf(String name) {
        Tool t = BY_NAME.get(name);
        return t == null ? -1 : t.requirement;
    }

    /* the app on screen, either from the active window or from the last window event */
    private static String foregroundPackage(MongoAccessibilityService svc) {
        try {
            AccessibilityNodeInfo root = svc.getRootInActiveWindow();
            if (root != null && root.getPackageName() != null) {
                String pkg = root.getPackageName().toString();
                /* with the keyboard open the active window is the keyboard: the app on screen
                   is the one under it (and the keyboard is not what the guard must judge) */
                if (!MongoAccessibilityService.isInputMethodPackage(pkg)) return pkg;
            }
        } catch (Exception ignored) {}
        String under = appWindowPackage(svc);
        if (under != null) return under;
        return MongoAccessibilityService.foregroundPackage();
    }

    /* package of the app window on screen (the active one, else the first that is not an
       input method), or null */
    private static String appWindowPackage(MongoAccessibilityService svc) {
        try {
            List<AccessibilityWindowInfo> ws = svc.getWindows();
            if (ws == null) return null;
            String first = null;
            for (AccessibilityWindowInfo w : ws) {
                if (w == null || w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
                AccessibilityNodeInfo root = windowRoot(w);
                if (root == null || root.getPackageName() == null) continue;
                String pkg = root.getPackageName().toString();
                if (MongoAccessibilityService.isInputMethodPackage(pkg)) continue;
                if (w.isActive() || w.isFocused()) return pkg;
                if (first == null) first = pkg;
            }
            return first;
        } catch (Exception e) {
            return null;
        }
    }

    /* blocks any interaction/read when the app on screen is protected */
    private static String protectedScreenGuard(Context ctx, MongoAccessibilityService svc) {
        String pkg = foregroundPackage(svc);
        if (ProtectedApps.isProtected(ctx, pkg)) return ProtectedApps.blockedMessage(ctx, pkg);
        return null;
    }

    static boolean agentEnabled(Context ctx) {
        if (ctx == null) return true;
        try {
            return ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                    .getBoolean(PREF_AGENT, true);
        } catch (Exception e) {
            return true;
        }
    }

    /* Assistant only makes sense with Agent on: Agent=off forces Assistant off */
    static boolean assistantEnabled(Context ctx) {
        if (ctx == null) return true;
        try {
            return agentEnabled(ctx) && ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                    .getBoolean(PREF_ASSISTANT, true);
        } catch (Exception e) {
            return true;
        }
    }

    /* Whether the Settings toggles allow a tool: Agent switches every tool call on or off, and
       the tools that need Android's assistant permissions also need Assistant. */
    static boolean allowedBySettings(boolean agentOn, boolean assistantOn, int requirement) {
        if (!agentOn) return false;
        return requirement == REQ_NONE || assistantOn;
    }

    private static boolean toolAllowed(Context ctx, Tool t) {
        return allowedBySettings(agentEnabled(ctx), assistantEnabled(ctx), t.requirement);
    }

    /* the Android side of the requirement: the option enabled on the device */
    private static boolean permissionMet(Context ctx, Tool t) {
        switch (t.requirement) {
            case REQ_A11Y:
                return DeviceAccess.isAccessibilityEnabled(ctx);
            case REQ_NOTIF:
                return DeviceAccess.isNotificationAccessEnabled(ctx);
            default:
                return true;
        }
    }

    private static boolean requirementMet(Context ctx, Tool t) {
        return toolAllowed(ctx, t) && permissionMet(ctx, t);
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

        if (!agentEnabled(ctx)) {
            return "Error: tool calls are disabled (the Agent option is off in Settings).";
        }
        if (SEARCH_TOOL_NAME.equals(name)) {
            return searchAndLoad(ctx, args.optString("query", ""));
        }

        Tool t = BY_NAME.get(name);
        if (t == null) return "Error: unknown tool: " + name;
        if (!toolAllowed(ctx, t)) return "Error: the tool " + name + " is not available.";
        if (!permissionMet(ctx, t)) return requirementDisabledMessage(t);
        synchronized (LOADED_LOCK) {
            LOADED.add(name);
        }
        try {
            return t.handler.run(ctx, args);
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "tool " + name + " failed", e);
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
                + "sound...), control media playback, cast video, music or images to a Chromecast "
                + "(cast_list, cast_connect, cast_play, cast_control, cast_status, cast_disconnect), "
                + "open the camera, read device status and, with the "
                + "accessibility service enabled, perform global actions (back, home, recents, notification "
                + "shade, quick settings, lock, screenshot), inspect the screen, tap by text, WRITE TEXT into "
                + "fields (type_text), press enter/search/delete, and read or "
                + "clear notifications. You can also check which control options are enabled or disabled "
                + "(accessibility, notification access) and how to enable them, consult the previous chat "
                + "sessions kept on the phone (list them, search text in them, read/resume one or delete one), and show "
                + "images to the user in the chat (show_image: URL, file or latest screenshot/photo), list folders "
                + "and files on the phone (list_files), read, write, append, truncate and delete text files "
                + "(read_file, write_file, append_file, trunc_file, remove_file) and offer them in the chat "
                + "(show_file: icon + name; tapping it opens the system app chooser), draw maths "
                + "formulas in the chat (show_formula: LaTeX subset, rendered on the phone), and ask the user "
                + "a question with tappable options (ask_user), keep a pending task list shown above the chat box "
                + "(set_todo_list, update_todo_list), search the "
                + "web or fetch a web page (web_search, web_fetch), and hide MongoIA or bring it "
                + "back to the foreground (app_background, app_foreground). "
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

    private static String catalogSummary(Context ctx) {
        String s = "apps/URLs (and finding an app from a wrong name), calls/SMS, maps, alarms/timers, volume, brightness, flashlight, "
                + "settings (wifi, bluetooth...), media, camera, device status, ";
        if (assistantEnabled(ctx)) {
            s += "accessibility (global actions, inspect screen, tap by text, type text), notifications, ";
        }
        return s + "previous chat sessions (list, read/resume, search and delete), images (show to the user, analyze), "
                + "files (list_files, read_file, write_file, append_file, trunc_file, remove_file, and show_file in the chat), "
                + "maths formulas drawn in the chat (show_formula), "
                + "asking the user a question with answer options (ask_user), the pending task list (set_todo_list, update_todo_list), "
                + "web search and page fetching (web_search, web_fetch), and sending MongoIA itself to the "
                + "background or bringing it back to the foreground (app_background, app_foreground)";
    }

    /* --------------------------------- Cerca --------------------------------- */

    private static String searchAndLoad(Context ctx, String query) {
        String q = norm(query);
        if (q.isEmpty()) {
            return "A query is required. Available categories: " + catalogSummary(ctx);
        }
        String[] tokens = q.split("[^a-z0-9]+");
        List<Tool> matches = new ArrayList<>();
        List<Integer> scores = new ArrayList<>();
        List<Tool> blocked = new ArrayList<>();
        for (Tool t : CATALOG) {
            int score = scoreTool(t, q, tokens);
            if (score <= 0) continue;
            /* hidden by the Settings toggles: not offered and no note about permissions */
            if (!toolAllowed(ctx, t)) continue;
            if (permissionMet(ctx, t)) {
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
            return "No tools found for \"" + query + "\". Available categories: " + catalogSummary(ctx);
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

    static String norm(String s) {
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

    /* MIUI ships two clock apps (its own com.android.deskclock and Google's), so SET_TIMER and
       SET_ALARM have two handlers and no default one: Android answers with its chooser, which on
       MIUI comes up empty and the timer is never set. Pick a handler ourselves instead. */
    static Intent clockIntent(Context ctx, Intent intent) {
        PackageManager pm = ctx.getPackageManager();
        ResolveInfo def = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        if (def != null && def.activityInfo != null && !isChooser(def.activityInfo)) {
            return intent.setComponent(new android.content.ComponentName(
                    def.activityInfo.packageName, def.activityInfo.name));
        }
        List<ResolveInfo> apps = pm.queryIntentActivities(intent, 0);
        if (apps.isEmpty()) return intent;
        ResolveInfo pick = apps.get(0);
        for (ResolveInfo ri : apps) {
            if (SYSTEM_CLOCK.equals(ri.activityInfo.packageName)) {
                pick = ri;
                break;
            }
        }
        return intent.setComponent(new android.content.ComponentName(
                pick.activityInfo.packageName, pick.activityInfo.name));
    }

    static final String SYSTEM_CLOCK = "com.android.deskclock";

    private static boolean isChooser(android.content.pm.ActivityInfo ai) {
        return ai.name != null
                && (ai.name.contains("ResolverActivity") || ai.name.contains("ChooserActivity"));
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

    static int commonPrefix(String a, String b) {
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
    static int appNameScore(String label, String pkg, String q) {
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

    static int nameSimilarity(String name, String q) {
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
    static int editDistance(String a, String b) {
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
        return start(ctx, clockIntent(ctx, i), "Timer started: " + seconds + " seconds");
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
        return start(ctx, clockIntent(ctx, i),
                String.format(Locale.US, "Alarm set for %02d:%02d", hour, minutes));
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

    /* ------------------------------ Google Cast (Chromecast) ------------------------------ */

    private static String castList(Context ctx, JSONObject args) throws Exception {
        return CastController.list(ctx);
    }

    private static String castConnect(Context ctx, JSONObject args) throws Exception {
        String device = args.optString("device", "").trim();
        if (device.isEmpty()) return "Error: the device name is required (use cast_list to see them).";
        return CastController.connect(ctx, device, args.optBoolean("force", false));
    }

    private static String castDisconnect(Context ctx, JSONObject args) throws Exception {
        return CastController.disconnect(ctx);
    }

    private static String castPlay(Context ctx, JSONObject args) throws Exception {
        String url = args.optString("url", "").trim();
        if (url.isEmpty()) return "Error: the url of the media to play is required.";
        return CastController.play(ctx, url, args.optString("title", ""),
                args.optString("content_type", ""));
    }

    private static String castControl(Context ctx, JSONObject args) throws Exception {
        String action = args.optString("action", "").trim();
        if (action.isEmpty()) {
            return "Error: the action is required (play, pause, stop, mute, unmute, seek, volume).";
        }
        boolean needsValue = "seek".equalsIgnoreCase(action) || "volume".equalsIgnoreCase(action);
        if (needsValue && !args.has("value")) {
            return "Error: the action " + action + " needs a value ("
                    + ("seek".equalsIgnoreCase(action) ? "seconds" : "volume 0-100") + ").";
        }
        return CastController.control(ctx, action, args.optDouble("value", 0),
                args.optString("device", ""));
    }

    private static String castStatus(Context ctx, JSONObject args) throws Exception {
        return CastController.status(ctx);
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

    /* When open_camera was called: right after that, latest=photo waits for the photo that
       was just taken instead of returning an older one as if it were the new one */
    private static volatile long cameraOpenedAt;

    /* how long latest=photo waits for the fresh photo after open_camera */
    private static final long CAMERA_PHOTO_WAIT_MS = 6000;
    /* open_camera makes latest=photo wait during this window only */
    private static final long CAMERA_FRESH_WINDOW_MS = 180000;
    /* the file time of the new photo can be a second older than the moment the camera opened
       (file system granularity, MediaStore DATE_ADDED in whole seconds) */
    private static final long CAMERA_TIME_SLACK_MS = 1500;

    private static String openCamera(Context ctx, JSONObject args) {
        cameraOpenedAt = System.currentTimeMillis();
        /* The full camera app: the photos are saved to the gallery. With ACTION_IMAGE_CAPTURE
           MIUI/HyperOS opens its "one-shot" capture screen (OneShotImageCapture), which asks
           Start over / Done and hands a thumbnail back to the caller without saving any file,
           so the picture never reached DCIM/Camera. STILL_IMAGE_CAMERA is the normal camera
           intent; some camera apps answer it with a special activity (on Honor
           VoiceAssistantActivity), so the camera app's own launcher activity is started when
           there is one. */
        try {
            Intent intent = new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
            try {
                android.content.pm.ResolveInfo ri = ctx.getPackageManager()
                        .resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
                if (ri != null && ri.activityInfo != null) {
                    Intent launch = ctx.getPackageManager()
                            .getLaunchIntentForPackage(ri.activityInfo.packageName);
                    if (launch != null) intent = launch;
                }
            } catch (Exception ignored) {}
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            return "Camera opened";
        } catch (Exception e) {
            return start(ctx, new Intent(MediaStore.ACTION_IMAGE_CAPTURE), "Camera opened");
        }
    }

    /** Whether latest=photo has to wait for a fresh photo (the camera was just opened). */
    static boolean cameraPhotoPending(long openedAt, long now) {
        return openedAt > 0 && now - openedAt >= -CAMERA_TIME_SLACK_MS
                && now - openedAt <= CAMERA_FRESH_WINDOW_MS;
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

    private static final long A11Y_WAIT_STEP_MS = 150;
    private static final int A11Y_WAIT_TRIES = 10;         /* 1.5 s in total */
    /* after a failed wait the tools do not wait again for a while: when the option is enabled
       but the service is dead (left crashed after reinstalling the APK) every tool call would
       otherwise block the single chat thread for 1.5 s */
    private static final long A11Y_WAIT_COOLDOWN_MS = 60_000;
    private static volatile long a11yWaitFailedAt;

    /* The service instance may take a moment to connect after the option is enabled */
    private static MongoAccessibilityService accessibilityService() {
        for (int i = 0; i < A11Y_WAIT_TRIES; i++) {
            MongoAccessibilityService svc = MongoAccessibilityService.get();
            if (svc != null) {
                a11yWaitFailedAt = 0;
                return svc;
            }
            if (i == 0 && a11yWaitFailedAt != 0
                    && android.os.SystemClock.elapsedRealtime() - a11yWaitFailedAt
                            < A11Y_WAIT_COOLDOWN_MS) {
                /* it was not connected a moment ago */
                return null;
            }
            try { Thread.sleep(A11Y_WAIT_STEP_MS); } catch (InterruptedException e) { break; }
        }
        MongoAccessibilityService svc = MongoAccessibilityService.get();
        if (svc == null) a11yWaitFailedAt = android.os.SystemClock.elapsedRealtime();
        else a11yWaitFailedAt = 0;
        return svc;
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

    private static final long NOTIF_WAIT_STEP_MS = 150;
    private static final int NOTIF_WAIT_TRIES = 10;          /* 1.5 s in total */
    private static final long NOTIF_REBIND_COOLDOWN_MS = 2_000;
    private static volatile long notifRebindAt;

    /* The listener instance only exists while the system keeps the service bound: it may be
       null when the process just started or after the system unbound it (idle, app update,
       MIUI battery saving). Ask for a rebind and wait a moment instead of giving up at once. */
    private static MongoNotificationListener notificationListener(Context ctx) {
        MongoNotificationListener l = MongoNotificationListener.get();
        if (l != null) return l;
        long now = android.os.SystemClock.elapsedRealtime();
        if (notifRebindAt == 0 || now - notifRebindAt > NOTIF_REBIND_COOLDOWN_MS) {
            notifRebindAt = now;
            MongoNotificationListener.requestRebind(ctx);
        }
        for (int i = 0; i < NOTIF_WAIT_TRIES; i++) {
            try { Thread.sleep(NOTIF_WAIT_STEP_MS); } catch (InterruptedException e) { break; }
            l = MongoNotificationListener.get();
            if (l != null) return l;
        }
        return null;
    }

    /* Active notifications from a connected listener; null when the service could not be
       connected. If getActiveNotifications() fails (the service was unbound between the
       check and the call) it forces a new binding and retries once. */
    private static StatusBarNotification[] activeNotifications(Context ctx,
            MongoNotificationListener[] outListener) {
        for (int attempt = 0; attempt < 2; attempt++) {
            MongoNotificationListener listener = notificationListener(ctx);
            if (listener == null) return null;
            try {
                StatusBarNotification[] nodes = listener.getActiveNotifications();
                if (outListener != null) outListener[0] = listener;
                return nodes == null ? new StatusBarNotification[0] : nodes;
            } catch (Exception e) {
                android.util.Log.i("MongoIA", "getActiveNotifications failed: " + e);
                notifRebindAt = 0;
                MongoNotificationListener.requestRebind(ctx);
                try { Thread.sleep(NOTIF_WAIT_STEP_MS * 2); } catch (InterruptedException ie) { break; }
            }
        }
        return null;
    }

    private static String notificationsNotConnectedMessage() {
        return "MongoIA's NOTIFICATION ACCESS option is ENABLED but the service is not connected right now, "
                + "so I cannot read or clear notifications yet. Turn the option off and on again (" + NOTIF_ENABLE_HOWTO
                + ") and try again.";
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
        sb.append("\n- Notification listener connected: ")
                .append(MongoNotificationListener.get() != null ? "yes" : "NO");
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
        long started = System.currentTimeMillis();
        boolean ok = svc.performGlobalAction(code);
        if (!ok) return "Could not perform the action: " + action;
        if (code == AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) {
            /* the system writes the file after the action: wait for it and give its path, so
               the next analyze_image / show_image uses this screenshot and not an older one */
            LocalImage shot = waitForNewScreenshot(ctx, started);
            if (shot != null) {
                String where = "file".equals(shot.uri.getScheme()) ? shot.uri.getPath() : shot.uri.toString();
                return "Action done: screenshot, saved as " + shot.name + " (" + where
                        + "). Use this exact path with analyze_image or show_image.";
            }
            return "Action done: screenshot (the file is not visible yet; wait a moment and use "
                    + "latest=screenshot).";
        }
        return "Action done: " + action;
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
                if (n == null) continue;
                String t = n.getText() != null ? norm(n.getText().toString()) : "";
                String d = n.getContentDescription() != null ? norm(n.getContentDescription().toString()) : "";
                if (t.equals(q) || d.equals(q)) {
                    exact = n;
                    break;
                }
                if (partial == null && ((!t.isEmpty() && t.contains(q)) || (!d.isEmpty() && d.contains(q)))) {
                    partial = n;
                }
                addChildren(queue, n);
            }
            AccessibilityNodeInfo target = exact != null ? exact : partial;
            if (target == null) {
                return "No element found with text '" + query
                        + "'. Use inspect_screen to see the texts on the screen.";
            }
            AccessibilityNodeInfo clickable = target;
            while (clickable != null && !clickable.isClickable()) clickable = clickable.getParent();
            /* A real touch first: custom views (the camera shutter, rows drawn by the app, game
               surfaces) answer ACCESSIBILITY_ACTION_CLICK with true and then do nothing, so the
               gesture is what makes the tap effective. ACTION_CLICK stays as the fallback for
               nodes that are not on screen (a list row scrolled out of view) or when the system
               refused the gesture. */
            boolean done = tapNodeGesture(svc, target);
            if (!done && clickable != null
                    && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                done = true;
            }
            if (!done && clickable != null && clickable != target) done = tapNodeGesture(svc, clickable);
            return done ? "Done: tapped '" + query + "'" : "Could not tap element '" + query + "'.";
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "tap_text failed", e);
            return "Error tapping: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    /* Taps the centre of a node with a real touch, only when the node is on screen: the centre
       has to fall inside the display and the node has to be visible to the user */
    private static boolean tapNodeGesture(AccessibilityService svc, AccessibilityNodeInfo node) {
        try {
            if (node == null || !node.isVisibleToUser()) return false;
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            if (r.width() <= 0 || r.height() <= 0) return false;
            android.util.DisplayMetrics dm = svc.getResources().getDisplayMetrics();
            int cx = (r.left + r.right) / 2, cy = (r.top + r.bottom) / 2;
            if (cx < 0 || cy < 0 || cx >= dm.widthPixels || cy >= dm.heightPixels) return false;
            return tapGesture(svc, cx, cy);
        } catch (Exception e) {
            return false;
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

    /*
     * Children of a node that are really there. AccessibilityNodeInfo.getChild() returns null
     * for a node that went away while the tree was being walked (screens that change as they are
     * read: chats, lists, animations) and an ArrayDeque rejects nulls, so queue.add(null) threw
     * a NullPointerException with no message (the "Error writing: NullPointerException: null" of
     * type_text and the "Error tapping: NullPointerException: null" of tap_text).
     */
    private static void addChildren(ArrayDeque<AccessibilityNodeInfo> queue, AccessibilityNodeInfo node) {
        try {
            int count = node.getChildCount();
            for (int i = 0; i < count; i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) queue.add(child);
            }
        } catch (Exception ignored) {}
    }

    private static AccessibilityNodeInfo findEditable(AccessibilityNodeInfo node, String query) {
        if (node == null) return null;
        String q = norm(query);
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(node);
        int visited = 0;
        while (!queue.isEmpty() && visited < 800) {
            AccessibilityNodeInfo n = queue.poll();
            visited++;
            if (n == null) continue;
            if (n.isEditable()) {
                String t = n.getText() != null ? norm(n.getText().toString()) : "";
                String d = n.getContentDescription() != null ? norm(n.getContentDescription().toString()) : "";
                String h = "";
                if (android.os.Build.VERSION.SDK_INT >= 26 && n.getHintText() != null) {
                    h = norm(n.getHintText().toString());
                }
                if (t.contains(q) || d.contains(q) || h.contains(q)) return n;
            }
            addChildren(queue, n);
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
                if (sendEnter(svc, root, "enter")) return "Done: enter";
                /* terminals have no Enter node: the keyboard's own Enter key does it */
                if (tapImeKey(svc, "enter") != KEY_NONE) return "Done: enter";
                return "Could not send 'enter' (" + NO_ENTER_HINT + ").";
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
                /* terminals (Termux) and other custom views expose no field at all: the text
                   goes in through the soft keyboard, which only needs the keyboard to be up
                   (tap the terminal first when it is closed) */
                if (!imeWindows(svc).isEmpty()
                        && typeViaKeyboard(svc, submit ? text + "\n" : text)) {
                    String done = "Typed with the keyboard: " + text;
                    return submit ? done + " and Enter sent" : done;
                }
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
            boolean visible = nodeVisible(svc, target);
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
            /* some editors land the text and still report the action as failed (or keep
               isVisibleToUser() false): never type it a second time */
            refreshNode(target);
            boolean alreadyThere = !ok || !landedText;
            if (alreadyThere && textLanded(target, toWrite, beforeText)) alreadyThere = false;
            if (alreadyThere) {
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
            android.util.Log.i("MongoIA", "type_text failed", e);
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
    /* Keys that open the emoji page of the keyboard */
    private static final String[] EMOJI_PAGE_LABELS = {
            "emoji", "emojis", "smileys", "emoticons", "😀", "😊", "☺"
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
            int pressed = tapImeKey(svc, key);
            /* KEY_POSITION (the blind tap) is not retried: a second blind tap could hit a
               different key */
            if (pressed != KEY_NONE) return true;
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
            if (n == null) continue;
            if (n.isEditable() || (!editableOnly && offersSetText(n))) return n;
            addChildren(queue, n);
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
     * into views that accept ACTION_SET_TEXT and stay empty (terminals). The text is walked by
     * code points, so an emoji (a surrogate pair) is looked up as a single key instead of being
     * split into two broken halves.
     */
    private static boolean typeViaKeyboard(MongoAccessibilityService svc, String text) {
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\n') {
                if (tapImeKey(svc, "enter") == KEY_NONE) return false;
                continue;
            }
            if (cp == ' ') {
                if (!tapImeKeyByLabel(svc, "space")) return false;
                continue;
            }
            boolean upper = Character.isUpperCase(cp);
            String label = new String(Character.toChars(Character.toLowerCase(cp)));
            if (upper && !tapImeKeyByLabel(svc, "shift")) return false;
            if (tapImeKeyByLabel(svc, label)) continue;
            /* digits and symbols are on the second page of the keyboard */
            if (tapImeKeyByLabel(svc, "?123") || tapImeKeyByLabel(svc, "sym")) {
                boolean ok = (!upper || tapImeKeyByLabel(svc, "shift"))
                        && tapImeKeyByLabel(svc, label);
                tapImeKeyByLabel(svc, "abc");
                if (ok) continue;
            }
            /* emoji have their own page: open it and look for the glyph as a key label */
            if (tapImeKeyByLabel(svc, EMOJI_PAGE_LABELS)) {
                boolean ok = tapImeKeyByLabel(svc, label);
                tapImeKeyByLabel(svc, "abc");
                if (ok) continue;
            }
            return false;
        }
        return true;
    }

    /* true when the field really holds what we set: some views accept ACTION_SET_TEXT and
       stay empty (terminals) */
    /*
     * true when the node is really on screen: the framework flag, or — some editors (Gmail's
     * compose body) report isVisibleToUser() false while being fully visible — non-empty bounds
     * inside the window of the app. A field hidden by the app (Termux's toolbar input) has no
     * usable bounds and is still rejected.
     */
    private static boolean nodeVisible(MongoAccessibilityService svc, AccessibilityNodeInfo node) {
        if (node == null) return false;
        if (node.isVisibleToUser()) return true;
        try {
            Rect b = new Rect();
            node.getBoundsInScreen(b);
            if (b.width() <= 0 || b.height() <= 0) return false;
            AccessibilityNodeInfo root = svc.getRootInActiveWindow();
            if (root == null) return false;
            Rect w = new Rect();
            root.getBoundsInScreen(w);
            if (w.width() <= 0 || w.height() <= 0) return false;
            return b.left >= w.left && b.right <= w.right && b.bottom > w.top && b.top < w.bottom;
        } catch (Exception e) {
            return false;
        }
    }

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
            addChildren(queue, n);
        }
        return sb.length() + ":" + sb.toString().hashCode();
    }

    /* no key pressed / pressed through a node / pressed blindly by position */
    private static final int KEY_NONE = 0;
    private static final int KEY_NODE = 1;
    private static final int KEY_POSITION = 2;
    /* a real keyboard is much taller than an IME suggestion strip or toolbar */
    private static final float IME_MIN_HEIGHT_FRACTION = 0.2f;

    private static int tapImeKey(MongoAccessibilityService svc, String key) {
        String[] labels = "search".equals(key) ? SEARCH_KEY_LABELS : ENTER_KEY_LABELS;
        int screenW = svc.getResources().getDisplayMetrics().widthPixels;
        int screenH = svc.getResources().getDisplayMetrics().heightPixels;
        List<AccessibilityWindowInfo> windows = imeWindows(svc);
        for (AccessibilityWindowInfo w : windows) {
            AccessibilityNodeInfo root = windowRoot(w);
            if (root == null) continue;
            if (tapLabeledKey(svc, root, labels)) return KEY_NODE;
            Rect wb = new Rect();
            w.getBoundsInScreen(wb);
            if (tapCornerKey(svc, root, wb)) return KEY_NODE;
        }
        /* Some keyboards draw the keys without exposing nodes at all: a full width keyboard has
           the Enter/Search key in the right end of its bottom row. Only a window that is full
           width AND tall enough to be a keyboard is tapped (a thin IME window is a suggestion
           strip or a toolbar: tapping it by position would press a random control). */
        for (AccessibilityWindowInfo w : windows) {
            Rect wb = new Rect();
            w.getBoundsInScreen(wb);
            if (wb.width() > screenW * 0.9f && wb.height() >= screenH * IME_MIN_HEIGHT_FRACTION) {
                int x = wb.left + Math.round(wb.width() * 0.90f);
                int y = wb.top + Math.round(wb.height() * 0.90f);
                if (Diag.on()) {
                    Diag.d("keyboard '" + key + "' key tapped by position: " + x + "," + y);
                }
                if (tapGesture(svc, x, y)) return KEY_POSITION;
            }
        }
        return KEY_NONE;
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
            addChildren(queue, n);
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
            addChildren(queue, n);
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
                /* our own back must not be taken for the user's "new conversation" gesture */
                if (code == AccessibilityService.GLOBAL_ACTION_BACK) MongoAccessibilityService.noteSelfBack();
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
                        /* one code point, not one char: an emoji is a surrogate pair */
                        int cut = s.offsetByCodePoints(s.length(), -1);
                        Bundle b = new Bundle();
                        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                                s.substring(0, cut));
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

    /* one active notification, as plain data so the cleanup can be tested on the JVM */
    static final class Notif {
        final String group;
        final boolean summary;
        final String app;
        final String title;
        final String text;
        final int times;

        Notif(String group, boolean summary, String app, String title, String text) {
            this(group, summary, app, title, text, 1);
        }

        Notif(String group, boolean summary, String app, String title, String text, int times) {
            this.group = group == null ? "" : group;
            this.summary = summary;
            this.app = app == null ? "" : app;
            this.title = title == null ? "" : title;
            this.text = text == null ? "" : text;
            this.times = times;
        }

        Notif times(int count) {
            return new Notif(group, summary, app, title, text, count);
        }

        String line() {
            StringBuilder sb = new StringBuilder("- [").append(app).append("]");
            if (!title.isEmpty()) sb.append(' ').append(title);
            if (!text.isEmpty()) sb.append(": ").append(text);
            if (times > 1) sb.append(" (x").append(times).append(')');
            return sb.toString();
        }
    }

    /* The list the shade shows: a group summary repeats what its children already say, so it
       is dropped when the group has children (Android gives both), the notifications with no
       text at all are not worth a line, and identical lines are joined into one with (xN). */
    static List<Notif> tidyNotifications(List<Notif> all) {
        List<String> groupsWithChildren = new ArrayList<>();
        for (Notif n : all) {
            if (!n.summary && !n.group.isEmpty() && !groupsWithChildren.contains(n.group)) {
                groupsWithChildren.add(n.group);
            }
        }
        List<Notif> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (Notif n : all) {
            if (n.summary && groupsWithChildren.contains(n.group)) continue;
            if (n.title.isEmpty() && n.text.isEmpty()) continue;
            String line = n.line();
            int at = seen.indexOf(line);
            if (at >= 0) {
                out.set(at, new Notif(n.group, false, n.app, n.title, n.text).times(out.get(at).times + 1));
                continue;
            }
            seen.add(line);
            out.add(n);
        }
        return out;
    }

    private static String readNotifications(Context ctx, JSONObject args) {
        if (!DeviceAccess.isNotificationAccessEnabled(ctx)) return notificationsDisabledMessage();
        StatusBarNotification[] nodes = activeNotifications(ctx, null);
        if (nodes == null) return notificationsNotConnectedMessage();
        if (nodes.length == 0) return "No active notifications.";
        try {
            PackageManager pm = ctx.getPackageManager();
            List<Notif> all = new ArrayList<>();
            for (StatusBarNotification sbn : nodes) {
                if (ProtectedApps.isProtected(ctx, sbn.getPackageName())) continue;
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
                boolean summary =
                        (sbn.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0;
                all.add(new Notif(sbn.getNotification().getGroup(), summary, app, title, text));
            }
            List<Notif> visible = tidyNotifications(all);
            if (visible.isEmpty()) return "No active notifications.";
            StringBuilder sb = new StringBuilder("Active notifications (").append(visible.size()).append("):\n");
            int limit = Math.min(visible.size(), 25);
            for (int i = 0; i < limit; i++) sb.append(visible.get(i).line()).append('\n');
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
        MongoNotificationListener[] holder = new MongoNotificationListener[1];
        StatusBarNotification[] nodes = activeNotifications(ctx, holder);
        if (nodes == null) return notificationsNotConnectedMessage();
        MongoNotificationListener listener = holder[0];
        try {
            int count = 0;
            for (StatusBarNotification sbn : nodes) {
                if (ctx.getPackageName().equals(sbn.getPackageName())) continue;
                if (ProtectedApps.isProtected(ctx, sbn.getPackageName())) continue;
                listener.cancelNotification(sbn.getKey());
                count++;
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
        if (wasActive) {
            MainActivity.selfClearLog();
            /* a new session has just begun: its task list is empty */
            syncTodoList();
        }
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

    private static String appForeground(Context ctx, JSONObject args) {
        if (!Foreground.bringToFront(ctx)) return Foreground.NEEDS_PERMISSION;
        /* the chat panel is hidden by default: open it so the answer is read on screen */
        MainActivity.selfShowChat();
        return "MongoIA is back in the foreground, with the chat on screen.";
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

    /* ------------------------------ fitxers: write_file / show_file ------------------------------ */

    private static final int MAX_WRITE_CHARS = 200_000;
    private static final int MAX_SHARE_BYTES = 16 * 1024 * 1024;
    private static final String SHARED_FOLDER = "MongoIA";

    /** Shows a file card in the chat (show_file): icon + name; tapping opens the app chooser. */
    public interface FileShareListener {
        void onFile(String name, String mime, String uri);
    }

    private static volatile FileShareListener fileShareListener;

    public static void setFileShareListener(FileShareListener listener) {
        fileShareListener = listener;
    }

    private static String externalRoot() {
        try {
            String r = android.os.Environment.getExternalStorageDirectory().getAbsolutePath();
            if (r != null && !r.isEmpty()) return r;
        } catch (Throwable ignored) {}
        return "/storage/emulated/0";
    }

    /**
     * Path of write_file / show_file: a relative path (or one starting with '~') goes to
     * Download/MongoIA; '/sdcard/...' is rewritten to the primary external storage. A relative
     * path cannot climb out of the folder with '..'.
     */
    static String filePathFor(String path, String externalRoot) {
        String p = path == null ? "" : path.trim();
        boolean relative;
        if (p.startsWith("~/")) {
            relative = true;
            p = p.substring(2);
        } else {
            relative = !p.startsWith("/");
        }
        if (relative) {
            for (String part : p.split("/")) {
                if (part.equals("..")) throw new IllegalArgumentException("invalid path: " + path);
            }
            p = externalRoot + "/Download/" + SHARED_FOLDER + "/" + p;
        } else if (p.startsWith("/sdcard/")) {
            p = externalRoot + p.substring("/sdcard".length());
        }
        return p;
    }

    /* the same paths as the file tools, for cast_play */
    static File castFile(Context ctx, String path) {
        try {
            return resolveFile(ctx, path);
        } catch (Exception e) {
            return null;
        }
    }

    private static File resolveFile(Context ctx, String path) {
        return new File(filePathFor(path, externalRoot()));
    }

    private static boolean inAppDir(Context ctx, File f) {
        try {
            String p = f.getCanonicalPath();
            for (File base : new File[]{ctx.getFilesDir(), ctx.getCacheDir(),
                    ctx.getExternalFilesDir(null), ctx.getExternalCacheDir()}) {
                if (base != null && p.startsWith(base.getCanonicalPath() + "/")) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    /* "Download/MongoIA/" for a file in the shared storage, or null when it is not in the
       part of the shared storage this app can write through MediaStore */
    private static String sharedRelativeDir(File f) {
        try {
            String ext = android.os.Environment.getExternalStorageDirectory().getCanonicalPath();
            String p = f.getCanonicalPath();
            if (!p.startsWith(ext + "/")) return null;
            String rel = p.substring(ext.length() + 1);
            int slash = rel.lastIndexOf('/');
            if (slash <= 0) return null;
            return rel.substring(0, slash + 1);   /* ends with '/' */
        } catch (Exception e) {
            return null;
        }
    }

    /* "Download/MongoIA/" for the folder itself (the RELATIVE_PATH of the files it holds), or
       null when it is not in the shared storage. Used to list a folder in MediaStore on
       Android 10+: the folder may not exist on disk, so it cannot be asked to isDirectory() */
    private static String sharedFolderRelativeDir(File dir) {
        try {
            String ext = android.os.Environment.getExternalStorageDirectory().getCanonicalPath();
            return folderRelativePath(ext, dir.getCanonicalPath());
        } catch (Exception e) {
            return null;
        }
    }

    /* pure, so it is unit tested: "Download/MongoIA/" for a folder inside the shared storage
       root, or null when it is the root itself or outside it */
    static String folderRelativePath(String externalRoot, String canonicalPath) {
        if (externalRoot == null || canonicalPath == null) return null;
        if (!canonicalPath.startsWith(externalRoot + "/")) return null;
        String rel = canonicalPath.substring(externalRoot.length() + 1);
        if (rel.isEmpty()) return null;
        return rel.endsWith("/") ? rel : rel + "/";
    }

    private static String displayPath(String relDir, String name) {
        return externalRoot() + "/" + relDir + name;
    }

    private static String writeFile(Context ctx, JSONObject args) {
        String path = args.optString("path", "").trim();
        String content = args.optString("content", "");
        boolean append = args.optBoolean("append", false);
        if (path.isEmpty()) return "Error: the path is required.";
        if (content.length() > MAX_WRITE_CHARS) {
            return "Error: the content is too long (max " + MAX_WRITE_CHARS + " characters).";
        }
        return writeText(ctx, path, content, append);
    }

    private static String appendFile(Context ctx, JSONObject args) {
        String path = args.optString("path", "").trim();
        String content = args.optString("content", "");
        if (path.isEmpty()) return "Error: the path is required.";
        if (content.isEmpty()) return "Error: the content is required.";
        if (content.length() > MAX_WRITE_CHARS) {
            return "Error: the content is too long (max " + MAX_WRITE_CHARS + " characters).";
        }
        return writeText(ctx, path, content, true);
    }

    /* shared by write_file and append_file */
    private static String writeText(Context ctx, String path, String content, boolean append) {
        File target;
        try {
            target = resolveFile(ctx, path);
        } catch (IllegalArgumentException e) {
            return "Error: invalid path: " + path;
        }
        if (target.isDirectory()) return "Error: the path is a directory: " + target;
        return writeFull(ctx, target, content.getBytes(java.nio.charset.StandardCharsets.UTF_8), append);
    }

    /* shared storage on Android 10+: non-media files are written through MediaStore */
    private static String writeFull(Context ctx, File target, byte[] bytes, boolean append) {
        if (android.os.Build.VERSION.SDK_INT >= 29 && !inAppDir(ctx, target)) {
            String relDir = sharedRelativeDir(target);
            if (relDir != null) return writeViaMediaStore(ctx, target, relDir, bytes, append);
        }
        return writeDirect(target, bytes, append);
    }

    private static String writeDirect(File target, byte[] bytes, boolean append) {
        try {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory()) {
                return "Error: could not create the folder " + parent;
            }
            boolean existed = target.exists();
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(target, append)) {
                fos.write(bytes);
            }
            return (existed ? (append ? "Appended " : "Wrote ") : "Created ")
                    + target.getAbsolutePath() + " (" + target.length() + " bytes)";
        } catch (Exception e) {
            return "Error: cannot write " + target.getAbsolutePath() + " on this Android ("
                    + e.getClass().getSimpleName() + "). Use a relative path (Download/" + SHARED_FOLDER
                    + "/...) or a path under Download/ or Documents/.";
        }
    }

    private static final int MAX_READ_BYTES = 8 * 1024 * 1024;
    private static final int DEFAULT_READ_CHARS = 20_000;
    private static final int MAX_READ_CHARS = 200_000;

    private static String readFile(Context ctx, JSONObject args) {
        String path = args.optString("path", "").trim();
        if (path.isEmpty()) return "Error: the path is required.";
        int offset = Math.max(0, args.optInt("offset", 0));
        int maxChars = Math.max(1, Math.min(MAX_READ_CHARS, args.optInt("max_chars", DEFAULT_READ_CHARS)));
        File target;
        try {
            target = resolveFile(ctx, path);
        } catch (IllegalArgumentException e) {
            return "Error: invalid path: " + path;
        }
        if (target.isDirectory()) return "Error: the path is a directory: " + target;
        if (target.isFile() && target.length() > MAX_READ_BYTES) {
            return tooLargeToRead(target);
        }
        byte[] data = readFileBytes(ctx, target);
        if (data == null) {
            return "Error: the file " + target.getAbsolutePath() + " does not exist or cannot be read.";
        }
        if (looksBinary(data)) {
            return "Error: " + target.getName() + " looks like a binary file (" + data.length
                    + " bytes); read_file only returns text (for a PDF, DOCX, ODT or EPUB use "
                    + "read_document).";
        }
        String text = new String(data, java.nio.charset.StandardCharsets.UTF_8);
        if (text.isEmpty()) return "The file " + target.getAbsolutePath() + " is empty (0 bytes).";
        return sliceText(text, offset, maxChars, "read_file");
    }

    private static final int MAX_DOC_BYTES = 32 * 1024 * 1024;

    private static String readDocument(Context ctx, JSONObject args) {
        String path = args.optString("path", "").trim();
        if (path.isEmpty()) return "Error: the path is required.";
        int offset = Math.max(0, args.optInt("offset", 0));
        int maxChars = Math.max(1, Math.min(MAX_READ_CHARS, args.optInt("max_chars", DEFAULT_READ_CHARS)));
        String password = args.optString("password", "");
        File target;
        try {
            target = resolveFile(ctx, path);
        } catch (IllegalArgumentException e) {
            return "Error: invalid path: " + path;
        }
        if (target.isDirectory()) return "Error: the path is a directory: " + target;
        if (!DocText.accepts(target.getName())) {
            return "Error: read_document reads PDF, DOCX, ODT and EPUB files; " + target.getName()
                    + " is none of those (use read_file for a text file).";
        }
        if (target.isFile() && target.length() > MAX_DOC_BYTES) {
            return "Error: " + target.getName() + " is too large to read (" + target.length()
                    + " bytes; max " + (MAX_DOC_BYTES / (1024 * 1024)) + " MiB).";
        }
        byte[] data = readFileBytes(ctx, target, MAX_DOC_BYTES);
        if (data == null) {
            return "Error: the file " + target.getAbsolutePath()
                    + " does not exist or cannot be read (Android 10+ hides the files of other"
                    + " apps: if it is the user's document, ask them to share it to MongoIA).";
        }
        String text;
        try {
            text = DocText.text(ctx, data, target.getName(), password.isEmpty() ? null : password);
        } catch (DocText.DocError e) {
            return "Error: " + e.getMessage();
        }
        if (text.isEmpty()) {
            return "The document " + target.getName() + " has no text: it is empty, or it is a "
                    + "scanned PDF without a text layer.";
        }
        return sliceText(text, offset, maxChars, "read_document");
    }

    /* the offset / max_chars slice that read_file and read_document share */
    private static String sliceText(String text, int offset, int maxChars, String tool) {
        if (offset >= text.length()) {
            return "Error: offset " + offset + " is past the end of the text ("
                    + text.length() + " characters).";
        }
        int end = Math.min(text.length(), offset + maxChars);
        String part = text.substring(offset, end);
        if (end >= text.length()) return part;
        return part + "\n… (characters " + offset + "–" + end + " of " + text.length()
                + "; call " + tool + " again with offset=" + end + " to continue)";
    }

    /* bytes of a file: direct read when the path is readable, otherwise (Android 10+,
       files written through MediaStore) the copy in MediaStore. A file over the limit is
       refused instead of loaded into memory */
    private static byte[] readFileBytes(Context ctx, File target) {
        return readFileBytes(ctx, target, MAX_READ_BYTES);
    }

    private static byte[] readFileBytes(Context ctx, File target, int limit) {
        if (target.isFile()) {
            try (java.io.FileInputStream fis = new java.io.FileInputStream(target)) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = fis.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                    if (bos.size() > limit) return null;
                }
                return bos.toByteArray();
            } catch (Exception ignored) {
                /* Android 10+ may hide the file: try MediaStore below */
            }
        }
        if (ctx == null || android.os.Build.VERSION.SDK_INT < 29) return null;
        byte[] data = readSharedDocument(ctx, target);
        return data != null && data.length <= limit ? data : null;
    }

    /* error message of a file that is over MAX_READ_BYTES */
    private static String tooLargeToRead(File target) {
        return "Error: " + target.getName() + " is too large to read (" + target.length()
                + " bytes; max " + (MAX_READ_BYTES / (1024 * 1024)) + " MiB).";
    }

    /* a text file has no NUL bytes in its first 4 KiB */
    static boolean looksBinary(byte[] data) {
        int n = Math.min(data.length, 4096);
        for (int i = 0; i < n; i++) {
            if (data[i] == 0) return true;
        }
        return false;
    }

    private static String truncFile(Context ctx, JSONObject args) {
        String path = args.optString("path", "").trim();
        if (path.isEmpty()) return "Error: the path is required.";
        int keep = Math.max(0, args.optInt("bytes", 0));
        File target;
        try {
            target = resolveFile(ctx, path);
        } catch (IllegalArgumentException e) {
            return "Error: invalid path: " + path;
        }
        if (target.isDirectory()) return "Error: the path is a directory: " + target;
        if (target.isFile() && target.length() > MAX_READ_BYTES) return tooLargeToRead(target);
        byte[] data = readFileBytes(ctx, target);
        if (data == null) {
            return "Error: the file " + target.getAbsolutePath() + " does not exist or cannot be read.";
        }
        if (keep >= data.length) {
            return "Nothing to truncate: " + target.getAbsolutePath() + " is " + data.length
                    + " bytes (asked to keep " + keep + ").";
        }
        byte[] head = java.util.Arrays.copyOf(data, keep);
        String out = writeFull(ctx, target, head, false);
        if (out.startsWith("Error")) return out;
        return "Truncated " + target.getAbsolutePath() + ": " + data.length + " → " + keep
                + " bytes" + (keep == 0 ? " (the file is now empty)" : "");
    }

    private static String removeFile(Context ctx, JSONObject args) {
        String path = args.optString("path", "").trim();
        if (path.isEmpty()) return "Error: the path is required.";
        File target;
        try {
            target = resolveFile(ctx, path);
        } catch (IllegalArgumentException e) {
            return "Error: invalid path: " + path;
        }
        if (target.isDirectory()) {
            return "Error: the path is a directory: " + target + " (only files can be removed).";
        }
        boolean existed = target.isFile();
        if (existed && target.delete()) return "Removed " + target.getAbsolutePath();
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            String relDir = sharedRelativeDir(target);
            if (relDir != null) {
                String out = removeViaMediaStore(ctx, target, relDir);
                if (out != null) return out;
            }
        }
        if (!existed) return "Error: the file " + target.getAbsolutePath() + " does not exist.";
        return "Error: could not remove " + target.getAbsolutePath() + " (no permission).";
    }

    /* delete a file of the shared storage through MediaStore (Android 10+); null when the file
       is not in MediaStore */
    @android.annotation.TargetApi(29)
    private static String removeViaMediaStore(Context ctx, File target, String relDir) {
        android.content.ContentResolver cr = ctx.getContentResolver();
        String lower = relDir.toLowerCase(java.util.Locale.ROOT);
        Uri collection = lower.startsWith("documents/")
                ? MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        Uri uri = findDocument(cr, collection, target.getName(), relDir);
        if (uri == null) return null;
        try {
            int rows = cr.delete(uri, null, null);
            if (rows > 0) return "Removed " + displayPath(relDir, target.getName());
            return "Error: could not remove " + displayPath(relDir, target.getName()) + ".";
        } catch (SecurityException e) {
            return "Error: MongoIA may only delete files it created; "
                    + displayPath(relDir, target.getName()) + " belongs to another app.";
        } catch (Exception e) {
            return "Error: could not remove " + displayPath(relDir, target.getName()) + " ("
                    + e.getClass().getSimpleName() + ").";
        }
    }

    private static final int MAX_LIST_ENTRIES = 300;

    private static String listFiles(Context ctx, JSONObject args) {
        String path = args.optString("path", "").trim();
        int limit = Math.max(1, Math.min(MAX_LIST_ENTRIES, args.optInt("limit", 100)));
        File dir;
        try {
            dir = resolveFile(ctx, path);
        } catch (IllegalArgumentException e) {
            return "Error: invalid path: " + path;
        }
        if (dir.isFile()) {
            return "Error: " + dir.getAbsolutePath() + " is a file (" + dir.length()
                    + " bytes), not a folder.";
        }
        /* folders first, then files, both by name; on Android 10+ the MediaStore query completes
           the direct listing with the entries the app wrote through MediaStore */
        java.util.TreeMap<String, Boolean> folders =
                new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        java.util.TreeMap<String, Long> files =
                new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        boolean exists = dir.isDirectory();
        File[] direct = exists ? dir.listFiles() : null;
        if (direct != null) {
            for (File f : direct) {
                if (f.isDirectory()) folders.put(f.getName(), Boolean.TRUE);
                else files.put(f.getName(), f.length());
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 29 && ctx != null) {
            mediaStoreFiles(ctx, dir, files);
        }
        if (!exists && folders.isEmpty() && files.isEmpty()) {
            return "Error: the folder " + dir.getAbsolutePath() + " does not exist.";
        }
        if (folders.isEmpty() && files.isEmpty()) {
            return "The folder " + dir.getAbsolutePath() + " is empty.";
        }
        int total = folders.size() + files.size();
        StringBuilder sb = new StringBuilder("Files in ").append(dir.getAbsolutePath())
                .append(" (").append(total).append(total == 1 ? " entry" : " entries").append("):\n");
        int shown = 0;
        for (String name : folders.keySet()) {
            if (shown >= limit) break;
            sb.append("- ").append(name).append("/ (folder)\n");
            shown++;
        }
        for (java.util.Map.Entry<String, Long> e : files.entrySet()) {
            if (shown >= limit) break;
            sb.append("- ").append(e.getKey()).append(" (").append(e.getValue()).append(" bytes)\n");
            shown++;
        }
        if (total > shown) sb.append("... and ").append(total - shown).append(" more\n");
        sb.append("Use read_file (text) or analyze_image (images) with a path to open one.");
        return sb.toString();
    }

    /* files of the folder in MediaStore (Android 10+), by name and exact RELATIVE_PATH */
    @android.annotation.TargetApi(29)
    private static void mediaStoreFiles(Context ctx, File dir, java.util.TreeMap<String, Long> files) {
        String relDir = sharedFolderRelativeDir(dir);
        if (relDir == null) return;
        String lower = relDir.toLowerCase(java.util.Locale.ROOT);
        Uri collection;
        if (lower.startsWith("download/")) {
            collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        } else if (lower.startsWith("documents/")) {
            collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        } else {
            return;
        }
        try (android.database.Cursor c = ctx.getContentResolver().query(collection,
                new String[]{MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE},
                MediaStore.MediaColumns.RELATIVE_PATH + "=?", new String[]{relDir}, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String name = c.getString(0);
                if (name == null || name.isEmpty() || files.containsKey(name)) continue;
                files.put(name, c.getLong(1));
            }
        } catch (Exception ignored) {}
    }

    @android.annotation.TargetApi(29)
    private static String writeViaMediaStore(Context ctx, File target, String relDir,
                                             byte[] bytes, boolean append) {
        String name = target.getName();
        String lower = relDir.toLowerCase(java.util.Locale.ROOT);
        Uri collection;
        if (lower.startsWith("download/")) {
            collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        } else if (lower.startsWith("documents/")) {
            collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        } else {
            return "Error: on this Android only Download/ and Documents/ can be written directly; "
                    + "use a relative path (Download/" + SHARED_FOLDER + "/...) instead.";
        }
        try {
            android.content.ContentResolver cr = ctx.getContentResolver();
            Uri existing = findDocument(cr, collection, name, relDir);
            if (existing != null) {
                if (append) {
                    byte[] old = readDocument(cr, existing);
                    if (old != null) {
                        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                        out.write(old);
                        out.write(bytes);
                        bytes = out.toByteArray();
                    }
                }
                try (java.io.OutputStream os = cr.openOutputStream(existing, "wt")) {
                    if (os == null) return "Error: could not open " + name + " for writing.";
                    os.write(bytes);
                }
                return (append ? "Appended " : "Wrote ") + displayPath(relDir, name)
                        + " (" + bytes.length + " bytes)";
            }
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, SharedFileProvider.mimeOf(name));
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, relDir);
            cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = cr.insert(collection, cv);
            if (uri == null) return "Error: could not create " + displayPath(relDir, name) + ".";
            try (java.io.OutputStream os = cr.openOutputStream(uri)) {
                if (os == null) return "Error: could not open " + name + " for writing.";
                os.write(bytes);
            }
            cv.clear();
            cv.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, cv, null, null);
            String realName = documentName(cr, uri, name);
            return "Created " + displayPath(relDir, realName) + " (" + bytes.length + " bytes)";
        } catch (Exception e) {
            return "Error: cannot write " + displayPath(relDir, name) + " ("
                    + e.getClass().getSimpleName() + ": " + e.getMessage() + ")";
        }
    }

    /* a file the app owns in the shared storage, by name and folder ("Download/MongoIA/") */
    @android.annotation.TargetApi(29)
    private static Uri findDocument(android.content.ContentResolver cr, Uri collection,
                                    String name, String relDir) {
        try (android.database.Cursor c = cr.query(collection, new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                new String[]{name, relDir}, null)) {
            if (c != null && c.moveToFirst()) {
                return android.content.ContentUris.withAppendedId(collection, c.getLong(0));
            }
        } catch (Exception ignored) {}
        return null;
    }

    @android.annotation.TargetApi(29)
    private static String documentName(android.content.ContentResolver cr, Uri uri, String fallback) {
        try (android.database.Cursor c = cr.query(uri, new String[]{MediaStore.MediaColumns.DISPLAY_NAME},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    private static byte[] readDocument(android.content.ContentResolver cr, Uri uri) {
        try (InputStream in = cr.openInputStream(uri)) {
            if (in == null) return null;
            return readUpTo(in, MAX_SHARE_BYTES);
        } catch (Exception e) {
            return null;
        }
    }

    /* the bytes of a file offered with show_file: direct read when allowed, otherwise (Android
       10+, files the app wrote through MediaStore) through a query by name and folder */
    private static byte[] readSharedDocument(Context ctx, File target) {
        if (android.os.Build.VERSION.SDK_INT < 29) return null;
        String relDir = sharedRelativeDir(target);
        if (relDir == null) return null;
        android.content.ContentResolver cr = ctx.getContentResolver();
        String lower = relDir.toLowerCase(java.util.Locale.ROOT);
        Uri collection = lower.startsWith("documents/")
                ? MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        Uri uri = findDocument(cr, collection, target.getName(), relDir);
        return uri == null ? null : readDocument(cr, uri);
    }

    private static String showFile(Context ctx, JSONObject args) {
        String path = args.optString("path", "").trim();
        if (path.isEmpty()) return "Error: the path is required.";
        File target;
        try {
            target = resolveFile(ctx, path);
        } catch (IllegalArgumentException e) {
            return "Error: invalid path: " + path;
        }
        FileShareListener listener = fileShareListener;
        if (listener == null) return "Error: the chat is not available to show the file.";

        byte[] data = null;
        if (target.isFile()) {
            if (target.length() > MAX_SHARE_BYTES) {
                return "Error: the file is too large to offer (max 16 MiB).";
            }
            try (java.io.FileInputStream fis = new java.io.FileInputStream(target)) {
                data = readUpTo(fis, MAX_SHARE_BYTES);
            } catch (Exception ignored) {
                data = null;   /* visible only through MediaStore on Android 10+ */
            }
        }
        if (data == null) data = readSharedDocument(ctx, target);
        if (data == null) {
            return "Error: cannot read " + target.getAbsolutePath()
                    + " (the file does not exist or this Android does not let MongoIA read it).";
        }
        try {
            File dir = SharedFileProvider.dir(ctx);
            File copy = uniqueFile(dir, target.getName());
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(copy)) {
                fos.write(data);
            }
            pruneSharedFiles(dir);
            String name = target.getName();
            String mime = SharedFileProvider.mimeOf(name);
            Uri uri = SharedFileProvider.uriFor(copy);
            listener.onFile(name, mime, uri.toString());
            return "File shown in the chat: " + name + " (" + data.length + " bytes, " + mime
                    + "). Tapping it opens the system app chooser.";
        } catch (Exception e) {
            return "Error: could not offer " + target.getName() + " in the chat ("
                    + e.getClass().getSimpleName() + ")";
        }
    }

    private static File uniqueFile(File dir, String name) {
        String safe = name == null || name.trim().isEmpty()
                ? "file" : name.trim().replace('/', '_').replace('\\', '_');
        File f = new File(dir, safe);
        if (!f.exists()) return f;
        int dot = safe.lastIndexOf('.');
        String base = dot > 0 ? safe.substring(0, dot) : safe;
        String ext = dot > 0 ? safe.substring(dot) : "";
        for (int i = 2; i < 1000; i++) {
            f = new File(dir, base + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
        return new File(dir, System.currentTimeMillis() + "_" + safe);
    }

    private static void pruneSharedFiles(File dir) {
        File[] files = dir.listFiles();
        if (files == null || files.length <= 30) return;
        java.util.Arrays.sort(files, java.util.Comparator.comparingLong(java.io.File::lastModified));
        for (int i = 0; i < files.length - 30; i++) files[i].delete();
    }

    /** A file shared to MongoIA from another app (Share sheet), copied into the chat cache. */
    static final class SharedReceipt {
        String name = "";
        String mime = "";
        Uri uri;
        String error;
    }

    /*
     * Receives a file shared from another app: reads it through its content:// URI (which the
     * sharing app granted to MongoIA), copies it to cacheDir/shared (served by SharedFileProvider
     * for the card and readable by read_file / analyze_image) and reports its name, MIME and
     * new URI. Max MAX_SHARE_BYTES.
     */
    static SharedReceipt receiveShared(Context ctx, Uri source, String type) {
        SharedReceipt r = new SharedReceipt();
        try {
            SourceInfo info = sharedSourceInfo(ctx, source);
            /* The photo picker can hand over a cloud photo that is still being fetched (or a
               file whose size the provider knows): read the stream again when fewer bytes
               arrive than announced or an image comes out cut. */
            byte[] data = null;
            for (int attempt = 0; attempt < 4; attempt++) {
                if (attempt > 0) {
                    try { Thread.sleep(300); } catch (InterruptedException ignored) {}
                }
                data = readSharedBytes(ctx, source);
                if (data == null) {
                    r.error = "the shared file could not be opened";
                    return r;
                }
                if (data.length > MAX_SHARE_BYTES) {
                    r.error = "the shared file is too large (max 16 MiB)";
                    return r;
                }
                boolean shortRead = info.size > 0 && data.length < info.size;
                boolean cutImage = detectImageMime(data) != null && !imageLooksComplete(data);
                if (!shortRead && !cutImage) break;
            }
            boolean shortRead = info.size > 0 && data.length < info.size;
            boolean cutImage = detectImageMime(data) != null && !imageLooksComplete(data);
            if (shortRead || cutImage) {
                r.error = "the file arrived incomplete ("
                        + data.length + (info.size > 0 ? " of " + info.size : "") + " bytes"
                        + (cutImage ? ", the image is cut" : "")
                        + "); try again or pick another file";
                return r;
            }
            File dir = SharedFileProvider.dir(ctx);
            File copy = uniqueFile(dir, info.name);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(copy)) {
                fos.write(data);
            }
            pruneSharedFiles(dir);
            r.name = copy.getName();
            r.mime = (type != null && !type.isEmpty() && !"*/*".equals(type) && type.contains("/"))
                    ? type : SharedFileProvider.mimeOf(r.name);
            r.uri = SharedFileProvider.uriFor(copy);
            return r;
        } catch (Exception e) {
            r.error = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
            return r;
        }
    }

    private static final class SourceInfo {
        String name = "";
        long size = -1;
    }

    /* name and size of the shared/picked document, from the provider when it reports them */
    private static SourceInfo sharedSourceInfo(Context ctx, Uri uri) {
        SourceInfo info = new SourceInfo();
        try (android.database.Cursor c = ctx.getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME,
                        android.provider.OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int nameCol = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                int sizeCol = c.getColumnIndex(android.provider.OpenableColumns.SIZE);
                if (nameCol >= 0 && !c.isNull(nameCol)) {
                    String n = c.getString(nameCol);
                    if (n != null && !n.trim().isEmpty()) info.name = n.trim();
                }
                if (sizeCol >= 0 && !c.isNull(sizeCol)) info.size = c.getLong(sizeCol);
            }
        } catch (Exception ignored) {}
        if (info.name.isEmpty()) {
            String seg = uri.getLastPathSegment();
            info.name = seg == null || seg.trim().isEmpty() ? "shared" : seg;
        }
        return info;
    }

    private static byte[] readSharedBytes(Context ctx, Uri source) throws Exception {
        try (java.io.InputStream in = ctx.getContentResolver().openInputStream(source)) {
            if (in == null) return null;
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > MAX_SHARE_BYTES) break;   /* flagged by the length */
            }
            return bos.toByteArray();
        }
    }

    /* True when a known image format ends where it should: a JPEG needs its EOI marker after
       the scan data (the entropy data escapes 0xFF, so an unstuffed FFD9 is only the EOI), a
       PNG its IEND chunk, a GIF its trailer and a WebP a RIFF size that fits the file. Anything
       that is not one of these images passes. */
    static boolean imageLooksComplete(byte[] b) {
        if (b == null) return false;
        String mime = detectImageMime(b);
        if (mime == null) return true;
        if ("image/jpeg".equals(mime)) {
            int i = 2;
            while (i + 3 < b.length) {
                if ((b[i] & 0xFF) != 0xFF) return false;
                int m = b[i + 1] & 0xFF;
                if (m == 0xDA) {   /* SOS: look for the EOI in the scan data */
                    for (int j = i + 2; j < b.length - 1; j++) {
                        if ((b[j] & 0xFF) == 0xFF && (b[j + 1] & 0xFF) == 0xD9) return true;
                    }
                    return false;
                }
                if (m == 0xD8 || m == 0x01 || (m >= 0xD0 && m <= 0xD7)) {
                    i += 2;
                    continue;
                }
                int len = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
                if (len < 2) return false;
                i += 2 + len;
            }
            return false;
        }
        if ("image/png".equals(mime)) {
            for (int i = Math.max(0, b.length - 32); i + 4 <= b.length; i++) {
                if (b[i] == 'I' && b[i + 1] == 'E' && b[i + 2] == 'N' && b[i + 3] == 'D') return true;
            }
            return false;
        }
        if ("image/gif".equals(mime)) {
            return b.length > 0 && (b[b.length - 1] & 0xFF) == 0x3B;
        }
        if ("image/webp".equals(mime)) {
            long riff = (b[4] & 0xFFL) | ((b[5] & 0xFFL) << 8)
                    | ((b[6] & 0xFFL) << 16) | ((b[7] & 0xFFL) << 24);
            return riff + 8 <= b.length;
        }
        return true;
    }

    /* ------------------------------ show_formula ------------------------------ */

    private static final int MAX_FORMULA_CHARS = 600;

    /** Draws a formula in the chat (show_formula); returns an error message or null. */
    public interface FormulaListener {
        String showFormula(String latex);
    }

    private static volatile FormulaListener formulaListener;

    public static void setFormulaListener(FormulaListener listener) {
        formulaListener = listener;
    }

    private static String showFormula(Context ctx, JSONObject args) {
        String latex = args.optString("latex", "").trim();
        if (latex.isEmpty()) return "Error: the latex is required.";
        if (latex.length() > MAX_FORMULA_CHARS) {
            return "Error: the formula is too long (max " + MAX_FORMULA_CHARS + " characters).";
        }
        FormulaListener listener = formulaListener;
        if (listener == null) return "Error: the chat is not available to show the formula.";
        String error = listener.showFormula(latex);
        return error == null ? "Formula drawn in the chat." : "Error: " + error;
    }

    /* ------------------------------ Llista de tasques ------------------------------ */

    private static final int MAX_TODO_TASKS = 20;

    private static final class TodoTask {
        final String text;
        boolean done;

        TodoTask(String text, boolean done) {
            this.text = text;
            this.done = done;
        }
    }

    /* The list belongs to the session in use (Sessions.Session.todo) and is saved inside its
       session file: a new session starts with no tasks and a resumed session brings its own
       back, so tasks never leak from one conversation to another. */
    private static final Object TODO_LOCK = new Object();

    /** Notifies the UI that the pending task list changed (set_todo_list / update_todo_list). */
    public interface TodoListener {
        void onTodoList(String[] tasks, boolean[] done);
    }

    private static volatile TodoListener todoListener;

    public static void setTodoListener(TodoListener listener) {
        todoListener = listener;
    }

    /** Pushes the task list of the session in use to the UI (start, Back, session switch). */
    public static void syncTodoList() {
        notifyTodos();
    }

    /* the tasks of a session, read from its JSON */
    private static List<TodoTask> todoOf(Sessions.Session session) {
        List<TodoTask> out = new ArrayList<>();
        JSONArray arr = session == null ? null : session.todo;
        if (arr == null) return out;
        for (int i = 0; i < arr.length() && out.size() < MAX_TODO_TASKS; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String text = o.optString("text", "").trim();
            if (!text.isEmpty()) out.add(new TodoTask(text, o.optBoolean("done", false)));
        }
        return out;
    }

    private static void storeTodo(Sessions.Session session, List<TodoTask> list) {
        JSONArray arr = new JSONArray();
        for (TodoTask t : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("text", t.text);
                o.put("done", t.done);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        session.todo = arr;
    }

    private static void todoChanged(Context ctx) {
        Sessions.saveActive(ctx);
        notifyTodos();
    }

    private static void notifyTodos() {
        TodoListener listener = todoListener;
        if (listener == null) return;
        Sessions.Session session = Sessions.active();
        String[] tasks;
        boolean[] done;
        synchronized (TODO_LOCK) {
            List<TodoTask> list = todoOf(session);
            tasks = new String[list.size()];
            done = new boolean[list.size()];
            for (int i = 0; i < list.size(); i++) {
                tasks[i] = list.get(i).text;
                done[i] = list.get(i).done;
            }
        }
        listener.onTodoList(tasks, done);
    }

    /* ------------------------------- skills ------------------------------- */

    private static String listSkills(Context ctx, JSONObject args) {
        if (ctx == null) return "Error: the skills cannot be read without the app context.";
        List<Skills.Skill> all = Skills.all(ctx);
        if (all.isEmpty()) return "There are no skills on this phone.";
        StringBuilder sb = new StringBuilder();
        sb.append(all.size() == 1 ? "1 skill is available on this phone"
                : all.size() + " skills are available on this phone").append(":\n");
        for (Skills.Skill s : all) {
            sb.append("- ").append(s.label());
            if (!s.summary.isEmpty()) sb.append(": ").append(s.summary);
            sb.append('\n');
        }
        sb.append("\nThe skill of the app on screen is applied to you automatically; "
                + "call load_skill with the app name or the package to load any other one.");
        return sb.toString();
    }

    private static String loadSkill(Context ctx, JSONObject args) {
        String query = args.optString("skill", "").trim();
        if (query.isEmpty()) {
            return "Error: the app name or the package of the skill is required.";
        }
        if (ctx == null) return "Error: the skills cannot be read without the app context.";
        List<Skills.Skill> all = Skills.all(ctx);
        List<Skills.Skill> found = Skills.match(all, query);
        if (found.isEmpty()) {
            return "No skill matches \"" + query + "\". "
                    + (all.isEmpty() ? "There are no skills on this phone."
                    : "Available: " + skillLabels(all) + ".");
        }
        if (found.size() > 1) {
            return "Several skills match \"" + query + "\": " + skillLabels(found)
                    + ". Call load_skill again with the exact app name or the package.";
        }
        Skills.Skill skill = found.get(0);
        String layer = Prompts.appLayer(ctx, skill.pkg);
        if (layer.isEmpty()) return "No skill matches \"" + query + "\".";
        Skills.markLoaded(skill.pkg);
        return "Skill loaded: " + skill.label() + ". It stays in your instructions for the rest of "
                + "the conversation.\n\n" + layer;
    }

    private static String skillLabels(List<Skills.Skill> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(list.get(i).label());
        }
        return sb.toString();
    }

    private static String setTodoList(Context ctx, JSONObject args) {
        JSONArray arr = args.optJSONArray("tasks");
        List<String> texts = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String t = arr.optString(i, "").trim();
                if (!t.isEmpty() && !texts.contains(t)) texts.add(t);
            }
        }
        if (texts.size() > MAX_TODO_TASKS) {
            return "Error: the task list cannot hold more than " + MAX_TODO_TASKS + " tasks.";
        }
        Sessions.Session session = Sessions.active();
        synchronized (TODO_LOCK) {
            List<TodoTask> list = new ArrayList<>();
            for (String t : texts) list.add(new TodoTask(t, false));
            storeTodo(session, list);
        }
        todoChanged(ctx);
        return todoTextNow();
    }

    private static String updateTodoList(Context ctx, JSONObject args) {
        boolean clear = args.optBoolean("clear", false);
        JSONArray addArr = args.optJSONArray("add");
        JSONArray doneArr = args.optJSONArray("done");
        JSONArray undoneArr = args.optJSONArray("undone");
        JSONArray removeArr = args.optJSONArray("remove");
        if (!clear && addArr == null && doneArr == null && undoneArr == null && removeArr == null) {
            return "Error: nothing to change: pass add, done, undone, remove or clear.";
        }

        List<String> added = new ArrayList<>();
        if (addArr != null) {
            for (int i = 0; i < addArr.length(); i++) {
                String t = addArr.optString(i, "").trim();
                if (!t.isEmpty() && !added.contains(t)) added.add(t);
            }
        }

        Sessions.Session session = Sessions.active();
        StringBuilder notes = new StringBuilder();
        synchronized (TODO_LOCK) {
            List<TodoTask> list = todoOf(session);
            if (clear) {
                list.clear();
            } else {
                Set<Integer> doneIdx = todoIndexes(doneArr);
                Set<Integer> undoneIdx = todoIndexes(undoneArr);
                Set<Integer> removeIdx = todoIndexes(removeArr);
                int before = list.size();
                Set<Integer> badIdx = new java.util.TreeSet<>();
                for (int idx : doneIdx) if (idx < 1 || idx > before) badIdx.add(idx);
                for (int idx : undoneIdx) if (idx < 1 || idx > before) badIdx.add(idx);
                for (int idx : removeIdx) if (idx < 1 || idx > before) badIdx.add(idx);
                List<TodoTask> kept = new ArrayList<>();
                for (int i = 0; i < before; i++) {
                    TodoTask task = list.get(i);
                    int idx = i + 1;
                    if (removeIdx.contains(idx)) continue;
                    if (doneIdx.contains(idx)) task.done = true;
                    else if (undoneIdx.contains(idx)) task.done = false;
                    kept.add(task);
                }
                list.clear();
                list.addAll(kept);
                if (!badIdx.isEmpty()) {
                    notes.append("Ignored indexes that do not exist: ");
                    boolean first = true;
                    for (int idx : badIdx) {
                        if (!first) notes.append(", ");
                        notes.append(idx);
                        first = false;
                    }
                    notes.append(".\n");
                }
            }
            int skipped = 0;
            for (String t : added) {
                if (list.size() >= MAX_TODO_TASKS) {
                    skipped++;
                    continue;
                }
                list.add(new TodoTask(t, false));
            }
            if (skipped > 0) {
                notes.append("The list is full (max ").append(MAX_TODO_TASKS).append(" tasks): ")
                        .append(skipped).append(" task(s) not added.\n");
            }
            storeTodo(session, list);
        }
        todoChanged(ctx);
        return notes + todoTextNow();
    }

    /**
     * The pending task list of the session in use, in one line ("1. [ ] A; 2. [x] B"), or ""
     * when there is none. It is added to every user message so the model always knows the
     * current tasks (even when the history was trimmed) and can keep them up to date.
     */
    static String pendingTasksInline(Context ctx) {
        Sessions.Session session = Sessions.active();
        synchronized (TODO_LOCK) {
            List<TodoTask> list = todoOf(session);
            if (list.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append("; ");
                TodoTask t = list.get(i);
                sb.append(i + 1).append(". ").append(t.done ? "[x] " : "[ ] ").append(t.text);
            }
            return sb.toString();
        }
    }

    private static Set<Integer> todoIndexes(JSONArray arr) {
        Set<Integer> set = new java.util.TreeSet<>();
        if (arr == null) return set;
        for (int i = 0; i < arr.length(); i++) {
            int idx = arr.optInt(i, -1);
            if (idx != -1) set.add(idx);
        }
        return set;
    }

    private static String todoTextNow() {
        Sessions.Session session = Sessions.active();
        synchronized (TODO_LOCK) {
            List<TodoTask> list = todoOf(session);
            String[] tasks = new String[list.size()];
            boolean[] done = new boolean[list.size()];
            for (int i = 0; i < list.size(); i++) {
                tasks[i] = list.get(i).text;
                done[i] = list.get(i).done;
            }
            return todoText(tasks, done);
        }
    }

    /* the list as the model sees it: 1-based numbers, [x] for completed tasks */
    static String todoText(String[] tasks, boolean[] done) {
        if (tasks == null || tasks.length == 0) return "The pending task list is empty.";
        StringBuilder sb = new StringBuilder("Pending task list (")
                .append(tasks.length).append(tasks.length == 1 ? " task):" : " tasks):");
        for (int i = 0; i < tasks.length; i++) {
            boolean d = done != null && i < done.length && done[i];
            sb.append('\n').append(i + 1).append(". ").append(d ? "[x] " : "[ ] ").append(tasks[i]);
        }
        return sb.toString();
    }

    /* ------------------------------ ask_user ------------------------------ */

    /** Shows the question dialog on the chat (ask_user) and waits for the user to answer. */
    public interface QuestionListener {
        /** Returns the chosen options (or the typed text as a single entry), or null when the
            user cancels or the chat is gone. Called from the tools thread; blocks until then. */
        String[] ask(String question, String[] options, boolean multiple);
    }

    private static volatile QuestionListener questionListener;

    public static void setQuestionListener(QuestionListener listener) {
        questionListener = listener;
    }

    private static String askUser(Context ctx, JSONObject args) {
        String question = args.optString("question", "").trim();
        if (question.isEmpty()) return "Error: the question is required.";
        String[] options = askOptions(args.optJSONArray("options"));
        boolean multiple = args.optBoolean("multiple", false) && options.length > 0;
        QuestionListener listener = questionListener;
        if (listener == null) return "Error: the chat is not available to ask the user.";
        return askUserResult(listener.ask(question, options, multiple));
    }

    /* options of ask_user: trimmed, without empties nor repeats, in the given order */
    static String[] askOptions(JSONArray array) {
        if (array == null) return new String[0];
        List<String> out = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            String o = array.optString(i, "").trim();
            if (!o.isEmpty() && !out.contains(o)) out.add(o);
        }
        return out.toArray(new String[0]);
    }

    /** Answer text returned to the model: the chosen answers or that the user did not answer. */
    static String askUserResult(String[] answer) {
        if (answer == null || answer.length == 0) {
            return "The user did not answer the question (the dialog was cancelled).";
        }
        return "User's answer: " + String.join(", ", answer);
    }

    /* ----------------------------- Images (vision) ----------------------------- */

    private static final int MAX_IMAGE_BYTES = 32 * 1024 * 1024;
    private static final int MAX_IMAGE_REDIRECTS = 5;
    private static final String IMAGE_TOO_LARGE = "Error: the image is too large (max 32 MiB).";

    /* Raised by readUpTo() when the stream goes over MAX_IMAGE_BYTES, so the caller can say
       "the image is too large" instead of a generic "could not read/download the image" */
    private static final class ImageTooLargeException extends IOException {
        ImageTooLargeException() {
            super(IMAGE_TOO_LARGE);
        }
    }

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
        /* when the image was taken / added, when it is known (latest=), else 0 */
        long time;
        String error;
    }

    private static LoadedImage loadImage(Context ctx, String url, String path, String latest) {
        LoadedImage img = new LoadedImage();
        String latestName = "";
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
                    LocalImage found;
                    long opened = cameraOpenedAt;
                    if (cameraPhotoPending(opened, System.currentTimeMillis())) {
                        /* the camera was just opened: wait for the photo it takes, and never hand
                           back an older one as if it were the picture just taken */
                        cameraOpenedAt = 0;
                        found = waitForNewPhoto(ctx, opened);
                        if (found == null) {
                            img.error = "Error: no new photo has been saved (the camera was opened a "
                                    + "moment ago and no photo newer than that appeared). Do not show "
                                    + "an older photo as the one just taken: take the photo in the "
                                    + "camera (tap the shutter button) and try again.";
                            return img;
                        }
                    } else {
                        found = latestImage(ctx, kind);
                    }
                    if (found == null) {
                        img.error = "No image found (" + kind + ") on the phone.";
                        return img;
                    }
                    uri = found.uri;
                    latestName = found.name;
                    img.time = found.time;
                }
                img.bytes = readImageUri(ctx, uri);
                if (img.bytes == null) {
                    img.error = "Error: could not read the image.";
                    return img;
                }
                img.name = !latestName.isEmpty() ? latestName
                        : (uri.getLastPathSegment() != null ? uri.getLastPathSegment() : "image");
            }
        } catch (ImageTooLargeException e) {
            img.error = IMAGE_TOO_LARGE;
            return img;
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
            img.error = IMAGE_TOO_LARGE;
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
        /* the date lets the model tell a photo taken a moment ago from an old one */
        String when = img.time > 0 ? ", " + Sessions.date(img.time) : "";
        return "Image shown to the user in the chat (" + img.name + when + "). Tap it to open it.";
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

    /* an image of the phone: its URI, its name and when it was taken (milliseconds) */
    static final class LocalImage {
        Uri uri;
        String name = "";
        long time;
    }

    static boolean isImageName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg")
                || n.endsWith(".webp") || n.endsWith(".gif");
    }

    static boolean isScreenshotName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.contains("screenshot") || n.contains("captura") || n.contains("capture")
                || n.contains("screen_shot") || n.contains("scrnshot");
    }

    private static LocalImage newer(LocalImage a, LocalImage b) {
        if (b == null) return a;
        if (a == null) return b;
        return b.time > a.time ? b : a;
    }

    /*
     * Newest screenshot the app can see right now, without MediaStore: the screenshot of the
     * assistant invocation (cacheDir/assist_screenshot.png) and the files of the screenshots
     * folders. A screenshot just taken may not be indexed by MediaStore yet (and MIUI indexes
     * it seconds later), so this is what makes latest=screenshot find the one from a moment ago.
     */
    private static LocalImage newestScreenshotFile(Context ctx) {
        LocalImage best = null;
        try {
            File assist = new File(ctx.getCacheDir(), "assist_screenshot.png");
            if (assist.isFile()) {
                LocalImage c = new LocalImage();
                c.uri = Uri.fromFile(assist);
                c.name = assist.getName();
                c.time = assist.lastModified();
                best = newer(best, c);
            }
        } catch (Exception ignored) {}
        try {
            File ext = android.os.Environment.getExternalStorageDirectory();
            String[] dirs = {"Pictures/Screenshots", "DCIM/Screenshots", "Screenshots"};
            for (String d : dirs) {
                File[] files = new File(ext, d).listFiles();
                if (files == null) continue;
                for (File f : files) {
                    if (!f.isFile() || !isImageName(f.getName())
                            || !isScreenshotName(f.getName())) continue;
                    LocalImage c = new LocalImage();
                    c.uri = Uri.fromFile(f);
                    c.name = f.getName();
                    c.time = f.lastModified();
                    best = newer(best, c);
                }
            }
        } catch (Exception ignored) {}
        return best;
    }

    private static LocalImage latestImageFromMediaStore(Context ctx, String kind) {
        return latestImageFromMediaStore(ctx, kind, false);
    }

    /* cameraOnly: only the pictures the camera app saved in DCIM/Camera (RELATIVE_PATH on
       Android 10+, the file path below) */
    private static LocalImage latestImageFromMediaStore(Context ctx, String kind, boolean cameraOnly) {
        Uri base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String[] proj = {MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATE_ADDED};
        String selection = null;
        String[] selectionArgs = null;
        if (cameraOnly) {
            if (Build.VERSION.SDK_INT >= 29) {
                selection = MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?";
                selectionArgs = new String[]{CAMERA_FOLDER + "%"};
            } else {
                selection = MediaStore.Images.Media.DATA + " LIKE ?";
                selectionArgs = new String[]{"%/" + CAMERA_FOLDER + "/%"};
            }
        }
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(base, proj, selection, selectionArgs,
                    MediaStore.Images.Media.DATE_ADDED + " DESC, " + MediaStore.Images.Media._ID + " DESC");
            if (c == null) return null;
            int idCol = c.getColumnIndex(MediaStore.Images.Media._ID);
            int nameCol = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME);
            int addedCol = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED);
            int scanned = 0;
            while (c.moveToNext() && scanned < 80) {
                scanned++;
                String name = nameCol >= 0 && !c.isNull(nameCol) ? c.getString(nameCol) : "";
                boolean isShot = isScreenshotName(name);
                if ("screenshot".equals(kind) && !isShot) continue;
                if ("photo".equals(kind) && isShot) continue;
                LocalImage found = new LocalImage();
                found.uri = ContentUris.withAppendedId(base, c.getLong(idCol));
                found.name = name;
                /* DATE_ADDED is in seconds */
                found.time = addedCol >= 0 && !c.isNull(addedCol) ? c.getLong(addedCol) * 1000L : 0L;
                return found;
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    /* where the camera app saves the pictures it takes */
    private static final String CAMERA_FOLDER = "DCIM/Camera";

    /* newest picture of the camera folder on disk (seen even before MediaStore indexes it) */
    private static LocalImage newestPhotoFile(Context ctx) {
        LocalImage best = null;
        try {
            File dir = new File(android.os.Environment.getExternalStorageDirectory(), CAMERA_FOLDER);
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (!f.isFile() || !isImageName(f.getName())) continue;
                    LocalImage c = new LocalImage();
                    c.uri = Uri.fromFile(f);
                    c.name = f.getName();
                    c.time = f.lastModified();
                    best = newer(best, c);
                }
            }
        } catch (Exception ignored) {}
        return best;
    }

    /**
     * Newest image of the requested kind: for "screenshot" the newest of the assistant
     * invocation screenshot, the screenshots folders on disk and MediaStore (by real time, so
     * the one just captured wins even before it is indexed); for "photo" a real picture of the
     * camera folder (on disk and in MediaStore), never a screenshot nor an image of another
     * app's folder — those are only taken when the phone has no photo at all; for "any" the
     * newest of the screenshots, the camera folder and MediaStore.
     */
    static LocalImage latestImage(Context ctx, String kind) {
        if ("photo".equals(kind)) {
            LocalImage photo = newer(newestPhotoFile(ctx), latestImageFromMediaStore(ctx, "photo", true));
            return photo != null ? photo : latestImageFromMediaStore(ctx, "photo", false);
        }
        LocalImage best = newestScreenshotFile(ctx);
        if ("any".equals(kind)) best = newer(best, newestPhotoFile(ctx));
        return newer(best, latestImageFromMediaStore(ctx, kind));
    }

    /* waits for a photo newer than the moment the camera was opened (the camera app saves it
       a moment after the shutter); null when nothing new appeared in time */
    private static LocalImage waitForNewPhoto(Context ctx, long openedAt) {
        long deadline = System.currentTimeMillis() + CAMERA_PHOTO_WAIT_MS;
        while (true) {
            LocalImage shot = latestImage(ctx, "photo");
            if (shot != null && shot.time >= openedAt - CAMERA_TIME_SLACK_MS) return shot;
            if (System.currentTimeMillis() >= deadline) return null;
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                return null;
            }
        }
    }

    /* waits a moment for the screenshot just taken (the system saves it after the action) */
    private static LocalImage waitForNewScreenshot(Context ctx, long started) {
        for (int i = 0; i < 20; i++) {
            LocalImage shot = newestScreenshotFile(ctx);
            if (shot != null && shot.time >= started - 1000) return shot;
            try {
                Thread.sleep(120);
            } catch (InterruptedException e) {
                break;
            }
        }
        LocalImage shot = latestImageFromMediaStore(ctx, "screenshot");
        return shot != null && shot.time >= started - 1000 ? shot : null;
    }

    private static byte[] readImageUri(Context ctx, Uri uri) throws Exception {
        if ("file".equals(uri.getScheme())) {
            String p = uri.getPath();
            if (p == null) return null;
            try (FileInputStream fis = new FileInputStream(new File(p))) {
                return readUpTo(fis, MAX_IMAGE_BYTES);
            }
        }
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            return readUpTo(is, MAX_IMAGE_BYTES);
        }
    }

    /*
     * The URL is chosen by the model and the bytes end up in the vision API, so the local
     * network is off limits: a page read with web_fetch could talk the model into "reading"
     * http://192.168.1.1/ or a service on localhost (prompt injection). Only encrypted https://
     * is accepted (the manifest blocks cleartext anyway), every hop of the redirect chain is
     * checked, and the host has to resolve to addresses outside loopback, private, link-local,
     * CGNAT, multicast and local IPv6 ranges.
     */
    private static byte[] downloadImage(String url) throws Exception {
        String current = url;
        for (int hop = 0; hop <= MAX_IMAGE_REDIRECTS; hop++) {
            URL u = new URL(current);
            String scheme = u.getProtocol() == null ? "" : u.getProtocol().toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                throw new IOException("only https URLs are allowed (got " + scheme + "://)");
            }
            if ("http".equals(scheme)) {
                /* the manifest blocks cleartext (usesCleartextTraffic="false"), so an http:// URL
                   only fails later with an unrelated "could not download" error */
                throw new IOException("http:// is not allowed: the app blocks unencrypted traffic, "
                        + "use an https:// URL");
            }
            String host = u.getHost();
            if (host == null || host.isEmpty()) throw new IOException("the URL has no host");
            checkPublicHost(host);

            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) u.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String location = conn.getHeaderField("Location");
                    if (location == null) return null;
                    /* the next hop is resolved and checked again by the next iteration */
                    current = new URL(u, location).toString();
                    continue;
                }
                if (code < 200 || code >= 300) return null;
                try (InputStream is = conn.getInputStream()) {
                    return readUpTo(is, MAX_IMAGE_BYTES);
                }
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw new IOException("too many redirects (max " + MAX_IMAGE_REDIRECTS + ")");
    }

    private static void checkPublicHost(String host) throws Exception {
        InetAddress[] addrs = InetAddress.getAllByName(host);
        if (addrs == null || addrs.length == 0) {
            throw new IOException("the host '" + host + "' has no address");
        }
        for (InetAddress a : addrs) {
            if (!isPublicAddress(a)) {
                throw new IOException("the host '" + host + "' resolves to a local or private address ("
                        + a.getHostAddress() + "), which is not allowed");
            }
        }
    }

    static boolean isPublicAddress(InetAddress a) {
        if (a == null) return false;
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) {
            return false;
        }
        byte[] b = a.getAddress();
        if (b == null) return false;
        if (b.length == 4) {
            int b0 = b[0] & 0xFF, b1 = b[1] & 0xFF;
            if (b0 == 0) return false;                               // 0.0.0.0/8
            if (b0 == 10) return false;                              // 10.0.0.0/8
            if (b0 == 127) return false;                             // loopback
            if (b0 == 169 && b1 == 254) return false;                // link-local
            if (b0 == 172 && b1 >= 16 && b1 <= 31) return false;     // 172.16.0.0/12
            if (b0 == 192 && b1 == 168) return false;                // 192.168.0.0/16
            if (b0 == 100 && b1 >= 64 && b1 <= 127) return false;    // CGNAT 100.64.0.0/10
            if (b0 >= 224) return false;                             // multicast and reserved
            return true;
        }
        if (b.length == 16) {
            /* ::ffff:a.b.c.d (IPv4-mapped): the IPv4 address decides */
            boolean mapped = true;
            for (int i = 0; i < 10; i++) {
                if (b[i] != 0) {
                    mapped = false;
                    break;
                }
            }
            if (mapped && (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF) {
                try {
                    return isPublicAddress(InetAddress.getByAddress(
                            new byte[]{b[12], b[13], b[14], b[15]}));
                } catch (Exception e) {
                    return false;
                }
            }
            if ((b[0] & 0xFE) == 0xFC) return false;                 // fc00::/7 unique local
            if ((b[0] & 0xFF) == 0xFE && (b[1] & 0xC0) == 0x80) return false; // fe80::/10 link-local
            return true;
        }
        return true;
    }

    private static byte[] readUpTo(InputStream is, int max) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) {
            bos.write(buf, 0, n);
            if (bos.size() > max) throw new ImageTooLargeException();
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
