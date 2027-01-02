package com.mongoia.app;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Locale;

/** The language of the voice chosen in Settings and the fallbacks the TTS tries. */
public class SpeechLangTest {

    @Test
    public void localeOfKnownLanguages() {
        Locale ca = SpeechLang.localeOf("ca-ES");
        assertEquals("ca", ca.getLanguage());
        assertEquals("ES", ca.getCountry());

        Locale en = SpeechLang.localeOf("en-US");
        assertEquals("en", en.getLanguage());
        assertEquals("US", en.getCountry());

        Locale de = SpeechLang.localeOf("de-DE");
        assertEquals("de", de.getLanguage());
        assertEquals("DE", de.getCountry());

        assertEquals("fr", SpeechLang.localeOf("fr-FR").getLanguage());
        assertEquals("it", SpeechLang.localeOf("it-IT").getLanguage());
        assertEquals("pt", SpeechLang.localeOf("pt-PT").getLanguage());
    }

    @Test
    public void localeOfAcceptsUnderscoreAndBareLanguage() {
        Locale ca = SpeechLang.localeOf("ca_ES");
        assertEquals("ca", ca.getLanguage());
        assertEquals("ES", ca.getCountry());

        Locale bare = SpeechLang.localeOf("de");
        assertEquals("de", bare.getLanguage());
        assertEquals("", bare.getCountry());
    }

    @Test
    public void localeOfEmptyFallsBackToCatalan() {
        assertEquals("ca", SpeechLang.localeOf("").getLanguage());
        assertEquals("ES", SpeechLang.localeOf("").getCountry());
        assertEquals("ca", SpeechLang.localeOf(null).getLanguage());
        assertEquals("ES", SpeechLang.localeOf(null).getCountry());
    }

    @Test
    public void ttsFallbacksForCatalan() {
        Locale[] f = SpeechLang.ttsFallbacks("ca-ES");
        assertEquals(3, f.length);
        assertEquals("ca", f[0].getLanguage());
        assertEquals("ES", f[0].getCountry());
        assertEquals("ca", f[1].getLanguage());
        assertEquals("", f[1].getCountry());
        assertEquals("es", f[2].getLanguage());
        assertEquals("ES", f[2].getCountry());
    }

    @Test
    public void ttsFallbacksForOtherLanguages() {
        Locale[] de = SpeechLang.ttsFallbacks("de-DE");
        assertEquals(2, de.length);
        assertEquals("de", de[0].getLanguage());
        assertEquals("DE", de[0].getCountry());
        assertEquals("de", de[1].getLanguage());
        assertEquals("", de[1].getCountry());

        Locale[] en = SpeechLang.ttsFallbacks("en-US");
        assertEquals(2, en.length);
        assertEquals("en", en[0].getLanguage());
        assertEquals("en", en[1].getLanguage());
    }

    @Test
    public void ttsFallbacksWithNoLanguageUseCatalan() {
        Locale[] f = SpeechLang.ttsFallbacks("");
        assertEquals(3, f.length);
        assertEquals("ca", f[0].getLanguage());
        assertEquals("es", f[2].getLanguage());
    }
}
