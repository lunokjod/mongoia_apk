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

    /**
     * Switching the digital assistant writes the recognition service declared in
     * voice_interaction_service.xml (this one) into Settings.Secure.VOICE_RECOGNITION_SERVICE, and
     * from then on every SpeechRecognizer call fails with ERROR_INSUFFICIENT_PERMISSIONS. When the
     * current setting points at our own package, the recognizer to bind instead is the best
     * installed one; null when the system default is already a real recognizer.
     *
     * @param currentSetting value of voice_recognition_service ("package/class")
     * @param installed      flattened names of the installed recognition services
     */
    static String pickRecognizer(String currentSetting, java.util.List<String> installed,
            String ownPackage) {
        if (currentSetting == null || !currentSetting.startsWith(ownPackage + "/")) return null;
        String best = null;
        int bestScore = 0;
        for (String candidate : installed) {
            int score = recognizerScore(candidate, ownPackage);
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    private static int recognizerScore(String flattened, String ownPackage) {
        int slash = flattened.indexOf('/');
        if (slash <= 0) return 0;
        String pkg = flattened.substring(0, slash);
        if (pkg.equals(ownPackage)) return 0;
        if (pkg.equals("com.google.android.tts")) return 3;
        if (pkg.equals("com.google.android.googlequicksearchbox")) return 2;
        return 1;
    }
}
