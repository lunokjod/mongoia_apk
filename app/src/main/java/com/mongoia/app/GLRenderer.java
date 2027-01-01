package com.mongoia.app;

import android.opengl.GLSurfaceView;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class GLRenderer implements GLSurfaceView.Renderer {

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        nativeInit();
        android.util.Log.i("MongoIA", "onSurfaceCreated done");
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        nativeResize(width, height);
    }

    private static int frames = 0;

    @Override
    public void onDrawFrame(GL10 gl) {
        nativeDraw();
        if (frames++ < 3) android.util.Log.i("MongoIA", "draw frame " + frames);
    }

    public static void setRecording(boolean on) {
        nativeSetRecording(on ? 1.0f : 0.0f);
    }

    public static void setRecording(float level) {
        nativeSetRecording(level);
    }

    /** true while the assistant is talking (the waveform reacts to it) */
    public static void setSpeaking(float level) {
        nativeSetSpeaking(level);
    }

    /** scroll indicator, drawn by the renderer under the waveform lines */
    public static void setScroll(float pos, float span) {
        nativeSetScroll(pos, span);
    }

    /** true while the microphone is recording (the lines show the listening state) */
    public static void setListening(boolean on) {
        nativeSetListening(on ? 1f : 0f);
    }

    /** true while the model is thinking (the palette drifts through other colours) */
    public static void setThinking(float level) {
        nativeSetThinking(level);
    }

    /** real spectrum: one 0..1 height per frequency band (from the FFT of the audio played) */
    public static void setSpectrum(float[] bands) {
        nativeSetSpectrum(bands);
    }

    private static native void nativeInit();
    private static native void nativeSetRecording(float level);
    private static native void nativeSetSpeaking(float level);
    private static native void nativeSetSpectrum(float[] bands);
    private static native void nativeSetThinking(float level);
    private static native void nativeSetListening(float level);
    private static native void nativeSetScroll(float pos, float span);
    private static native void nativeResize(int w, int h);
    private static native void nativeDraw();
}
