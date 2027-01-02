package com.mongoia.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Draws a maths formula as a bitmap on the phone, without network: a subset of LaTeX with
 * \frac, \sqrt (and \sqrt[n]), super- and subscripts, Greek letters and common symbols,
 * function names, \text{...}, \left ... \right delimiters scaled to their content and the
 * matrix / pmatrix / bmatrix / vmatrix / Bmatrix environments. Unknown commands are drawn as
 * their name instead of failing, so the rest of the formula still shows.
 *
 * The parser produces a small tree of pure Java nodes (testable on the JVM); the painter turns
 * it into boxes measured and drawn with android.graphics (serif font, variables italic).
 */
public final class Formula {

    private Formula() {}

    /* ------------------------------ parsed tree ------------------------------ */

    abstract static class Node {}

    static final class Row extends Node {
        final List<Node> items = new ArrayList<>();
    }

    static final class Text extends Node {
        final String text;
        final boolean italic;

        Text(String text, boolean italic) {
            this.text = text;
            this.italic = italic;
        }
    }

    static final class Space extends Node {
        final float em;

        Space(float em) {
            this.em = em;
        }
    }

    static final class Frac extends Node {
        final Node num, den;

        Frac(Node num, Node den) {
            this.num = num;
            this.den = den;
        }
    }

    static final class Sqrt extends Node {
        final Node index, body;

        Sqrt(Node index, Node body) {
            this.index = index;
            this.body = body;
        }
    }

    static final class Scripts extends Node {
        final Node base, sup, sub;

        Scripts(Node base, Node sup, Node sub) {
            this.base = base;
            this.sup = sup;
            this.sub = sub;
        }
    }

    static final class Delim extends Node {
        final String left, right;
        final Node body;

        Delim(String left, String right, Node body) {
            this.left = left;
            this.right = right;
            this.body = body;
        }
    }

    static final class Matrix extends Node {
        final String left, right;
        final List<List<Node>> rows = new ArrayList<>();

        Matrix(String left, String right) {
            this.left = left;
            this.right = right;
        }
    }

    /* ------------------------------ tables ------------------------------ */

    private static final Map<String, String> SYMBOLS = new HashMap<>();
    private static final Set<String> FUNCTIONS = new HashSet<>();
    private static final Map<Character, String> BLACKBOARD = new HashMap<>();

    static {
        String[][] symbols = {
                {"alpha", "α"}, {"beta", "β"}, {"gamma", "γ"}, {"delta", "δ"},
                {"epsilon", "ε"}, {"varepsilon", "ε"}, {"zeta", "ζ"}, {"eta", "η"},
                {"theta", "θ"}, {"vartheta", "ϑ"}, {"iota", "ι"}, {"kappa", "κ"},
                {"lambda", "λ"}, {"mu", "μ"}, {"nu", "ν"}, {"xi", "ξ"}, {"pi", "π"},
                {"varpi", "ϖ"}, {"rho", "ρ"}, {"varrho", "ϱ"}, {"sigma", "σ"},
                {"varsigma", "ς"}, {"tau", "τ"}, {"upsilon", "υ"}, {"phi", "φ"},
                {"varphi", "ϕ"}, {"chi", "χ"}, {"psi", "ψ"}, {"omega", "ω"},
                {"Gamma", "Γ"}, {"Delta", "Δ"}, {"Theta", "Θ"}, {"Lambda", "Λ"},
                {"Xi", "Ξ"}, {"Pi", "Π"}, {"Sigma", "Σ"}, {"Upsilon", "Υ"},
                {"Phi", "Φ"}, {"Psi", "Ψ"}, {"Omega", "Ω"},
                {"times", "×"}, {"cdot", "⋅"}, {"div", "÷"}, {"pm", "±"}, {"mp", "∓"},
                {"le", "≤"}, {"leq", "≤"}, {"ge", "≥"}, {"geq", "≥"}, {"ne", "≠"},
                {"neq", "≠"}, {"approx", "≈"}, {"equiv", "≡"}, {"sim", "∼"},
                {"simeq", "≃"}, {"cong", "≅"}, {"propto", "∝"}, {"infty", "∞"},
                {"partial", "∂"}, {"nabla", "∇"}, {"sum", "∑"}, {"prod", "∏"},
                {"int", "∫"}, {"iint", "∬"}, {"iiint", "∭"}, {"oint", "∮"},
                {"to", "→"}, {"rightarrow", "→"}, {"leftarrow", "←"},
                {"leftrightarrow", "↔"}, {"Rightarrow", "⇒"}, {"Leftarrow", "⇐"},
                {"Leftrightarrow", "⇔"}, {"mapsto", "↦"}, {"implies", "⟹"},
                {"iff", "⟺"}, {"in", "∈"}, {"notin", "∉"}, {"ni", "∋"},
                {"subset", "⊂"}, {"subseteq", "⊆"}, {"supset", "⊃"},
                {"supseteq", "⊇"}, {"cup", "∪"}, {"cap", "∩"}, {"emptyset", "∅"},
                {"varnothing", "∅"}, {"forall", "∀"}, {"exists", "∃"}, {"neg", "¬"},
                {"lnot", "¬"}, {"land", "∧"}, {"wedge", "∧"}, {"lor", "∨"},
                {"vee", "∨"}, {"oplus", "⊕"}, {"otimes", "⊗"}, {"perp", "⊥"},
                {"parallel", "∥"}, {"angle", "∠"}, {"degree", "°"}, {"prime", "′"},
                {"ldots", "…"}, {"dots", "…"}, {"cdots", "⋯"}, {"vdots", "⋮"},
                {"ddots", "⋱"}, {"langle", "⟨"}, {"rangle", "⟩"}, {"vert", "|"},
                {"Vert", "‖"}, {"lfloor", "⌊"}, {"rfloor", "⌋"}, {"lceil", "⌈"},
                {"rceil", "⌉"}, {"lbrace", "{"}, {"rbrace", "}"}, {"hbar", "ℏ"},
                {"ell", "ℓ"}, {"Re", "ℜ"}, {"Im", "ℑ"}, {"aleph", "ℵ"},
        };
        for (String[] s : symbols) SYMBOLS.put(s[0], s[1]);

        String[] fns = {
                "sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos",
                "arctan", "sinh", "cosh", "tanh", "log", "ln", "lg", "exp", "lim",
                "max", "min", "sup", "inf", "det", "dim", "ker", "gcd", "deg",
                "mod", "bmod", "arg", "Pr",
        };
        for (String f : fns) FUNCTIONS.add(f);

        BLACKBOARD.put('R', "ℝ");
        BLACKBOARD.put('N', "ℕ");
        BLACKBOARD.put('Z', "ℤ");
        BLACKBOARD.put('Q', "ℚ");
        BLACKBOARD.put('C', "ℂ");
        BLACKBOARD.put('P', "ℙ");
        BLACKBOARD.put('H', "ℍ");
    }

    private static boolean isGreekLower(String s) {
        return s.length() == 1 && s.charAt(0) >= 0x3B1 && s.charAt(0) <= 0x3C9;
    }

    /* ------------------------------ parser ------------------------------ */

    /** Parses the LaTeX subset into its tree (throws IllegalArgumentException on bad input). */
    static Node parse(String latex) {
        return new Parser(latex == null ? "" : latex.trim()).parse();
    }

    private static final class Parser {
        private final String s;
        private int i;

        Parser(String s) {
            this.s = s;
        }

        Row parse() {
            Row row = parseSeq(false);
            skipSpace();
            if (i < s.length()) {
                throw new IllegalArgumentException("unexpected '" + s.charAt(i)
                        + "' at position " + (i + 1));
            }
            return row;
        }

        private void skipSpace() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private static boolean commandAt(String s, int at, String name) {
            if (!s.startsWith("\\" + name, at)) return false;
            int end = at + 1 + name.length();
            return end >= s.length() || !Character.isLetter(s.charAt(end));
        }

        private Row parseSeq(boolean untilRight) {
            Row row = new Row();
            while (true) {
                skipSpace();
                if (i >= s.length()) break;
                char c = s.charAt(i);
                if (c == '}') break;
                if (untilRight && commandAt(s, i, "right")) break;
                int before = i;
                Node atom = parseAtom();
                if (i == before) {
                    throw new IllegalArgumentException("unexpected '" + c
                            + "' at position " + (i + 1));
                }
                atom = parseScripts(atom);
                append(row, atom);
            }
            return row;
        }

        /* the tree has no empty rows nor empty spaces: they only add noise */
        private static void append(Row row, Node node) {
            if (node == null) return;
            if (node instanceof Row) {
                for (Node child : ((Row) node).items) append(row, child);
                return;
            }
            if (node instanceof Text && ((Text) node).text.isEmpty()) return;
            if (node instanceof Space && ((Space) node).em <= 0f) return;
            row.items.add(node);
        }

        private Node parseScripts(Node base) {
            Node sup = null, sub = null;
            while (true) {
                skipSpace();
                if (i >= s.length()) break;
                char c = s.charAt(i);
                if (c == '^') {
                    i++;
                    sup = parseArg();
                } else if (c == '_') {
                    i++;
                    sub = parseArg();
                } else if (c == '\'') {
                    i++;
                    Row p = new Row();
                    p.items.add(new Text("′", false));
                    sup = p;
                } else {
                    break;
                }
            }
            if (sup == null && sub == null) return base;
            return new Scripts(base, sup, sub);
        }

        private Node parseAtom() {
            char c = s.charAt(i);
            if (c == '{') {
                i++;
                Row r = parseSeq(false);
                skipSpace();
                if (i >= s.length() || s.charAt(i) != '}') {
                    throw new IllegalArgumentException("missing '}'");
                }
                i++;
                return r;
            }
            if (c == '\\') return parseCommand();
            if (c == '^' || c == '_') {
                i++;
                return new Text(String.valueOf(c), false);
            }
            i++;
            if (Character.isLetter(c)) return new Text(String.valueOf(c), true);
            if (c == '~') return new Space(0.33f);
            if (c == '&') return new Space(0.25f);
            if (c == '-') return new Text("−", false);
            if (c == '*') return new Text("∗", false);
            if (c == ' ') return new Space(0f);
            return new Text(String.valueOf(c), false);
        }

        private Node parseCommand() {
            i++;   /* the backslash */
            if (i >= s.length()) throw new IllegalArgumentException("dangling '\\'");
            char c = s.charAt(i);
            if (!Character.isLetter(c)) {
                i++;
                switch (c) {
                    case ',': return new Space(0.17f);
                    case ':': case ';': return new Space(0.22f);
                    case ' ': return new Space(0.33f);
                    case '!': return new Space(0f);
                    case '{': return new Text("{", false);
                    case '}': return new Text("}", false);
                    case '%': return new Text("%", false);
                    case '$': return new Text("$", false);
                    case '&': return new Text("&", false);
                    case '_': return new Text("_", false);
                    case '\\': return new Space(0f);
                    case '|': return new Text("‖", false);
                    default: return new Text(String.valueOf(c), false);
                }
            }
            int start = i;
            while (i < s.length() && Character.isLetter(s.charAt(i))) i++;
            return command(s.substring(start, i));
        }

        private Node command(String name) {
            switch (name) {
                case "frac": case "dfrac": case "tfrac":
                    return new Frac(parseArg(), parseArg());
                case "sqrt": {
                    Node index = null;
                    skipSpace();
                    if (i < s.length() && s.charAt(i) == '[') {
                        i++;
                        index = parseBracket();
                    }
                    return new Sqrt(index, parseArg());
                }
                case "text": case "textrm": case "mathrm": case "operatorname":
                case "textbf": case "mathbf":
                    return new Text(readRawGroup(), false);
                case "mathit":
                    return new Text(readRawGroup(), true);
                case "mathbb":
                    return new Text(blackboard(readRawGroup()), false);
                case "left": {
                    String l = readDelimiter();
                    Node body = parseSeq(true);
                    skipSpace();
                    if (!commandAt(s, i, "right")) {
                        throw new IllegalArgumentException("\\left without \\right");
                    }
                    i += "\\right".length();
                    String r = readDelimiter();
                    return new Delim(l, r, body);
                }
                case "right":
                    throw new IllegalArgumentException("\\right without \\left");
                case "begin":
                    return parseEnv(readRawGroup().trim());
                case "end":
                    throw new IllegalArgumentException("\\end without \\begin");
                case "quad": return new Space(1f);
                case "qquad": return new Space(2f);
                case "big": case "Big": case "bigg": case "Bigg":
                    return new Text(readDelimiter(), false);
                case "displaystyle": case "textstyle": case "limits": case "nolimits":
                    return new Space(0f);
                default:
                    break;
            }
            if (FUNCTIONS.contains(name)) return new Text(name, false);
            String sym = SYMBOLS.get(name);
            if (sym != null) return new Text(sym, isGreekLower(sym));
            /* unknown command: its name is drawn so the rest of the formula still shows */
            return new Text(name, false);
        }

        private Node parseArg() {
            skipSpace();
            if (i >= s.length()) throw new IllegalArgumentException("missing argument");
            char c = s.charAt(i);
            if (c == '{') {
                i++;
                Row r = parseSeq(false);
                skipSpace();
                if (i >= s.length() || s.charAt(i) != '}') {
                    throw new IllegalArgumentException("missing '}'");
                }
                i++;
                return r;
            }
            return parseAtom();
        }

        /* [ ... ] of \sqrt[n]{...}: raw text up to the matching bracket, then parsed */
        private Node parseBracket() {
            int start = i;
            int depth = 0;
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == '{') depth++;
                else if (c == '}') depth--;
                else if (c == ']' && depth == 0) break;
                i++;
            }
            if (i >= s.length()) throw new IllegalArgumentException("missing ']'");
            String inner = s.substring(start, i);
            i++;
            return Formula.parse(inner);
        }

        private String readRawGroup() {
            skipSpace();
            if (i >= s.length()) throw new IllegalArgumentException("missing argument");
            if (s.charAt(i) != '{') {
                i++;
                return String.valueOf(s.charAt(i - 1));
            }
            i++;
            int start = i;
            int depth = 1;
            while (i < s.length() && depth > 0) {
                char c = s.charAt(i);
                if (c == '\\' && i + 1 < s.length()) {
                    i += 2;
                    continue;
                }
                if (c == '{') depth++;
                else if (c == '}') depth--;
                i++;
            }
            if (depth != 0) throw new IllegalArgumentException("missing '}'");
            String raw = s.substring(start, i - 1);
            return raw.replace("\\{", "{").replace("\\}", "}").replace("\\%", "%")
                    .replace("\\_", "_").replace("\\&", "&").replace("\\$", "$");
        }

        private static String blackboard(String raw) {
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < raw.length(); k++) {
                char c = raw.charAt(k);
                String bb = BLACKBOARD.get(c);
                sb.append(bb != null ? bb : String.valueOf(c));
            }
            return sb.toString();
        }

        private String readDelimiter() {
            skipSpace();
            if (i >= s.length()) throw new IllegalArgumentException("missing delimiter");
            char c = s.charAt(i);
            if (c == '\\') {
                i++;
                if (i >= s.length()) throw new IllegalArgumentException("missing delimiter");
                char d = s.charAt(i);
                if (!Character.isLetter(d)) {
                    i++;
                    return d == '|' ? "‖" : String.valueOf(d);
                }
                int st = i;
                while (i < s.length() && Character.isLetter(s.charAt(i))) i++;
                switch (s.substring(st, i)) {
                    case "langle": return "⟨";
                    case "rangle": return "⟩";
                    case "lvert": case "rvert": case "vert": return "|";
                    case "lVert": case "rVert": case "Vert": return "‖";
                    case "lfloor": return "⌊";
                    case "rfloor": return "⌋";
                    case "lceil": return "⌈";
                    case "rceil": return "⌉";
                    case "lbrace": return "{";
                    case "rbrace": return "}";
                    default: return "";
                }
            }
            i++;
            return c == '.' ? "" : String.valueOf(c);
        }

        private Node parseEnv(String env) {
            String left = "", right = "";
            switch (env) {
                case "pmatrix": left = "("; right = ")"; break;
                case "bmatrix": left = "["; right = "]"; break;
                case "vmatrix": left = "|"; right = "|"; break;
                case "Bmatrix": left = "‖"; right = "‖"; break;
                case "Vmatrix": left = "‖"; right = "‖"; break;
                case "matrix": case "smallmatrix": break;
                default:
                    throw new IllegalArgumentException("unsupported environment: " + env);
            }
            String end = "\\end{" + env + "}";
            int e = s.indexOf(end, i);
            if (e < 0) throw new IllegalArgumentException("missing " + end);
            String body = s.substring(i, e);
            i = e + end.length();
            Matrix m = new Matrix(left, right);
            for (String rowText : splitTop(body, "\\\\")) {
                List<Node> cells = new ArrayList<>();
                for (String cell : splitTop(rowText, "&")) {
                    cells.add(Formula.parse(cell));
                }
                m.rows.add(cells);
            }
            return m;
        }

        /* splits at the separator when it is not inside braces */
        private static List<String> splitTop(String text, String sep) {
            List<String> out = new ArrayList<>();
            int depth = 0;
            int start = 0;
            for (int k = 0; k < text.length(); k++) {
                char c = text.charAt(k);
                if (c == '\\' && k + 1 < text.length() && text.charAt(k + 1) != '\\') {
                    k++;
                    continue;
                }
                if (c == '{') depth++;
                else if (c == '}') depth--;
                if (depth == 0 && text.startsWith(sep, k)) {
                    out.add(text.substring(start, k));
                    k += sep.length() - 1;
                    start = k + 1;
                }
            }
            out.add(text.substring(start));
            return out;
        }
    }

    /* ------------------------------ boxes ------------------------------ */

    private interface Box {
        float width();
        float ascent();
        float descent();
        void draw(Canvas canvas, float x, float baseline);
    }

    /**
     * Turns the tree into boxes and draws it. Sizes are in pixels of the bitmap.
     */
    private static final class Painter {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;
        private final Typeface upright = Typeface.create(Typeface.SERIF, Typeface.NORMAL);
        private final Typeface italic = Typeface.create(Typeface.SERIF, Typeface.ITALIC);

        Painter(int color) {
            this.color = color;
            ink.setColor(color);
            line.setColor(color);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
        }

        private Paint paint(float size, boolean ital) {
            Paint p = new Paint(ink);
            p.setTextSize(size);
            p.setTypeface(ital ? italic : upright);
            return p;
        }

        Box box(final Node n, final float size) {
            if (n instanceof Row) {
                final List<Box> boxes = new ArrayList<>();
                float x = 0f, asc = 0f, desc = 0f;
                final float[] xs = new float[((Row) n).items.size()];
                for (Node child : ((Row) n).items) {
                    Box b = box(child, size);
                    xs[boxes.size()] = x;
                    boxes.add(b);
                    x += b.width();
                    asc = Math.max(asc, b.ascent());
                    desc = Math.max(desc, b.descent());
                }
                final float w = x, a = asc, d = desc;
                return new Box() {
                    public float width() { return w; }
                    public float ascent() { return a; }
                    public float descent() { return d; }
                    public void draw(Canvas c, float cx, float base) {
                        for (int k = 0; k < boxes.size(); k++) {
                            boxes.get(k).draw(c, cx + xs[k], base);
                        }
                    }
                };
            }
            if (n instanceof Space) {
                final float w = Math.max(0f, ((Space) n).em * size);
                return new Box() {
                    public float width() { return w; }
                    public float ascent() { return 0f; }
                    public float descent() { return 0f; }
                    public void draw(Canvas c, float x, float base) {}
                };
            }
            if (n instanceof Text) return textBox((Text) n, size);
            if (n instanceof Frac) return fracBox((Frac) n, size);
            if (n instanceof Sqrt) return sqrtBox((Sqrt) n, size);
            if (n instanceof Scripts) return scriptsBox((Scripts) n, size);
            if (n instanceof Delim) {
                final Delim d = (Delim) n;
                final Box body = box(d.body, size);
                if (d.left.isEmpty() && d.right.isEmpty()) return body;
                final Box l = delimBox(d.left, size, body);
                final Box r = delimBox(d.right, size, body);
                final float la = Math.max(body.ascent(), l.ascent());
                final float rd = Math.max(body.descent(), Math.max(l.descent(), r.descent()));
                return new Box() {
                    public float width() { return l.width() + body.width() + r.width(); }
                    public float ascent() { return la; }
                    public float descent() { return rd; }
                    public void draw(Canvas c, float x, float base) {
                        l.draw(c, x, base);
                        body.draw(c, x + l.width(), base);
                        r.draw(c, x + l.width() + body.width(), base);
                    }
                };
            }
            if (n instanceof Matrix) return matrixBox((Matrix) n, size);
            return zeroBox();
        }

        private Box zeroBox() {
            return new Box() {
                public float width() { return 0f; }
                public float ascent() { return 0f; }
                public float descent() { return 0f; }
                public void draw(Canvas c, float x, float base) {}
            };
        }

        private Box textBox(final Text t, float size) {
            final Paint p = paint(size, t.italic);
            final String s = t.text;
            final float w = p.measureText(s);
            Paint.FontMetrics fm = p.getFontMetrics();
            final float asc = -fm.ascent;
            final float desc = fm.descent;
            return new Box() {
                public float width() { return w; }
                public float ascent() { return asc; }
                public float descent() { return desc; }
                public void draw(Canvas c, float x, float base) {
                    c.drawText(s, x, base, p);
                }
            };
        }

        private Box fracBox(Frac f, float size) {
            final Box num = box(f.num, size * 0.88f);
            final Box den = box(f.den, size * 0.88f);
            final float t = Math.max(1f, size * 0.055f);
            final float axis = size * 0.26f;
            final float gap = size * 0.14f;
            final float pad = size * 0.10f;
            final float w = Math.max(num.width(), den.width()) + 2 * pad;
            final float numBase = -axis - t / 2f - gap - num.descent();
            final float denBase = -axis + t / 2f + gap + den.ascent();
            final float asc = -numBase + num.ascent();
            final float desc = denBase + den.descent();
            return new Box() {
                public float width() { return w; }
                public float ascent() { return asc; }
                public float descent() { return desc; }
                public void draw(Canvas c, float x, float base) {
                    c.drawRect(x, base - axis - t / 2f, x + w, base - axis + t / 2f, ink);
                    num.draw(c, x + (w - num.width()) / 2f, base + numBase);
                    den.draw(c, x + (w - den.width()) / 2f, base + denBase);
                }
            };
        }

        private Box sqrtBox(Sqrt q, float size) {
            final Box body = box(q.body, size);
            final Box index = q.index == null ? null : box(q.index, size * 0.6f);
            final float t = Math.max(1f, size * 0.055f);
            final float pad = size * 0.06f;
            final float lead = size * 0.50f;
            final float total = lead + body.width() + pad;
            final float topY = -(body.ascent() + t);
            final float bottomY = body.descent();
            final float hookY = bottomY * 0.35f;
            final float w = Math.max(total, index == null ? 0 : index.width() + size * 0.15f);
            final float idxBase = topY - size * 0.10f - (index == null ? 0 : index.descent());
            final float asc = index == null ? -topY
                    : Math.max(-topY, -(idxBase - index.ascent()));
            final float desc = Math.max(bottomY, t);
            final Path path = new Path();
            path.moveTo(size * 0.03f, hookY * 0.55f);
            path.lineTo(size * 0.14f, hookY * 0.30f);
            path.lineTo(size * 0.29f, bottomY);
            path.lineTo(lead, topY);
            path.lineTo(total, topY);
            final Path p = path;
            return new Box() {
                public float width() { return w; }
                public float ascent() { return asc; }
                public float descent() { return desc; }
                public void draw(Canvas c, float x, float base) {
                    c.save();
                    c.translate(x, base);
                    line.setStrokeWidth(t);
                    c.drawPath(p, line);
                    c.restore();
                    if (index != null) index.draw(c, x + size * 0.02f, base + idxBase);
                    body.draw(c, x + lead, base);
                }
            };
        }

        private Box scriptsBox(Scripts sc, float size) {
            final Box baseBox = box(sc.base, size);
            final Box sup = sc.sup == null ? null : box(sc.sup, size * 0.68f);
            final Box sub = sc.sub == null ? null : box(sc.sub, size * 0.68f);
            final float gap = size * 0.05f;
            final float supRise = Math.max(size * 0.42f, baseBox.ascent() * 0.55f);
            final float subDrop = Math.max(size * 0.22f, baseBox.descent() * 0.80f);
            final float scriptW = Math.max(sup == null ? 0f : sup.width(),
                    sub == null ? 0f : sub.width());
            final float w = baseBox.width() + gap + scriptW;
            final float asc = Math.max(baseBox.ascent(), sup == null ? 0f : supRise + sup.ascent());
            final float desc = Math.max(baseBox.descent(), sub == null ? 0f : subDrop + sub.descent());
            return new Box() {
                public float width() { return w; }
                public float ascent() { return asc; }
                public float descent() { return desc; }
                public void draw(Canvas c, float x, float base) {
                    baseBox.draw(c, x, base);
                    float sx = x + baseBox.width() + gap;
                    if (sup != null) sup.draw(c, sx, base - supRise);
                    if (sub != null) sub.draw(c, sx, base + subDrop);
                }
            };
        }

        /* a delimiter glyph scaled vertically to the height of its content */
        private Box delimBox(final String glyph, float size, Box body) {
            if (glyph == null || glyph.isEmpty()) return zeroBox();
            final Paint p = paint(size, false);
            final float w = Math.max(size * 0.28f, p.measureText(glyph));
            Paint.FontMetrics fm = p.getFontMetrics();
            final float natAsc = -fm.ascent;
            final float natDesc = fm.descent;
            final float natH = natAsc + natDesc;
            final float needed = body.ascent() + body.descent() + size * 0.12f;
            final float scaleY = needed > natH ? needed / natH : 1f;
            /* centred on the maths axis (a bit above the baseline), as TeX does */
            final float drawBase = -0.25f * size + ((natAsc - natDesc) / 2f) * scaleY;
            final float top = drawBase - natAsc * scaleY;
            final float bottom = drawBase + natDesc * scaleY;
            final float asc = Math.max(body.ascent(), -top);
            final float desc = Math.max(body.descent(), bottom);
            return new Box() {
                public float width() { return w; }
                public float ascent() { return asc; }
                public float descent() { return desc; }
                public void draw(Canvas c, float x, float base) {
                    c.save();
                    c.translate(x + (w - p.measureText(glyph)) / 2f, base + drawBase);
                    c.scale(1f, scaleY);
                    c.drawText(glyph, 0f, 0f, p);
                    c.restore();
                }
            };
        }

        private Box matrixBox(Matrix m, float size) {
            int rowsN = m.rows.size();
            int cols = 0;
            for (List<Node> row : m.rows) cols = Math.max(cols, row.size());
            if (rowsN == 0 || cols == 0) return zeroBox();

            final Box[][] cells = new Box[rowsN][cols];
            final float colW[] = new float[cols];
            final float rowAsc[] = new float[rowsN];
            final float rowDesc[] = new float[rowsN];
            for (int r = 0; r < rowsN; r++) {
                List<Node> row = m.rows.get(r);
                for (int c = 0; c < cols; c++) {
                    Box b = c < row.size() ? box(row.get(c), size) : zeroBox();
                    cells[r][c] = b;
                    colW[c] = Math.max(colW[c], b.width());
                    rowAsc[r] = Math.max(rowAsc[r], b.ascent());
                    rowDesc[r] = Math.max(rowDesc[r], b.descent());
                }
            }
            final float colGap = size * 0.55f;
            final float rowGap = size * 0.35f;
            float gridW = 0f;
            for (int c = 0; c < cols; c++) gridW += colW[c] + (c > 0 ? colGap : 0f);
            float gridH = 0f;
            for (int r = 0; r < rowsN; r++) {
                gridH += rowAsc[r] + rowDesc[r] + (r > 0 ? rowGap : 0f);
            }
            final float gridWf = gridW, gridHf = gridH;
            final int rowsCount = rowsN, colsCount = cols;
            final float axis = size * 0.26f;
            final float gridAsc = gridHf / 2f + axis;
            final float gridDesc = gridHf / 2f - axis;
            Box grid = new Box() {
                public float width() { return gridWf; }
                public float ascent() { return gridAsc; }
                public float descent() { return gridDesc; }
                public void draw(Canvas canvas, float x, float base) {
                    float top = base - gridAsc;
                    for (int r = 0; r < rowsCount; r++) {
                        float rowBase = top + rowAsc[r];
                        float cx = x;
                        for (int c = 0; c < colsCount; c++) {
                            Box b = cells[r][c];
                            b.draw(canvas, cx + (colW[c] - b.width()) / 2f, rowBase);
                            cx += colW[c] + colGap;
                        }
                        top += rowAsc[r] + rowDesc[r] + rowGap;
                    }
                }
            };
            if (m.left.isEmpty() && m.right.isEmpty()) return grid;
            final Box l = delimBox(m.left, size, grid);
            final Box r = delimBox(m.right, size, grid);
            final float asc = Math.max(grid.ascent(), Math.max(l.ascent(), r.ascent()));
            final float desc = Math.max(grid.descent(), Math.max(l.descent(), r.descent()));
            return new Box() {
                public float width() { return l.width() + grid.width() + r.width(); }
                public float ascent() { return asc; }
                public float descent() { return desc; }
                public void draw(Canvas c, float x, float base) {
                    l.draw(c, x, base);
                    grid.draw(c, x + l.width(), base);
                    r.draw(c, x + l.width() + grid.width(), base);
                }
            };
        }

        Box measure(Node root, float size) {
            return box(root, size);
        }
    }

    /* ------------------------------ render ------------------------------ */

    /**
     * Renders the formula to a transparent bitmap. The text size is reduced until the drawing
     * fits in maxWidthPx x maxHeightPx; throws IllegalArgumentException when it cannot.
     */
    public static Bitmap render(String latex, float textSizePx, float maxWidthPx,
                                float maxHeightPx, int color) {
        if (latex == null || latex.trim().isEmpty()) {
            throw new IllegalArgumentException("the formula is empty");
        }
        Node root = parse(latex);
        Painter painter = new Painter(color);
        float size = textSizePx > 0f ? textSizePx : 42f;
        for (int attempt = 0; attempt < 16; attempt++) {
            Box b = painter.measure(root, size);
            float pad = Math.max(2f, size * 0.18f);
            float w = b.width() + 2 * pad;
            float h = b.ascent() + b.descent() + 2 * pad;
            boolean fits = w <= maxWidthPx && h <= maxHeightPx;
            if (fits) {
                int bw = Math.max(1, (int) Math.ceil(w));
                int bh = Math.max(1, (int) Math.ceil(h));
                Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                b.draw(c, pad, pad + b.ascent());
                return bmp;
            }
            if (size <= 9f) break;
            float scale = Math.min(maxWidthPx / w, maxHeightPx / h);
            size = Math.max(9f, size * scale * 0.97f);
        }
        throw new IllegalArgumentException("the formula is too big to draw");
    }
}
