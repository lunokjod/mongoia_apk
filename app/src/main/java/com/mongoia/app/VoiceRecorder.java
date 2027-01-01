package com.mongoia.app;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;

/**
 * Records from the microphone in 16-bit mono PCM at 16 kHz and saves a standard WAV.
 * DeepSeek's ASR accepts 16-bit PCM WAV (8000-48000 Hz) or Ogg Opus.
 */
public final class VoiceRecorder {

    private static final int SAMPLE_RATE = 16000;

    private AudioRecord record;
    private Thread thread;
    private volatile boolean running;
    private File outFile;
    private long dataBytes = 0;
    private volatile float level = 0f;

    /** Current sound level (0..1) for the visualization. */
    public float getLevel() {
        return level;
    }

    public File getFile() {
        return outFile;
    }

    public void start(Context ctx) throws Exception {
        outFile = new File(ctx.getCacheDir(), "voice_" + System.currentTimeMillis() + ".wav");

        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        record = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(minBuf * 2, 8192));

        record.startRecording();
        running = true;
        dataBytes = 0;

        thread = new Thread(this::loop, "voice-recorder");
        thread.start();
    }

    private void loop() {
        byte[] pcm = new byte[4096];
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            // reserve 44 bytes for the WAV header
            fos.write(new byte[44]);
            while (running) {
                int read = record.read(pcm, 0, pcm.length);
                if (read > 0) {
                    fos.write(pcm, 0, read);
                    dataBytes += read;
                    /* block RMS for the visualization */
                    long sum = 0;
                    int samples = read / 2;
                    for (int i = 0; i < samples; i++) {
                        int lo = pcm[i * 2] & 0xFF;
                        int hi = pcm[i * 2 + 1];
                        short v = (short) ((hi << 8) | lo);
                        sum += (long) v * v;
                    }
                    float rms = samples > 0 ? (float) Math.sqrt(sum / (double) samples) : 0f;
                    float norm = Math.min(1f, rms / 8000f);
                    /* smoothed so it does not jitter */
                    level = level * 0.7f + norm * 0.3f;
                }
            }
            fos.flush();
        } catch (Exception ignored) {
        } finally {
            try { record.stop(); } catch (Exception ignored) {}
            try { record.release(); } catch (Exception ignored) {}
            writeHeader();
        }
    }

    private void writeHeader() {
        try (RandomAccessFile raf = new RandomAccessFile(outFile, "rw")) {
            int dataLen = (int) dataBytes;
            int byteRate = SAMPLE_RATE * 2;
            raf.seek(0);
            raf.writeBytes("RIFF");
            raf.writeInt(Integer.reverseBytes(36 + dataLen));
            raf.writeBytes("WAVE");
            raf.writeBytes("fmt ");
            raf.writeInt(Integer.reverseBytes(16));
            raf.writeShort(Short.reverseBytes((short) 1));   // PCM
            raf.writeShort(Short.reverseBytes((short) 1));   // mono
            raf.writeInt(Integer.reverseBytes(SAMPLE_RATE));
            raf.writeInt(Integer.reverseBytes(byteRate));
            raf.writeShort(Short.reverseBytes((short) 2));   // block align
            raf.writeShort(Short.reverseBytes((short) 16));  // bits
            raf.writeBytes("data");
            raf.writeInt(Integer.reverseBytes(dataLen));
        } catch (Exception ignored) {
        }
    }

    public void stop() {
        running = false;
        try { if (thread != null) thread.join(3000); } catch (InterruptedException ignored) {}
    }
}
