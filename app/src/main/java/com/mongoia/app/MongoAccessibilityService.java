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

    public static MongoAccessibilityService get() {
        return instance;
    }

    /** Marks a BACK performed by the assistant itself (not a user gesture). */
    static void noteSelfBack() {
        selfBackAt = android.os.SystemClock.elapsedRealtime();
    }

    /** true if the assistant itself pressed BACK less than a second ago. */
    static boolean isSelfBack() {
        long at = selfBackAt;
        if (at == 0) return false;
        if (android.os.SystemClock.elapsedRealtime() - at > 1000) {
            selfBackAt = 0;
            return false;
        }
        return true;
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
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence pkg = event.getPackageName();
            if (pkg != null) foregroundPackage = pkg.toString();
        }
    }

    /** Package of the app currently on screen (last window that changed), or null. */
    public static String foregroundPackage() {
        return foregroundPackage;
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }
}
