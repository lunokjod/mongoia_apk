package com.mongoia.app;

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

    @Override
    public void onLaunchVoiceAssistFromKeyguard() {
        android.util.Log.i("MongoIA", "assistant launched from keyguard");
    }
}
