package com.mongoia.app;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Every vector drawable used by the chat icons (file types of show_file, eyes of the task panel)
 * inflates and paints real pixels: a broken pathData would only fail at runtime.
 */
@RunWith(AndroidJUnit4.class)
public class FileIconsRenderTest {

    private Context ctx() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    private int ink(int resId, Integer tint) {
        Drawable d = ctx().getDrawable(resId);
        assertNotNull("no drawable for resource " + resId, d);
        d = d.mutate();
        if (tint != null) d.setTint(tint);
        int size = 48;
        d.setBounds(0, 0, size, size);
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        d.draw(new Canvas(bmp));
        int ink = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (Color.alpha(bmp.getPixel(x, y)) > 40) ink++;
            }
        }
        return ink;
    }

    @Test
    public void everyFileKindIconInflatesAndDraws() {
        for (FileTypes.Kind k : FileTypes.Kind.values()) {
            int ink = ink(FileTypes.iconOf(k), FileTypes.colorOf(k));
            assertTrue(k + " drew no pixels", ink > 50);
        }
    }

    @Test
    public void theTaskPanelEyesDraw() {
        assertTrue(ink(R.drawable.ic_eye_open, null) > 50);
        assertTrue(ink(R.drawable.ic_eye_closed, null) > 50);
    }

    @Test
    public void theStopSquareDraws() {
        assertTrue(ink(R.drawable.ic_stop, 0xFFEF5350) > 100);
    }
}
