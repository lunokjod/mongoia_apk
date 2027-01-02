package com.mongoia.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Reads what a Chromecast is playing straight from its Cast v2 socket (port 8009) without
 * creating a session.
 *
 * The Cast SDK cannot do this: its only door is a CastSession, and starting one launches our
 * own receiver application, which stops whatever another app was playing. A Cast v2 sender
 * that only asks for the receiver status (urn:x-cast:com.google.cast.receiver) and, when the
 * running application exposes it, the media status (urn:x-cast:com.google.cast.media) reads
 * the title, the state, the position and the duration without touching the playback.
 */
final class CastProbe {

    private static final int PORT = 8009;
    private static final int TIMEOUT_MS = 3000;
    private static final String SOURCE = "sender-mongoia";
    private static final String RECEIVER = "receiver-0";
    private static final String NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection";
    private static final String NS_RECEIVER = "urn:x-cast:com.google.cast.receiver";
    private static final String NS_MEDIA = "urn:x-cast:com.google.cast.media";
    /* the ambient photos application: the device is idle while it runs */
    private static final String BACKDROP_APP = "E8C28D3C";

    private CastProbe() {}

    /* what the device is doing, as plain data */
    static final class Info {
        String device = "";
        String appId = "";
        String transportId = "";
        boolean mediaNamespace;
        String contentId = "";
        String app = "";
        String statusText = "";
        String title = "";
        String state = "";
        long positionMs;
        long durationMs;
        double volume = -1d;
        boolean muted;
        boolean idle = true;

        String describe() {
            StringBuilder sb = new StringBuilder(device.isEmpty() ? "The Chromecast" : device);
            if (idle || (app.isEmpty() && title.isEmpty())) return sb.append(": nothing is playing.").toString();
            sb.append(": ");
            String name = !title.isEmpty() ? "'" + title + "'" : app;
            sb.append(name);
            if (!state.isEmpty()) sb.append(" · ").append(state.toLowerCase(java.util.Locale.ROOT));
            if (durationMs > 0) {
                sb.append(" (").append(CastController.duration(positionMs)).append(" / ")
                        .append(CastController.duration(durationMs)).append(')');
            }
            if (!app.isEmpty() && !title.isEmpty()) sb.append(" · ").append(app);
            return sb.toString();
        }
    }

    /** Reads the device at the given address; null when it does not answer. */
    static Info read(String host) {
        if (host == null || host.trim().isEmpty()) return null;
        SSLSocket socket = null;
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{TRUST_ANY}, new java.security.SecureRandom());
            socket = (SSLSocket) ctx.getSocketFactory().createSocket();
            socket.connect(new InetSocketAddress(host.trim(), PORT), TIMEOUT_MS);
            socket.setSoTimeout(TIMEOUT_MS);
            socket.startHandshake();
            OutputStream out = socket.getOutputStream();
            DataInputStream in = new DataInputStream(socket.getInputStream());
            out.write(message(RECEIVER, NS_CONNECTION, "{\"type\":\"CONNECT\"}"));
            out.write(message(RECEIVER, NS_RECEIVER, "{\"type\":\"GET_STATUS\",\"requestId\":1}"));
            out.flush();
            String receiver = wait(in, NS_RECEIVER, "RECEIVER_STATUS", 8);
            if (receiver == null) return null;
            Info info = parseReceiver(receiver);
            if (info.idle || info.transportId.isEmpty()) return info;
            out.write(message(info.transportId, NS_CONNECTION, "{\"type\":\"CONNECT\"}"));
            out.write(message(info.transportId, NS_MEDIA, "{\"type\":\"GET_STATUS\",\"requestId\":2}"));
            out.flush();
            String media = wait(in, NS_MEDIA, "MEDIA_STATUS", 8);
            if (media != null) parseMedia(media, info);
            return info;
        } catch (Exception e) {
            return null;
        } finally {
            try {
                if (socket != null) socket.close();
            } catch (Exception ignored) {}
        }
    }

    /* ---------------------------- messages ---------------------------- */

    /* the payload of the first message of that namespace and type that arrives, or null */
    private static String wait(DataInputStream in, String namespace, String type, int max)
            throws Exception {
        for (int i = 0; i < max; i++) {
            String[] msg = readMessage(in);
            if (msg == null) return null;
            if (!namespace.equals(msg[0])) continue;
            if (!type.equals(new JSONObject(msg[1]).optString("type"))) continue;
            return msg[1];
        }
        return null;
    }

    /* one CastMessage: four bytes of length, then the protobuf (namespace and payload) */
    private static byte[] message(String destination, String namespace, String json) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        varint(body, 1 << 3, 0);                        /* protocol_version = CASTV2_1_0 */
        text(body, 2 << 3 | 2, SOURCE);
        text(body, 3 << 3 | 2, destination);
        text(body, 4 << 3 | 2, namespace);
        varint(body, 5 << 3, 0);                        /* payload_type = STRING */
        text(body, 6 << 3 | 2, json);
        byte[] payload = body.toByteArray();
        byte[] framed = new byte[payload.length + 4];
        framed[0] = (byte) (payload.length >>> 24);
        framed[1] = (byte) (payload.length >>> 16);
        framed[2] = (byte) (payload.length >>> 8);
        framed[3] = (byte) payload.length;
        System.arraycopy(payload, 0, framed, 4, payload.length);
        return framed;
    }

    /* {namespace, payload} of the next message, or null at the end of the stream */
    private static String[] readMessage(DataInputStream in) throws Exception {
        byte[] head = new byte[4];
        in.readFully(head);
        int size = ((head[0] & 0xff) << 24) | ((head[1] & 0xff) << 16)
                | ((head[2] & 0xff) << 8) | (head[3] & 0xff);
        if (size <= 0 || size > 1 << 20) return null;
        byte[] data = new byte[size];
        in.readFully(data);
        String namespace = null;
        String payload = null;
        int i = 0;
        while (i < data.length) {
            int key = data[i++] & 0xff;
            int field = key >>> 3;
            int wire = key & 7;
            if (wire == 0) {
                long skip = 0;
                int shift = 0;
                while (i < data.length) {
                    int b = data[i++] & 0xff;
                    skip |= (long) (b & 0x7f) << shift;
                    shift += 7;
                    if ((b & 0x80) == 0) break;
                }
            } else if (wire == 2) {
                int len = 0;
                int shift = 0;
                while (i < data.length) {
                    int b = data[i++] & 0xff;
                    len |= (b & 0x7f) << shift;
                    shift += 7;
                    if ((b & 0x80) == 0) break;
                }
                if (len < 0 || i + len > data.length) return null;
                String value = new String(data, i, len, StandardCharsets.UTF_8);
                i += len;
                if (field == 4) namespace = value;
                else if (field == 6) payload = value;
            } else {
                return null;
            }
        }
        return namespace == null || payload == null ? null : new String[]{namespace, payload};
    }

    private static void varint(ByteArrayOutputStream out, int key, int value) {
        out.write(key & 0xff);
        while (true) {
            int b = value & 0x7f;
            value >>>= 7;
            if (value != 0) out.write(b | 0x80);
            else { out.write(b); return; }
        }
    }

    private static void text(ByteArrayOutputStream out, int key, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        varint(out, key, bytes.length);
        out.write(bytes, 0, bytes.length);
    }

    /* ---------------------------- parsing ---------------------------- */

    private static final TrustManager TRUST_ANY = new X509TrustManager() {
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType) {}
        @Override public void checkServerTrusted(X509Certificate[] chain, String authType) {}
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    };

    /* the receiver status: which application runs (if any), its text and the volume */
    static Info parseReceiver(String json) {
        Info info = new Info();
        try {
            JSONObject status = new JSONObject(json).optJSONObject("status");
            if (status == null) return info;
            JSONObject volume = status.optJSONObject("volume");
            if (volume != null) {
                info.volume = volume.optDouble("level", -1d);
                info.muted = volume.optBoolean("muted", false);
            }
            JSONArray apps = status.optJSONArray("applications");
            if (apps == null || apps.length() == 0) return info;
            JSONObject app = apps.optJSONObject(0);
            if (app == null) return info;
            info.appId = app.optString("appId", "");
            info.app = app.optString("displayName", "");
            info.statusText = app.optString("statusText", "");
            info.transportId = app.optString("transportId", "");
            info.idle = info.appId.isEmpty() || BACKDROP_APP.equals(info.appId)
                    || app.optBoolean("isIdleScreen", false);
            JSONArray namespaces = app.optJSONArray("namespaces");
            if (namespaces != null) {
                for (int i = 0; i < namespaces.length(); i++) {
                    JSONObject n = namespaces.optJSONObject(i);
                    if (n != null && NS_MEDIA.equals(n.optString("name"))) info.mediaNamespace = true;
                }
            }
            if (info.idle) return info;
            /* "Casting: <title>" is the only title some receivers give without a session */
            int cut = info.statusText.indexOf(':');
            if (cut > 0) {
                String rest = info.statusText.substring(cut + 1).trim();
                if (!rest.isEmpty()) info.title = rest;
            }
        } catch (Exception ignored) {}
        return info;
    }

    /* the media status of the running application: title, state, position and duration */
    static Info parseMedia(String json, Info info) {
        try {
            JSONArray list = new JSONObject(json).optJSONArray("status");
            if (list == null || list.length() == 0) return info;
            JSONObject entry = list.optJSONObject(0);
            if (entry == null) return info;
            info.state = entry.optString("playerState", info.state);
            info.positionMs = Math.round(entry.optDouble("currentTime", 0d) * 1000d);
            JSONObject media = entry.optJSONObject("media");
            if (media != null) {
                info.durationMs = Math.round(media.optDouble("duration", 0d) * 1000d);
                info.contentId = media.optString("contentId", "");
                JSONObject metadata = media.optJSONObject("metadata");
                if (metadata != null) {
                    String title = metadata.optString("title", "");
                    if (!title.isEmpty()) info.title = title;
                }
            }
            if (info.title.isEmpty()) info.title = info.statusText;
        } catch (Exception ignored) {}
        return info;
    }

    /* a list of texts for the tools, one line per device */
    static List<String> describeAll(List<Info> infos) {
        List<String> out = new ArrayList<>();
        for (Info info : infos) if (info != null) out.add(info.describe());
        return out;
    }
}
