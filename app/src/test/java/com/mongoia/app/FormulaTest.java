package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

/** The LaTeX subset of Formula: the tree produced by the parser (the drawing is tested on a device). */
public class FormulaTest {

    private static Formula.Row row(String latex) {
        return (Formula.Row) Formula.parse(latex);
    }

    private static Formula.Text text(Formula.Node n) {
        return (Formula.Text) n;
    }

    /* a script argument without braces is a bare atom; with braces it is a Row */
    private static Formula.Text firstText(Formula.Node n) {
        if (n instanceof Formula.Row) return text(((Formula.Row) n).items.get(0));
        return text(n);
    }

    @Test
    public void lettersAreItalicAndOperatorsUpright() {
        Formula.Row r = row("a-b");
        assertEquals(3, r.items.size());
        assertTrue(text(r.items.get(0)).italic);
        assertEquals("a", text(r.items.get(0)).text);
        assertEquals("−", text(r.items.get(1)).text);
        assertFalse(text(r.items.get(1)).italic);
        assertEquals("b", text(r.items.get(2)).text);
    }

    @Test
    public void superscriptsAndSubscripts() {
        Formula.Row r = row("x^2");
        assertEquals(1, r.items.size());
        assertTrue(r.items.get(0) instanceof Formula.Scripts);
        Formula.Scripts s = (Formula.Scripts) r.items.get(0);
        assertEquals("x", text(s.base).text);
        assertEquals("2", firstText(s.sup).text);
        assertNull(s.sub);

        Formula.Scripts both = (Formula.Scripts) row("x_1^2").items.get(0);
        assertNotNull(both.sup);
        assertNotNull(both.sub);
        assertEquals("1", firstText(both.sub).text);

        Formula.Scripts greek = (Formula.Scripts) row("\\alpha_1").items.get(0);
        assertTrue(text(greek.base).italic);
    }

    @Test
    public void primeIsASuperscript() {
        Formula.Scripts s = (Formula.Scripts) row("f'").items.get(0);
        assertEquals("′", firstText(s.sup).text);
    }

    @Test
    public void fractionsNest() {
        Formula.Row r = row("\\frac{a}{b}");
        assertEquals(1, r.items.size());
        Formula.Frac f = (Formula.Frac) r.items.get(0);
        assertEquals("a", text(((Formula.Row) f.num).items.get(0)).text);
        assertEquals("b", text(((Formula.Row) f.den).items.get(0)).text);

        Formula.Frac outer = (Formula.Frac) row("\\frac{\\frac{1}{2}}{3}").items.get(0);
        assertEquals(1, ((Formula.Row) outer.num).items.size());
        assertTrue(((Formula.Row) outer.num).items.get(0) instanceof Formula.Frac);
    }

    @Test
    public void squareRootsWithAndWithoutIndex() {
        Formula.Sqrt q = (Formula.Sqrt) row("\\sqrt{x}").items.get(0);
        assertNull(q.index);
        assertEquals("x", text(((Formula.Row) q.body).items.get(0)).text);

        Formula.Sqrt n = (Formula.Sqrt) row("\\sqrt[3]{x}").items.get(0);
        assertNotNull(n.index);
        assertEquals("3", text(((Formula.Row) n.index).items.get(0)).text);
    }

    @Test
    public void greekSymbolsAndFunctions() {
        Formula.Row r = row("\\alpha + \\beta");
        assertEquals(3, r.items.size());
        assertEquals("α", text(r.items.get(0)).text);
        assertEquals("β", text(r.items.get(2)).text);

        Formula.Row fn = row("\\sin x");
        assertEquals(2, fn.items.size());
        assertEquals("sin", text(fn.items.get(0)).text);
        assertFalse("function names are upright", text(fn.items.get(0)).italic);
        assertEquals("x", text(fn.items.get(1)).text);
    }

    @Test
    public void leftRightDelimitersWrapTheirContent() {
        Formula.Row r = row("\\left(\\frac{1}{2}\\right)");
        assertEquals(1, r.items.size());
        Formula.Delim d = (Formula.Delim) r.items.get(0);
        assertEquals("(", d.left);
        assertEquals(")", d.right);
        Formula.Row body = (Formula.Row) d.body;
        assertTrue(body.items.get(0) instanceof Formula.Frac);
    }

    @Test
    public void matricesAndEnvironments() {
        Formula.Row r = row("\\begin{pmatrix} a & b \\\\ c & d \\end{pmatrix}");
        assertEquals(1, r.items.size());
        Formula.Matrix m = (Formula.Matrix) r.items.get(0);
        assertEquals("(", m.left);
        assertEquals(")", m.right);
        assertEquals(2, m.rows.size());
        assertEquals(2, m.rows.get(0).size());
        assertEquals(2, m.rows.get(1).size());
        assertEquals("a", text(((Formula.Row) m.rows.get(0).get(0)).items.get(0)).text);
        assertEquals("d", text(((Formula.Row) m.rows.get(1).get(1)).items.get(0)).text);
    }

    @Test
    public void textAndBlackboardAreUpright() {
        Formula.Row t = row("\\text{hola}");
        assertEquals(1, t.items.size());
        assertEquals("hola", text(t.items.get(0)).text);
        assertFalse(text(t.items.get(0)).italic);
        assertEquals("ℝ", text(row("\\mathbb{R}").items.get(0)).text);
    }

    @Test
    public void unknownCommandsDegradeToTheirName() {
        Formula.Row r = row("\\foo");
        assertEquals(1, r.items.size());
        assertEquals("foo", text(r.items.get(0)).text);
        assertFalse(text(r.items.get(0)).italic);
    }

    @Test
    public void unbalancedInputThrows() {
        try {
            Formula.parse("\\frac{a}{b");
            fail("missing '}' must throw");
        } catch (IllegalArgumentException expected) {
        }
        try {
            Formula.parse("{a");
            fail("missing '}' must throw");
        } catch (IllegalArgumentException expected) {
        }
        try {
            Formula.parse("\\left( a");
            fail("\\left without \\right must throw");
        } catch (IllegalArgumentException expected) {
        }
        try {
            Formula.parse("\\begin{foo} a \\end{foo}");
            fail("unknown environment must throw");
        } catch (IllegalArgumentException expected) {
        }
    }
}
