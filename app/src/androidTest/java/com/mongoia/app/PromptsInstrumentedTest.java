package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Build;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The layered prompt read from assets/prompt (main.md, android.md, apps/&lt;pkg&gt;.md). */
@RunWith(AndroidJUnit4.class)
public class PromptsInstrumentedTest {

    private Context ctx;

    @Before
    public void setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Prompts.clearCache();
    }

    @Test
    public void mainLayerComesFromTheAssets() {
        String withTools = Prompts.main(ctx, true);
        assertTrue(withTools, withTools.contains("search_tool"));
        String chatOnly = Prompts.main(ctx, false);
        assertTrue(chatOnly, chatOnly.contains("No tools are available"));
        assertFalse(chatOnly, chatOnly.contains("search_tool"));
        assertTrue(chatOnly, chatOnly.contains("You are a helpful assistant"));
    }

    @Test
    public void androidLayerNamesTheVersionOfThisDevice() {
        String layer = Prompts.androidLayer(ctx);
        assertTrue(layer, layer.contains("Android " + Build.VERSION.RELEASE));
        assertTrue(layer, layer.contains("API level " + Build.VERSION.SDK_INT));
        assertFalse("placeholders left: " + layer, layer.contains("{{"));
    }

    @Test
    public void appLayerIsFoundByItsPackageName() {
        String layer = Prompts.appLayer(ctx, "org.telegram.messenger");
        assertTrue(layer, layer.contains("Telegram"));
        assertTrue(layer, layer.contains("paper-plane"));
        assertFalse("placeholders left: " + layer, layer.contains("{{"));
        String gmail = Prompts.appLayer(ctx, "com.google.android.gm");
        assertTrue(gmail, gmail.contains("Gmail"));
        assertTrue(gmail, gmail.contains("Compose email"));
        assertFalse("placeholders left: " + gmail, gmail.contains("{{"));
        /* an app with no file in prompt/apps has no app layer */
        assertEquals("", Prompts.appLayer(ctx, "com.example.there.is.no.such.app"));
    }

    @Test
    public void systemPromptJoinsEveryLayer() {
        String sys = DeepSeekClient.systemPrompt(ctx, true, "org.telegram.messenger");
        assertTrue(sys, sys.contains("search_tool"));
        assertTrue(sys, sys.contains("Android " + Build.VERSION.RELEASE));
        assertTrue(sys, sys.contains("paper-plane"));
        assertTrue(sys, sys.contains("Your name is"));
        assertTrue(sys, sys.contains("LANGUAGE:"));
        /* without an app package the system prompt is still complete */
        String plain = DeepSeekClient.systemPrompt(ctx, true, null);
        assertTrue(plain, plain.contains("search_tool"));
        assertFalse(plain, plain.contains("paper-plane"));
    }
}
