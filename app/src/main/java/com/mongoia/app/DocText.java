package com.mongoia.app;

import android.content.Context;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.SAXParserFactory;

/**
 * The text of a document file. DOCX, ODT and EPUB are ZIP files with XML inside: they are read
 * here with java.util.zip and the platform SAX parser, no library at all. PDF goes through
 * pdfbox-android (text only; the BouncyCastle jars it asks for are excluded in build.gradle
 * because they are only needed for certificate-encrypted PDFs).
 */
final class DocText {

    private DocText() {}

    /** The extensions this class reads, in the order the error message lists them. */
    static final String[] EXTENSIONS = {".pdf", ".docx", ".odt", ".epub"};

    /** A document that cannot be read, with a message meant for the model. */
    static final class DocError extends Exception {
        DocError(String message) {
            super(message);
        }
    }

    static boolean accepts(String name) {
        return !kind(name, null).isEmpty();
    }

    /** "pdf", "docx", "odt" or "epub"; the name first, the magic bytes (PDF, ZIP) after. */
    static String kind(String name, byte[] data) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        for (String ext : EXTENSIONS) {
            if (n.endsWith(ext)) return ext.substring(1);
        }
        if (data != null && data.length > 4 && data[0] == '%' && data[1] == 'P'
                && data[2] == 'D' && data[3] == 'F') return "pdf";
        return "";
    }

    /**
     * The whole text of the document, with a blank line between paragraphs and a tab between the
     * cells of a table. Throws {@link DocError} with a message the user can be told.
     */
    static String text(Context ctx, byte[] data, String name, String password) throws DocError {
        String kind = kind(name, data);
        if (kind.isEmpty()) {
            throw new DocError(name + " is not a PDF, DOCX, ODT or EPUB file");
        }
        try {
            switch (kind) {
                case "pdf":
                    return pdf(ctx, data, password);
                case "docx":
                    return docx(data);
                case "odt":
                    return odt(data);
                default:
                    return epub(data);
            }
        } catch (DocError e) {
            throw e;
        } catch (Throwable t) {
            String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            throw new DocError(name + " could not be read: " + msg);
        }
    }

    /* ------------------------------- PDF ------------------------------- */

    private static String pdf(Context ctx, byte[] data, String password) throws Exception {
        if (ctx != null) {
            try {
                com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(ctx.getApplicationContext());
            } catch (Throwable ignored) {
                /* no assets (unit tests): the ZIP formats still work, the PDF reader stops here */
            }
        }
        try (com.tom_roush.pdfbox.pdmodel.PDDocument doc = password == null
                ? com.tom_roush.pdfbox.pdmodel.PDDocument.load(data)
                : com.tom_roush.pdfbox.pdmodel.PDDocument.load(data, password)) {
            com.tom_roush.pdfbox.text.PDFTextStripper stripper =
                    new com.tom_roush.pdfbox.text.PDFTextStripper();
            stripper.setSortByPosition(true);
            return tidy(stripper.getText(doc));
        } catch (com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException e) {
            throw new DocError(password == null
                    ? "the PDF is password protected: ask the user for the password and pass it in 'password'"
                    : "the password of the PDF is not right");
        }
    }

    /* ------------------------------ DOCX ------------------------------ */

    private static String docx(byte[] zip) throws Exception {
        byte[] xml = entry(zip, "word/document.xml");
        if (xml == null) throw new DocError("word/document.xml is missing: not a .docx file?");
        final StringBuilder sb = new StringBuilder();
        parseXml(xml, new DefaultHandler() {
            @Override
            public void startElement(String uri, String local, String qName, Attributes a) {
                String tag = tag(local, qName);
                if ("br".equals(tag)) sb.append('\n');
                else if ("tab".equals(tag)) sb.append('\t');
            }

            @Override
            public void characters(char[] ch, int start, int length) {
                sb.append(ch, start, length);
            }

            @Override
            public void endElement(String uri, String local, String qName) {
                switch (tag(local, qName)) {
                    case "p":
                        sb.append('\n');
                        break;
                    case "tc":
                        endCell(sb);
                        break;
                    case "tr":
                        endRow(sb);
                        break;
                    default:
                        break;
                }
            }
        });
        return tidy(sb);
    }

    /* ------------------------------- ODT ------------------------------- */

    private static String odt(byte[] zip) throws Exception {
        byte[] xml = entry(zip, "content.xml");
        if (xml == null) throw new DocError("content.xml is missing: not a .odt file?");
        final StringBuilder sb = new StringBuilder();
        parseXml(xml, new DefaultHandler() {
            @Override
            public void startElement(String uri, String local, String qName, Attributes a) {
                String tag = tag(local, qName);
                if ("s".equals(tag)) {
                    /* <text:s text:c="3"/>: three spaces (one when there is no c) */
                    int n = 1;
                    for (int i = 0; i < a.getLength(); i++) {
                        if ("c".equals(tag(a.getLocalName(i), a.getQName(i)))) {
                            try {
                                n = Integer.parseInt(a.getValue(i).trim());
                            } catch (NumberFormatException ignored) {}
                        }
                    }
                    appendSpaces(sb, Math.max(1, Math.min(200, n)));
                } else if ("tab".equals(tag)) {
                    sb.append('\t');
                } else if ("line-break".equals(tag)) {
                    sb.append('\n');
                }
            }

            @Override
            public void characters(char[] ch, int start, int length) {
                sb.append(ch, start, length);
            }

            @Override
            public void endElement(String uri, String local, String qName) {
                switch (tag(local, qName)) {
                    case "p":
                    case "h":
                        sb.append('\n');
                        break;
                    case "table-cell":
                        endCell(sb);
                        break;
                    case "table-row":
                        endRow(sb);
                        break;
                    default:
                        break;
                }
            }
        });
        return tidy(sb);
    }

    /* ------------------------------ EPUB ------------------------------ */

    private static String epub(byte[] zip) throws Exception {
        String opfPath = null;
        byte[] container = entry(zip, "META-INF/container.xml");
        if (container != null) opfPath = firstAttribute(container, "rootfile", "full-path");
        List<String> chapters = new ArrayList<>();
        if (opfPath != null) {
            byte[] opf = entry(zip, opfPath);
            if (opf != null) chapters.addAll(spineHrefs(opf, opfPath));
        }
        if (chapters.isEmpty()) {
            /* no usable package document: every (x)html file of the archive, in name order */
            for (String name : names(zip)) {
                String n = name.toLowerCase(Locale.ROOT);
                if (n.endsWith(".xhtml") || n.endsWith(".html") || n.endsWith(".htm")) {
                    chapters.add(name);
                }
            }
        }
        StringBuilder out = new StringBuilder();
        for (String href : chapters) {
            byte[] doc = entry(zip, href);
            if (doc == null) continue;
            String text = htmlText(doc);
            if (text.isEmpty()) continue;
            if (out.length() > 0) out.append("\n\n");
            out.append(text);
        }
        return tidy(out);
    }

    /* the chapters in reading order: <spine><itemref idref="…"> resolved through <manifest> */
    private static List<String> spineHrefs(byte[] opf, String opfPath) throws Exception {
        final Map<String, String> hrefs = new HashMap<>();
        final List<String> spine = new ArrayList<>();
        parseXml(opf, new DefaultHandler() {
            @Override
            public void startElement(String uri, String local, String qName, Attributes a) {
                String tag = tag(local, qName);
                if ("item".equals(tag)) {
                    String id = attr(a, "id");
                    String href = attr(a, "href");
                    if (id != null && href != null) hrefs.put(id, href);
                } else if ("itemref".equals(tag)) {
                    String idref = attr(a, "idref");
                    if (idref != null) spine.add(idref);
                }
            }
        });
        int slash = opfPath.lastIndexOf('/');
        String dir = slash < 0 ? "" : opfPath.substring(0, slash + 1);
        List<String> out = new ArrayList<>();
        for (String id : spine) {
            String href = hrefs.get(id);
            if (href == null) continue;
            out.add(resolve(dir, href));
        }
        return out;
    }

    /* dir + href with the '..' segments collapsed: the ZIP names have no '..' in them */
    private static String resolve(String dir, String href) {
        String path = href.startsWith("/") ? href.substring(1) : dir + href;
        int q = path.indexOf('?');
        if (q > 0) path = path.substring(0, q);
        int h = path.indexOf('#');
        if (h > 0) path = path.substring(0, h);
        List<String> parts = new ArrayList<>();
        for (String seg : path.split("/")) {
            if (seg.isEmpty() || seg.equals(".")) continue;
            if (seg.equals("..")) {
                if (!parts.isEmpty()) parts.remove(parts.size() - 1);
            } else {
                parts.add(seg);
            }
        }
        return String.join("/", parts);
    }

    /* the text of an (x)html document: no head, no script, no style, a line per block */
    private static String htmlText(byte[] doc) throws Exception {
        final StringBuilder sb = new StringBuilder();
        parseXml(doc, new DefaultHandler() {
            int skip;

            @Override
            public void startElement(String uri, String local, String qName, Attributes a) {
                String tag = tag(local, qName);
                if ("head".equals(tag) || "script".equals(tag) || "style".equals(tag)) {
                    skip++;
                } else if (skip == 0 && "br".equals(tag)) {
                    sb.append('\n');
                }
            }

            @Override
            public void endElement(String uri, String local, String qName) {
                String tag = tag(local, qName);
                if ("head".equals(tag) || "script".equals(tag) || "style".equals(tag)) {
                    if (skip > 0) skip--;
                    return;
                }
                if (skip == 0) {
                    if ("td".equals(tag) || "th".equals(tag)) sb.append('\t');
                    else if (isBlock(tag)) sb.append('\n');
                }
            }

            @Override
            public void characters(char[] ch, int start, int length) {
                if (skip == 0) sb.append(ch, start, length);
            }
        });
        return tidy(sb);
    }

    /* the paragraph of a cell already added its newline: it becomes the tab between the cells */
    private static void endCell(StringBuilder sb) {
        if (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\n') {
            sb.setLength(sb.length() - 1);
        }
        sb.append('\t');
    }

    /* the last tab of a row is not a cell: the row ends in a newline */
    private static void endRow(StringBuilder sb) {
        if (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\t') {
            sb.setLength(sb.length() - 1);
        }
        sb.append('\n');
    }

    private static boolean isBlock(String tag) {
        switch (tag) {
            case "p":
            case "div":
            case "li":
            case "tr":
            case "h1":
            case "h2":
            case "h3":
            case "h4":
            case "h5":
            case "h6":
            case "blockquote":
            case "pre":
            case "section":
            case "article":
            case "figcaption":
            case "dt":
            case "dd":
                return true;
            default:
                return false;
        }
    }

    /* ------------------------------ XML/ZIP ------------------------------ */

    private static void parseXml(byte[] xml, DefaultHandler handler) throws Exception {
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignored) {
            /* Android's parser has no such feature: no external entity is ever resolved */
        }
        javax.xml.parsers.SAXParser parser = factory.newSAXParser();
        InputSource in = new InputSource(new ByteArrayInputStream(xml));
        in.setEncoding("UTF-8");
        parser.parse(in, handler);
    }

    /* the tag without its prefix: Android's SAX gives localName, the JVM one may only give qName */
    private static String tag(String local, String qName) {
        if (local != null && !local.isEmpty()) return local;
        if (qName == null) return "";
        int colon = qName.indexOf(':');
        return colon < 0 ? qName : qName.substring(colon + 1);
    }

    private static String firstAttribute(byte[] xml, String element, String attribute) throws Exception {
        final String[] found = {null};
        parseXml(xml, new DefaultHandler() {
            @Override
            public void startElement(String uri, String local, String qName, Attributes a) {
                if (found[0] == null && element.equals(tag(local, qName))) {
                    found[0] = attr(a, attribute);
                }
            }
        });
        return found[0];
    }

    private static String attr(Attributes a, String name) {
        for (int i = 0; i < a.getLength(); i++) {
            if (name.equals(tag(a.getLocalName(i), a.getQName(i)))) return a.getValue(i);
        }
        return null;
    }

    private static byte[] entry(byte[] zip, String wanted) throws IOException {
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (!e.getName().equals(wanted)) continue;
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = zin.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                    if (bos.size() > 32 * 1024 * 1024) {
                        throw new IOException(wanted + " is too big to read");
                    }
                }
                return bos.toByteArray();
            }
        }
        return null;
    }

    private static List<String> names(byte[] zip) throws IOException {
        List<String> out = new ArrayList<>();
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) out.add(e.getName());
        }
        return out;
    }

    private static void appendSpaces(StringBuilder sb, int n) {
        for (int i = 0; i < n; i++) sb.append(' ');
    }

    /* the text of a document is tidy before it is shown: no trailing blanks, one blank line
       between paragraphs, no runs of empty lines */
    static String tidy(CharSequence raw) {
        String s = raw == null ? "" : raw.toString().replace("\r\n", "\n").replace('\r', '\n');
        s = s.replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n");
        return s.trim();
    }
}
