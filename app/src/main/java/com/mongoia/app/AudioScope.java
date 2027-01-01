package com.mongoia.app;

import android.media.audiofx.Visualizer;

/**
 * Captures the audio being played (the assistant's voice) so the waveform on screen is
 * real. It listens to the output mix; if the device does not allow it, the renderer falls
 * back to a synthetic wobble driven by the speaking flag.
 */
public final class AudioScope {

    private Visualizer visualizer;

    public void start() {
        if (visualizer != null) return;
        try {
            Visualizer v = new Visualizer(0); /* 0 = output mix */
            v.setCaptureSize(Visualizer.getCaptureSizeRange()[1]);
            v.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override public void onWaveFormDataCapture(Visualizer vis, byte[] waveform, int rate) {
                    if (waveform == null || waveform.length == 0) return;
                    double sum = 0;
                    for (byte b : waveform) {
                        float s = ((b & 0xFF) - 128) / 128f;
                        sum += s * s;
                    }
                    float rms = (float) Math.sqrt(sum / waveform.length);
                    GLRenderer.setRecording(Math.min(1f, rms * 3.0f));
                }

                @Override public void onFftDataCapture(Visualizer vis, byte[] fft, int rate) {}
            }, Visualizer.getMaxCaptureRate() / 2, true, false);
            v.setEnabled(true);
            visualizer = v;
        } catch (Throwable t) {
            android.util.Log.i("MongoIA", "audio capture not available: " + t);
            visualizer = null;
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
