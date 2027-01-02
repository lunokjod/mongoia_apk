package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Typeface;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.URLSpan;
import android.text.style.UnderlineSpan;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/** The Markdown spans the chat log shows (the view side of the renderer). */
@RunWith(AndroidJUnit4.class)
public class MarkdownRenderTest {

    private static Spanned render(String md) {
        return (Spanned) Markdown.render(md);
    }

    @Test
    public void nullAndEmptyRenderNothing() {
        assertEquals("", render(null).toString());
        assertEquals("", render("").toString());
        assertEquals(0, ((Spanned) Markdown.render("")).getSpans(0, 0, Object.class).length);
    }

    @Test
    public void plainTextHasNoSpans() {
        Spanned s = render("Hola, què tal?");
        assertEquals("Hola, què tal?", s.toString());
        assertEquals(0, s.getSpans(0, s.length(), StyleSpan.class).length);
    }

    @Test
    public void bold() {
        Spanned s = render("**negreta**");
        assertEquals("negreta", s.toString());
        StyleSpan[] spans = s.getSpans(0, s.length(), StyleSpan.class);
        assertEquals(1, spans.length);
        assertEquals(Typeface.BOLD, spans[0].getStyle());
    }

    @Test
    public void italic() {
        Spanned s = render("*cursiva*");
        assertEquals("cursiva", s.toString());
        StyleSpan[] spans = s.getSpans(0, s.length(), StyleSpan.class);
        assertEquals(1, spans.length);
        assertEquals(Typeface.ITALIC, spans[0].getStyle());
    }

    @Test
    public void boldItalic() {
        Spanned s = render("***tot***");
        assertEquals("tot", s.toString());
        StyleSpan[] spans = s.getSpans(0, s.length(), StyleSpan.class);
        assertEquals(1, spans.length);
        assertEquals(Typeface.BOLD_ITALIC, spans[0].getStyle());
    }

    @Test
    public void strikethrough() {
        Spanned s = render("~~fora~~");
        assertEquals("fora", s.toString());
        assertEquals(1, s.getSpans(0, s.length(), StrikethroughSpan.class).length);
    }

    @Test
    public void inlineCodeIsMonospaceWithBackground() {
        Spanned s = render("`ls -la`");
        assertEquals("ls -la", s.toString());
        TypefaceSpan[] mono = s.getSpans(0, s.length(), TypefaceSpan.class);
        assertEquals(1, mono.length);
        assertEquals(1, s.getSpans(0, s.length(), BackgroundColorSpan.class).length);
        assertTrue(s.getSpans(0, s.length(), ForegroundColorSpan.class).length >= 1);
    }

    @Test
    public void codeBlockIsMonospace() {
        Spanned s = render("```\nlinia 1\nlinia 2\n```");
        assertTrue(s.toString().contains("linia 1"));
        assertTrue(s.toString().contains("linia 2"));
        assertEquals(1, s.getSpans(0, s.length(), TypefaceSpan.class).length);
        assertEquals(1, s.getSpans(0, s.length(), BackgroundColorSpan.class).length);
    }

    /* the fade near the waveform changes the opacity of the whole line: the background box of
       the code has to follow it, otherwise the letters vanish and the grey box stays */
    @Test
    public void codeBackgroundFadesWithItsLine() {
        Spanned s = render("`ls -la`");
        FadeBgSpan[] bg = s.getSpans(0, s.length(), FadeBgSpan.class);
        assertEquals(1, bg.length);
        int base = bg[0].getBackgroundColor();
        assertEquals(0xFF, base >>> 24);
        assertEquals(base, bg[0].color());
        bg[0].setAlpha(0.5f);
        assertEquals(0x80, bg[0].color() >>> 24);
        assertEquals(base & 0x00FFFFFF, bg[0].color() & 0x00FFFFFF);
        bg[0].setAlpha(1f);
        assertEquals(base, bg[0].color());
    }

    @Test
    public void headingIsBiggerAndBold() {
        Spanned s = render("# Títol");
        assertEquals("Títol", s.toString());
        assertEquals(1, s.getSpans(0, s.length(), RelativeSizeSpan.class).length);
        StyleSpan[] spans = s.getSpans(0, s.length(), StyleSpan.class);
        assertEquals(1, spans.length);
        assertEquals(Typeface.BOLD, spans[0].getStyle());
    }

    @Test
    public void bulletsGetADot() {
        Spanned s = render("- un\n- dos");
        assertTrue(s.toString().contains("•"));
        assertTrue(s.toString().contains("un"));
        assertTrue(s.toString().contains("dos"));
    }

    @Test
    public void orderedListKeepsTheNumber() {
        Spanned s = render("1. primer\n2. segon");
        assertTrue(s.toString().contains("1. "));
        assertTrue(s.toString().contains("2. "));
        assertTrue(s.toString().contains("primer"));
        assertTrue(s.toString().contains("segon"));
    }

    @Test
    public void blockquoteGetsABar() {
        Spanned s = render("> cita");
        assertTrue(s.toString().startsWith("│ "));
        assertTrue(s.toString().contains("cita"));
    }

    @Test
    public void horizontalRuleIsDrawn() {
        Spanned s = render("---");
        assertTrue(s.toString().contains("────"));
    }

    @Test
    public void linksKeepTheirUrl() {
        Spanned s = render("[text](https://example.com)");
        assertEquals("text", s.toString());
        URLSpan[] urls = s.getSpans(0, s.length(), URLSpan.class);
        assertEquals(1, urls.length);
        assertEquals("https://example.com", urls[0].getURL());
        assertTrue(s.getSpans(0, s.length(), UnderlineSpan.class).length >= 1);
    }

    @Test
    public void imagesHaveNoUrlSpan() {
        Spanned s = render("![alt](https://example.com/x.png)");
        assertEquals("alt", s.toString());
        assertEquals(0, s.getSpans(0, s.length(), URLSpan.class).length);
    }

    @Test
    public void newlinesBetweenLinesAreKept() {
        Spanned s = render("a\nb");
        assertEquals("a\nb", s.toString());
    }

    @Test
    public void aWholeAnswerHasTextAndSpans() {
        Spanned s = render("# Resum\n\nAixò és **important**.\n\n- punt\n\n[trobador](https://example.com)");
        String t = s.toString();
        assertTrue(t.contains("Resum"));
        assertTrue(t.contains("Això és important."));
        assertTrue(t.contains("•"));
        assertNotNull(s.getSpans(0, s.length(), RelativeSizeSpan.class));
        assertTrue(s.getSpans(0, s.length(), StyleSpan.class).length >= 1);
        assertEquals(1, s.getSpans(0, s.length(), URLSpan.class).length);
    }
}
