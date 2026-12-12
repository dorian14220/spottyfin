package com.spottyfin.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Télécharge les pochettes Jellyfin et les expose comme fichiers locaux (Android Auto ne charge pas le HTTP). */
public class ArtProvider extends ContentProvider {
    static final String AUTH = "com.spottyfin.app.art";

    static Uri uriFor(String id) {
        return Uri.parse("content://" + AUTH + "/" + id);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String id = uri.getLastPathSegment();
        if (id == null || !id.matches("[0-9a-fA-F]{32}")) throw new FileNotFoundException("identifiant invalide");
        File dir = new File(getContext().getCacheDir(), "art");
        dir.mkdirs();
        File f = new File(dir, id + ".jpg");
        if (!f.exists() || f.length() == 0) {
            if (!download(id, f)) throw new FileNotFoundException("pochette indisponible");
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private boolean download(String id, File out) {
        SharedPreferences p = getContext().getSharedPreferences("spottyfin_auto", 0);
        String base = p.getString("url", "");
        if (base.isEmpty()) return false;
        File tmp = new File(out.getPath() + ".tmp");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + "/Items/" + id + "/Images/Primary?maxWidth=500&quality=85&format=Jpg").openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            if (c.getResponseCode() != 200) return false;
            try (InputStream in = c.getInputStream(); FileOutputStream fo = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
            }
            return tmp.renameTo(out);
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
            if (tmp.exists()) tmp.delete();
        }
    }

    @Override public String getType(Uri uri) { return "image/jpeg"; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
