package com.mongoia.app;

import android.content.Context;

import java.util.HashSet;
import java.util.Set;

/**
 * Apps the assistant is not allowed to see or touch: their notifications are hidden from
 * the model, their screen cannot be inspected or captured and no taps/typing go into them.
 * The assistant may still open them (open_app).
 *
 * By default every app is protected; the user unprotects the ones the assistant may read.
 */
public final class ProtectedApps {

    private static final String PREFS = "mongoia";
    private static final String KEY_ALL = "protect_all";          /* default true */
    private static final String KEY_ALLOWED = "allowed_apps";     /* not protected when all is default */
    private static final String KEY_PROTECTED = "protected_apps"; /* protected when all is off */

    private ProtectedApps() {}

    private static synchronized Set<String> read(Context ctx, String key) {
        Set<String> stored = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(key, null);
        return stored == null ? new HashSet<>() : new HashSet<>(stored);
    }

    private static synchronized void write(Context ctx, String key, Set<String> set) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(key, set).apply();
    }

    /** true when the default is "everything protected" (the initial state). */
    public static boolean isDefaultProtected(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ALL, true);
    }

    /**
     * Unknown packages count as protected: when the app on screen cannot be resolved the
     * guards must refuse instead of letting the assistant read it.
     */
    public static boolean isProtected(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        /* MongoIA itself is never protected: the assistant has to be able to read its own
           screen and notifications whatever the settings say */
        if (pkg.equals(ctx.getPackageName())) return false;
        if (isDefaultProtected(ctx)) return !read(ctx, KEY_ALLOWED).contains(pkg);
        return read(ctx, KEY_PROTECTED).contains(pkg);
    }

    /** Switches one app on (protected) or off (the assistant may read it). */
    public static synchronized void set(Context ctx, String pkg, boolean on) {
        if (pkg == null || pkg.isEmpty()) return;
        if (isDefaultProtected(ctx)) {
            Set<String> allowed = read(ctx, KEY_ALLOWED);
            if (on) allowed.remove(pkg); else allowed.add(pkg);
            write(ctx, KEY_ALLOWED, allowed);
        } else {
            Set<String> prot = read(ctx, KEY_PROTECTED);
            if (on) prot.add(pkg); else prot.remove(pkg);
            write(ctx, KEY_PROTECTED, prot);
        }
    }

    /** "Protect all" switch: on = every app protected, off = none protected. */
    public static synchronized void setAll(Context ctx, boolean protectAll) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ALL, protectAll)
                .putStringSet(KEY_ALLOWED, new HashSet<>())
                .putStringSet(KEY_PROTECTED, new HashSet<>())
                .apply();
    }

    /** True when every one of the packages is protected: the "Protect all" switch is on
     *  only in that case (an empty list falls back to the stored default). */
    public static boolean areAllProtected(Context ctx, java.util.Collection<String> pkgs) {
        if (pkgs == null || pkgs.isEmpty()) return isDefaultProtected(ctx);
        for (String pkg : pkgs) if (!isProtected(ctx, pkg)) return false;
        return true;
    }

    /** Filter of the Protected apps list: every word of the query has to appear in the app
     *  label or its package (case and accent insensitive); an empty query matches everything. */
    public static boolean matchesFilter(String query, String label, String pkg) {
        String q = PhoneTools.norm(query);
        if (q.isEmpty()) return true;
        String hay = PhoneTools.norm((label == null ? "" : label) + " "
                + (pkg == null ? "" : pkg));
        for (String tok : q.split("\\s+")) {
            if (!tok.isEmpty() && !hay.contains(tok)) return false;
        }
        return true;
    }

    /** Message the tools return when they hit a protected app. */
    static String blockedMessage(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return "Error: the app on screen could not be identified, so it is treated as "
                    + "PROTECTED. MongoIA does not read its screen, its notifications or its "
                    + "content and does not touch it. Tell the user that the app on screen "
                    + "cannot be accessed.";
        }
        String name = pkg;
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            CharSequence label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            if (label != null) name = label.toString();
        } catch (Exception ignored) {}
        return "Error: " + name + " (" + pkg + ") is a PROTECTED app. The user has asked that "
                + "MongoIA does not read its notifications, its screen or its content, does not "
                + "take screenshots of it and does not touch it (it may only be opened). Tell the "
                + "user that this app is protected and cannot be accessed.";
    }
}
