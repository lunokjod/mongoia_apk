package com.mongoia.app;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

/**
 * Accessibility service: allows global actions (home, back, recents, notifications,
 * quick settings, screenshot...) and inspecting/controlling the screen (window nodes).
 * The user must enable it in Settings > Accessibility.
 */
public class MongoAccessibilityService extends AccessibilityService {

    private static volatile MongoAccessibilityService instance;
    private static volatile long selfBackAt;
    private static volatile String foregroundPackage;
    private static volatile long foregroundAt;
    /* last app that was on screen that is not MongoIA itself: the app the user comes from
       (the app layer of the prompt uses it when there is no screen context) */
    private static volatile String otherPackage;
    private static volatile long otherAt;
    private static final long OTHER_MAX_AGE_MS = 5 * 60_000;
    /* how long the last foreground package is trusted; afterwards it is unknown, and an
       unknown package is treated as protected (fail-closed) */
    private static final long FOREGROUND_MAX_AGE_MS = 30_000;

    public static MongoAccessibilityService get() {
        return instance;
    }

    /** Marks a BACK performed by the assistant itself (not a user gesture). */
    static void noteSelfBack() {
        selfBackAt = android.os.SystemClock.elapsedRealtime();
    }

    /** true if the assistant itself pressed BACK less than a second ago; consumed once. */
    static boolean isSelfBack() {
        long at = selfBackAt;
        if (at == 0) return false;
        /* the mark is used up by the gesture it caused: a later Back is the user's */
        selfBackAt = 0;
        return android.os.SystemClock.elapsedRealtime() - at <= 1500;
    }

    public static boolean isRunning() {
        return instance != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        android.util.Log.i("MongoIA", "Accessibility service connected");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            CharSequence pkg = event.getPackageName();
            if (pkg != null && pkg.length() > 0) {
                String name = pkg.toString();
                /* the keyboard is not the app on screen: its windows come and go over the app
                   (opening it inside MongoIA used to replace the app layer's package with the
                   keyboard's, so the prompt lost the layer of the app the user came from) */
                if (isInputMethodPackage(name)) return;
                foregroundPackage = name;
                foregroundAt = android.os.SystemClock.elapsedRealtime();
                if (!name.equals(getPackageName())) {
                    otherPackage = name;
                    otherAt = foregroundAt;
                }
            }
        }
    }

    /* packages of the enabled input methods, cached for a few seconds */
    private static volatile java.util.Set<String> imePackages;
    private static volatile long imePackagesAt;
    private static final long IME_PACKAGES_AGE_MS = 30_000;

    static boolean isInputMethodPackage(String pkg) {
        java.util.Set<String> set = imePackages;
        if (set == null
                || android.os.SystemClock.elapsedRealtime() - imePackagesAt > IME_PACKAGES_AGE_MS) {
            MongoAccessibilityService svc = instance;
            /* nothing to cache without the service: the list would stay empty for 30 s */
            if (svc == null) return false;
            java.util.HashSet<String> names = new java.util.HashSet<>();
            try {
                android.view.inputmethod.InputMethodManager imm = svc == null ? null
                        : (android.view.inputmethod.InputMethodManager) svc.getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    for (android.view.inputmethod.InputMethodInfo info : imm.getEnabledInputMethodList()) {
                        if (info != null && info.getPackageName() != null) names.add(info.getPackageName());
                    }
                }
                String def = svc == null ? null : android.provider.Settings.Secure.getString(
                        svc.getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
                if (def != null && !def.isEmpty()) {
                    int slash = def.indexOf('/');
                    names.add(slash > 0 ? def.substring(0, slash) : def);
                }
            } catch (Exception ignored) {}
            imePackages = names;
            imePackagesAt = android.os.SystemClock.elapsedRealtime();
            set = names;
        }
        return set.contains(pkg);
    }

    /** Package of the app currently on screen (last window that changed), or null if unknown. */
    public static String foregroundPackage() {
        String pkg = foregroundPackage;
        if (pkg == null) return null;
        if (android.os.SystemClock.elapsedRealtime() - foregroundAt > FOREGROUND_MAX_AGE_MS) {
            foregroundPackage = null;
            return null;
        }
        return pkg;
    }

    /** Last app other than MongoIA that was on screen, while it is recent (else null). */
    public static String lastOtherPackage() {
        String pkg = otherPackage;
        if (pkg == null) return null;
        if (android.os.SystemClock.elapsedRealtime() - otherAt > OTHER_MAX_AGE_MS) {
            otherPackage = null;
            return null;
        }
        return pkg;
    }

    @Override
    public void onInterrupt() {
        foregroundPackage = null;
        otherPackage = null;
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        foregroundPackage = null;
        otherPackage = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        foregroundPackage = null;
        otherPackage = null;
        super.onDestroy();
    }
}
