package com.mongoia.app;

import android.util.Log;

/**
 * Diagnostic logs of the renderer and of the accessibility input code. They are off by
 * default: enable them before starting the app with
 * {@code adb shell setprop log.tag.MongoIA DEBUG} (and {@code adb logcat -s MongoIA}).
 */
final class Diag {

    private static final String TAG = "MongoIA";
    private static final boolean ON = Log.isLoggable(TAG, Log.DEBUG);

    private Diag() {}

    static boolean on() {
        return ON;
    }

    static void d(String message) {
        if (ON) Log.d(TAG, message);
    }
}
