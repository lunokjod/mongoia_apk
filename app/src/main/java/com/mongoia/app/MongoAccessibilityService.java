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

    public static MongoAccessibilityService get() {
        return instance;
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
