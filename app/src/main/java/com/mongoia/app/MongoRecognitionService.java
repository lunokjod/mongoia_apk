package com.mongoia.app;

import android.content.Intent;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

/**
 * Minimal speech recognition service declared in the assistant metadata. The system requires a
 * digital assistant to provide one (on Android 11 and older, switching the assistant without it
 * crashes the system). MongoIA does its own speech recognition with the device's
 * SpeechRecognizer, so this one only reports that it cannot recognize.
 */
public class MongoRecognitionService extends RecognitionService {

    @Override
    protected void onStartListening(Intent recognizerIntent, Callback listener) {
        fail(listener);
    }

    @Override
    protected void onStopListening(Callback listener) {
        fail(listener);
    }

    @Override
    protected void onCancel(Callback listener) {
        fail(listener);
    }

    private static void fail(Callback listener) {
        android.util.Log.i("MongoIA", "assistant recognition service: not available");
        try {
            listener.error(SpeechRecognizer.ERROR_CLIENT);
        } catch (Exception ignored) {}
    }
}
