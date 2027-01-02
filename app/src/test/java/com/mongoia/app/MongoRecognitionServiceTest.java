package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Becoming the digital assistant makes the system use MongoIA's own (dummy) recognition service,
 * and SpeechRecognizer then fails on every press. The recognizer to bind instead is picked here.
 */
public class MongoRecognitionServiceTest {

    private static final String OWN = "com.mongoia.app";
    private static final String GOOGLE_APP =
            "com.google.android.googlequicksearchbox/com.google.android.voicesearch.serviceapi"
                    + ".GoogleRecognitionService";
    private static final String GOOGLE_TTS =
            "com.google.android.tts/com.google.android.apps.speech.tts.googletts.service"
                    + ".GoogleTTSRecognitionService";
    private static final String OTHER = "com.example.other/com.example.other.Recognizer";

    @Test
    public void theSystemDefaultIsKeptWhenItIsARealRecognizer() {
        assertNull(MongoRecognitionService.pickRecognizer(GOOGLE_TTS,
                Arrays.asList(GOOGLE_APP, GOOGLE_TTS), OWN));
        assertNull(MongoRecognitionService.pickRecognizer(null,
                Arrays.asList(GOOGLE_APP), OWN));
    }

    @Test
    public void ownServiceIsReplacedByAnInstalledOne() {
        List<String> installed = Arrays.asList(OWN + "/.MongoRecognitionService", GOOGLE_APP);
        assertEquals(GOOGLE_APP, MongoRecognitionService.pickRecognizer(
                OWN + "/.MongoRecognitionService", installed, OWN));
    }

    @Test
    public void theGoogleRecognizersWinOverAnyOther() {
        List<String> installed = Arrays.asList(OTHER, GOOGLE_APP, GOOGLE_TTS);
        assertEquals(GOOGLE_TTS, MongoRecognitionService.pickRecognizer(
                OWN + "/.MongoRecognitionService", installed, OWN));
        assertEquals(GOOGLE_APP, MongoRecognitionService.pickRecognizer(
                OWN + "/.MongoRecognitionService", Arrays.asList(OTHER, GOOGLE_APP), OWN));
        assertEquals(OTHER, MongoRecognitionService.pickRecognizer(
                OWN + "/.MongoRecognitionService", Arrays.asList(OTHER), OWN));
    }

    @Test
    public void nothingToBindWhenOnlyOurServiceIsInstalled() {
        assertNull(MongoRecognitionService.pickRecognizer(OWN + "/.MongoRecognitionService",
                Collections.singletonList(OWN + "/.MongoRecognitionService"), OWN));
    }
}
