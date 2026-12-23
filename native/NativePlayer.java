package com.spottyfin.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import java.net.URLEncoder;
import org.json.JSONArray;
import org.json.JSONObject;

/** Lecteur de secours : joue la musique quand l'appli (WebView) n'est pas ouverte, par exemple depuis Android Auto. */
final class NativePlayer {
    static volatile boolean active = false;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static MediaPlayer mp;
    private static JSONArray queue = new JSONArray();
    private static int idx = 0;
    private static boolean wantPlay = false;
    private static boolean prepared = false;
    private static Context app;

    private NativePlayer() {}

    private static final AudioManager.OnAudioFocusChangeListener FOCUS = new AudioManager.OnAudioFocusChangeListener() {
        @Override
        public void onAudioFocusChange(int change) {
            if (mp == null || !prepared) return;
            try {
                if (change == AudioManager.AUDIOFOCUS_LOSS) {
                    wantPlay = false;
                    if (mp.isPlaying()) mp.pause();
                    publish(false);
                } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    if (mp.isPlaying()) mp.pause();
                    publish(false);
                } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                    mp.setVolume(0.2f, 0.2f);
                } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
                    mp.setVolume(1f, 1f);
                    if (wantPlay && !mp.isPlaying()) {
                        mp.start();
                        publish(true);
                    }
                }
            } catch (Exception ignored) {
            }
        }
    };

    private static final Runnable TICK = new Runnable() {
        @Override
        public void run() {
            try {
                if (active && mp != null && prepared && mp.isPlaying()) {
                    AutoState.position = mp.getCurrentPosition();
                    AutoService.refresh();
                }
            } catch (Exception ignored) {
            }
            if (active) H.postDelayed(this, 1000);
        }
    };

    /** Récupère la liste des titres à lire (album, playlist, recherche ou tous les titres). */
    static JSONArray fetch(Context ctx, String kind, String parent, String query) throws Exception {
        SharedPreferences p = ctx.getSharedPreferences("spottyfin_auto", Context.MODE_PRIVATE);
        String base = p.getString("url", ""), tok = p.getString("token", ""), uid = p.getString("uid", "");
        if (base.isEmpty() || tok.isEmpty() || uid.isEmpty()) throw new Exception("ouvre Spottyfin une fois sur le téléphone pour te connecter");
        String path;
        if ("search".equals(kind)) {
            path = "/Users/" + uid + "/Items?IncludeItemTypes=Audio&Recursive=true&Limit=50"
                + (query == null || query.isEmpty() ? "&SortBy=Random" : "&SearchTerm=" + URLEncoder.encode(query, "UTF-8"));
        } else if ("album".equals(kind)) {
            path = "/Users/" + uid + "/Items?ParentId=" + parent + "&IncludeItemTypes=Audio&SortBy=ParentIndexNumber,IndexNumber,SortName";
        } else if ("playlist".equals(kind)) {
            path = "/Playlists/" + parent + "/Items?userId=" + uid + "&Limit=300";
        } else {
            path = "/Users/" + uid + "/Items?IncludeItemTypes=Audio&Recursive=true&SortBy=SortName&Limit=200";
        }
        JSONArray items = new JSONObject(AutoService.httpGet(base + path, tok)).getJSONArray("Items");
        if (items.length() == 0 && "playlist".equals(kind)) {
            items = new JSONObject(AutoService.httpGet(base + "/Users/" + uid + "/Items?ParentId=" + parent
                + "&IncludeItemTypes=Audio&Limit=300", tok)).getJSONArray("Items");
        }
        return items;
    }

    static void start(final Context ctx, final JSONArray items, final int index) {
        H.post(new Runnable() {
            @Override
            public void run() {
                app = ctx.getApplicationContext();
                queue = items;
                idx = Math.max(0, Math.min(index, items.length() - 1));
                active = true;
                wantPlay = true;
                playCurrent();
                H.removeCallbacks(TICK);
                H.postDelayed(TICK, 1000);
            }
        });
    }

    private static void playCurrent() {
        releasePlayer();
        try {
            JSONObject it = queue.getJSONObject(idx);
            SharedPreferences p = app.getSharedPreferences("spottyfin_auto", Context.MODE_PRIVATE);
            String base = p.getString("url", ""), tok = p.getString("token", ""), uid = p.getString("uid", "");
            String url = base + "/Audio/" + it.getString("Id") + "/universal?UserId=" + uid
                + "&DeviceId=spottyfin-auto&ApiKey=" + tok + "&api_key=" + tok
                + "&Container=opus,webm%7Copus,mp3,aac,m4a%7Caac,m4b%7Caac,flac,webma,webm%7Cwebma,wav,ogg"
                + "&TranscodingContainer=mp3&TranscodingProtocol=http&AudioCodec=aac&MaxStreamingBitrate=140000000";
            fillState(it);
            AutoState.position = 0;
            AutoState.playing = false;
            AutoState.waiting = true;
            AutoState.error = "";
            AutoService.refresh();
            prepared = false;
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).setUsage(AudioAttributes.USAGE_MEDIA).build());
            mp.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setDataSource(url);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer m) {
                    prepared = true;
                    if (wantPlay && focus()) {
                        m.start();
                        publish(true);
                    } else {
                        publish(false);
                    }
                }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer m) {
                    next();
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer m, int what, int extra) {
                    fail("lecture impossible (code " + what + "/" + extra + ")");
                    return true;
                }
            });
            mp.prepareAsync();
        } catch (Exception e) {
            fail(e.getMessage());
        }
    }

    private static void fillState(JSONObject it) {
        AutoState.title = it.optString("Name", "");
        JSONArray ar = it.optJSONArray("Artists");
        StringBuilder sb = new StringBuilder();
        for (int k = 0; ar != null && k < ar.length(); k++) {
            if (k > 0) sb.append(", ");
            sb.append(ar.optString(k));
        }
        AutoState.artist = sb.length() > 0 ? sb.toString() : it.optString("AlbumArtist", "");
        AutoState.album = it.optString("Album", "");
        AutoState.duration = it.optLong("RunTimeTicks", 0) / 10000;
        JSONObject tags = it.optJSONObject("ImageTags");
        if (it.has("AlbumPrimaryImageTag") && !it.optString("AlbumId", "").isEmpty()) AutoState.artId = it.optString("AlbumId", "");
        else if (tags != null && tags.has("Primary")) AutoState.artId = it.optString("Id", "");
        else AutoState.artId = "";
        AutoState.has = true;
    }

    private static void publish(boolean playing) {
        AutoState.playing = playing;
        AutoState.waiting = false;
        AutoState.error = "";
        AutoState.has = true;
        try {
            if (mp != null && prepared) AutoState.position = mp.getCurrentPosition();
        } catch (Exception ignored) {
        }
        AutoService.refresh();
        AutoService.notifyNative();
    }

    private static void fail(String msg) {
        AutoState.error = "Échec : " + msg;
        AutoState.waiting = false;
        AutoState.playing = false;
        AutoService.refresh();
    }

    private static boolean focus() {
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        return am != null && am.requestAudioFocus(FOCUS, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private static void releasePlayer() {
        prepared = false;
        if (mp != null) {
            try { mp.release(); } catch (Exception ignored) { }
            mp = null;
        }
    }

    static void resume() {
        H.post(new Runnable() {
            @Override
            public void run() {
                wantPlay = true;
                try {
                    if (mp != null && prepared && !mp.isPlaying() && focus()) {
                        mp.start();
                        publish(true);
                    }
                } catch (Exception ignored) {
                }
            }
        });
    }

    static void pause() {
        H.post(new Runnable() {
            @Override
            public void run() {
                wantPlay = false;
                try {
                    if (mp != null && prepared && mp.isPlaying()) mp.pause();
                } catch (Exception ignored) {
                }
                publish(false);
            }
        });
    }

    static void next() {
        H.post(new Runnable() {
            @Override
            public void run() {
                if (idx < queue.length() - 1) {
                    idx++;
                    wantPlay = true;
                    playCurrent();
                } else {
                    wantPlay = false;
                    releasePlayer();
                    AutoState.position = 0;
                    publish(false);
                }
            }
        });
    }

    static void prev() {
        H.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (mp != null && prepared && mp.getCurrentPosition() > 3000) {
                        mp.seekTo(0);
                        return;
                    }
                } catch (Exception ignored) {
                }
                idx = Math.max(0, idx - 1);
                wantPlay = true;
                playCurrent();
            }
        });
    }

    static void seek(final long ms) {
        H.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (mp != null && prepared) {
                        mp.seekTo((int) ms);
                        AutoState.position = ms;
                        AutoService.refresh();
                    }
                } catch (Exception ignored) {
                }
            }
        });
    }

    /** Arrête le lecteur de secours (par exemple quand l'appli reprend la lecture). */
    static void stop() {
        H.post(new Runnable() {
            @Override
            public void run() {
                active = false;
                wantPlay = false;
                releasePlayer();
                try {
                    AudioManager am = app == null ? null : (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                    if (am != null) am.abandonAudioFocus(FOCUS);
                } catch (Exception ignored) {
                }
                H.removeCallbacks(TICK);
                AutoService.stopNative();
            }
        });
    }
}
