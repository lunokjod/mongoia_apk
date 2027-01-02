package com.mongoia.app;

import android.content.Context;
import android.content.res.Configuration;

import java.util.Locale;

/**
 * The language chosen in Settings drives both voice recognition and the UI locale
 * (ca / es / fr / it / pt / de; English otherwise). Shared by the activity (attachBaseContext)
 * and by the code that runs without an activity — the assistant's own messages, which are
 * written on a worker thread with the application context (its resources follow the system
 * locale, not the one chosen in Settings).
 */
final class UiLocale {

    private static final String[] UI_LANGS = {"ca", "es", "fr", "it", "pt", "de"};

    private UiLocale() {}

    static Locale of(Context ctx) {
        String lang = null;
        try {
            lang = ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                    .getString("lang", "ca-ES");
        } catch (Exception ignored) {}
        String ui = "en";
        if (lang != null) {
            String lc = lang.toLowerCase(Locale.ROOT);
            for (String code : UI_LANGS) {
                if (lc.startsWith(code)) {
                    ui = code;
                    break;
                }
            }
        }
        return new Locale(ui);
    }

    /** The context with the resources of the language chosen in Settings. */
    static Context wrap(Context ctx) {
        if (ctx == null) return null;
        try {
            Configuration config = new Configuration(ctx.getResources().getConfiguration());
            config.setLocale(of(ctx));
            return ctx.createConfigurationContext(config);
        } catch (Exception e) {
            return ctx;
        }
    }
}
