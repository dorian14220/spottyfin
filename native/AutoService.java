package com.spottyfin.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.media.MediaBrowserServiceCompat;
import com.getcapacitor.JSObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bibliothèque Jellyfin et commandes pour Android Auto. La lecture se fait dans l'appli, ou dans un lecteur natif de secours si elle est fermée. */
public class AutoService extends MediaBrowserServiceCompat {
    private static AutoService instance;
    private MediaSessionCompat session;
    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable watchdog;
    private static final int NOTIF_ID = 4242;
    private static final String CHANNEL = "spottyfin_native";
    private static final long ACTIONS = PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE
        | PlaybackStateCompat.ACTION_PLAY_PAUSE | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
        | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS | PlaybackStateCompat.ACTION_SEEK_TO
        | PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH;

    private static final Set<String> ALLOWED = new HashSet<>(Arrays.asList(
        "com.google.android.projection.gearhead",
        "com.google.android.googlequicksearchbox",
        "com.google.android.carassistant",
        "com.google.android.autosimulator",
        "com.android.systemui",
        "android"
    ));

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        session = new MediaSessionCompat(this, "SpottyfinAuto");
        session.setFlags(
            MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS | MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(new Cb());
        Intent ai = new Intent(this, MainActivity.class);
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        session.setSessionActivity(PendingIntent.getActivity(this, 0, ai, fl));
        setSessionToken(session.getSessionToken());
        session.setActive(true);
        apply();
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        session.release();
        io.shutdownNow();
        super.onDestroy();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, buildNotification());
            }
        } catch (Exception e) {
            AutoState.lastError = "service de lecture : " + e.getMessage();
        }
        return START_NOT_STICKY;
    }

    private Notification buildNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Lecture", NotificationManager.IMPORTANCE_LOW));
        }
        Intent ai = new Intent(this, MainActivity.class);
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return new NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(AutoState.title.isEmpty() ? "Spottyfin" : AutoState.title)
            .setContentText(AutoState.artist)
            .setContentIntent(PendingIntent.getActivity(this, 0, ai, fl))
            .setOngoing(true)
            .setStyle(new androidx.media.app.NotificationCompat.MediaStyle().setMediaSession(session.getSessionToken()))
            .build();
    }

    static void notifyNative() {
        AutoService s = instance;
        if (s == null || !NativePlayer.active) return;
        try {
            ((NotificationManager) s.getSystemService(NOTIFICATION_SERVICE)).notify(NOTIF_ID, s.buildNotification());
        } catch (Exception ignored) {
        }
    }

    static void stopNative() {
        AutoService s = instance;
        if (s != null) {
            try { s.stopForeground(true); } catch (Exception ignored) { }
        }
    }

    /** Lance la lecture dans le service quand l'appli n'est pas ouverte. */
    private void nativeStart(final String kind, final String parent, final String id, final String query) {
        AutoState.lastCmd = "lecteur natif : " + kind + (id == null ? "" : " " + id);
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONArray items = NativePlayer.fetch(AutoService.this, kind, parent, query);
                    if (items.length() == 0) throw new Exception("aucun titre trouvé");
                    int start = 0;
                    for (int k = 0; id != null && k < items.length(); k++) {
                        if (id.equals(items.getJSONObject(k).optString("Id"))) { start = k; break; }
                    }
                    ContextCompat.startForegroundService(AutoService.this, new Intent(AutoService.this, AutoService.class));
                    NativePlayer.start(AutoService.this, items, start);
                } catch (Exception e) {
                    AutoState.lastError = "lecteur natif : " + e.getMessage();
                    AutoState.error = "Échec : " + e.getMessage();
                    AutoState.waiting = false;
                    apply();
                }
            }
        });
    }

    static boolean alive() {
        return instance != null;
    }

    static void refresh() {
        AutoService s = instance;
        if (s != null) s.apply();
    }

    private void apply() {
        String title = (AutoState.title.isEmpty() && AutoState.waiting) ? "Chargement…" : AutoState.title;
        MediaMetadataCompat.Builder b = new MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, AutoState.artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, AutoState.album)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, AutoState.duration);
        if (!AutoState.artId.isEmpty()) {
            String u = ArtProvider.uriFor(AutoState.artId).toString();
            b.putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, u);
            b.putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI, u);
        }
        session.setMetadata(b.build());
        int st;
        if (!AutoState.error.isEmpty()) st = PlaybackStateCompat.STATE_ERROR;
        else if (AutoState.waiting && !AutoState.playing) st = PlaybackStateCompat.STATE_BUFFERING;
        else if (!AutoState.has) st = PlaybackStateCompat.STATE_NONE;
        else st = AutoState.playing ? PlaybackStateCompat.STATE_PLAYING : PlaybackStateCompat.STATE_PAUSED;
        PlaybackStateCompat.Builder pb = new PlaybackStateCompat.Builder()
            .setActions(ACTIONS)
            .setState(st, AutoState.position, AutoState.playing ? 1f : 0f, SystemClock.elapsedRealtime());
        if (st == PlaybackStateCompat.STATE_ERROR) {
            pb.setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, AutoState.error);
        }
        session.setPlaybackState(pb.build());
    }

    /** Dit tout de suite à Android Auto que le chargement est en cours, puis signale l'erreur si l'appli ne répond pas. */
    private void loading() {
        AutoState.error = "";
        AutoState.waiting = true;
        apply();
        if (watchdog != null) handler.removeCallbacks(watchdog);
        watchdog = new Runnable() {
            @Override
            public void run() {
                if (AutoState.waiting) {
                    AutoState.waiting = false;
                    AutoState.error = "Spottyfin ne répond pas. Ouvre l'appli sur le téléphone puis réessaie.";
                    apply();
                }
            }
        };
        handler.postDelayed(watchdog, 12000);
    }

    private void send(String action, String id, String kind, String parent, String query, long pos) {
        JSObject o = new JSObject();
        o.put("action", action);
        if (id != null) o.put("id", id);
        if (kind != null) o.put("kind", kind);
        if (parent != null) o.put("parent", parent);
        if (query != null) o.put("query", query);
        o.put("position", pos);
        AutoState.lastCmd = action + (id == null ? "" : " " + id);
        AutoBridgePlugin.dispatch(getApplicationContext(), o);
    }

    private class Cb extends MediaSessionCompat.Callback {
        @Override public void onPlay() { if (NativePlayer.active) NativePlayer.resume(); else send("play", null, null, null, null, 0); }
        @Override public void onPause() { if (NativePlayer.active) NativePlayer.pause(); else send("pause", null, null, null, null, 0); }
        @Override public void onStop() { if (NativePlayer.active) NativePlayer.pause(); else send("pause", null, null, null, null, 0); }
        @Override public void onSkipToNext() { if (NativePlayer.active) NativePlayer.next(); else send("next", null, null, null, null, 0); }
        @Override public void onSkipToPrevious() { if (NativePlayer.active) NativePlayer.prev(); else send("prev", null, null, null, null, 0); }
        @Override public void onSeekTo(long pos) { if (NativePlayer.active) NativePlayer.seek(pos); else send("seek", null, null, null, null, pos); }

        @Override
        public void onPlayFromMediaId(String mediaId, Bundle extras) {
            String[] p = mediaId.split("\\|", -1);
            if (p.length >= 4 && p[0].equals("track")) {
                loading();
                if (AutoBridgePlugin.instance != null) send("playTrack", p[1], p[2], p[3], null, 0);
                else nativeStart(p[2], p[3], p[1], null);
            }
        }

        @Override
        public void onPlayFromSearch(String query, Bundle extras) {
            loading();
            String q = query == null ? "" : query;
            if (AutoBridgePlugin.instance != null) send("search", null, null, null, q, 0);
            else nativeStart("search", null, null, q);
        }
    }

    @Override
    public BrowserRoot onGetRoot(@NonNull String clientPackageName, int clientUid, @Nullable Bundle rootHints) {
        if (!clientPackageName.equals(getPackageName()) && !ALLOWED.contains(clientPackageName)) return null;
        return new BrowserRoot("root", null);
    }

    @Override
    public void onLoadChildren(@NonNull final String parentId,
                               @NonNull final Result<List<MediaBrowserCompat.MediaItem>> result) {
        result.detach();
        io.execute(new Runnable() {
            @Override
            public void run() {
                List<MediaBrowserCompat.MediaItem> out = new ArrayList<>();
                try {
                    out = children(parentId);
                    AutoState.lastBrowse = parentId + " : " + out.size() + " éléments";
                    if (out.isEmpty()) out.add(item("empty", "Aucun élément", null, null, false));
                } catch (Exception e) {
                    AutoState.lastError = parentId + " : " + e.getMessage();
                    out = new ArrayList<>();
                    out.add(item("error", "Erreur : " + e.getMessage(), null, null, false));
                }
                result.sendResult(out);
            }
        });
    }

    private MediaBrowserCompat.MediaItem item(String id, String title, String sub, String icon, boolean browsable) {
        MediaDescriptionCompat.Builder b = new MediaDescriptionCompat.Builder()
            .setMediaId(id).setTitle(title).setSubtitle(sub);
        if (icon != null) b.setIconUri(Uri.parse(icon));
        return new MediaBrowserCompat.MediaItem(b.build(),
            browsable ? MediaBrowserCompat.MediaItem.FLAG_BROWSABLE : MediaBrowserCompat.MediaItem.FLAG_PLAYABLE);
    }

    private List<MediaBrowserCompat.MediaItem> children(String pid) throws Exception {
        List<MediaBrowserCompat.MediaItem> l = new ArrayList<>();
        if (pid.equals("root")) {
            l.add(item("albums", "Albums", null, null, true));
            l.add(item("artists", "Artistes", null, null, true));
            l.add(item("playlists", "Playlists", null, null, true));
            l.add(item("tracks", "Titres", null, null, true));
            return l;
        }
        SharedPreferences p = getSharedPreferences("spottyfin_auto", MODE_PRIVATE);
        String base = p.getString("url", ""), tok = p.getString("token", ""), uid = p.getString("uid", "");
        if (base.isEmpty() || tok.isEmpty() || uid.isEmpty()) return l;
        String kind = "all", parent = "", path;
        String f = "";
        if (pid.equals("albums")) {
            path = "/Users/" + uid + "/Items?IncludeItemTypes=MusicAlbum&Recursive=true&SortBy=SortName&Fields=AlbumArtist&Limit=300";
        } else if (pid.equals("artists")) {
            path = "/Artists?userId=" + uid + "&SortBy=SortName&Limit=300";
        } else if (pid.equals("playlists")) {
            path = "/Users/" + uid + "/Items?IncludeItemTypes=Playlist&Recursive=true&SortBy=SortName&Limit=200";
        } else if (pid.equals("tracks")) {
            path = "/Users/" + uid + "/Items?IncludeItemTypes=Audio&Recursive=true&SortBy=SortName&Limit=200" + f;
        } else if (pid.startsWith("album|")) {
            kind = "album"; parent = pid.substring(6);
            path = "/Users/" + uid + "/Items?ParentId=" + parent + "&IncludeItemTypes=Audio&SortBy=ParentIndexNumber,IndexNumber,SortName" + f;
        } else if (pid.startsWith("playlist|")) {
            kind = "playlist"; parent = pid.substring(9);
            path = "/Playlists/" + parent + "/Items?userId=" + uid + "&Limit=300";
        } else if (pid.startsWith("artist|")) {
            parent = pid.substring(7);
            path = "/Users/" + uid + "/Items?ArtistIds=" + parent + "&IncludeItemTypes=MusicAlbum&Recursive=true&SortBy=PremiereDate,SortName&Fields=AlbumArtist";
        } else {
            return l;
        }
        JSONArray items;
        try {
            items = new JSONObject(httpGet(base + path, tok)).getJSONArray("Items");
        } catch (Exception e) {
            if (!pid.startsWith("playlist|")) throw e;
            items = new JSONArray();
        }
        if (items.length() == 0 && pid.startsWith("playlist|")) {
            items = new JSONObject(httpGet(base + "/Users/" + uid + "/Items?ParentId=" + parent
                + "&IncludeItemTypes=Audio&Limit=300", tok)).getJSONArray("Items");
        }
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.getJSONObject(i);
            String id = o.getString("Id"), name = o.optString("Name", "");
            JSONObject tags = o.optJSONObject("ImageTags");
            String icon = (tags != null && tags.has("Primary")) ? ArtProvider.uriFor(id).toString() : null;
            if (pid.equals("albums") || pid.startsWith("artist|")) {
                l.add(item("album|" + id, name, o.optString("AlbumArtist", ""), icon, true));
            } else if (pid.equals("artists")) {
                l.add(item("artist|" + id, name, null, icon, true));
            } else if (pid.equals("playlists")) {
                l.add(item("playlist|" + id, name, "Playlist", icon, true));
            } else {
                JSONArray ar = o.optJSONArray("Artists");
                StringBuilder sb = new StringBuilder();
                for (int k = 0; ar != null && k < ar.length(); k++) {
                    if (k > 0) sb.append(", ");
                    sb.append(ar.optString(k));
                }
                String art = sb.length() > 0 ? sb.toString() : o.optString("AlbumArtist", "");
                String alb = o.optString("AlbumId", "");
                String ic = (!alb.isEmpty() && o.has("AlbumPrimaryImageTag")) ? ArtProvider.uriFor(alb).toString()
                    : ((tags != null && tags.has("Primary")) ? ArtProvider.uriFor(id).toString() : null);
                l.add(item("track|" + id + "|" + kind + "|" + parent, name, art, ic, false));
            }
        }
        return l;
    }

    static String httpGet(String url, String tok) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Authorization",
            "MediaBrowser Client=\"Spottyfin Auto\", Device=\"Android Auto\", DeviceId=\"spottyfin-auto\", Version=\"1.0\", Token=\"" + tok + "\"");
        int code = c.getResponseCode();
        if (code >= 400) { c.disconnect(); throw new IOException("HTTP " + code); }
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }
}
