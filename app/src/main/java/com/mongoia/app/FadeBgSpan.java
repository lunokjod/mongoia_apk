package com.mongoia.app;

/* background colour of a span (inline code, fenced code blocks): it fades with its text line,
   otherwise the letters turn transparent but the grey box stays at full opacity */
final class FadeBgSpan extends android.text.style.BackgroundColorSpan {
    private final int base;
    private float alpha = 1f;

    FadeBgSpan(int color) {
        super(color);
        base = color;
    }

    void setAlpha(float value) {
        alpha = Math.max(0f, Math.min(1f, value));
    }

    int color() {
        int a = Math.round((base >>> 24) * alpha);
        return (base & 0x00FFFFFF) | (a << 24);
    }

    @Override
    public void updateDrawState(android.text.TextPaint ds) {
        ds.bgColor = color();
    }
}
