package com.mongoia.app;

import java.util.Locale;

/**
 * Speech languages: the {@link Locale} of the language chosen in Settings and the order in
 * which the TTS tries them. Pure Java (no Android classes), so it can be unit tested on the JVM.
 */
final class SpeechLang {

    static final String DEFAULT_LANG = "ca-ES";

    private SpeechLang() {}

    /** "ca-ES" -> ca_ES; "de" -> de; empty or null -> the default (Catalan). */
    static Locale localeOf(String lang) {
        if (lang == null || lang.isEmpty()) lang = DEFAULT_LANG;
        String[] parts = lang.replace('_', '-').split("-");
        return parts.length >= 2 ? new Locale(parts[0], parts[1]) : new Locale(parts[0]);
    }

    /*
     * The locales the synthesizer tries, in order: the exact one (ca_ES), the language alone
     * (ca) when the engine has no voice for that region, and Spanish for Catalan (a Catalan
     * voice is not always installed). The engine default is kept when none of them works.
     */
    static Locale[] ttsFallbacks(String lang) {
        Locale exact = localeOf(lang);
        Locale bare = new Locale(exact.getLanguage());
        if ("ca".equals(bare.getLanguage())) {
            return new Locale[]{exact, bare, new Locale("es", "ES")};
        }
        return new Locale[]{exact, bare};
    }
}
