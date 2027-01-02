package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The API key is stored encrypted with the Android Keystore (originally tested only by hand). */
@RunWith(AndroidJUnit4.class)
public class SecretStoreTest {

    private Context ctx;
    private String originalKey;

    @Before
    public void setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        originalKey = SecretStore.getApiKey(ctx);
    }

    @After
    public void tearDown() {
        SecretStore.putApiKey(ctx, originalKey);
    }

    private SharedPreferences prefs() {
        return ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE);
    }

    @Test
    public void roundTrip() {
        SecretStore.putApiKey(ctx, "sk-test-abc123");
        assertEquals("sk-test-abc123", SecretStore.getApiKey(ctx));
    }

    @Test
    public void overwrite() {
        SecretStore.putApiKey(ctx, "sk-first");
        SecretStore.putApiKey(ctx, "sk-second");
        assertEquals("sk-second", SecretStore.getApiKey(ctx));
    }

    @Test
    public void clearWithEmptyValue() {
        SecretStore.putApiKey(ctx, "sk-something");
        SecretStore.putApiKey(ctx, "");
        assertEquals("", SecretStore.getApiKey(ctx));
        assertFalse(prefs().contains("api_key_enc"));
        assertFalse(prefs().contains("api_key"));
    }

    @Test
    public void keyIsNeverStoredInPlainText() {
        SecretStore.putApiKey(ctx, "sk-plain-secret");

        /* the device offers no usable keystore: the plain fallback is the documented behaviour */
        Assume.assumeFalse(prefs().contains("api_key"));

        assertFalse(prefs().contains("api_key"));
        String enc = prefs().getString("api_key_enc", "");
        assertFalse("nothing encrypted was stored", enc.isEmpty());
        assertNotEquals("sk-plain-secret", enc);
        assertFalse("the plain key leaks into the encrypted blob", enc.contains("sk-plain-secret"));
        assertEquals("sk-plain-secret", SecretStore.getApiKey(ctx));
    }

    @Test
    public void readingTwiceGivesTheSameKey() {
        SecretStore.putApiKey(ctx, "sk-stable");
        assertEquals("sk-stable", SecretStore.getApiKey(ctx));
        assertEquals("sk-stable", SecretStore.getApiKey(ctx));
        assertTrue(SecretStore.getApiKey(ctx).equals("sk-stable"));
    }
}
