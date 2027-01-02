package com.mongoia.app;

import android.content.Context;
import android.content.SharedPreferences;

public final class SharedPreferencesHelper {

    private final SharedPreferences prefs;

    public SharedPreferencesHelper(Context ctx) {
        prefs = ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE);
    }

    public String getString(String key, String def) {
        return prefs.getString(key, def);
    }

    public void putString(String key, String value) {
        prefs.edit().putString(key, value).apply();
    }

    public boolean getBoolean(String key, boolean def) {
        return prefs.getBoolean(key, def);
    }

    public void putBoolean(String key, boolean value) {
        prefs.edit().putBoolean(key, value).apply();
    }
}
