package com.mongoia.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;

/**
 * A small static file server that lives only while a cast is running.
 *
 * The Cast protocol never carries the media: the Chromecast fetches the URLs itself, and the
 * Default Media Receiver plays a plain http address from the same Wi-Fi (no certificate is
 * involved). So when a file of the phone is cast, its folder is published here: a socket bound
 * to the Wi-Fi address only, on a port the system picks at random, under an unguessable
 * one-shot path, and the server is closed as soon as the cast stops (cast_control stop,
 * cast_disconnect, or another cast).
 */
final class CastFileServer {

    private static ServerSocket server;
    private static Thread thread;
    private static File root;
    private static File served;
    private static byte[] cover;
    private static String coverName;
    private static String token;
    private static String base;
    private static String url;

    private CastFileServer() {}

    /**
     * Publishes the folder of the given file (or the folder itself) and returns the URL of that
     * file, or null when the Wi-Fi address is not available.
     */
    static synchronized String serve(Context ctx, File f) {
        stop();
        if (f == null) return null;
        File dir = f.isDirectory() ? f : f.getParentFile();
        if (dir == null || !dir.isDirectory()) return null;
        String host = lanAddress();
        if (host == null) return null;
        try {
            root = dir;
            served = f;
            token = Long.toHexString(new java.security.SecureRandom().nextLong())
                    + Long.toHexString(System.nanoTime());
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(InetAddress.getByName(host), 0), 16);
            base = "http://" + host + ":" + server.getLocalPort() + "/" + token + "/";
            url = base + android.net.Uri.encode(f.getName());
            android.util.Log.i("MongoIA", "cast web server on " + host + ":"
                    + server.getLocalPort() + " serving " + dir.getName());
            thread = new Thread(CastFileServer::accept, "mongoia-cast-http");
            thread.setDaemon(true);
            thread.start();
            return url;
        } catch (Exception e) {
            stop();
            return null;
        }
    }

    /** The file being cast (whose folder is served), or null when the server is off. */
    static synchronized File servedFile() {
        return server == null ? null : served;
    }

    /** The URL of the file being cast, or null when the server is off. */
    static synchronized String current() {
        return url;
    }

    /** The base URL of the published folder, or null when the server is off. */
    static synchronized String baseUrl() {
        return base;
    }

    /**
     * Publishes the cover art of the file being cast under the same one-shot path (it is not
     * written to the folder: it is served from memory). Returns its URL, or null.
     */
    static synchronized String serveCover(byte[] data, String name) {
        if (server == null || base == null || data == null || data.length == 0
                || name == null || name.isEmpty()) {
            return null;
        }
        cover = data;
        coverName = name;
        return base + name;
    }

    static synchronized void stop() {
        try {
            if (server != null) {
                android.util.Log.i("MongoIA", "cast web server stopped");
                server.close();
            }
        } catch (Exception ignored) {}
        server = null;
        thread = null;
        root = null;
        served = null;
        cover = null;
        coverName = null;
        token = null;
        base = null;
        url = null;
    }

    private static void accept() {
        while (true) {
            try {
                ServerSocket s = server;
                if (s == null || s.isClosed()) return;
                final Socket client = s.accept();
                /* one thread per request: a slow or long transfer must not block the others
                   (the Chromecast keeps several connections open while it plays) */
                Thread worker = new Thread(() -> handle(client), "mongoia-cast-req");
                worker.setDaemon(true);
                worker.start();
            } catch (Exception e) {
                return;
            }
        }
    }

    private static void handle(Socket client) {
        try (Socket sock = client) {
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(sock.getInputStream(), "ISO-8859-1"));
            String request = in.readLine();
            if (request == null) return;
            String[] parts = request.split(" ");
            boolean head = "HEAD".equalsIgnoreCase(parts[0]);
            String path = parts.length > 1 ? parts[1] : "";
            String rangeHeader = null;
            String header;
            while ((header = in.readLine()) != null && !header.isEmpty()) {
                if (header.toLowerCase(Locale.ROOT).startsWith("range:")) {
                    rangeHeader = header.substring(6);
                }
            }
            OutputStream out = sock.getOutputStream();
            File dir = root;
            String t = token;
            if (dir == null || t == null || !path.startsWith("/" + t + "/")) {
                send(out, "404 Not Found", "text/plain", "not found".getBytes("UTF-8"), null,
                        head, 0, 0, 0);
                return;
            }
            String rel = path.substring(t.length() + 2);
            int cut = rel.indexOf('?');
            if (cut >= 0) rel = rel.substring(0, cut);
            String name = java.net.URLDecoder.decode(rel, "UTF-8");
            byte[] art = cover;
            if (art != null && name.equals(coverName)) {
                send(out, "200 OK", SharedFileProvider.mimeOf(name), art, null, head, 0, 0, 0);
                return;
            }
            File target = insideRoot(dir, name);
            if (target == null) {
                send(out, "404 Not Found", "text/plain", "not found".getBytes("UTF-8"), null,
                        head, 0, 0, 0);
                return;
            }
            if (target.isDirectory()) {
                byte[] html = listing(target, "/" + t + "/" + name).getBytes("UTF-8");
                send(out, "200 OK", "text/html; charset=utf-8", html, null, head, 0, 0, 0);
                return;
            }
            long length = target.length();
            long from = 0;
            long to = length - 1;
            long[] range = parseRange(rangeHeader, length);
            if (range != null) {
                from = Math.max(0, range[0]);
                to = range[1] < 0 ? length - 1 : Math.min(range[1], length - 1);
                if (from > to || from >= length) {
                    send(out, "416 Range Not Satisfiable", "text/plain", new byte[0], null, head,
                            from, to, length);
                    return;
                }
            }
            send(out, range != null ? "206 Partial Content" : "200 OK",
                    typeOf(target.getName()), null, target, head, from, to, length);
        } catch (Exception ignored) {}
    }

    /* body != null sends those bytes; otherwise the range of the file is streamed */
    private static void send(OutputStream out, String status, String type, byte[] body, File file,
                             boolean head, long from, long to, long length) throws Exception {
        long size = body != null ? body.length : Math.max(0, to - from + 1);
        StringBuilder h = new StringBuilder("HTTP/1.1 ").append(status).append("\r\n")
                .append("Content-Type: ").append(type).append("\r\n")
                .append("Content-Length: ").append(size).append("\r\n")
                .append("Accept-Ranges: bytes\r\nConnection: close\r\n");
        if (status.startsWith("206") || status.startsWith("416")) {
            if (status.startsWith("416")) {
                h.append("Content-Range: bytes */").append(length).append("\r\n");
            } else {
                h.append("Content-Range: bytes ").append(from).append('-').append(to).append('/')
                        .append(length).append("\r\n");
            }
        }
        h.append("\r\n");
        out.write(h.toString().getBytes("ISO-8859-1"));
        if (head) {
            out.flush();
            return;
        }
        if (body != null) {
            out.write(body);
        } else {
            try (FileInputStream fis = new FileInputStream(file)) {
                long skipped = 0;
                while (skipped < from) {
                    long n = fis.skip(from - skipped);
                    if (n <= 0) break;
                    skipped += n;
                }
                byte[] buffer = new byte[64 * 1024];
                long left = to - from + 1;
                while (left > 0) {
                    int read = fis.read(buffer, 0, (int) Math.min(buffer.length, left));
                    if (read < 0) break;
                    out.write(buffer, 0, read);
                    left -= read;
                }
            }
        }
        out.flush();
    }

    /* the Content-Type of a served file: Android's MimeTypeMap says audio/mpeg for .m4a, which
       is wrong (it is an MP4 container) */
    static String typeOf(String name) {
        if (name == null) return "application/octet-stream";
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".m4a") || lower.endsWith(".aac") || lower.endsWith(".m4b")) {
            return "audio/mp4";
        }
        if (lower.endsWith(".m4v")) return "video/mp4";
        return SharedFileProvider.mimeOf(name);
    }

    /* {start, end} of a Range header ("bytes=a-b", "bytes=a-", "bytes=-n"), or null; end is -1
       when the header leaves it open */
    static long[] parseRange(String header, long length) {
        if (header == null) return null;
        String value = header.trim().toLowerCase(Locale.ROOT).replace("bytes=", "").trim();
        int dash = value.indexOf('-');
        if (dash < 0) return null;
        String a = value.substring(0, dash).trim();
        String b = value.substring(dash + 1).split(",")[0].trim();
        try {
            long start;
            long end;
            if (a.isEmpty()) {
                long tail = Long.parseLong(b);
                start = Math.max(0, length - tail);
                end = length - 1;
            } else {
                start = Long.parseLong(a);
                end = b.isEmpty() ? -1 : Long.parseLong(b);
            }
            if (length > 0 && end >= length) end = length - 1;
            return new long[]{start, end};
        } catch (Exception e) {
            return null;
        }
    }

    /* the file under the published folder, or null when the path escapes it */
    static File insideRoot(File dir, String relative) {
        if (dir == null || relative == null) return null;
        String rel = relative.trim();
        while (rel.startsWith("/")) rel = rel.substring(1);
        if (rel.contains("..")) return null;
        try {
            File f = rel.isEmpty() ? dir : new File(dir, rel);
            String basePath = dir.getCanonicalPath();
            String candidate = f.getCanonicalPath();
            if (!candidate.equals(basePath) && !candidate.startsWith(basePath + File.separator)) {
                return null;
            }
            return f.exists() ? f : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** The subfolders inside the folder that would be published (empty when there are none). */
    static java.util.List<String> subfolders(File dir) {
        java.util.List<String> out = new java.util.ArrayList<>();
        File[] files = dir == null ? null : dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) out.add(f.getName());
            }
        }
        Collections.sort(out);
        return out;
    }

    /* a plain index of the folder, so the address is also browsable on the network */
    private static String listing(File dir, String urlPrefix) {
        StringBuilder sb = new StringBuilder("<!doctype html><meta charset=utf-8><title>")
                .append(dir.getName()).append("</title><h1>").append(dir.getName())
                .append("</h1><ul>");
        File[] files = dir.listFiles();
        if (files != null) {
            Arrays.sort(files);
            for (File f : files) {
                String name = f.getName() + (f.isDirectory() ? "/" : "");
                sb.append("<li><a href=\"").append(urlPrefix).append(name).append("\">")
                        .append(name).append("</a>");
                if (f.isFile()) sb.append(" (").append(f.length()).append(" bytes)");
                sb.append("</li>");
            }
        }
        return sb.append("</ul>").toString();
    }

    /* the Wi-Fi address of the phone, or null */
    static String lanAddress() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress address : Collections.list(ni.getInetAddresses())) {
                    if (address instanceof Inet4Address && address.isSiteLocalAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }
}
