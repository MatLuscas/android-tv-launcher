package io.github.customhome.launcher.photo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import io.github.customhome.launcher.core.Net;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Bing's photos of the day, shared by the home screen (today's photo behind everything) and the Clock
 * screensaver (all of them in turn). The list and the photos are kept in the cache directory, so both
 * still have pictures offline. All methods block: call them off the main thread.
 */
public final class DailyPhoto {
    private static final String TAG = "TvHome.Photo";
    /** Photos kept on the TV (about 400 KB each), the most recently shown ones. */
    private static final int MAX_CACHED = 150;

    public static final class Photo {
        final String url, key;
        /** "Grand Canal in Venice, Italy" */
        final String title;
        /** "© Juan Romero/Cavan Images", or empty */
        final String credit;

        public Photo(String url, String key, String title, String credit) {
            this.url = url;
            this.key = key;
            this.title = title;
            this.credit = credit;
            String n = url;
            int o = n.indexOf("OHR.");
            if (o >= 0) n = n.substring(o + 4);
            int u = n.indexOf('_');
            this.name = u > 0 ? n.substring(0, u) : n;
        }

        /** The photo itself, the same in every market ("AmmoniteFossils" from "/th?id=OHR.AmmoniteFossils_DE-DE123"). */
        final String name;

        /** Both, as one line. */
        public String caption() {
            return credit.isEmpty() ? title : title + " (" + credit + ")";
        }
    }

    private DailyPhoto() {
    }

    static File dir(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "dream");
        if (!dir.isDirectory()) dir.mkdirs();
        return dir;
    }

    /**
     * Bing's markets each have their own photo of the day now and then; together they give about 37 photos
     * instead of 15 (Bing reaches back about two weeks, idx 0 and 7 with 8 each).
     * The screensaver loads the photos one by one as they come up; the cache keeps the last MAX_CACHED.
     */
    private static final String[] MARKETS = {"de-DE", "en-US", "en-GB", "fr-FR", "it-IT", "es-ES", "ja-JP",
            "en-IN", "pt-BR", "en-CA", "en-AU", "zh-CN"};
    /** Every photo seen is remembered, so the collection grows by a few a day; at most this many. */
    private static final int MAX_POOL = 150;
    private static final long REFRESH_MS = 6 * 3600_000L;

    /**
     * All photos, newest first, without duplicates: the remembered pool, refreshed from every market at
     * most every 6 hours (saved, so it works offline).
     */
    public static synchronized List<Photo> list(Context ctx) {
        File poolFile = new File(dir(ctx), "pool.json");
        List<Photo> pool = parse(read(poolFile));
        if (pool.isEmpty() || System.currentTimeMillis() - poolFile.lastModified() > REFRESH_MS) {
            List<Photo> fresh = new ArrayList<>();
            for (String m : MARKETS) {
                for (int idx : new int[] {0, 7}) {
                    try {
                        fresh.addAll(parse(Net.text("https://www.bing.com/HPImageArchive.aspx?format=js&idx="
                                + idx + "&n=8&mkt=" + m)));
                    } catch (Exception e) {
                        Log.w(TAG, "list " + m + ": " + e);
                    }
                }
            }
            if (!fresh.isEmpty()) {
                List<Photo> merged = new ArrayList<>();
                java.util.Set<String> seen = new java.util.HashSet<>();
                for (Photo p : fresh) if (seen.add(p.name)) merged.add(p);
                for (Photo p : pool) if (seen.add(p.name) && merged.size() < MAX_POOL) merged.add(p);
                pool = merged;
                try {
                    JSONArray arr = new JSONArray();
                    for (Photo p : pool) arr.put(new JSONObject().put("url", p.url).put("key", p.key)
                            .put("title", p.title).put("credit", p.credit));
                    try (FileOutputStream out = new FileOutputStream(poolFile)) {
                        out.write(new JSONObject().put("pool", arr).toString().getBytes(StandardCharsets.UTF_8));
                    }
                } catch (Exception e) {
                    Log.w(TAG, "pool: " + e);
                }
            }
        }
        return pool;
    }

    private static String read(File f) {
        try {
            return new String(Net.readAll(new FileInputStream(f)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** A Bing answer ({"images": …}) or our saved pool ({"pool": …}). */
    private static List<Photo> parse(String json) {
        List<Photo> out = new ArrayList<>();
        if (json == null) return out;
        try {
            JSONObject all = new JSONObject(json);
            JSONArray saved = all.optJSONArray("pool");
            if (saved != null) {
                for (int i = 0; i < saved.length(); i++) {
                    JSONObject p = saved.getJSONObject(i);
                    out.add(new Photo(p.getString("url"), p.getString("key"), p.optString("title"),
                            p.optString("credit")));
                }
                return out;
            }
            JSONArray images = all.getJSONArray("images");
            for (int i = 0; i < images.length(); i++) {
                JSONObject im = images.getJSONObject(i);
                String base = im.getString("urlbase");
                String copyright = im.optString("copyright", "");
                String title = copyright, credit = "";
                int paren = copyright.lastIndexOf(" (");
                if (paren > 0 && copyright.endsWith(")")) {
                    title = copyright.substring(0, paren);
                    credit = copyright.substring(paren + 2, copyright.length() - 1);
                }
                out.add(new Photo("https://www.bing.com" + base + "_1920x1080.jpg",
                        base.replaceAll("[^A-Za-z0-9._-]", "_"), title, credit));
            }
        } catch (Exception e) {
            Log.w(TAG, "list parse: " + e);
        }
        return out;
    }

    /** The photo from the cache, else downloaded and cached, decoded for this screen width; null on failure. */
    public static Bitmap load(Context ctx, Photo p, int screenWidth) {
        File file = new File(dir(ctx), p.key + ".jpg");
        try {
            if (!file.isFile()) {
                byte[] data = Net.get(p.url);
                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(data);
                }
                prune(ctx);
            }
            file.setLastModified(System.currentTimeMillis());
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), o);
            o.inJustDecodeBounds = false;
            o.inSampleSize = 1;
            while (o.outWidth / (o.inSampleSize * 2) >= screenWidth) o.inSampleSize *= 2;
            o.inPreferredConfig = Bitmap.Config.RGB_565;   // half the memory; fine for photos on a 1 GB TV
            o.inMutable = true;                            // so the home screen can bake its scrim into it
            return BitmapFactory.decodeFile(file.getPath(), o);
        } catch (Exception | OutOfMemoryError e) {
            Log.w(TAG, "photo: " + e);
            file.delete();
            return null;
        }
    }

    /** Keeps the newest MAX_CACHED photos. */
    private static void prune(Context ctx) {
        File[] files = dir(ctx).listFiles((d, n) -> n.endsWith(".jpg"));
        if (files == null || files.length <= MAX_CACHED) return;
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = MAX_CACHED; i < files.length; i++) files[i].delete();
    }
}
