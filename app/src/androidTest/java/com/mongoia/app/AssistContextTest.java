package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.Set;

/**
 * The screen context of an assistant invocation obeys the protected-apps list: the screen of a
 * protected app (and of an app that cannot be identified) is never kept, screenshot included.
 */
@RunWith(AndroidJUnit4.class)
public class AssistContextTest {

    private Context ctx;
    private boolean savedProtectAll;
    private Set<String> savedAllowed;
    private Set<String> savedProtected;

    @Before
    public void setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences p = ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE);
        savedProtectAll = p.getBoolean("protect_all", true);
        savedAllowed = p.getStringSet("allowed_apps", null);
        savedProtected = p.getStringSet("protected_apps", null);
        ProtectedApps.setAll(ctx, true);
        AssistContext.reset();
    }

    @After
    public void tearDown() {
        AssistContext.reset();
        SharedPreferences.Editor e = ctx.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                .edit().putBoolean("protect_all", savedProtectAll);
        if (savedAllowed == null) e.remove("allowed_apps"); else e.putStringSet("allowed_apps", savedAllowed);
        if (savedProtected == null) e.remove("protected_apps"); else e.putStringSet("protected_apps", savedProtected);
        e.commit();
    }

    @Test
    public void anUnknownScreenIsTreatedAsProtectedAndNotStored() {
        assertNull(AssistContext.packageOf(null));
        AssistContext.store(ctx, null, null);
        assertEquals("", AssistContext.takeDescription());
    }

    @Test
    public void theScreenshotOfAProtectedScreenIsDropped() {
        File shot = new File(ctx.getCacheDir(), "assist_screenshot.png");
        AssistContext.store(ctx, null, null);
        Bitmap bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
        try {
            AssistContext.storeScreenshot(ctx, bmp);
            assertFalse("the screenshot of a protected app must not be saved", shot.exists());
            assertEquals("", AssistContext.takeDescription());
        } finally {
            bmp.recycle();
            shot.delete();
        }
    }

    @Test
    public void aStaleScreenshotIsDeletedWhenTheScreenIsProtected() throws Exception {
        File shot = new File(ctx.getCacheDir(), "assist_screenshot.png");
        try (java.io.FileOutputStream os = new java.io.FileOutputStream(shot)) {
            os.write(new byte[]{1, 2, 3});
        }
        AssistContext.store(ctx, null, null);
        assertFalse("a screenshot left by an earlier invocation is removed", shot.exists());
    }
}
