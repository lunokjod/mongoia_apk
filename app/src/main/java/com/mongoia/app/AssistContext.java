package com.mongoia.app;

import android.app.assist.AssistContent;
import android.app.assist.AssistStructure;
import android.content.Context;
import android.graphics.Bitmap;
import android.text.InputType;

import java.io.File;
import java.io.FileOutputStream;
import java.util.LinkedHashSet;

/**
 * What the assistant sees when it is invoked (ACTION_ASSIST or a voice interaction session):
 * the app on screen, the texts it was showing and a screenshot of it. The description is sent
 * with the next question to the model and then cleared, so it is not repeated later. Every
 * invocation calls {@link #reset()} first, so a question asked after an invocation that carried
 * no assist data never gets the screen of an older one, and {@link #takeDescription()} drops
 * the data once it is older than {@link #MAX_AGE_MS}.
 */
public final class AssistContext {

    /* Intent/assist extras carrying the data of the screen (not public in the SDK) */
    public static final String EXTRA_ASSIST_STRUCTURE = "android.intent.extra.ASSIST_STRUCTURE";
    public static final String EXTRA_ASSIST_CONTENT = "android.intent.extra.ASSIST_CONTENT";
    /* Put by MongoVoiceInteractionSession on the ACTION_ASSIST intent it launches when the
       screen of this invocation is already stored here (so the activity keeps it) */
    public static final String EXTRA_ALREADY_STORED = "com.mongoia.app.extra.ASSIST_ALREADY_STORED";

    private static final int MAX_CHARS = 1500;
    /* the screen of an invocation is only useful for a moment: after this the app on screen
       has usually changed, so the data is dropped instead of riding on a later question */
    private static final long MAX_AGE_MS = 2 * 60 * 1000;

    private static String description = "";
    private static File screenshot;
    private static long storedAt;
    /* package of the app the stored screen belongs to (for the app layer of the prompt) */
    private static String packageName;
    /* the screen of this invocation belongs to a protected app (or to an unknown one): nothing
       of it is kept, and a screenshot arriving after the structure is dropped too */
    private static boolean blocked;

    private AssistContext() {}

    /* A new invocation starts from scratch: data of a previous one must never be attached to
       the question of this one when the system sends no assist data. */
    public static synchronized void reset() {
        description = "";
        screenshot = null;
        storedAt = 0;
        packageName = null;
        blocked = false;
    }

    /* package of the activity the screen belongs to (from the assist structure), or null */
    static String packageOf(AssistStructure structure) {
        if (structure == null) return null;
        try {
            android.content.ComponentName cn = structure.getActivityComponent();
            return cn == null ? null : cn.getPackageName();
        } catch (Exception e) {
            return null;
        }
    }

    public static synchronized void store(Context ctx, AssistStructure structure, AssistContent content) {
        String pkg = packageOf(structure);
        /* Protected apps (and an unknown app, which counts as protected): the screen texts and
           the screenshot are not kept and never travel to the model. Any screenshot left by an
           earlier invocation is removed too, so latest=screenshot cannot pick it up either */
        if (ctx == null || ProtectedApps.isProtected(ctx, pkg)) {
            description = "";
            screenshot = null;
            storedAt = 0;
            packageName = null;
            blocked = true;
            deleteScreenshotFile(ctx);
            return;
        }
        blocked = false;
        StringBuilder sb = new StringBuilder();

        if (pkg != null && !pkg.isEmpty()) {
            sb.append("app \"").append(appLabel(ctx, pkg)).append("\" (").append(pkg).append(")");
            if (structure.isHomeActivity()) sb.append(" [home screen]");
        }

        if (content != null) {
            android.net.Uri web = content.getWebUri();
            if (web != null) {
                if (sb.length() > 0) sb.append(" | ");
                sb.append("url ").append(web);
            }
            android.content.Intent intent = content.getIntent();
            android.net.Uri data = intent != null ? intent.getData() : null;
            if (data != null && (web == null || !data.equals(web))) {
                if (sb.length() > 0) sb.append(" | ");
                sb.append("data ").append(data);
            }
        }

        String texts = structure == null ? "" : texts(structure);
        if (!texts.isEmpty()) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append("on screen: ").append(texts);
        }

        description = sb.length() > MAX_CHARS ? sb.substring(0, MAX_CHARS) + "…" : sb.toString();
        packageName = pkg;
        /* the screenshot of this invocation is kept: the structure may arrive after it */
        storedAt = android.os.SystemClock.elapsedRealtime();
    }

    public static synchronized void storeScreenshot(Context ctx, Bitmap bitmap) {
        if (bitmap == null || blocked) return;
        try {
            File file = new File(ctx.getCacheDir(), "assist_screenshot.png");
            try (FileOutputStream os = new FileOutputStream(file)) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, os);
            }
            screenshot = file;
            storedAt = android.os.SystemClock.elapsedRealtime();
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "assist screenshot failed: " + e);
        }
    }

    /* the screenshot of an invocation of a protected app must not stay on disk */
    private static void deleteScreenshotFile(Context ctx) {
        if (ctx == null) return;
        try {
            new File(ctx.getCacheDir(), "assist_screenshot.png").delete();
        } catch (Exception ignored) {}
    }

    /* Package of the app of the stored screen, while it is fresh (null otherwise). Read it
       before takeDescription(), which consumes the screen */
    public static synchronized String currentPackage() {
        if (storedAt == 0
                || android.os.SystemClock.elapsedRealtime() - storedAt > MAX_AGE_MS) return null;
        return packageName;
    }

    /** Text to attach to the next question; consumed once, and only while it is fresh. */
    public static synchronized String takeDescription() {
        String text = description;
        File shot = screenshot;
        long at = storedAt;
        description = "";
        screenshot = null;
        storedAt = 0;
        packageName = null;
        if (at == 0 || android.os.SystemClock.elapsedRealtime() - at > MAX_AGE_MS) return "";
        /* the screenshot may have been evicted from the cache in the meantime */
        if (shot != null && shot.isFile()) {
            String path = shot.getAbsolutePath();
            text = text.isEmpty() ? "screenshot " + path : text + " | screenshot " + path;
        }
        return text;
    }

    private static String appLabel(Context ctx, String pkg) {
        try {
            android.content.pm.ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(pkg, 0);
            CharSequence label = ai.loadLabel(ctx.getPackageManager());
            if (label != null && label.length() > 0) return label.toString();
        } catch (Exception ignored) {}
        return pkg;
    }

    /* visible texts of the screen, without repeated lines and without password fields */
    private static String texts(AssistStructure structure) {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        StringBuilder sb = new StringBuilder();
        try {
            for (int w = 0; w < structure.getWindowNodeCount(); w++) {
                AssistStructure.WindowNode window = structure.getWindowNodeAt(w);
                if (window == null) continue;
                CharSequence title = window.getTitle();
                if (title != null && title.length() > 0) add(seen, sb, title.toString());
                walk(window.getRootViewNode(), seen, sb);
            }
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "assist structure failed: " + e);
        }
        return sb.toString();
    }

    private static void walk(AssistStructure.ViewNode node, LinkedHashSet<String> seen, StringBuilder sb) {
        if (node == null || sb.length() >= MAX_CHARS) return;
        if (!isPassword(node)) {
            CharSequence text = node.getText();
            if (text != null && text.length() > 0) add(seen, sb, text.toString());
            CharSequence desc = node.getContentDescription();
            if (desc != null && desc.length() > 0) add(seen, sb, desc.toString());
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            walk(node.getChildAt(i), seen, sb);
        }
    }

    private static void add(LinkedHashSet<String> seen, StringBuilder sb, String value) {
        String v = value.replaceAll("\\s+", " ").trim();
        if (v.isEmpty() || v.length() > 300) return;
        if (!seen.add(v)) return;
        if (sb.length() > 0) sb.append(" / ");
        sb.append('"').append(v).append('"');
    }

    private static boolean isPassword(AssistStructure.ViewNode node) {
        int variation = node.getInputType() & InputType.TYPE_MASK_VARIATION;
        return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
    }
}
