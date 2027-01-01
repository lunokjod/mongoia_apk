package com.mongoia.app;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;
import android.text.style.URLSpan;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal Markdown for the view (bold, italics, code, headings, lists, quotes,
 * links, strikethrough) and conversion to plain text for the speech synthesizer.
 */
public final class Markdown {

    private static final int COL_ACCENT = Color.parseColor("#7FB3FF");
    private static final int COL_DIM = Color.parseColor("#888888");
    private static final int COL_CODE_FG = Color.parseColor("#D8E6FF");
    private static final int COL_CODE_BG = Color.parseColor("#2A2A2A");

    private static final float[] HEADING_SCALES = {1.45f, 1.32f, 1.2f, 1.12f, 1.06f, 1.02f};

    private static final Pattern HR = Pattern.compile("^([-*_])(?:\\s*\\1){2,}$");
    private static final Pattern BULLET = Pattern.compile("^([-*+])\\s+(.*)$");
    private static final Pattern ORDERED = Pattern.compile("^(\\d+)[.)]\\s+(.*)$");

    private Markdown() {}

    /* ------------------------------ Render vista ------------------------------ */

    public static CharSequence render(String md) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        if (md == null || md.isEmpty()) return out;
        String[] lines = md.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        boolean inCode = false;
        StringBuilder code = new StringBuilder();
        for (int li = 0; li < lines.length; li++) {
            String line = lines[li];
            String trimmed = line.trim();

            if (trimmed.startsWith("```")) {
                if (inCode) {
                    appendCodeBlock(out, code.toString());
                    code.setLength(0);
                    inCode = false;
                } else {
                    inCode = true;
                    code.setLength(0);
                }
                continue;
            }
            if (inCode) {
                if (code.length() > 0) code.append('\n');
                code.append(line);
                continue;
            }

            int h = headingLevel(trimmed);
            if (h > 0) {
                String content = trimmed.substring(h + 1).trim();
                int start = out.length();
                renderInline(out, content);
                int end = out.length();
                if (end > start) {
                    out.setSpan(new RelativeSizeSpan(HEADING_SCALES[h - 1]), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new ForegroundColorSpan(COL_ACCENT), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            } else if (HR.matcher(trimmed).matches()) {
                int start = out.length();
                out.append("────────────");
                out.setSpan(new ForegroundColorSpan(COL_DIM), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (trimmed.startsWith(">")) {
                String content = trimmed.substring(1).trim();
                int start = out.length();
                out.append("│ ");
                out.setSpan(new ForegroundColorSpan(COL_DIM), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                renderInline(out, content);
            } else {
                Matcher b = BULLET.matcher(trimmed);
                Matcher o = ORDERED.matcher(trimmed);
                if (b.matches()) {
                    int start = out.length();
                    out.append("  • ");
                    out.setSpan(new ForegroundColorSpan(COL_ACCENT), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    renderInline(out, b.group(2));
                } else if (o.matches()) {
                    int start = out.length();
                    out.append("  ");
                    out.setSpan(new ForegroundColorSpan(COL_DIM), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    int numStart = out.length();
                    out.append(o.group(1)).append(". ");
                    out.setSpan(new StyleSpan(Typeface.BOLD), numStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new ForegroundColorSpan(COL_ACCENT), numStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    renderInline(out, o.group(2));
                } else {
                    renderInline(out, line);
                }
            }
            if (li < lines.length - 1) out.append('\n');
        }
        if (inCode && code.length() > 0) appendCodeBlock(out, code.toString());
        return out;
    }

    private static int headingLevel(String trimmed) {
        int n = 0;
        while (n < trimmed.length() && n < 6 && trimmed.charAt(n) == '#') n++;
        if (n > 0 && n < trimmed.length() && trimmed.charAt(n) == ' ') return n;
        return 0;
    }

    private static void appendCodeBlock(SpannableStringBuilder out, String code) {
        int start = out.length();
        out.append(code);
        int end = out.length();
        if (end > start) {
            out.setSpan(new TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.setSpan(new ForegroundColorSpan(COL_CODE_FG), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.setSpan(new BackgroundColorSpan(COL_CODE_BG), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    /* ------------------------------ Render inline ------------------------------ */

    private static void renderInline(SpannableStringBuilder out, String text) {
        StringBuilder plain = new StringBuilder();
        int i = 0, n = text.length();
        while (i < n) {
            char c = text.charAt(i);

            if (c == '\\' && i + 1 < n) {
                plain.append(text.charAt(i + 1));
                i += 2;
                continue;
            }

            if (c == '`') {
                int close = text.indexOf('`', i + 1);
                if (close > i) {
                    flush(out, plain);
                    appendCodeSpan(out, text.substring(i + 1, close));
                    i = close + 1;
                    continue;
                }
            }

            if (c == '[' || (c == '!' && i + 1 < n && text.charAt(i + 1) == '[')) {
                boolean image = (c == '!');
                int lb = image ? i + 1 : i;
                int rb = text.indexOf(']', lb + 1);
                if (rb > 0 && rb + 1 < n && text.charAt(rb + 1) == '(') {
                    int rp = text.indexOf(')', rb + 2);
                    if (rp > 0) {
                        flush(out, plain);
                        String label = text.substring(lb + 1, rb).trim();
                        String url = text.substring(rb + 2, rp).trim();
                        int start = out.length();
                        SpannableStringBuilder inner = new SpannableStringBuilder();
                        renderInline(inner, label.isEmpty() ? url : label);
                        out.append(inner);
                        int end = out.length();
                        if (end > start) {
                            out.setSpan(new ForegroundColorSpan(COL_ACCENT), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                            out.setSpan(new UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                            if (!image && !url.isEmpty()) {
                                out.setSpan(new URLSpan(url), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                            }
                        }
                        i = rp + 1;
                        continue;
                    }
                }
            }

            if (text.startsWith("***", i) || text.startsWith("___", i)) {
                String delim = text.substring(i, i + 3);
                int close = text.indexOf(delim, i + 3);
                if (close > i + 2 && delimitersOk(text, i, close + 3)) {
                    flush(out, plain);
                    appendStyled(out, text.substring(i + 3, close), new StyleSpan(Typeface.BOLD_ITALIC));
                    i = close + 3;
                    continue;
                }
            }

            if (text.startsWith("**", i) || text.startsWith("__", i)) {
                String delim = text.substring(i, i + 2);
                int close = text.indexOf(delim, i + 2);
                if (close > i + 1 && delimitersOk(text, i, close + 2)) {
                    flush(out, plain);
                    appendStyled(out, text.substring(i + 2, close), new StyleSpan(Typeface.BOLD));
                    i = close + 2;
                    continue;
                }
            }

            if (text.startsWith("~~", i)) {
                int close = text.indexOf("~~", i + 2);
                if (close > i + 1) {
                    flush(out, plain);
                    appendStyled(out, text.substring(i + 2, close), new StrikethroughSpan());
                    i = close + 2;
                    continue;
                }
            }

            if (c == '*' || c == '_') {
                int close = text.indexOf(c, i + 1);
                if (close > i + 1
                        && !Character.isWhitespace(text.charAt(i + 1))
                        && delimitersOk(text, i, close + 1)) {
                    flush(out, plain);
                    appendStyled(out, text.substring(i + 1, close), new StyleSpan(Typeface.ITALIC));
                    i = close + 1;
                    continue;
                }
            }

            plain.append(c);
            i++;
        }
        flush(out, plain);
    }

    private static boolean delimitersOk(String text, int open, int closeEnd) {
        if (text.charAt(open) != '_') return true;
        if (open > 0 && isWordChar(text.charAt(open - 1))) return false;
        return closeEnd >= text.length() || !isWordChar(text.charAt(closeEnd));
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c);
    }

    private static void flush(SpannableStringBuilder out, StringBuilder plain) {
        if (plain.length() > 0) {
            out.append(plain);
            plain.setLength(0);
        }
    }

    private static void appendStyled(SpannableStringBuilder out, String innerText, Object span) {
        int start = out.length();
        SpannableStringBuilder inner = new SpannableStringBuilder();
        renderInline(inner, innerText);
        out.append(inner);
        int end = out.length();
        if (end > start) out.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static void appendCodeSpan(SpannableStringBuilder out, String code) {
        int start = out.length();
        out.append(code);
        int end = out.length();
        if (end > start) {
            out.setSpan(new TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.setSpan(new ForegroundColorSpan(COL_CODE_FG), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.setSpan(new BackgroundColorSpan(COL_CODE_BG), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    /* ------------------------------ Text pla (TTS) ------------------------------ */

    public static String toPlainText(String md) {
        if (md == null) return "";
        String s = md.replace("\r\n", "\n").replace('\r', '\n');
        s = s.replaceAll("(?m)^\\s*```.*$", "");
        s = s.replaceAll("!?\\[([^\\]]*)\\]\\([^)]*\\)", "$1");
        s = s.replaceAll("(?m)^\\s{0,3}#{1,6}\\s+", "");
        s = s.replaceAll("(?m)^\\s*>\\s?", "");
        s = s.replaceAll("(?m)^\\s*([-*_])(?:\\s*\\1){2,}\\s*$", "");
        s = s.replaceAll("(?m)^\\s*[-*+]\\s+", "");
        s = s.replaceAll("\\*{3}([^*\\n]+?)\\*{3}", "$1");
        s = s.replaceAll("\\*{2}([^*\\n]+?)\\*{2}", "$1");
        s = s.replaceAll("\\*([^*\\n]+?)\\*", "$1");
        s = s.replaceAll("(?<!\\w)_{3}([^_\\n]+?)_{3}(?!\\w)", "$1");
        s = s.replaceAll("(?<!\\w)_{2}([^_\\n]+?)_{2}(?!\\w)", "$1");
        s = s.replaceAll("(?<!\\w)_([^_\\n]+?)_(?!\\w)", "$1");
        s = s.replaceAll("~~([^~\\n]+?)~~", "$1");
        s = s.replaceAll("`([^`]*)`", "$1");
        s = s.replaceAll("<[^>]+>", "");
        /* stray markers left behind (e.g. when the text is split by sentences) */
        s = s.replace("**", "").replace("__", "").replace("~~", "").replace("`", "");
        s = s.replaceAll("[ \\t]+", " ");
        s = s.replaceAll("(?m)^ +", "");
        s = s.replaceAll("\\n{2,}", "\n");
        return s.trim();
    }
}
