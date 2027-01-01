package com.mongoia.app;

import android.media.audiofx.Visualizer;

/**
 * Captures the audio being played (the assistant's voice) and turns its FFT into a
 * spectrum of BANDS heights, so the lines on screen draw a real spectrum analyzer.
 * If the device does not allow the output capture, the renderer falls back to a
 * synthetic spectrum built from the loudness.
 */
public final class AudioScope {

    public static final int BANDS = 32;

    private Visualizer visualizer;
    private final float[] bands = new float[BANDS];

    public void start() {
        if (visualizer != null) return;
        try {
            Visualizer v = new Visualizer(0); /* 0 = output mix */
            v.setCaptureSize(Visualizer.getCaptureSizeRange()[1]);
            v.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override public void onWaveFormDataCapture(Visualizer vis, byte[] waveform, int rate) {}

                @Override public void onFftDataCapture(Visualizer vis, byte[] fft, int rate) {
                    spectrum(fft, rate);
                }
            }, Visualizer.getMaxCaptureRate() / 2, false, true);
            v.setEnabled(true);
            visualizer = v;
        } catch (Throwable t) {
            android.util.Log.i("MongoIA", "audio capture not available: " + t);
            visualizer = null;
        }
    }

    /* FFT layout: fft[0] = DC, fft[1] = Nyquist, then (re, im) pairs for bins 1..n/2-1 */
    private void spectrum(byte[] fft, int rate) {
        if (fft == null || fft.length < 64 || rate <= 0) return;
        int bins = fft.length / 2;
        float nyq = rate / 2f;
        float fMin = 90f;
        float fMax = Math.min(10000f, nyq);
        float peak = 0f;
        for (int b = 0; b < BANDS; b++) {
            float f0 = fMin * (float) Math.pow(fMax / fMin, (float) b / BANDS);
            float f1 = fMin * (float) Math.pow(fMax / fMin, (float) (b + 1) / BANDS);
            int i0 = Math.max(1, (int) (f0 / nyq * bins));
            int i1 = Math.min(bins, Math.max(i0 + 1, (int) Math.ceil(f1 / nyq * bins)));
            float max = 0f;
            for (int k = i0; k < i1; k++) {
                int re = fft[2 * k];
                int im = fft[2 * k + 1];
                float mag = (float) Math.hypot(re, im);
                if (mag > max) max = mag;
            }
            bands[b] = max;
            if (max > peak) peak = max;
        }
        float level = 0f;
        if (peak > 1.0f) {
            float logPeak = (float) Math.log1p(peak);
            for (int b = 0; b < BANDS; b++) {
                float v = (float) (Math.log1p(bands[b]) / logPeak);
                bands[b] = v;
                level += v;
            }
            level /= BANDS;
        } else {
            for (int b = 0; b < BANDS; b++) bands[b] = 0f;
        }
        GLRenderer.setSpectrum(bands);
        GLRenderer.setRecording(Math.min(1f, level * 1.4f));
    }

    public void stop() {
        if (visualizer == null) return;
        try {
            visualizer.setEnabled(false);
            visualizer.release();
        } catch (Throwable ignored) {}
        visualizer = null;
    }
}
