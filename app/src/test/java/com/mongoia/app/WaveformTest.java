package com.mongoia.app;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The peaks of the waveform are normalised to 0..1 with the quiet parts lifted a little. */
public class WaveformTest {

    @Test
    public void peaksAreNormalised() {
        float[] raw = {0f, 1f, 4f, 16f};
        float[] out = Waveform.normalise(raw);
        assertEquals(0f, out[0], 0.0001f);
        assertEquals(0.25f, out[1], 0.0001f);   /* sqrt(1/16) */
        assertEquals(0.5f, out[2], 0.0001f);    /* sqrt(4/16) */
        assertEquals(1f, out[3], 0.0001f);
    }

    @Test
    public void silenceStaysFlat() {
        float[] raw = {0f, 0f};
        float[] out = Waveform.normalise(raw);
        assertEquals(0f, out[0], 0.0001f);
        assertEquals(0f, out[1], 0.0001f);
    }
}
