package com.mongoia.app;

import android.content.Intent;
import android.os.Bundle;
import android.service.voice.VoiceInteractionService;

/**
 * Bound by the system while MongoIA is the phone's digital assistant (ROLE_ASSISTANT): it is
 * told when the assistant is going to be shown and, from the lock screen, is asked to launch.
 */
public class MongoVoiceInteractionService extends VoiceInteractionService {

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
