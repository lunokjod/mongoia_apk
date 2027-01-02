package com.mongoia.app;

import android.content.Context;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The prompt is built in layers, each one a Markdown file that ships with the app (assets/prompt,
 * read from the APK, so the text is edited there and not in the Java code):
 *  - prompt/main.md          the main layer: the base instructions, then the tools text (used
 *                            when the Agent option is on) and the chat-only text (Agent off),
 *                            separated by the markers {@link #MARK_TOOLS} / {@link #MARK_CHAT_ONLY}
 *  - prompt/android.md       the system layer: Android expertise for this device's version
 *                            (placeholders {{android_version}}, {{sdk}}, {{manufacturer}}, {{model}})
 *  - prompt/apps/<pkg>.md    the app layer: how that app is used on this system, where <pkg> is
 *                            the Android package identifier (org.telegram.messenger.md...);
 *                            placeholders {{app_name}} and {{package}}
 */
final class Prompts {

    static final String DIR = "prompt";
    static final String MAIN = "main.md";
    static final String ANDROID = "android.md";
    static final String APPS = "apps/";

    /* the {{placeholder}} of the templates (android.md, apps/*.md) */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([a-z_]+)\\}\\}");

    /* markers inside main.md */
    static final String MARK_TOOLS = "<!-- tools:on -->";
    static final String MARK_CHAT_ONLY = "<!-- tools:off -->";

    /* the files do not change while the app runs (they are in the APK): read once */
    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();
    /* packages with no app layer: one failed lookup per package, never again */
    private static final Map<String, String> ABSENT = new ConcurrentHashMap<>();

    private Prompts() {}

    /** The main layer: base + tools text (agentOn) or base + chat-only text. */
    static String main(Context ctx, boolean agentOn) {
        return composeMain(read(ctx, MAIN), agentOn);
    }

    /** Splits main.md into its three parts and joins the two the given mode uses. */
    static String composeMain(String file, boolean agentOn) {
        if (file == null) return "";
        int toolsAt = file.indexOf(MARK_TOOLS);
        int chatAt = file.indexOf(MARK_CHAT_ONLY);
        if (toolsAt < 0 || chatAt < 0 || chatAt < toolsAt) return file.trim();
        String base = file.substring(0, toolsAt).trim();
        String tools = file.substring(toolsAt + MARK_TOOLS.length(), chatAt).trim();
        String chatOnly = file.substring(chatAt + MARK_CHAT_ONLY.length()).trim();
        return base + " " + (agentOn ? tools : chatOnly);
    }

    /** The system layer: Android expertise for the device the app is running on. */
    static String androidLayer(Context ctx) {
        return fill(read(ctx, ANDROID), deviceVars());
    }

    /** The app layer of a package (its .md in prompt/apps/), or "" when it has none. */
    static String appLayer(Context ctx, String pkg) {
        String path = appLayerPath(pkg);
        if (path == null) return "";
        if (ABSENT.containsKey(pkg)) return "";
        String text = read(ctx, path);
        if (text.isEmpty()) {
            ABSENT.put(pkg, "1");
            return "";
        }
        return fill(text, appVars(ctx, pkg));
    }

    /** "apps/<package>.md", or null when the package is not a valid identifier. */
    static String appLayerPath(String pkg) {
        if (pkg == null) return null;
        String p = pkg.trim();
        if (p.isEmpty() || p.length() > 150) return null;
        if (!p.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) return null;
        return APPS + p + ".md";
    }

    /** Replaces every {{name}} whose name is in the map; unknown placeholders are left as they are. */
    static String fill(String template, Map<String, String> vars) {
        if (template == null) return "";
        if (template.isEmpty() || vars == null || vars.isEmpty()) return template;
        Matcher m = PLACEHOLDER.matcher(template);
        /* the copy is done by hand: Matcher.appendReplacement(StringBuilder, String) only exists
           from API 34 and throws NoSuchMethodError on older Android (it crashed every request on
           the Mi A3, Android 11) */
        StringBuilder sb = new StringBuilder(template.length() + 64);
        int last = 0;
        while (m.find()) {
            sb.append(template, last, m.start());
            String name = m.group(1);
            /* one pass: a value that looks like a placeholder is not replaced again */
            String value = vars.containsKey(name)
                    ? (vars.get(name) == null ? "" : vars.get(name))
                    : m.group(0);
            sb.append(value);
            last = m.end();
        }
        sb.append(template, last, template.length());
        return sb.toString();
    }

    static Map<String, String> deviceVars() {
        Map<String, String> v = new HashMap<>();
        v.put("android_version", safe(Build.VERSION.RELEASE));
        v.put("sdk", String.valueOf(Build.VERSION.SDK_INT));
        v.put("manufacturer", safe(Build.MANUFACTURER));
        v.put("model", safe(Build.MODEL));
        return v;
    }

    private static Map<String, String> appVars(Context ctx, String pkg) {
        Map<String, String> v = new HashMap<>();
        v.put("package", pkg);
        v.put("app_name", appLabel(ctx, pkg));
        return v;
    }

    /* the name the user sees for a package (the package itself when it cannot be resolved) */
    static String appLabel(Context ctx, String pkg) {
        try {
            CharSequence label = ctx.getPackageManager()
                    .getApplicationLabel(ctx.getPackageManager().getApplicationInfo(pkg, 0));
            if (label != null && label.length() > 0) return label.toString();
        } catch (Exception ignored) {}
        return pkg;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    /* reads a text file of assets/prompt (cached; "" when it does not exist) */
    private static String read(Context ctx, String name) {
        if (ctx == null || name == null) return "";
        String cached = CACHE.get(name);
        if (cached != null) return cached;
        String path = DIR + "/" + name;
        try (InputStream is = ctx.getAssets().open(path)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            String text = bos.toString("UTF-8");
            CACHE.put(name, text);
            return text;
        } catch (Exception e) {
            CACHE.put(name, "");
            return "";
        }
    }

    /*
     * Short fingerprint of a prompt (8 hex digits of its SHA-256): two prompts with the same
     * fingerprint are the same prompt. It is what the chat log shows to tell when the prompt
     * the model is running changes.
     */
    static String fingerprint(String text) {
        String t = text == null ? "" : text;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(t.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) sb.append(String.format(Locale.US, "%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return String.format(Locale.US, "%08x", t.hashCode());
        }
    }

    /* empty the cache (tests and a language/asset reload) */
    static void clearCache() {
        CACHE.clear();
        ABSENT.clear();
    }
}
