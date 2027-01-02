package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/** The icon and colour of a file tile (show_file) chosen by the file extension. */
public class FileTypesTest {

    @Test
    public void commonExtensionsGetTheirOwnKind() {
        assertEquals(FileTypes.Kind.PDF, FileTypes.kindOf("informe.pdf"));
        assertEquals(FileTypes.Kind.IMAGE, FileTypes.kindOf("FOTO.JPG"));
        assertEquals(FileTypes.Kind.IMAGE, FileTypes.kindOf("a.b.png"));
        assertEquals(FileTypes.Kind.AUDIO, FileTypes.kindOf("canco.mp3"));
        assertEquals(FileTypes.Kind.VIDEO, FileTypes.kindOf("video.mp4"));
        assertEquals(FileTypes.Kind.TEXT, FileTypes.kindOf("notes.txt"));
        assertEquals(FileTypes.Kind.TEXT, FileTypes.kindOf("README.md"));
        assertEquals(FileTypes.Kind.DOC, FileTypes.kindOf("carta.docx"));
        assertEquals(FileTypes.Kind.SHEET, FileTypes.kindOf("full.xlsx"));
        assertEquals(FileTypes.Kind.SHEET, FileTypes.kindOf("dades.csv"));
        assertEquals(FileTypes.Kind.SLIDES, FileTypes.kindOf("presentacio.pptx"));
        assertEquals(FileTypes.Kind.ARCHIVE, FileTypes.kindOf("copia.zip"));
        assertEquals(FileTypes.Kind.CODE, FileTypes.kindOf("Main.java"));
        assertEquals(FileTypes.Kind.CODE, FileTypes.kindOf("script.py"));
    }

    @Test
    public void unknownOrMissingExtensionIsGeneric() {
        assertEquals(FileTypes.Kind.GENERIC, FileTypes.kindOf("cosa"));
        assertEquals(FileTypes.Kind.GENERIC, FileTypes.kindOf("cosa.zzz"));
        assertEquals(FileTypes.Kind.GENERIC, FileTypes.kindOf("cosa."));
        assertEquals(FileTypes.Kind.GENERIC, FileTypes.kindOf(null));
    }

    @Test
    public void everyKindHasItsOwnIconAndColour() {
        Set<Integer> icons = new HashSet<>();
        Set<Integer> colors = new HashSet<>();
        for (FileTypes.Kind k : FileTypes.Kind.values()) {
            icons.add(FileTypes.iconOf(k));
            colors.add(FileTypes.colorOf(k));
        }
        assertEquals(FileTypes.Kind.values().length, icons.size());
        assertEquals(FileTypes.Kind.values().length, colors.size());
        assertNotEquals(FileTypes.iconOf(FileTypes.Kind.PDF),
                FileTypes.iconOf(FileTypes.Kind.GENERIC));
    }
}
