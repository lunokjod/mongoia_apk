package com.mongoia.app;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import androidx.mediarouter.media.MediaRouteSelector;
import androidx.mediarouter.media.MediaRouter;

import com.google.android.gms.cast.MediaError;
import com.google.android.gms.cast.MediaInfo;
import com.google.android.gms.cast.MediaLoadRequestData;
import com.google.android.gms.cast.MediaMetadata;
import com.google.android.gms.cast.MediaSeekOptions;
import com.google.android.gms.cast.MediaStatus;
import com.google.android.gms.cast.framework.CastContext;
import com.google.android.gms.cast.framework.CastSession;
import com.google.android.gms.cast.framework.media.RemoteMediaClient;
import com.google.android.gms.common.api.PendingResult;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Google Cast (Chromecast): find the devices on the Wi-Fi, connect to one, send a media URL to
 * its Default Media Receiver and drive the playback.
 *
 * The Cast SDK and the MediaRouter only answer on the main thread (CastContext, MediaRouter and
 * CastSession throw "Must be called from the main thread" anywhere else), while the tools run on
 * the request thread and the waits cannot block the UI thread. So every call into the SDK goes
 * through {@link #onMain(Callable)}, which returns plain values (strings, numbers, booleans), and
 * a command that returns a PendingResult is started on the main thread and awaited off it.
 */
final class CastController {

    /* how long the discovery of Chromecast devices is given (mDNS is slow, and the Cast framework
       stops discovering as soon as its callback is removed, so it is kept while connecting) */
    private static final long DISCOVERY_WAIT_MS = 8000;
    /* how long one connection attempt is given */
    private static final long CONNECT_WAIT_MS = 7000;
    /* how long a command (play, pause, seek...) waits for the receiver to answer */
    private static final long COMMAND_WAIT_MS = 8000;
    /* how long the Cast SDK is given to rejoin a receiver that is still running (it keeps
       playing after MongoIA is closed, so it is usually ours and must not be taken over) */
    private static final long REJOIN_WAIT_MS = 3000;
    /* a task posted to the main thread is a plain SDK call: it must answer at once */
    private static final long MAIN_WAIT_MS = 5000;

    /* shared preferences: the title of the media MongoIA cast last and the model name that
       the Cast provider uses to describe the device while nothing is running on it */
    private static final String PREFS = "cast";
    private static final String KEY_LAST = "last_cast";
    private static final String KEY_MODEL = "model_";
    private static final String KEY_IP = "ip_";
    private static final String IDLE_RECEIVER = "Default Media Receiver";

    private static final String NOT_CONNECTED =
            "No Chromecast is connected. Use cast_list to see the devices and cast_connect to "
                    + "connect to one first.";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private CastController() {}

    /* one Cast device as plain data: the RouteInfo itself is only touched on the main thread */
    private static final class Device {
        final String name;
        final String description;

        Device(String name, String description) {
            this.name = name == null ? "Chromecast" : name;
            this.description = description == null ? "" : description;
        }
    }

    /* ---------------------------- the tools ---------------------------- */

    /** cast_list: the Chromecast devices found on the network. */
    static String list(Context ctx) throws Exception {
        List<Device> devices = discover(ctx, DISCOVERY_WAIT_MS);
        if (devices.isEmpty()) {
            /* the mDNS discovery does not always deliver: the devices of earlier sessions are
               still known by address, and the Cast v2 probe reads them without a session */
            String known = knownDevices(ctx);
            if (known != null) return known;
            return NO_DEVICES;
        }
        String connected = connectedDevice(ctx);
        StringBuilder sb = new StringBuilder("Chromecast devices found:");
        for (Device d : devices) {
            sb.append("\n- ").append(d.name);
            if (!d.description.isEmpty()) sb.append(" (").append(d.description).append(')');
            if (d.name.equalsIgnoreCase(String.valueOf(connected))) {
                sb.append(" [connected]");
                continue;
            }
            CastProbe.Info info = probe(ctx, d.name);
            if (info != null && !info.idle) {
                sb.append(" · ").append(info.describe().substring(info.describe().indexOf(':') + 1).trim());
            }
        }
        return sb.toString();
    }

    /** cast_connect: connects to the device whose name matches (a part of it is enough). */
    static String connect(Context ctx, String wanted, boolean force) throws Exception {
        CastContext cc = castContext(ctx);
        MediaRouter router = router(ctx);
        keepDiscovering(ctx);
        {
            List<Device> devices = discover(ctx, DISCOVERY_WAIT_MS);
            if (devices.isEmpty()) return NO_DEVICES;
            int index = pick(devices, wanted);
            if (index < 0) {
                StringBuilder sb = new StringBuilder("No Chromecast named '").append(wanted)
                        .append("'. Available:");
                for (Device d : devices) sb.append("\n- ").append(d.name);
                return sb.toString();
            }
            String name = devices.get(index).name;
            String connected = connectedDevice(ctx);
            if (name.equalsIgnoreCase(String.valueOf(connected))) {
                rememberModel(ctx, name);
                return "Already connected to " + name + ".";
            }
            String busy = busyWith(devices.get(index).description, deviceModel(ctx, name));
            /* what may be playing is what MongoIA itself sent before (the receiver keeps running
               when the app goes away): taking it back interrupts nothing, so only something that
               is not ours stops the connection */
            if (busy != null && !ours(ctx, busy)) {
                if (awaitSession(ctx, REJOIN_WAIT_MS)) return "Connected to " + name + ".";
                if (!force) {
                    CastProbe.Info info = probe(ctx, name);
                    String detail = info != null && !info.idle
                            ? " " + info.describe()
                            : " It says: " + busy + ".";
                    return name + " is in use." + detail + " It can be controlled without "
                            + "connecting: cast_control sends pause, play, seek, stop, mute, unmute "
                            + "and volume to the app that is playing there. Connecting MongoIA "
                            + "replaces that app and cuts its playback, so only call it again with "
                            + "force=true when the user asks for it.";
                }
            }
            /* the plain MediaRouter selection first (what the Cast button does)... */
            int position = index;
            onMain(() -> {
                MediaRouter.RouteInfo route = routeAt(router, selector(cc), position);
                if (route != null) router.selectRoute(route);
                return null;
            });
            if (awaitSession(ctx, CONNECT_WAIT_MS)) {
                rememberModel(ctx, name);
                return "Connected to " + name + ".";
            }
            /* ...and if the Cast service does not pick it up, the same session start the Cast
               dialog performs, which goes by the route id */
            boolean started = onMain(() -> {
                MediaRouter.RouteInfo route = routeAt(router, selector(cc), position);
                if (route == null) return false;
                Intent intent = new Intent();
                intent.putExtra("CAST_INTENT_TO_CAST_ROUTE_ID_KEY", route.getId());
                intent.putExtra("CAST_INTENT_TO_CAST_DEVICE_NAME_KEY", name);
                intent.putExtra("CAST_INTENT_TO_CAST_NO_TOAST_KEY", true);
                cc.getSessionManager().startSession(intent);
                return true;
            });
            if (started && awaitSession(ctx, CONNECT_WAIT_MS)) {
                rememberModel(ctx, name);
                return "Connected to " + name + ".";
            }
            return "Could not connect to " + name + ". Check that it is on and on the same "
                    + "Wi-Fi network.";
        }
    }

    /** cast_disconnect: leaves the device (what was playing carries on, use cast_control stop). */
    static String disconnect(Context ctx) throws Exception {
        String name = connectedDevice(ctx);
        if (name == null) return "No Chromecast is connected.";
        CastContext cc = castContext(ctx);
        onMain(() -> {
            /* false: the receiver application is left running, so the playback is not cut */
            cc.getSessionManager().endCurrentSession(false);
            return null;
        });
        CastFileServer.stop();
        return "Disconnected from " + name + "; what was playing carries on. Use cast_control "
                + "stop to stop it.";
    }

    /** cast_play: sends a media URL (or a file of the phone, which is published on the Wi-Fi). */
    static String play(Context ctx, String url, String title, String contentType) throws Exception {
        if (url == null || url.trim().isEmpty()) return "Error: the media URL is required.";
        String clean = url.trim();
        String target = clean;
        String localName = null;
        File local = null;
        if (clean.startsWith("http://") || clean.startsWith("https://")) {
            /* the Chromecast fetches the media: http is fine on the local network, anything
               else has to be https */
            if (clean.startsWith("http://") && !isLocalHost(clean)) {
                return "Error: only https media URLs can be cast from outside the local network.";
            }
        } else {
            /* a file of the phone: it is served on the Wi-Fi for the Chromecast to fetch */
            local = PhoneTools.castFile(ctx, clean);
            if (local == null || !local.isFile()) {
                return "Error: no such file: " + clean + ". Give an https URL or a path of a file "
                        + "on the phone (e.g. Download/MongoIA/song.mp3).";
            }
            /* the whole folder is published on the Wi-Fi, so the file has to be alone in a
               folder of its own: a folder with subfolders would expose them too */
            File dir = local.getParentFile();
            java.util.List<String> subs = CastFileServer.subfolders(dir);
            if (!subs.isEmpty()) {
                String where = folderName(dir);
                StringBuilder names = new StringBuilder();
                for (int i = 0; i < subs.size() && i < 3; i++) {
                    if (i > 0) names.append(", ");
                    names.append(subs.get(i)).append('/');
                }
                if (subs.size() > 3) names.append(", ...");
                return "Error: the folder '" + where + "' has subfolders (" + names + ") and the "
                        + "whole folder would be served on the Wi-Fi. A cast file has to be alone "
                        + "in a folder without subfolders: put it in its own folder (for example "
                        + "Download/MongoIA/" + baseName(local.getName()) + "/" + local.getName()
                        + ") and cast it again.";
            }
            String served = CastFileServer.serve(ctx, local);
            if (served == null) {
                return "Error: the file could not be published on the Wi-Fi network.";
            }
            target = served;
            localName = local.getName();
        }
        String device = connectedDevice(ctx);
        if (device == null) return NOT_CONNECTED;
        String type = contentType != null && !contentType.trim().isEmpty()
                ? contentType.trim() : contentTypeOf(target);
        boolean audio = type.startsWith("audio/");
        MediaMetadata metadata = new MediaMetadata(audio
                ? MediaMetadata.MEDIA_TYPE_MUSIC_TRACK : MediaMetadata.MEDIA_TYPE_MOVIE);
        /* the tags of the file go to the television as the metadata of what is playing: the title
           the user gave wins, then the tag, then the file name */
        MediaTags tags = local != null ? MediaTags.read(local) : new MediaTags();
        String shown = title == null ? "" : title.trim();
        if (shown.isEmpty()) shown = tags.title;
        if (shown.isEmpty() && localName != null) shown = localName;
        if (!shown.isEmpty()) metadata.putString(MediaMetadata.KEY_TITLE, shown);
        if (!tags.artist.isEmpty()) metadata.putString(MediaMetadata.KEY_ARTIST, tags.artist);
        if (!tags.album.isEmpty()) metadata.putString(MediaMetadata.KEY_ALBUM_TITLE, tags.album);
        if (!tags.albumArtist.isEmpty()) {
            metadata.putString(MediaMetadata.KEY_ALBUM_ARTIST, tags.albumArtist);
        }
        if (!tags.composer.isEmpty()) metadata.putString(MediaMetadata.KEY_COMPOSER, tags.composer);
        putNumber(metadata, MediaMetadata.KEY_TRACK_NUMBER, tags.track);
        putNumber(metadata, MediaMetadata.KEY_DISC_NUMBER, tags.disc);
        putYear(metadata, MediaMetadata.KEY_RELEASE_DATE, tags.year);
        /* the cover art embedded in the file goes to the television through the cast server
           (the receiver fetches it by URL); nothing is written to the folder */
        if (tags.art != null && !tags.artName.isEmpty()) {
            String coverUrl = CastFileServer.serveCover(tags.art, tags.artName);
            if (coverUrl != null) {
                try {
                    metadata.addImage(new com.google.android.gms.common.images.WebImage(
                            android.net.Uri.parse(coverUrl)));
                } catch (Exception ignored) {}
            }
        }
        MediaInfo info = new MediaInfo.Builder(target)
                .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                .setContentType(type)
                .setMetadata(metadata)
                .build();
        MediaLoadRequestData request = new MediaLoadRequestData.Builder()
                .setMediaInfo(info)
                .setAutoplay(true)
                .build();
        PendingResult<RemoteMediaClient.MediaChannelResult> pending = onMain(() -> {
            RemoteMediaClient client = clientOnMain(ctx);
            return client == null ? null : client.load(request);
        });
        if (pending == null) return NOT_CONNECTED;
        String failure = command(pending);
        if (failure != null) return failure;
        String label = shown.isEmpty() ? (localName != null ? localName : clean) : shown;
        remember(ctx, label);
        String by = tags.artist.isEmpty() ? "" : " by " + tags.artist;
        return "Playing " + label + by + " on " + device + " (" + type + ").";
    }

    /** cast_control: play, pause, stop, mute, unmute, seek (seconds) or volume (0-100). */
    static String control(Context ctx, String action, double value, String wanted) throws Exception {
        String a = action == null ? "" : action.trim().toLowerCase(Locale.ROOT);
        String device = connectedDevice(ctx);
        if (device == null) {
            /* no session of ours: the command goes to the application that is running on the
               device, over the Cast v2 socket, so nothing that is playing is replaced (this is
               what another phone with the same app does when it joins the session) */
            String other = controlOther(ctx, a, value, wanted);
            if (other != null) return other;
            return NOT_CONNECTED;
        }
        switch (a) {
            case "play":
            case "resume": {
                PendingResult<RemoteMediaClient.MediaChannelResult> pending = onMain(() -> {
                    RemoteMediaClient client = clientOnMain(ctx);
                    return client == null ? null : client.play();
                });
                if (pending == null) return "Nothing is loaded on the Chromecast.";
                String failure = command(pending);
                return failure != null ? failure : "Resumed the playback on " + device + ".";
            }
            case "pause": {
                PendingResult<RemoteMediaClient.MediaChannelResult> pending = onMain(() -> {
                    RemoteMediaClient client = clientOnMain(ctx);
                    return client == null ? null : client.pause();
                });
                if (pending == null) return "Nothing is loaded on the Chromecast.";
                String failure = command(pending);
                return failure != null ? failure : "Paused the playback on " + device + ".";
            }
            case "stop": {
                PendingResult<RemoteMediaClient.MediaChannelResult> pending = onMain(() -> {
                    RemoteMediaClient client = clientOnMain(ctx);
                    return client == null ? null : client.stop();
                });
                if (pending == null) return "Nothing is loaded on the Chromecast.";
                String failure = command(pending);
                /* nothing is streaming any more: the file of the phone stops being served */
                if (failure == null) CastFileServer.stop();
                return failure != null ? failure : "Stopped the playback on " + device + ".";
            }
            case "mute":
            case "unmute": {
                boolean mute = "mute".equals(a);
                onMain(() -> {
                    CastSession session = sessionOnMain(ctx);
                    if (session != null) session.setMute(mute);
                    return null;
                });
                return mute ? "Muted " + device + "." : "Unmuted " + device + ".";
            }
            case "volume": {
                double fraction = volumeFraction(value);
                onMain(() -> {
                    CastSession session = sessionOnMain(ctx);
                    if (session != null) session.setVolume(fraction);
                    return null;
                });
                return "Volume set to " + Math.round(fraction * 100) + "% on " + device + ".";
            }
            case "seek": {
                long ms = Math.max(0L, Math.round(value * 1000d));
                PendingResult<RemoteMediaClient.MediaChannelResult> pending = onMain(() -> {
                    RemoteMediaClient client = clientOnMain(ctx);
                    return client == null ? null
                            : client.seek(new MediaSeekOptions.Builder().setPosition(ms).build());
                });
                if (pending == null) return "Nothing is loaded on the Chromecast.";
                String failure = command(pending);
                return failure != null ? failure : "Jumped to " + duration(ms) + " on " + device + ".";
            }
            default:
                return "Error: unknown action '" + action
                        + "'. Use play, pause, stop, mute, unmute, volume (0-100) or seek (seconds).";
        }
    }

    /** cast_status: the connected device and what is playing. */
    static String status(Context ctx) throws Exception {
        String foreign = statusOfOthers(ctx);
        if (foreign != null) return foreign;
        return onMain(() -> {
            CastSession session = sessionOnMain(ctx);
            if (session == null) return NOT_CONNECTED;
            StringBuilder sb = new StringBuilder("Connected to ")
                    .append(session.getCastDevice().getFriendlyName());
            try {
                sb.append(" · volume ").append(Math.round(session.getVolume() * 100)).append('%');
                if (session.isMute()) sb.append(" (muted)");
            } catch (Exception ignored) {}
            RemoteMediaClient client = session.getRemoteMediaClient();
            if (client == null) return sb.toString() + " · nothing is playing.";
            int state = client.getPlayerState();
            if (state == MediaStatus.PLAYER_STATE_IDLE) {
                MediaStatus mediaStatus = client.getMediaStatus();
                if (mediaStatus != null && mediaStatus.getIdleReason() == MediaStatus.IDLE_REASON_ERROR) {
                    return sb.toString() + " · the last media failed to load.";
                }
                return sb.toString() + " · nothing is playing.";
            }
            MediaInfo info = client.getMediaInfo();
            String title = null;
            if (info != null && info.getMetadata() != null) {
                title = info.getMetadata().getString(MediaMetadata.KEY_TITLE);
            }
            if (title == null && info != null) title = info.getContentId();
            sb.append(" · ").append(stateName(state));
            if (title != null && !title.isEmpty()) sb.append(" '").append(title).append('\'');
            long duration = client.getStreamDuration();
            long position = client.getApproximateStreamPosition();
            if (duration > 0) {
                sb.append(" (").append(duration(position)).append(" / ")
                        .append(duration(duration)).append(')');
            }
            return sb.toString();
        });
    }

    /* the devices of earlier sessions (their address is kept) with what they are playing */
    private static String knownDevices(Context ctx) throws Exception {
        try {
            android.content.SharedPreferences prefs =
                    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            StringBuilder sb = null;
            for (String key : prefs.getAll().keySet()) {
                if (!key.startsWith(KEY_IP)) continue;
                String device = key.substring(KEY_IP.length());
                CastProbe.Info info = CastProbe.read(String.valueOf(prefs.getString(key, "")));
                String line = info == null
                        ? "- " + device + " (no answer)"
                        : "- " + device + " · " + info.describe().substring(info.describe().indexOf(':') + 1).trim();
                if (sb == null) sb = new StringBuilder("The discovery found nothing; devices known from earlier sessions:");
                sb.append('\n').append(line);
            }
            return sb == null ? null : sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /* sends the command to a device that is playing something without a session of ours; null
       when there is no such device (then the caller answers NOT_CONNECTED) */
    private static String controlOther(Context ctx, String action, double value, String wanted)
            throws Exception {
        switch (action) {
            case "play": case "resume": case "pause": case "stop": case "seek":
            case "mute": case "unmute": case "volume":
                break;
            default:
                return null;
        }
        String device = wanted == null ? "" : wanted.trim();
        if (device.isEmpty()) {
            /* no device named: the one whose address is known, when there is only one */
            for (String key : keysWithPrefix(ctx, KEY_IP)) device = key.substring(KEY_IP.length());
        }
        if (device.isEmpty()) return null;
        String host = deviceHost(ctx, device);
        if (host.isEmpty()) return null;
        CastProbe.Info info = CastProbe.command(host, action, value);
        if (info == null) return null;
        if ("stop".equals(action)) CastFileServer.stop();
        info.device = device;
        return acting(action, value) + " on " + info.describe();
    }

    private static String acting(String action, double value) {
        switch (action) {
            case "play": case "resume": return "Resumed the playback";
            case "pause": return "Paused the playback";
            case "stop": return "Stopped the playback";
            case "seek": return "Jumped to " + duration(Math.max(0L, Math.round(value * 1000d)));
            case "mute": return "Muted";
            case "unmute": return "Unmuted";
            default: return "Volume set to " + Math.round(Math.max(0d, Math.min(100d, value))) + "%";
        }
    }

    private static java.util.List<String> keysWithPrefix(Context ctx, String prefix) {
        java.util.List<String> keys = new ArrayList<>();
        try {
            for (String key : ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getAll().keySet()) {
                if (key.startsWith(prefix)) keys.add(key);
            }
        } catch (Exception ignored) {}
        return keys;
    }

    /* with no session of ours: what the devices we know are playing, read without touching
       them; null when none of them answers */
    private static String statusOfOthers(Context ctx) throws Exception {
        if (connectedDevice(ctx) != null) return null;
        try {
            android.content.SharedPreferences prefs =
                    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            StringBuilder sb = null;
            for (String key : prefs.getAll().keySet()) {
                if (!key.startsWith(KEY_IP)) continue;
                CastProbe.Info info = CastProbe.read(String.valueOf(prefs.getString(key, "")));
                if (info == null) continue;
                info.device = key.substring(KEY_IP.length());
                if (sb == null) sb = new StringBuilder(info.describe());
                else sb.append('\n').append(info.describe());
            }
            return sb == null ? null : sb.append(" (not connected: read over the network, "
                    + "nothing was interrupted)").toString();
        } catch (Exception e) {
            return null;
        }
    }

    /* ---------------------------- main thread helpers ---------------------------- */

    private static final String NO_DEVICES = "No Chromecast devices found on this network. Check "
            + "that the phone is on the same Wi-Fi as the Chromecast and that it is switched on.";

    private static CastContext castContext(Context ctx) throws Exception {
        return onMain(() -> CastContext.getSharedInstance(ctx));
    }

    private static MediaRouter router(Context ctx) throws Exception {
        return onMain(() -> MediaRouter.getInstance(ctx));
    }

    /* both must be called on the main thread */
    private static MediaRouteSelector selector(CastContext cc) {
        return cc.getMergedSelector();
    }

    /* the callback that asks the Cast provider for its mDNS discovery, kept registered: the
       provider stops discovering as soon as it is removed, and one call is not enough time for
       it to deliver a device (a torn down and restarted discovery often finds nothing at all),
       so keeping it registered makes the calls after the first one instant */
    private static MediaRouter.Callback discoveryCallback;
    private static MediaRouteSelector discoverySelector;

    private static void keepDiscovering(Context ctx) throws Exception {
        CastContext cc = castContext(ctx);
        MediaRouter router = router(ctx);
        onMain(() -> {
            MediaRouteSelector sel = selector(cc);
            if (discoveryCallback != null && sel.equals(discoverySelector)) return null;
            if (discoveryCallback != null) router.removeCallback(discoveryCallback);
            discoveryCallback = watching();
            discoverySelector = sel;
            router.addCallback(sel, discoveryCallback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY);
            return null;
        });
    }

    /* the Cast route at the given position of the selector, or null (call on the main thread) */
    private static MediaRouter.RouteInfo routeAt(MediaRouter router, MediaRouteSelector selector,
                                               int index) {
        List<MediaRouter.RouteInfo> routes = new ArrayList<>();
        for (MediaRouter.RouteInfo r : router.getRoutes()) {
            if (r.isEnabled() && r.matchesSelector(selector)) routes.add(r);
        }
        return index >= 0 && index < routes.size() ? routes.get(index) : null;
    }

    /* call on the main thread */
    private static CastSession sessionOnMain(Context ctx) throws Exception {
        CastContext cc = CastContext.getSharedInstance(ctx);
        CastSession session = cc.getSessionManager().getCurrentCastSession();
        return session != null && session.isConnected() ? session : null;
    }

    /* call on the main thread */
    private static RemoteMediaClient clientOnMain(Context ctx) throws Exception {
        CastSession session = sessionOnMain(ctx);
        return session == null ? null : session.getRemoteMediaClient();
    }

    /* the name of the connected device, or null (safe from any thread) */
    private static String connectedDevice(Context ctx) throws Exception {
        return onMain(() -> {
            CastSession session = sessionOnMain(ctx);
            return session == null ? null : String.valueOf(session.getCastDevice().getFriendlyName());
        });
    }

    private static MediaRouter.Callback watching() {
        return new MediaRouter.Callback() {
            @Override
            public void onRouteAdded(MediaRouter r, MediaRouter.RouteInfo route) {}
        };
    }

    /* the Cast devices MediaRouter knows right now, as plain data */
    private static List<Device> devices(Context ctx) throws Exception {
        return onMain(() -> {
            CastContext cc = CastContext.getSharedInstance(ctx);
            MediaRouter router = MediaRouter.getInstance(ctx);
            MediaRouteSelector selector = cc.getMergedSelector();
            List<Device> out = new ArrayList<>();
            for (MediaRouter.RouteInfo r : router.getRoutes()) {
                if (r.isEnabled() && r.matchesSelector(selector)) {
                    out.add(new Device(r.getName() == null ? null : r.getName().toString(),
                            r.getDescription() == null ? null : r.getDescription().toString()));
                }
            }
            return out;
        });
    }

    /* waits for the devices to appear; the discovery must already be running (the caller added
       its callback with CALLBACK_FLAG_REQUEST_DISCOVERY) */
    private static List<Device> awaitDevices(Context ctx, long waitMs) throws Exception {
        long deadline = System.currentTimeMillis() + waitMs;
        List<Device> found = devices(ctx);
        while (found.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(300);
            found = devices(ctx);
        }
        return found;
    }

    /* asks for the discovery (kept registered) and waits for a device; the first call of a
       process can take the two rounds, the ones after it answer at once */
    private static List<Device> discover(Context ctx, long waitMs) throws Exception {
        keepDiscovering(ctx);
        List<Device> found = awaitDevices(ctx, waitMs);
        if (found.isEmpty()) found = awaitDevices(ctx, waitMs);
        return found;
    }

    /* true when a session is connected */
    private static boolean awaitSession(Context ctx, long waitMs) throws Exception {
        long deadline = System.currentTimeMillis() + waitMs;
        while (System.currentTimeMillis() < deadline) {
            if (connectedDevice(ctx) != null) return true;
            Thread.sleep(300);
        }
        return connectedDevice(ctx) != null;
    }

    private static int pick(List<Device> devices, String wanted) {
        String w = wanted == null ? "" : wanted.trim().toLowerCase(Locale.ROOT);
        if (w.isEmpty()) return devices.size() == 1 ? 0 : -1;
        for (int i = 0; i < devices.size(); i++) {
            if (devices.get(i).name.toLowerCase(Locale.ROOT).equals(w)) return i;
        }
        for (int i = 0; i < devices.size(); i++) {
            String name = devices.get(i).name.toLowerCase(Locale.ROOT);
            if (name.contains(w) || w.contains(name)) return i;
        }
        return -1;
    }

    /* null when the receiver accepted the command, the error text otherwise (awaited off main) */
    private static String command(PendingResult<RemoteMediaClient.MediaChannelResult> pending)
            throws Exception {
        RemoteMediaClient.MediaChannelResult result =
                pending.await(COMMAND_WAIT_MS, TimeUnit.MILLISECONDS);
        if (result == null) return "The Chromecast did not answer in time.";
        if (result.getStatus() != null && !result.getStatus().isSuccess()) {
            return "The Chromecast refused the command: " + reason(result);
        }
        if (result.getMediaError() != null) {
            return "The Chromecast refused the command: " + reason(result);
        }
        return null;
    }

    /* what the receiver answered, with the media error when the request reached it but failed
       (the status message of a refused command is usually empty) */
    private static String reason(RemoteMediaClient.MediaChannelResult result) {
        MediaError error = result.getMediaError();
        StringBuilder sb = new StringBuilder();
        if (result.getStatus() != null && result.getStatus().getStatusMessage() != null) {
            sb.append(result.getStatus().getStatusMessage());
        }
        if (error != null) {
            if (sb.length() > 0) sb.append(" · ");
            if (error.getType() != null) sb.append(error.getType());
            if (error.getReason() != null) {
                if (sb.length() > 0 && error.getType() != null) sb.append(" / ");
                sb.append(error.getReason());
            }
            if (error.getDetailedErrorCode() != null) {
                sb.append(" (").append(error.getDetailedErrorCode()).append(')');
            }
        }
        return sb.length() == 0 ? "no reason given" : sb.toString();
    }

    private static String stateName(int state) {
        switch (state) {
            case MediaStatus.PLAYER_STATE_PLAYING: return "playing";
            case MediaStatus.PLAYER_STATE_PAUSED: return "paused";
            case MediaStatus.PLAYER_STATE_BUFFERING: return "buffering";
            case MediaStatus.PLAYER_STATE_LOADING: return "loading";
            default: return "idle";
        }
    }

    /* true when the URL points at a private address (the Wi-Fi of the house) */
    static boolean isLocalHost(String url) {
        try {
            String host = new java.net.URL(url).getHost();
            if (host == null) return false;
            if ("localhost".equalsIgnoreCase(host)) return true;
            String own = CastFileServer.lanAddress();
            if (own != null && own.equals(host)) return true;
            String[] parts = host.split("\\.");
            if (parts.length != 4) return false;
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            return a == 10 || (a == 192 && b == 168) || (a == 172 && b >= 16 && b <= 31);
        } catch (Exception e) {
            return false;
        }
    }

    /** The file of the phone whose folder is being served for the cast, or null. */
    static java.io.File castFileNow() {
        return CastFileServer.servedFile();
    }

    /** {position, duration} of what is playing on the device, in ms; null when unknown. */
    static long[] progress(Context ctx) {
        try {
            long[] mine = onMain(() -> {
                RemoteMediaClient client = clientOnMain(ctx);
                if (client == null) return null;
                int state = client.getPlayerState();
                if (state == MediaStatus.PLAYER_STATE_IDLE) return null;
                return new long[]{client.getApproximateStreamPosition(), client.getStreamDuration()};
            });
            if (mine != null && mine[1] > 0) return mine;
            for (String key : keysWithPrefix(ctx, KEY_IP)) {
                CastProbe.Info info = CastProbe.read(
                        String.valueOf(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                .getString(key, "")));
                if (info != null && !info.idle && info.durationMs > 0) {
                    return new long[]{info.positionMs, info.durationMs};
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    /* the date keys of the Cast metadata take a time in millis (1 January of the year, UTC) */
    private static void putYear(MediaMetadata metadata, String key, String year) {
        try {
            String y = year == null ? "" : year.trim();
            if (y.length() < 4) return;
            int value = Integer.parseInt(y.substring(0, 4));
            java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
            c.clear();
            c.set(value, java.util.Calendar.JANUARY, 1);
            metadata.putTimeMillis(key, c.getTimeInMillis());
        } catch (Exception ignored) {}
    }

    /* the numeric keys of the Cast metadata only take an int (putString throws on them) */
    private static void putNumber(MediaMetadata metadata, String key, String value) {
        try {
            if (value != null && !value.trim().isEmpty()) {
                metadata.putInt(key, Integer.parseInt(value.trim()));
            }
        } catch (Exception ignored) {}
    }

    /* the folder as the user knows it: relative to Download/MongoIA when it lives there */
    private static String folderName(File dir) {
        if (dir == null) return "";
        try {
            File base = new File(android.os.Environment.getExternalStorageDirectory(),
                    "Download/MongoIA");
            String path = dir.getCanonicalPath();
            String basePath = base.getCanonicalPath();
            if (path.equals(basePath)) return "Download/MongoIA";
            if (path.startsWith(basePath + File.separator)) {
                return "Download/MongoIA/" + path.substring(basePath.length() + 1);
            }
        } catch (Exception ignored) {}
        return dir.getAbsolutePath();
    }

    /* a short folder name for the suggestion: "PreludeinZ.m4a" -> "PreludeinZ" */
    private static String baseName(String fileName) {
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        return base.replaceAll("[^A-Za-z0-9 _-]", "_").trim();
    }

    /* the tools speak percentages (0-100) and the Cast SDK wants 0..1 */
    static double volumeFraction(double percent) {
        if (Double.isNaN(percent)) return 0d;
        return Math.max(0d, Math.min(100d, percent)) / 100d;
    }

    /* what the device is doing, read off the description the Cast provider gives its route:
       "Chromecast Ultra" (the model) while nothing runs on it, "Casting: <title>" while a media
       plays and the name of the running app otherwise ("YouTube", "Google TV"). Returns null
       when the device is free (the model, or our own Default Media Receiver with nothing
       playing) and the title or the app name that is using it otherwise. */
    static String busyWith(String description, String model) {
        if (description == null) return null;
        String d = description.trim();
        if (d.isEmpty() || d.equalsIgnoreCase(IDLE_RECEIVER)) return null;
        if (model != null && !model.isEmpty()) {
            if (d.equalsIgnoreCase(model)) return null;
        } else if (d.toLowerCase(Locale.ROOT).contains("chromecast")) {
            return null;
        }
        String title = castingTitle(d);
        return title != null ? title : d;
    }

    /* the model name the provider describes an idle device with, learnt from the first
       session (CastDevice.getModelName()) */
    private static String deviceModel(Context ctx, String device) {
        try {
            String model = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_MODEL + device, "");
            return model == null ? "" : model;
        } catch (Exception e) {
            return "";
        }
    }

    private static void rememberModel(Context ctx, String device) {
        try {
            if (!deviceModel(ctx, device).isEmpty()) return;
            String[] seen = onMain(() -> {
                CastSession session = sessionOnMain(ctx);
                if (session == null) return null;
                return new String[]{session.getCastDevice().getModelName(),
                        String.valueOf(session.getCastDevice().getIpAddress())};
            });
            if (seen == null || seen[0] == null || seen[0].isEmpty()) return;
            android.content.SharedPreferences.Editor e =
                    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
            e.putString(KEY_MODEL + device, seen[0]);
            /* the address is what the Cast v2 probe reads the device with when it is busy */
            if (seen[1] != null && !seen[1].isEmpty()) e.putString(KEY_IP + device, seen[1]);
            e.apply();
        } catch (Exception ignored) {}
    }

    /* the address of a device last seen in a session, or "" */
    private static String deviceHost(Context ctx, String device) {
        try {
            String ip = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_IP + device, "");
            return ip == null ? "" : ip;
        } catch (Exception e) {
            return "";
        }
    }

    /* what the device is playing, read without a session (the Cast SDK cannot: its only door
       launches our own receiver and would stop the playback) */
    private static CastProbe.Info probe(Context ctx, String device) {
        return CastProbe.read(deviceHost(ctx, device));
    }

    /* the "Casting: <title>" part of a route description, or null */
    static String castingTitle(String description) {
        if (description == null) return null;
        int cut = description.indexOf(':');
        if (cut <= 0) return null;
        String rest = description.substring(cut + 1).trim();
        return rest.isEmpty() ? null : rest;
    }

    /* the title of the media MongoIA cast last: the Cast provider describes the device as
       "Casting: <title>", which is how a media that is not ours is told apart */
    private static void remember(Context ctx, String title) {
        try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_LAST, title).apply();
        } catch (Exception ignored) {}
    }

    private static boolean ours(Context ctx, String playing) {
        try {
            String last = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_LAST, "");
            return last != null && !last.isEmpty() && last.equalsIgnoreCase(playing);
        } catch (Exception e) {
            return false;
        }
    }

    /* the Default Media Receiver needs the MIME type: guessed from the URL extension */
    static String contentTypeOf(String url) {
        String path = url.toLowerCase(Locale.ROOT);
        int cut = path.indexOf('?');
        if (cut > 0) path = path.substring(0, cut);
        cut = path.indexOf('#');
        if (cut > 0) path = path.substring(0, cut);
        if (path.endsWith(".mp3")) return "audio/mpeg";
        if (path.endsWith(".m4a") || path.endsWith(".aac")) return "audio/mp4";
        if (path.endsWith(".ogg") || path.endsWith(".opus")) return "audio/ogg";
        if (path.endsWith(".flac")) return "audio/flac";
        if (path.endsWith(".wav")) return "audio/wav";
        if (path.endsWith(".webm")) return "video/webm";
        if (path.endsWith(".mkv")) return "video/x-matroska";
        if (path.endsWith(".m3u8")) return "application/x-mpegURL";
        if (path.endsWith(".jpg") || path.endsWith(".jpeg")) return "image/jpeg";
        if (path.endsWith(".png")) return "image/png";
        if (path.endsWith(".webp")) return "image/webp";
        if (path.endsWith(".gif")) return "image/gif";
        return "video/mp4";
    }

    static String duration(long ms) {
        if (ms <= 0) return "0:00";
        long total = ms / 1000;
        long h = total / 3600, m = (total % 3600) / 60, s = total % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, s)
                : String.format(Locale.US, "%d:%02d", m, s);
    }

    /* runs the task on the main thread (where the Cast SDK has to be used) and returns its value
       to the calling thread; a task already on the main thread runs inline */
    static <T> T onMain(Callable<T> task) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) return task.call();
        final AtomicReference<T> result = new AtomicReference<>();
        final AtomicReference<Exception> failure = new AtomicReference<>();
        final CountDownLatch done = new CountDownLatch(1);
        boolean posted = MAIN.post(() -> {
            try {
                result.set(task.call());
            } catch (Exception e) {
                failure.set(e);
            } finally {
                done.countDown();
            }
        });
        if (!posted) throw new IllegalStateException("could not reach the main thread");
        if (!done.await(MAIN_WAIT_MS, TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("the Cast service did not answer in time");
        }
        if (failure.get() != null) throw failure.get();
        return result.get();
    }
}
