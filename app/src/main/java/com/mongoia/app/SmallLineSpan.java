package com.mongoia.app;

import android.graphics.Paint;
import android.text.TextPaint;
import android.text.style.LineHeightSpan;

/**
 * The chat log prints the tool-call lines and the "prompt in use" lines at 55 % of the chat text
 * size (RelativeSizeSpan). Their line box is still measured with the leading of the font (top and
 * bottom outside the ascender and the descender) plus the line spacing of the TextView, so a
 * one-line entry of that small text took most of a full line and left a lot of empty space above
 * and below. This trims that box: the ascender and the descender of the small text stay inside
 * (nothing is cut), and part of the line spacing is given back so two of those lines fit where
 * one full line goes.
 */
public class SmallLineSpan implements LineHeightSpan.WithDensity {

    private final int trim;

    /**
     * @param trim pixels taken from the top of the box; keep it below the line spacing of the view
     *             so the ascenders do not touch the line above
     */
    public SmallLineSpan(int trim) {
        this.trim = Math.max(0, trim);
    }

    @Override
    public void chooseHeight(CharSequence text, int start, int end, int spanstartv, int lineHeight,
            Paint.FontMetricsInt fm) {
        chooseHeight(text, start, end, spanstartv, lineHeight, fm, null);
    }

    @Override
    public void chooseHeight(CharSequence text, int start, int end, int spanstartv, int lineHeight,
            Paint.FontMetricsInt fm, TextPaint paint) {
        if (fm == null) return;
        /* the bottom cannot go inside the descender (the layout clamps it), so the trim comes off
           the top: the small text rises into the line spacing left by the line above */
        fm.top = fm.ascent + trim;
        fm.bottom = fm.descent;
    }
}
