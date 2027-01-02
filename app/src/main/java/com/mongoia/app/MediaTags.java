package com.mongoia.app;

import android.media.MediaMetadataRetriever;

import java.io.File;

/**
 * The tags of a media file (ID3 in an MP3, the iTunes atoms of an MP4/M4A, the Vorbis comments
 * of an OGG...), read with MediaMetadataRetriever, to send them to the Chromecast as the
 * metadata of what is playing. The result is kept for the last file.
 */
final class MediaTags {

    String title = "";
    String artist = "";
    String album = "";
    String albumArtist = "";
    String composer = "";
    String genre = "";
    String year = "";
    String track = "";
    String disc = "";
    long durationMs;

    private static String cachedPath;
    private static MediaTags cached;

    MediaTags() {}

    /** The tags of the file (never null; the fields stay empty when it has none). */
    static synchronized MediaTags read(File file) {
        if (file == null || !file.isFile()) return new MediaTags();
        if (file.getAbsolutePath().equals(cachedPath)) return cached;
        MediaTags tags = new MediaTags();
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(file.getAbsolutePath());
            tags.title = get(r, MediaMetadataRetriever.METADATA_KEY_TITLE);
            tags.artist = get(r, MediaMetadataRetriever.METADATA_KEY_ARTIST);
            if (tags.artist.isEmpty()) tags.artist = get(r, MediaMetadataRetriever.METADATA_KEY_AUTHOR);
            tags.album = get(r, MediaMetadataRetriever.METADATA_KEY_ALBUM);
            tags.albumArtist = get(r, MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST);
            tags.composer = get(r, MediaMetadataRetriever.METADATA_KEY_COMPOSER);
            tags.genre = get(r, MediaMetadataRetriever.METADATA_KEY_GENRE);
            tags.year = get(r, MediaMetadataRetriever.METADATA_KEY_YEAR);
            tags.track = get(r, MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER);
            tags.disc = get(r, MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER);
            String duration = get(r, MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (!duration.isEmpty()) {
                try {
                    tags.durationMs = Long.parseLong(duration.trim());
                } catch (Exception ignored) {}
            }
            /* "3/12" -> "3": the Cast metadata wants the number, not the position in the disc */
            tags.track = number(tags.track);
            tags.disc = number(tags.disc);
            tags.year = year(tags.year);
        } catch (Exception ignored) {
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {}
        }
        cachedPath = file.getAbsolutePath();
        cached = tags;
        return tags;
    }

    private static String get(MediaMetadataRetriever r, int key) {
        try {
            String value = r.extractMetadata(key);
            return value == null ? "" : value.trim();
        } catch (Exception e) {
            return "";
        }
    }

    /** "3/12" -> "3" */
    static String number(String value) {
        if (value == null) return "";
        int slash = value.indexOf('/');
        return (slash > 0 ? value.substring(0, slash) : value).trim();
    }

    /** "2024-03-01" -> "2024" for the release date, which the receiver shows as a year */
    static String year(String value) {
        if (value == null) return "";
        String v = value.trim();
        if (v.length() >= 4) {
            String head = v.substring(0, 4);
            boolean digits = true;
            for (int i = 0; i < 4; i++) if (!Character.isDigit(head.charAt(i))) digits = false;
            if (digits) return head;
        }
        return v;
    }
}
