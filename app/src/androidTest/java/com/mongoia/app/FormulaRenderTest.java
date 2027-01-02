package com.mongoia.app;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Formula.render draws real pixels on the device (the parser is tested on the JVM). */
@RunWith(AndroidJUnit4.class)
public class FormulaRenderTest {

    private static int inkPixels(Bitmap bmp) {
        int ink = 0;
        for (int y = 0; y < bmp.getHeight(); y += 2) {
            for (int x = 0; x < bmp.getWidth(); x += 2) {
                if (Color.alpha(bmp.getPixel(x, y)) > 40) ink++;
            }
        }
        return ink;
    }

    @Test
    public void drawsTheQuadraticFormula() {
        Bitmap bmp = Formula.render("\\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}",
                64f, 1200f, 800f, 0xFFEAF2FF);
        assertNotNull(bmp);
        assertTrue("width " + bmp.getWidth(), bmp.getWidth() > 60);
        assertTrue("height " + bmp.getHeight(), bmp.getHeight() > 30);
        assertTrue("expected ink pixels", inkPixels(bmp) > 100);
    }

    @Test
    public void shrinksToFitTheMaximumSize() {
        Bitmap bmp = Formula.render(
                "a_1 + a_2 + \\frac{x^{2} + \\sqrt{y^{3}}}{z} + \\sum_{i=1}^{n} i^2",
                80f, 300f, 200f, 0xFFEAF2FF);
        assertTrue("width " + bmp.getWidth(), bmp.getWidth() <= 300);
        assertTrue("height " + bmp.getHeight(), bmp.getHeight() <= 200);
        assertTrue(inkPixels(bmp) > 50);
    }

    @Test
    public void drawsMatricesAndDelimiters() {
        Bitmap bmp = Formula.render(
                "\\left( \\begin{pmatrix} 1 & 0 \\\\ 0 & 1 \\end{pmatrix} \\right)",
                48f, 800f, 800f, 0xFFEAF2FF);
        assertTrue("width " + bmp.getWidth(), bmp.getWidth() > 40);
        assertTrue("height " + bmp.getHeight(), bmp.getHeight() > 30);
        assertTrue(inkPixels(bmp) > 80);
    }

    @Test
    public void rejectsEmptyOrBrokenFormulas() {
        try {
            Formula.render("   ", 40f, 400f, 400f, 0xFFEAF2FF);
            fail("an empty formula must throw");
        } catch (IllegalArgumentException expected) {
        }
        try {
            Formula.render("\\frac{a}{b", 40f, 400f, 400f, 0xFFEAF2FF);
            fail("an unbalanced formula must throw");
        } catch (IllegalArgumentException expected) {
        }
    }
}
