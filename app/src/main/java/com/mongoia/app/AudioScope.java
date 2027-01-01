package com.mongoia.app;

import android.media.audiofx.Visualizer;

/**
 * Captures the audio being played (the assistant's voice) and computes its own FFT from
 * the 8-bit waveform, so the spectrum bands are clean floats instead of the saturated
 * byte FFT that Visualizer.getFft() returns.
 *
 * Waveform -> Hann window -> radix-2 FFT (1024 samples) -> BANDS = 40 voice-centred bands
 * between 90 Hz and 11 kHz (the middle of the strip is ~450 Hz, where a voice carries most
 * of its energy; logarithmic with exponent 1.5, so the bands are denser near the centre).
 */
public final class AudioScope {

    public static final int BANDS = 40;

    private Visualizer visualizer;
    private final float[] bands = new float[BANDS];
    private final float[] re = new float[1024];
    private final float[] im = new float[1024];
    private final float[] window = new float[1024];
    private float agc = 0f;

    public AudioScope() {
        for (int i = 0; i < window.length; i++) {
            window[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / (window.length - 1)));
        }
    }

    public void start() {
        if (visualizer != null) return;
        try {
            Visualizer v = new Visualizer(0); /* 0 = output mix */
            v.setCaptureSize(Visualizer.getCaptureSizeRange()[1]);
            v.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override public void onWaveFormDataCapture(Visualizer vis, byte[] waveform, int rate) {
                    spectrum(waveform, rate);
                }

                @Override public void onFftDataCapture(Visualizer vis, byte[] fft, int rate) {}
            }, Visualizer.getMaxCaptureRate(), true, false);
            v.setEnabled(true);
            visualizer = v;
        } catch (Throwable t) {
            android.util.Log.i("MongoIA", "audio capture not available: " + t);
            visualizer = null;
        }
    }

    /* 8-bit waveform -> Hann window -> FFT -> BANDS voice-centred bands (90 Hz .. 11 kHz) */
    private void spectrum(byte[] waveform, int rate) {
        if (waveform == null || waveform.length == 0 || rate <= 0) return;
        int n = Math.min(waveform.length, re.length);
        double energy = 0;
        for (int i = 0; i < n; i++) {
            float s = ((waveform[i] & 0xFF) - 128) * window[i];
            re[i] = s;
            im[i] = 0f;
            energy += s * s;
        }
        if (n < re.length) {
            for (int i = n; i < re.length; i++) { re[i] = 0f; im[i] = 0f; }
        }
        if (energy < 1e4) {        /* silence */
            agc *= 0.8f;
            for (int b = 0; b < BANDS; b++) bands[b] = 0f;
            GLRenderer.setSpectrum(bands);
            GLRenderer.setRecording(0f);
            return;
        }
        fft(re, im);

        int bins = re.length / 2;
        /* the Visualizer reports the sampling rate in milliHertz (44100000 = 44.1 kHz) */
        float nyq = rate / 2000f;
        float fMin = 90f;
        float fMax = Math.min(11000f, nyq);
        /* the centre of the strip holds the frequency where a voice carries most of its
           energy (fundamental + first formants, a few hundred Hz); the edges are the
           extremes (90 Hz on the left, 11 kHz on the right) */
        float fCentre = Math.min(450f, nyq * 0.5f);
        float peak = 0f;
        for (int b = 0; b < BANDS; b++) {
            float f0 = voiceFreq((float) b / BANDS, fCentre, fMin, fMax);
            float f1 = voiceFreq((float) (b + 1) / BANDS, fCentre, fMin, fMax);
            float lo = Math.min(f0, f1);
            float hi = Math.max(f0, f1);
            int i0 = Math.max(1, (int) Math.round(lo / nyq * bins));
            int i1 = Math.min(bins, Math.max(i0 + 1, (int) Math.round(hi / nyq * bins)));
            float sum = 0f;
            for (int k = i0; k < i1; k++) sum += re[k] * re[k] + im[k] * im[k];
            float mag = (float) Math.sqrt(sum / (i1 - i0));
            bands[b] = mag;
            if (mag > peak) peak = mag;
        }

        /* slow automatic gain, then a dB-like curve for a lively spectrum */
        agc = Math.max(peak, agc * 0.90f);
        float level = 0f;
        float floor = agc * 0.0005f;
        if (agc > 1f) {
            float logMax = (float) Math.log1p(20f);
            for (int b = 0; b < BANDS; b++) {
                float ratio = (bands[b] - floor) / agc;
                if (ratio < 0f) ratio = 0f;
                float v = (float) Math.log1p(20f * ratio) / logMax;
                if (v < 0f) v = 0f;
                if (v > 1f) v = 1f;
                bands[b] = v;
                level += v;
            }
            level /= BANDS;
        } else {
            for (int b = 0; b < BANDS; b++) bands[b] = 0f;
        }
        GLRenderer.setSpectrum(bands);
        GLRenderer.setRecording(Math.min(1f, level * 1.6f));
    }

    /*
     * Frequency for a position on the strip: x = 0.5 is the centre (fCentre), x = 0 the
     * lowest (fMin) and x = 1 the highest (fMax). Logarithmic like the ear, and with the
     * exponent 1.5 so the bands are denser (more resolution) near the centre, where the
     * voice lives, and sparser towards the extremes.
     */
    private static float voiceFreq(float x, float fCentre, float fMin, float fMax) {
        float d = (float) Math.pow(Math.abs(x - 0.5f) * 2f, 1.5f);
        if (x < 0.5f) return (float) (fCentre * Math.pow(fMin / fCentre, d));
        return (float) (fCentre * Math.pow(fMax / fCentre, d));
    }

    /** In-place radix-2 FFT (n must be a power of two). */
    private static void fft(float[] re, float[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                float t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            float wRe = (float) Math.cos(ang), wIm = (float) Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                float curRe = 1f, curIm = 0f;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k, b = a + len / 2;
                    float vRe = re[b] * curRe - im[b] * curIm;
                    float vIm = re[b] * curIm + im[b] * curRe;
                    float uRe = re[a], uIm = im[a];
                    re[a] = uRe + vRe;
                    im[a] = uIm + vIm;
                    re[b] = uRe - vRe;
                    im[b] = uIm - vIm;
                    float nRe = curRe * wRe - curIm * wIm;
                    curIm = curRe * wIm + curIm * wRe;
                    curRe = nRe;
                }
            }
        }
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
