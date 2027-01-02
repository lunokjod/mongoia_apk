package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The pure maths of the audio scope: the radix-2 FFT and the voice-centred band layout. */
public class AudioScopeTest {

    private static final int N = 64;

    @Test
    public void fftOfAnImpulseIsFlat() {
        float[] re = new float[N];
        float[] im = new float[N];
        re[0] = 1f;
        AudioScope.fft(re, im);
        for (int k = 0; k < N; k++) {
            assertEquals("bin " + k, 1f, re[k], 1e-3f);
            assertEquals("bin " + k, 0f, im[k], 1e-3f);
        }
    }

    @Test
    public void fftOfAConstantIsDcOnly() {
        float[] re = new float[N];
        float[] im = new float[N];
        for (int i = 0; i < N; i++) re[i] = 1f;
        AudioScope.fft(re, im);
        assertEquals(N, re[0], 1e-2f);
        for (int k = 1; k < N; k++) {
            assertEquals("bin " + k, 0f, re[k], 1e-2f);
            assertEquals("bin " + k, 0f, im[k], 1e-2f);
        }
    }

    @Test
    public void fftOfASinePeaksAtItsBin() {
        int k0 = 5;
        float[] re = new float[N];
        float[] im = new float[N];
        for (int n = 0; n < N; n++) {
            re[n] = (float) Math.cos(2 * Math.PI * k0 * n / N);
        }
        AudioScope.fft(re, im);
        float mag0 = mag(re, im, k0);
        float magMirror = mag(re, im, N - k0);
        assertEquals(N / 2f, mag0, 0.5f);
        assertEquals(N / 2f, magMirror, 0.5f);
        for (int k = 0; k < N; k++) {
            if (k == k0 || k == N - k0) continue;
            assertTrue("bin " + k + " should be empty", mag(re, im, k) < 0.5f);
        }
    }

    private static float mag(float[] re, float[] im, int k) {
        return (float) Math.hypot(re[k], im[k]);
    }

    @Test
    public void voiceFreqCoversTheStrip() {
        float f = AudioScope.voiceFreq(0.5f, 450f, 90f, 11000f);
        assertEquals(450f, f, 0.01f);
        assertEquals(90f, AudioScope.voiceFreq(0f, 450f, 90f, 11000f), 0.5f);
        assertEquals(11000f, AudioScope.voiceFreq(1f, 450f, 90f, 11000f), 5f);
    }

    @Test
    public void voiceFreqIsIncreasingOnEachHalf() {
        float prev = -1f;
        for (int i = 0; i <= 10; i++) {
            float x = i / 20f; /* 0 .. 0.5 */
            float f = AudioScope.voiceFreq(x, 450f, 90f, 11000f);
            assertTrue("left half must grow: x=" + x, f > prev);
            prev = f;
        }
        prev = -1f;
        for (int i = 0; i <= 10; i++) {
            float x = 0.5f + i / 20f; /* 0.5 .. 1 */
            float f = AudioScope.voiceFreq(x, 450f, 90f, 11000f);
            assertTrue("right half must grow: x=" + x, f > prev);
            prev = f;
        }
    }

    @Test
    public void voiceFreqIsDenserNearTheCentre() {
        float nearLeft = AudioScope.voiceFreq(0.4f, 450f, 90f, 11000f);
        float nearRight = AudioScope.voiceFreq(0.6f, 450f, 450f, 11000f);
        /* 10 % away from the centre is still close to the centre frequency (log scale with
           exponent 1.5): the bands are packed around the voice range, far from the extremes */
        assertTrue("nearLeft=" + nearLeft, nearLeft > 300f && nearLeft < 450f);
        assertTrue("nearRight=" + nearRight, nearRight > 450f && nearRight < 700f);
    }
}
