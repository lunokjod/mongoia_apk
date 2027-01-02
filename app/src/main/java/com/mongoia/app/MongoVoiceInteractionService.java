package com.mongoia.app;

import android.content.Intent;
import android.os.Bundle;
import android.service.voice.VoiceInteractionService;

/**
 * Bound by the system while MongoIA is the phone's digital assistant (ROLE_ASSISTANT): it is
 * told when the assistant is going to be shown and, from the lock screen, is asked to launch.
 */
public class MongoVoiceInteractionService extends VoiceInteractionService {

    /* The instance the system keeps bound while MongoIA is the digital assistant. The binding
       carries BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS, so starting the activity from here is
       allowed even from the background (see Foreground). */
    private static MongoVoiceInteractionService bound;

    @Override
    public void onCreate() {
        super.onCreate();
        bound = this;
        android.util.Log.i("MongoIA", "assistant service bound");
    }

    @Override
    public void onDestroy() {
        if (bound == this) bound = null;
        android.util.Log.i("MongoIA", "assistant service unbound");
        super.onDestroy();
    }

    /** True while the system keeps the assistant service bound (MongoIA is the assistant). */
    static boolean isBound() {
        return bound != null;
    }

    /** Starts MainActivity from the bound assistant service; false when it is not bound. */
    static boolean bringToFront() {
        MongoVoiceInteractionService svc = bound;
        if (svc == null) return false;
        try {
            Intent intent = new Intent(svc, MainActivity.class);
            intent.setAction(Intent.ACTION_MAIN);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            svc.startActivity(intent);
            return true;
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "assistant bringToFront failed: " + e);
            return false;
        }
    }

    @Override
    public void onReady() {
        super.onReady();
        android.util.Log.i("MongoIA", "assistant service ready");
    }

    @Override
    public void onPrepareToShowSession(Bundle args, int flags) {
        super.onPrepareToShowSession(args, flags);
        android.util.Log.i("MongoIA", "assistant session preparing, flags=" + flags);
    }

    @Override
    public void onShowSessionFailed(Bundle args) {
        super.onShowSessionFailed(args);
        android.util.Log.i("MongoIA", "assistant session failed");
    }

    /* The system binds this service with BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS, so the activity
       can be started from the keyguard (AOSP: "a valid implementation must start a new activity
       that should use FLAG_SHOW_WHEN_LOCKED to display on top of the lock screen"). */
    @Override
    public void onLaunchVoiceAssistFromKeyguard() {
        android.util.Log.i("MongoIA", "assistant launched from keyguard");
        try {
            Intent intent = new Intent(this, MainActivity.class);
            intent.setAction(Intent.ACTION_ASSIST);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "assistant launch from keyguard failed: " + e);
        }
    }
}
