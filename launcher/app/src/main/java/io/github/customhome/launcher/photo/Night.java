package io.github.customhome.launcher.photo;

import android.content.Context;
import android.content.SharedPreferences;

import io.github.customhome.launcher.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Night mode: a darker, calmer home screen photo and screensaver. Automatic from sunset to sunrise (the
 * times come with the Open-Meteo forecast and are kept, so the screensaver knows them too); without them
 * yet, from night_start_hour to night_end_hour. The photo menu switches it between automatic, on and off.
 */
public final class Night {
    static final int AUTO = 0, ON = 1, OFF = 2;
    private static final String PREFS = "night";

    private Night() {}

    static int mode(Context ctx) {
        return prefs(ctx).getInt("mode", AUTO);
    }

    /** Automatic → on → off → automatic. */
    static int nextMode(Context ctx) {
        int m = (mode(ctx) + 1) % 3;
        prefs(ctx).edit().putInt("mode", m).apply();
        return m;
    }

    /** Keeps the forecast's sunrise and sunset times (local, "2026-10-20T07:58") for the next days. */
    public static void saveSun(Context ctx, JSONObject forecast) {
        try {
            JSONObject d = forecast.getJSONObject("daily");
            JSONArray rise = d.getJSONArray("sunrise"), set = d.getJSONArray("sunset");
            prefs(ctx).edit().putString("sunrise", rise.toString()).putString("sunset", set.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static boolean now(Context ctx) {
        int m = mode(ctx);
        if (m != AUTO) return m == ON;
        String now = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ROOT).format(new Date());
        String today = now.substring(0, 10);
        try {
            JSONArray rise = new JSONArray(prefs(ctx).getString("sunrise", "[]"));
            JSONArray set = new JSONArray(prefs(ctx).getString("sunset", "[]"));
            for (int i = 0; i < rise.length() && i < set.length(); i++) {
                if (!rise.getString(i).startsWith(today)) continue;
                return now.compareTo(rise.getString(i)) < 0 || now.compareTo(set.getString(i)) >= 0;
            }
        } catch (Exception ignored) {
        }
        int start = ctx.getResources().getInteger(R.integer.night_start_hour);
        int end = ctx.getResources().getInteger(R.integer.night_end_hour);
        int h = Integer.parseInt(now.substring(11, 13));
        return start < end ? h >= start && h < end : h >= start || h < end;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
