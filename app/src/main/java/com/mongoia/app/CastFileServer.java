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
import java.util.Collections;
import java.util.Locale;

/**
 * Publishes one file on the local network while it is being cast.
 *
 * The Cast protocol never carries the media: the Chromecast fetches the URL itself, and the
 * Default Media Receiver plays a plain http URL from the same Wi-Fi (no certificate needed).
 * So a file of the phone is served from a socket on the Wi-Fi address, under an unguessable
 * one-shot path, only while it is being cast; the server is stopped with the cast.
 */
final class CastFileServer {

    private static ServerSocket server;
    private static Thread thread;
    private static File file;
    private static String token;
    private static String url;

    private CastFileServer() {}

    /** Serves the file and returns the URL the Chromecast has to fetch, or null. */
    static synchronized String serve(Context ctx, File f) {
        stop();
        if (f == null || !f.isFile()) return null;
        String host = lanAddress();
        if (host == null) return null;
        try {
            file = f;
            token = Long.toHexString(new java.security.SecureRandom().nextLong())
                    + Long.toHexString(System.nanoTime());
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(InetAddress.getByName(host), 0), 4);
            url = "http://" + host + ":" + server.getLocalPort() + "/" + token + "/"
                    + android.net.Uri.encode(f.getName());
            android.util.Log.i("MongoIA", "cast file server on " + host + ":" + server.getLocalPort()
                    + " for " + f.getName());
            thread = new Thread(CastFileServer::accept, "mongoia-cast-file");
            thread.setDaemon(true);
            thread.start();
            return url;
        } catch (Exception e) {
            stop();
            return null;
        }
    }

    static synchronized String current() {
        return url;
    }

    static synchronized void stop() {
        try {
            if (server != null) {
                android.util.Log.i("MongoIA", "cast file server stopped");
                server.close();
            }
        } catch (Exception ignored) {}
        server = null;
        thread = null;
        file = null;
        token = null;
        url = null;
    }

    private static void accept() {
        while (true) {
            ServerSocket s;
            try {
                s = server;
                if (s == null || s.isClosed()) return;
                Socket client = s.accept();
                handle(client);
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
            String path = parts.length > 1 ? parts[1] : "";
            long from = -1;
            long to = -1;
            String header;
            while ((header = in.readLine()) != null && !header.isEmpty()) {
                String lower = header.toLowerCase(Locale.ROOT);
                if (lower.startsWith("range:")) {
                    String range = lower.substring(6).trim().replace("bytes=", "");
                    int dash = range.indexOf('-');
                    if (dash >= 0) {
                        String a = range.substring(0, dash).trim();
                        String b = range.substring(dash + 1).trim().split(",")[0].trim();
                        if (!a.isEmpty()) from = Long.parseLong(a);
                        if (!b.isEmpty()) to = Long.parseLong(b);
                    }
                }
            }
            File f = file;
            String t = token;
            OutputStream out = sock.getOutputStream();
            if (f == null || t == null || !path.startsWith("/" + t + "/")) {
                out.write(("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n"
                        + "Connection: close\r\n\r\n").getBytes("ISO-8859-1"));
                return;
            }
            long length = f.length();
            boolean partial = from >= 0 || to >= 0;
            long start = from < 0 ? 0 : from;
            long end = to < 0 ? length - 1 : Math.min(to, length - 1);
            if (start > end || start >= length) {
                out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */"
                        + length + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                        .getBytes("ISO-8859-1"));
                return;
            }
            String type = SharedFileProvider.mimeOf(f.getName());
            StringBuilder head = new StringBuilder();
            if (partial) {
                head.append("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes ")
                        .append(start).append('-').append(end).append('/').append(length)
                        .append("\r\n");
            } else {
                head.append("HTTP/1.1 200 OK\r\n");
            }
            head.append("Content-Type: ").append(type).append("\r\n")
                    .append("Content-Length: ").append(end - start + 1).append("\r\n")
                    .append("Accept-Ranges: bytes\r\nConnection: close\r\n\r\n");
            out.write(head.toString().getBytes("ISO-8859-1"));
            try (FileInputStream fis = new FileInputStream(f)) {
                long skipped = 0;
                while (skipped < start) {
                    long n = fis.skip(start - skipped);
                    if (n <= 0) break;
                    skipped += n;
                }
                byte[] buffer = new byte[64 * 1024];
                long left = end - start + 1;
                while (left > 0) {
                    int read = fis.read(buffer, 0, (int) Math.min(buffer.length, left));
                    if (read < 0) break;
                    out.write(buffer, 0, read);
                    left -= read;
                }
            }
            out.flush();
        } catch (Exception ignored) {}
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
