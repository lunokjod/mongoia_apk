package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Paint;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.RelativeSizeSpan;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/** The chat log prints the tool-call and prompt lines at 55 % and trims their line box. */
@RunWith(AndroidJUnit4.class)
public class SmallLineSpanTest {

    /** metrics of the chat text (20 sp): a full line box has leading above and below the glyphs */
    private static Paint.FontMetricsInt leading() {
        Paint.FontMetricsInt fm = new Paint.FontMetricsInt();
        fm.ascent = -24;
        fm.top = -30;
        fm.descent = 7;
        fm.bottom = 12;
        return fm;
    }

    /* the chat log's line spacing is dp(4), 11 px on the phone this was tuned on */
    private static final int TRIM = 9;

    @Test
    public void theBoxIsTrimmedAndTheGlyphsAreNot() {
        Paint.FontMetricsInt fm = leading();
        new SmallLineSpan(TRIM).chooseHeight("", 0, 0, 0, 0, fm);
        /* the glyphs of the small run are drawn inside ascent..descent: never trimmed */
        assertEquals(-24, fm.ascent);
        assertEquals(7, fm.descent);
        /* the trim comes off the top of the box; the bottom stays at the descender */
        assertEquals(-24 + TRIM, fm.top);
        assertEquals(7, fm.bottom);
        assertEquals((7 + 24) - TRIM, fm.bottom - fm.top);
    }

    private static int lineHeight(CharSequence text, boolean small) {
        SpannableStringBuilder sb = new SpannableStringBuilder(text);
        if (small) {
            sb.setSpan(new RelativeSizeSpan(0.55f), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new SmallLineSpan(TRIM), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextPaint paint = new TextPaint();
        paint.setTextSize(55f);
        StaticLayout layout = StaticLayout.Builder.obtain(sb, 0, sb.length(), paint, 1000)
                .setLineSpacing(11f, 1f)
                .setIncludePad(true)
                .build();
        return layout.getLineBottom(0) - layout.getLineTop(0);
    }

    @Test
    public void twoSmallLinesFitInTheHeightOfOneFullLine() {
        int small = lineHeight("Mirant què sap fer\n", true);
        int full = lineHeight("Resposta normal\n", false);
        assertTrue("two small lines do not fit in a full line: " + small + " vs " + full,
                small * 2 <= full + 2);
    }
}
