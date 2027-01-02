package com.mongoia.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The Cast v2 answers of the device, parsed without a session (the JSON shapes are the real ones). */
public class CastProbeTest {

    private static final String RECEIVER_PLAYING = "{"
            + "\"type\":\"RECEIVER_STATUS\",\"requestId\":1,\"status\":{"
            + "\"applications\":[{"
            + "\"appId\":\"CC1AD845\",\"displayName\":\"Default Media Receiver\",\"isIdleScreen\":false,"
            + "\"namespaces\":[{\"name\":\"urn:x-cast:com.google.cast.media\"}],"
            + "\"sessionId\":\"s-1\",\"statusText\":\"Casting: Una peli\",\"transportId\":\"s-1\"}],"
            + "\"volume\":{\"level\":0.5,\"muted\":false}}}";

    private static final String MEDIA_PLAYING = "{"
            + "\"type\":\"MEDIA_STATUS\",\"requestId\":2,\"status\":[{"
            + "\"mediaSessionId\":1,\"playbackRate\":1,\"playerState\":\"PLAYING\","
            + "\"currentTime\":57.057,\"media\":{"
            + "\"contentId\":\"https://x.test/a.mp3\",\"duration\":372.715,"
            + "\"metadata\":{\"title\":\"Una peli\"}}}]}";

    @Test
    public void receiverStatusGivesTheAppAndTheTitle() {
        CastProbe.Info info = CastProbe.parseReceiver(RECEIVER_PLAYING);
        assertFalse(info.idle);
        assertEquals("CC1AD845", info.appId);
        assertEquals("Default Media Receiver", info.app);
        assertEquals("s-1", info.transportId);
        assertTrue(info.mediaNamespace);
        assertEquals("Una peli", info.title);
        assertEquals(0.5d, info.volume, 0.0001d);
        assertFalse(info.muted);
    }

    @Test
    public void mediaStatusGivesStatePositionAndDuration() {
        CastProbe.Info info = CastProbe.parseMedia(MEDIA_PLAYING, CastProbe.parseReceiver(RECEIVER_PLAYING));
        assertEquals("PLAYING", info.state);
        assertEquals(57057L, info.positionMs);
        assertEquals(372715L, info.durationMs);
        assertEquals("Una peli", info.title);
        assertEquals("https://x.test/a.mp3", info.contentId);
        assertEquals("Saló TV: 'Una peli' · playing (0:57 / 6:12) · Default Media Receiver",
                describe("Saló TV", info));
    }

    @Test
    public void backdropAndNoApplicationAreIdle() {
        String backdrop = "{\"type\":\"RECEIVER_STATUS\",\"status\":{\"applications\":[{"
                + "\"appId\":\"E8C28D3C\",\"displayName\":\"Backdrop\",\"isIdleScreen\":true}]}}";
        assertTrue(CastProbe.parseReceiver(backdrop).idle);
        assertTrue(CastProbe.parseReceiver("{\"type\":\"RECEIVER_STATUS\",\"status\":{}}").idle);
        assertEquals("Saló TV: nothing is playing.", describe("Saló TV", CastProbe.parseReceiver(backdrop)));
    }

    private static String describe(String device, CastProbe.Info info) {
        info.device = device;
        return info.describe();
    }
}
