package com.mongoia.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;

/** The pure parts of the cast file server: Range headers and paths inside the served folder. */
public class CastFileServerTest {

    @Test
    public void rangeHeadersAreRead() {
        assertArrayEquals(new long[]{0, 99}, CastFileServer.parseRange("bytes=0-99", 1000));
        assertArrayEquals(new long[]{100, -1}, CastFileServer.parseRange("bytes=100-", 1000));
        assertArrayEquals(new long[]{100, 999}, CastFileServer.parseRange("bytes=100-5000", 1000));
        assertArrayEquals(new long[]{900, 999}, CastFileServer.parseRange("bytes=-100", 1000));
        assertNull(CastFileServer.parseRange(null, 1000));
        assertNull(CastFileServer.parseRange("bytes=abc", 1000));
        assertNull(CastFileServer.parseRange("items=0-1", 1000));
    }

    @Test
    public void coverArtIsNamedFromItsFirstBytes() {
        assertEquals("cover.jpg", MediaTags.imageName(new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0}));
        assertEquals("cover.png", MediaTags.imageName(new byte[]{(byte) 0x89, 0x50, 0x4e, 0x47}));
        assertEquals("", MediaTags.imageName(new byte[]{1, 2, 3, 4}));
        assertEquals("", MediaTags.imageName(null));
    }

    @Test
    public void tagNumbersAndYearsAreCleanedForTheCast() {
        assertEquals("3", MediaTags.number("3/12"));
        assertEquals("7", MediaTags.number("7"));
        assertEquals("", MediaTags.number(""));
        assertEquals("2026", MediaTags.year("2026-03-01"));
        assertEquals("1998", MediaTags.year("1998"));
        assertEquals("", MediaTags.year(""));
        assertEquals("s.d.", MediaTags.year("s.d."));
    }

    @Test
    public void m4aFilesAreServedAsAudioMp4() {
        /* MimeTypeMap says audio/mpeg for .m4a on Android, which is wrong */
        assertEquals("audio/mp4", CastFileServer.typeOf("PreludeinZ.m4a"));
        assertEquals("audio/mp4", CastFileServer.typeOf("song.AAC"));
        assertEquals("video/mp4", CastFileServer.typeOf("clip.m4v"));
    }

    @Test
    public void subfoldersAreReported() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"), "cast-subs");
        dir.mkdirs();
        File song = new File(dir, "song.mp3");
        song.createNewFile();
        assertTrue(CastFileServer.subfolders(dir).isEmpty());
        File sub = new File(dir, "test");
        sub.mkdirs();
        assertEquals(1, CastFileServer.subfolders(dir).size());
        assertEquals("test", CastFileServer.subfolders(dir).get(0));
        assertTrue(CastFileServer.subfolders(null).isEmpty());
        new File(sub, "").delete();
        sub.delete();
        song.delete();
        dir.delete();
    }

    @Test
    public void onlyFilesUnderThePublishedFolderAreServed() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"), "cast-root");
        dir.mkdirs();
        File song = new File(dir, "song.mp3");
        song.createNewFile();
        assertNotNull(CastFileServer.insideRoot(dir, "song.mp3"));
        assertNotNull(CastFileServer.insideRoot(dir, "/song.mp3"));
        assertNotNull(CastFileServer.insideRoot(dir, ""));
        assertNull(CastFileServer.insideRoot(dir, "../song.mp3"));
        assertNull(CastFileServer.insideRoot(dir, "no-such-file.mp3"));
        assertNull(CastFileServer.insideRoot(dir, "/etc/passwd"));
        song.delete();
        dir.delete();
    }
}
