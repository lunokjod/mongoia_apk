package com.mongoia.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * The DeepSeek API key is stored encrypted with a key that lives in the Android Keystore
 * (AES-256-GCM, non exportable), so the preferences file never contains it in plain text.
 * <p>
 * If the device offers no usable keystore the value falls back to the old plain preference,
 * so the app keeps working.
 */
public final class SecretStore {

    private static final String PREFS = "mongoia";
    private static final String KEY_ALIAS = "mongoia_api_key";
    private static final String PREF_ENC = "api_key_enc";
    private static final String PREF_PLAIN = "api_key"; /* legacy / fallback */
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    private SecretStore() {}

    /* The key is read from the Keystore once and kept in memory for the rest of the process:
       the first read may generate the AES key (hundreds of ms), and every read after that is
       just a field - never a Keystore call on the main thread. */
    private static String cached;
    private static boolean loaded;

    /** Reads the key on a background thread so the first UI access finds it in memory. */
    public static void warmUp(Context ctx) {
        final Context app = ctx.getApplicationContext();
        Thread t = new Thread(() -> {
            try {
                getApiKey(app);
            } catch (Exception e) {
                android.util.Log.i("MongoIA", "api key warm-up failed: " + e);
            }
        }, "mongoia-api-key");
        t.setDaemon(true);
        t.start();
    }

    /** The stored API key, or "" when there is none. Migrates an old plain text value. */
    public static synchronized String getApiKey(Context ctx) {
        if (loaded) return cached;
        String key = readApiKey(ctx);
        cached = key;
        loaded = true;
        return key;
    }

    private static String readApiKey(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String enc = prefs.getString(PREF_ENC, "");
        if (enc != null && !enc.isEmpty()) {
            String plain = decrypt(enc);
            if (plain != null) return plain;
        }
        String legacy = prefs.getString(PREF_PLAIN, "");
        if (legacy == null || legacy.isEmpty()) return "";
        /* old version kept it in plain text: encrypt it now and drop the clear copy */
        String re = encrypt(legacy);
        if (re != null) {
            prefs.edit().putString(PREF_ENC, re).remove(PREF_PLAIN).apply();
        }
        return legacy;
    }

    /** Stores the key encrypted. An empty value clears it. */
    public static synchronized void putApiKey(Context ctx, String value) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (value == null || value.isEmpty()) {
            prefs.edit().remove(PREF_ENC).remove(PREF_PLAIN).apply();
            cached = "";
            loaded = true;
            return;
        }
        String enc = encrypt(value);
        if (enc != null) {
            prefs.edit().putString(PREF_ENC, enc).remove(PREF_PLAIN).apply();
        } else {
            /* no keystore on this device: keep the app usable */
            prefs.edit().putString(PREF_PLAIN, value).remove(PREF_ENC).apply();
        }
        cached = value;
        loaded = true;
    }

    private static SecretKey keystoreKey(boolean create) {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(KEY_ALIAS)) {
                java.security.Key k = ks.getKey(KEY_ALIAS, null);
                if (k instanceof SecretKey) return (SecretKey) k;
            }
            if (!create) return null;
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,
                    "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build());
            return kg.generateKey();
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "keystore not available: " + e);
            return null;
        }
    }

    private static String encrypt(String plain) {
        try {
            SecretKey key = keystoreKey(true);
            if (key == null) return null;
            Cipher c = Cipher.getInstance(TRANSFORMATION);
            c.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = c.getIV();
            byte[] data = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(iv.length);
            out.write(iv);
            out.write(data);
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "api key encrypt failed: " + e);
            return null;
        }
    }

    private static String decrypt(String stored) {
        try {
            SecretKey key = keystoreKey(false);
            if (key == null) return null;
            byte[] all = Base64.decode(stored, Base64.NO_WRAP);
            if (all.length < 2) return null;
            int ivLen = all[0] & 0xFF;
            if (ivLen <= 0 || all.length <= 1 + ivLen) return null;
            byte[] iv = Arrays.copyOfRange(all, 1, 1 + ivLen);
            byte[] data = Arrays.copyOfRange(all, 1 + ivLen, all.length);
            Cipher c = Cipher.getInstance(TRANSFORMATION);
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(c.doFinal(data), StandardCharsets.UTF_8);
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "api key decrypt failed: " + e);
            return null;
        }
    }
}
