package com.spottyfin.app;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.util.ArrayList;
import java.util.List;

/** Pont entre l'appli web (WebView) et le service Android Auto. */
@CapacitorPlugin(name = "AutoBridge")
public class AutoBridgePlugin extends Plugin {
    static AutoBridgePlugin instance;
    static final List<JSObject> pending = new ArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    @Override
    public void load() {
        instance = this;
        synchronized (pending) {
            for (JSObject o : pending) {
                notifyListeners("command", o, true);
            }
            pending.clear();
        }
    }

    @Override
    protected void handleOnDestroy() {
        if (instance == this) instance = null;
    }

    @PluginMethod
    public void setCredentials(PluginCall call) {
        SharedPreferences.Editor e =
            getContext().getSharedPreferences("spottyfin_auto", Context.MODE_PRIVATE).edit();
        e.putString("url", call.getString("url", ""));
        e.putString("token", call.getString("token", ""));
        e.putString("uid", call.getString("userId", ""));
        e.apply();
        call.resolve();
    }

    @PluginMethod
    public void setState(PluginCall call) {
        try {
            JSObject d = call.getData();
            AutoState.playing = d.optBoolean("playing", false);
            AutoState.position = (long) d.optDouble("position", 0);
            AutoState.duration = (long) d.optDouble("duration", 0);
            AutoState.title = d.optString("title", "");
            AutoState.artist = d.optString("artist", "");
            AutoState.album = d.optString("album", "");
            AutoState.art = d.optString("art", "");
            AutoState.artId = d.optString("artId", "");
            AutoState.has = !AutoState.title.isEmpty();
            if (AutoState.has && AutoState.playing) {
                AutoState.waiting = false;
                AutoState.error = "";
                if (NativePlayer.active) NativePlayer.stop();
            }
            AutoService.refresh();
        } catch (Exception ignored) {
        }
        call.resolve();
    }

    @PluginMethod
    public void setError(PluginCall call) {
        AutoState.error = call.getData().optString("message", "Erreur");
        AutoState.waiting = false;
        AutoService.refresh();
        call.resolve();
    }

    @PluginMethod
    public void getStatus(PluginCall call) {
        JSObject o = new JSObject();
        o.put("alive", AutoService.alive());
        o.put("native", NativePlayer.active);
        o.put("browse", AutoState.lastBrowse);
        o.put("error", AutoState.lastError);
        o.put("cmd", AutoState.lastCmd);
        call.resolve(o);
    }

    /** Envoie une commande (lecture, pause, titre choisi dans la voiture...) à l'appli web. */
    static void dispatch(final Context ctx, final JSObject o) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (instance != null) {
                    instance.notifyListeners("command", o, true);
                    return;
                }
                synchronized (pending) {
                    pending.add(o);
                }
                try {
                    Intent i = new Intent(ctx, MainActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                } catch (Exception ignored) {
                }
            }
        });
    }
}
