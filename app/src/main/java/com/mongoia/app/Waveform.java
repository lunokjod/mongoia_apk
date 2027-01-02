package com.mongoia.app;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * The envelope (one peak per bar) of an audio file, so the chat can draw its waveform while it
 * is being cast. The file is decoded with MediaCodec into 16-bit PCM and reduced to peaks; the
 * result is kept for the last file, so reopening the waveform does not decode it again.
 */
final class Waveform {

    static final int BARS = 220;

    private static String cachedPath;
    private static float[] cached;

    private Waveform() {}

    /** The peaks of the file (0..1, BARS of them), or null when it cannot be decoded. */
    static synchronized float[] peaks(File file) {
        if (file == null || !file.isFile()) return null;
        if (file.getAbsolutePath().equals(cachedPath)) return cached;
        float[] peaks = decode(file);
        if (peaks != null) {
            cachedPath = file.getAbsolutePath();
            cached = peaks;
        }
        return peaks;
    }

    /** Normalises the raw peaks to 0..1 (the loudest bar is 1). */
    static float[] normalise(float[] raw) {
        if (raw == null || raw.length == 0) return raw;
        float max = 0f;
        for (float v : raw) if (v > max) max = v;
        if (max <= 0f) return raw;
        for (int i = 0; i < raw.length; i++) {
            /* the square root lifts the quiet parts so the wave has a readable shape */
            raw[i] = (float) Math.sqrt(Math.min(1f, Math.max(0f, raw[i] / max)));
        }
        return raw;
    }

    private static float[] decode(File file) {
        MediaExtractor extractor = null;
        MediaCodec codec = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(file.getAbsolutePath());
            int track = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    format = f;
                    break;
                }
            }
            if (track < 0 || format == null) return null;
            extractor.selectTrack(track);
            String mime = format.getString(MediaFormat.KEY_MIME);
            long durationUs = format.containsKey(MediaFormat.KEY_DURATION)
                    ? format.getLong(MediaFormat.KEY_DURATION) : 0L;
            int sampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            long total = durationUs > 0 ? durationUs * sampleRate / 1_000_000L : 0L;
            long perBar = total > 0 ? Math.max(1L, total / BARS) : 0L;
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            float[] peaks = new float[BARS];
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long index = 0L;
            boolean inputDone = false;
            long frames = 0L;
            while (true) {
                if (!inputDone) {
                    int in = codec.dequeueInputBuffer(10_000);
                    if (in >= 0) {
                        ByteBuffer buffer = codec.getInputBuffer(in);
                        int read = buffer == null ? -1 : extractor.readSampleData(buffer, 0);
                        if (read < 0) {
                            codec.queueInputBuffer(in, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(in, 0, read, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 10_000);
                if (out == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (inputDone && info.flags != 0) break;
                    continue;
                }
                if (out < 0) continue;
                if (info.size > 0) {
                    ByteBuffer pcm = codec.getOutputBuffer(out);
                    if (pcm != null) {
                        pcm.order(ByteOrder.LITTLE_ENDIAN);
                        int samples = info.size / 2;
                        for (int i = 0; i < samples; i += channels) {
                            short value = pcm.getShort();
                            for (int c = 1; c < channels && i + c < samples; c++) {
                                short other = pcm.getShort();
                                if (Math.abs(other) > Math.abs(value)) value = other;
                            }
                            float amp = Math.abs(value) / 32768f;
                            int bar = perBar > 0 ? (int) (index / perBar) : (int) (index % BARS);
                            if (bar >= 0 && bar < BARS && amp > peaks[bar]) peaks[bar] = amp;
                            index++;
                        }
                    }
                }
                boolean end = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                codec.releaseOutputBuffer(out, false);
                frames++;
                if (end) break;
                if (perBar == 0L && index > 4_000_000L) break;
            }
            return normalise(peaks);
        } catch (Exception e) {
            return null;
        } finally {
            try {
                if (codec != null) {
                    codec.stop();
                    codec.release();
                }
            } catch (Exception ignored) {}
            try {
                if (extractor != null) extractor.release();
            } catch (Exception ignored) {}
        }
    }
}
