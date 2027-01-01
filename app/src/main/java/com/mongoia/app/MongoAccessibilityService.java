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
                foregroundPackage = pkg.toString();
                foregroundAt = android.os.SystemClock.elapsedRealtime();
            }
        }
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

    @Override
    public void onInterrupt() {
        foregroundPackage = null;
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        foregroundPackage = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        foregroundPackage = null;
        super.onDestroy();
    }
}
