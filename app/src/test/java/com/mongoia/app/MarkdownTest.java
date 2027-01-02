package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The Markdown -> plain text conversion used for the TTS (and for what the model gets back). */
public class MarkdownTest {

    @Test
    public void nullAndEmpty() {
        assertEquals("", Markdown.toPlainText(null));
        assertEquals("", Markdown.toPlainText(""));
        assertEquals("", Markdown.toPlainText("   \n\n  "));
    }

    @Test
    public void plainTextIsUntouched() {
        assertEquals("Hola, què tal?", Markdown.toPlainText("Hola, què tal?"));
        assertEquals("Una frase amb accent: àéíòú.",
                Markdown.toPlainText("Una frase amb accent: àéíòú."));
    }

    @Test
    public void boldIsRemoved() {
        assertEquals("negreta", Markdown.toPlainText("**negreta**"));
        assertEquals("a i b", Markdown.toPlainText("**a** i **b**"));
        assertEquals("negreta", Markdown.toPlainText("__negreta__"));
    }

    @Test
    public void italicsIsRemoved() {
        assertEquals("cursiva", Markdown.toPlainText("*cursiva*"));
        assertEquals("cursiva", Markdown.toPlainText("_cursiva_"));
        assertEquals("a i b", Markdown.toPlainText("a *i* b"));
    }

    @Test
    public void boldItalicAndStrike() {
        assertEquals("tot", Markdown.toPlainText("***tot***"));
        assertEquals("fora", Markdown.toPlainText("~~fora~~"));
    }

    @Test
    public void underscoresInsideWordsAreKept() {
        assertEquals("snake_case_name", Markdown.toPlainText("snake_case_name"));
    }

    @Test
    public void inlineCode() {
        assertEquals("ls -la", Markdown.toPlainText("`ls -la`"));
        assertEquals("Fes ls -la ara", Markdown.toPlainText("Fes `ls -la` ara"));
    }

    @Test
    public void codeFences() {
        assertEquals("codi", Markdown.toPlainText("```java\ncodi\n```"));
        assertEquals("línia 1\nlínia 2",
                Markdown.toPlainText("```\nlínia 1\nlínia 2\n```"));
    }

    @Test
    public void headings() {
        assertEquals("Títol", Markdown.toPlainText("# Títol"));
        assertEquals("Subtítol", Markdown.toPlainText("## Subtítol"));
        assertEquals("Petit", Markdown.toPlainText("###### Petit"));
        assertEquals("a\nb", Markdown.toPlainText("# a\n### b"));
    }

    @Test
    public void bulletLists() {
        assertEquals("Un\nDos", Markdown.toPlainText("- Un\n- Dos"));
        assertEquals("Un\nDos", Markdown.toPlainText("* Un\n* Dos"));
        assertEquals("Un", Markdown.toPlainText("+ Un"));
    }

    @Test
    public void orderedListMarkersAreRemoved() {
        assertEquals("Primer\nSegon", Markdown.toPlainText("1. Primer\n2. Segon"));
        assertEquals("u\ndos", Markdown.toPlainText("1) u\n2) dos"));
        assertEquals("deu", Markdown.toPlainText("10. deu"));
    }

    @Test
    public void spacesBeforeListsAreRemoved() {
        assertEquals("Un\nDos", Markdown.toPlainText("  - Un\n    - Dos"));
    }

    @Test
    public void blockquotes() {
        assertEquals("cita", Markdown.toPlainText("> cita"));
        assertEquals("cita\nmés", Markdown.toPlainText("> cita\n> més"));
    }

    @Test
    public void horizontalRules() {
        assertEquals("a\nb", Markdown.toPlainText("a\n---\nb"));
        assertEquals("a", Markdown.toPlainText("a\n***\n"));
    }

    @Test
    public void linksAndImages() {
        assertEquals("text", Markdown.toPlainText("[text](https://example.com)"));
        assertEquals("Veu la pàgina",
                Markdown.toPlainText("Veu la [pàgina](https://example.com/a?b=1)"));
        assertEquals("alt", Markdown.toPlainText("![alt](https://example.com/x.png)"));
        assertEquals("", Markdown.toPlainText("![](https://example.com/x.png)"));
    }

    @Test
    public void htmlTagsAreRemoved() {
        assertEquals("negreta", Markdown.toPlainText("<b>negreta</b>"));
        assertEquals("a b", Markdown.toPlainText("<span>a</span> <i>b</i>"));
    }

    @Test
    public void whitespaceIsCollapsed() {
        assertEquals("a b", Markdown.toPlainText("a     b"));
        assertEquals("a\nb", Markdown.toPlainText("a\n\n\n\nb"));
        assertEquals("a", Markdown.toPlainText("   a   "));
    }

    @Test
    public void crlfIsNormalised() {
        assertEquals("a\nb", Markdown.toPlainText("a\r\nb"));
        assertEquals("a\nb", Markdown.toPlainText("a\rb"));
    }

    @Test
    public void strayMarkersAreRemoved() {
        assertEquals("hola", Markdown.toPlainText("**hola"));
        assertEquals("hola", Markdown.toPlainText("hola**"));
        assertEquals("hola", Markdown.toPlainText("hola`"));
        assertEquals("hola", Markdown.toPlainText("hola~~"));
    }

    @Test
    public void aWholeAnswer() {
        String md = "# Resum\n\n"
                + "Això és **important** i també *útil*. Mira [aquí](https://example.com).\n\n"
                + "- primer punt\n"
                + "- segon punt amb `codi`\n\n"
                + "1. un\n"
                + "2. dos\n\n"
                + "> una cita\n\n"
                + "---\n\n"
                + "Fi.";
        String plain = Markdown.toPlainText(md);
        assertTrue(plain.startsWith("Resum"));
        assertTrue(plain.contains("Això és important i també útil."));
        assertTrue(plain.contains("Mira aquí."));
        assertTrue(plain.contains("primer punt"));
        assertTrue(plain.contains("segon punt amb codi"));
        assertTrue(plain.contains("una cita"));
        assertTrue(plain.endsWith("Fi."));
        assertFalse(plain.contains("*"));
        assertFalse(plain.contains("#"));
        assertFalse(plain.contains("`"));
        assertFalse(plain.contains("~~"));
        assertFalse(plain.contains("]("));
        assertFalse(plain.contains("\n\n"));
    }

    /* the background box of the code (FadeBgSpan) is drawn with its own alpha so it fades
       together with the text line; the colour comes from pure arithmetic */
    @Test
    public void fadeBgSpanScalesItsAlpha() {
        FadeBgSpan bg = new FadeBgSpan(0xFF2A2A2A);
        assertEquals(0xFF2A2A2A, bg.color());
        bg.setAlpha(0.5f);
        assertEquals(0x802A2A2A, bg.color());
        bg.setAlpha(0f);
        assertEquals(0x002A2A2A, bg.color());
        bg.setAlpha(1f);
        assertEquals(0xFF2A2A2A, bg.color());
        bg.setAlpha(-1f);
        assertEquals(0x002A2A2A, bg.color());
        bg.setAlpha(5f);
        assertEquals(0xFF2A2A2A, bg.color());
    }
}
