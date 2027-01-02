package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The ZIP+XML documents (DOCX, ODT, EPUB) are read by DocText with the platform parser, so they
 * are tested here on the JVM: the PDF path needs the library's assets and is covered on the phone.
 */
public class DocTextTest {

    /* a ZIP with the given entries, built in memory */
    private static byte[] zip(Object... nameAndContent) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            for (int i = 0; i + 1 < nameAndContent.length; i += 2) {
                zos.putNextEntry(new ZipEntry((String) nameAndContent[i]));
                zos.write(((String) nameAndContent[i + 1]).getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    private static String text(byte[] data, String name) throws Exception {
        return DocText.text(null, data, name, null);
    }

    @Test
    public void docxReadsParagraphsAndTableCells() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body>"
                + "<w:p><w:r><w:t>Contracte de lloguer</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>Primer </w:t></w:r><w:r><w:t>paràgraf</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>Hores</w:t></w:r><w:r><w:tab/><w:t>40</w:t></w:r></w:p>"
                + "<w:tbl><w:tr>"
                + "<w:tc><w:p><w:r><w:t>Concepte</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:p><w:r><w:t>Import</w:t></w:r></w:p></w:tc>"
                + "</w:tr><w:tr>"
                + "<w:tc><w:p><w:r><w:t>Lloguer</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:p><w:r><w:t>750 €</w:t></w:r></w:p></w:tc>"
                + "</w:tr></w:tbl>"
                + "</w:body></w:document>";
        String out = text(zip("word/document.xml", xml), "contracte.docx");
        assertTrue(out, out.contains("Contracte de lloguer\n"));
        assertTrue(out, out.contains("Primer paràgraf"));
        assertTrue(out, out.contains("Concepte\tImport"));
        assertTrue(out, out.contains("Hores\t40"));
        assertTrue(out, out.contains("Lloguer\t750 €"));
    }

    @Test
    public void odtReadsParagraphsHeadingsSpacesAndTables() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<office:document-content"
                + " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
                + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
                + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\">"
                + "<office:body><office:text>"
                + "<text:h>Pressupost</text:h>"
                + "<text:p>Fet<text:s text:c=\"2\"/>a Barcelona</text:p>"
                + "<text:p>Línia<text:line-break/>trencada</text:p>"
                + "<table:table><table:table-row>"
                + "<table:table-cell><text:p>Hores</text:p></table:table-cell>"
                + "<table:table-cell><text:p>40</text:p></table:table-cell>"
                + "</table:table-row></table:table>"
                + "</office:text></office:body></office:document-content>";
        String out = text(zip("content.xml", xml), "pressupost.odt");
        assertTrue(out, out.contains("Pressupost\n"));
        assertTrue(out, out.contains("Fet  a Barcelona"));
        assertTrue(out, out.contains("Línia\ntrencada"));
        assertTrue(out, out.contains("Hores\t40"));
    }

    @Test
    public void epubFollowsTheSpineAndSkipsHeadAndScript() throws Exception {
        String container = "<?xml version=\"1.0\"?>"
                + "<container xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\" version=\"1.0\">"
                + "<rootfiles><rootfile full-path=\"OEBPS/content.opf\""
                + " media-type=\"application/oebps-package+xml\"/></rootfiles></container>";
        String opf = "<?xml version=\"1.0\"?>"
                + "<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"2.0\">"
                + "<manifest>"
                + "<item id=\"t\" href=\"toc.xhtml\" media-type=\"application/xhtml+xml\"/>"
                + "<item id=\"c1\" href=\"text/ch1.xhtml\" media-type=\"application/xhtml+xml\"/>"
                + "<item id=\"c2\" href=\"text/ch2.xhtml\" media-type=\"application/xhtml+xml\"/>"
                + "</manifest>"
                + "<spine><itemref idref=\"c1\"/><itemref idref=\"c2\"/></spine></package>";
        String ch1 = "<?xml version=\"1.0\"?><html xmlns=\"http://www.w3.org/1999/xhtml\">"
                + "<head><title>No s'ha de veure</title></head>"
                + "<body><h1>Capítol u</h1><p>Primer text.</p>"
                + "<script>alert('res');</script></body></html>";
        String ch2 = "<?xml version=\"1.0\"?><html xmlns=\"http://www.w3.org/1999/xhtml\">"
                + "<body><p>Segon capítol.</p><table><tr><td>A</td><td>B</td></tr></table></body></html>";
        byte[] book = zip("mimetype", "application/epub+zip",
                "META-INF/container.xml", container,
                "OEBPS/content.opf", opf,
                "OEBPS/text/ch1.xhtml", ch1,
                "OEBPS/text/ch2.xhtml", ch2,
                "OEBPS/toc.xhtml", "<html><body><p>índex que no toca</p></body></html>");
        String out = text(book, "llibre.epub");
        assertTrue(out, out.startsWith("Capítol u"));
        assertTrue(out, out.contains("Primer text."));
        assertTrue(out, out.contains("\n\nSegon capítol."));
        assertTrue(out, out.contains("A\tB"));
        assertFalse(out, out.contains("No s'ha de veure"));
        assertFalse(out, out.contains("alert"));
        assertFalse(out, out.contains("índex que no toca"));
    }

    @Test
    public void kindAndAcceptsLookAtTheNameAndTheMagicBytes() {
        assertTrue(DocText.accepts("Contracte.PDF"));
        assertTrue(DocText.accepts("notes.odt"));
        assertTrue(DocText.accepts("llibre.docx"));
        assertTrue(DocText.accepts("llibre.epub"));
        assertFalse(DocText.accepts("notes.txt"));
        assertFalse(DocText.accepts(null));
        byte[] pdf = {'%', 'P', 'D', 'F', '-', '1', '.', '7'};
        assertEquals("pdf", DocText.kind("sense extensió", pdf));
        assertEquals("odt", DocText.kind("llibre.odt", null));
        assertEquals("", DocText.kind("notes.txt", "hola".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void aZipOfWindowsWithAnotherNameIsNotADocument() {
        try {
            DocText.text(null, "res".getBytes(StandardCharsets.UTF_8), "notes.txt", null);
            org.junit.Assert.fail("read a plain text file as a document");
        } catch (DocText.DocError e) {
            assertTrue(e.getMessage(), e.getMessage().contains("is not a PDF, DOCX, ODT or EPUB"));
        }
    }

    @Test
    public void tidyJoinsBlankLinesAndTrims() {
        assertEquals("hola\n\nmón", DocText.tidy("  hola   \n\n\n\nmón  \n"));
        assertEquals("a\tb\nc", DocText.tidy("a\tb\r\nc\r\n"));
    }
}
