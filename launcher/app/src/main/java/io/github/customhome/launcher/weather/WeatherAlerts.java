package io.github.customhome.launcher.weather;

import android.content.Context;
import android.util.Log;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Net;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * Weather warnings for the greeting line and the forecast card. Official DWD warnings come from Bright Sky
 * (api.brightsky.dev, free, no key), current ones and those starting within a day and a half. Without
 * one, the Open-Meteo forecast for tomorrow gives a hint of our own: thunderstorms, gale, snow, black ice,
 * heavy rain or frost.
 */
public final class WeatherAlerts {
    /** One warning: the short line for the greeting, the longer text for the forecast card. */
    public static final class Warning {
        public final String line;
        final String detail;
        /** 0 our own hint, 1 minor … 4 extreme (DWD severity). */
        public final int level;

        public Warning(String line, String detail, int level) {
            this.line = line;
            this.detail = detail;
            this.level = level;
        }
    }

    private static final long LOOKAHEAD_MS = 36 * 3600_000L;

    private WeatherAlerts() {}

    /** The most severe official warning for the place, or null (none, or offline). Network: call off the main thread. */
    static Warning official(Context ctx, String lat, String lon) {
        try {
            JSONObject all = new JSONObject(Net.text("https://api.brightsky.dev/alerts?lat=" + lat + "&lon=" + lon));
            JSONArray alerts = all.getJSONArray("alerts");
            long now = System.currentTimeMillis();
            JSONObject best = null;
            int bestLevel = 0;
            long bestOnset = 0;
            for (int i = 0; i < alerts.length(); i++) {
                JSONObject a = alerts.getJSONObject(i);
                long onset = time(a.optString("onset", null));
                long expires = time(a.optString("expires", null));
                if (expires > 0 && expires < now) continue;
                if (onset > now + LOOKAHEAD_MS) continue;
                int level = level(a.optString("severity"));
                if (best == null || level > bestLevel || (level == bestLevel && onset < bestOnset)) {
                    best = a;
                    bestLevel = level;
                    bestOnset = onset;
                }
            }
            if (best == null) return null;
            String event = title(best.optString("event_de", best.optString("event_en")));
            long onset = time(best.optString("onset", null));
            long expires = time(best.optString("expires", null));
            String when = onset > now ? ctx.getString(R.string.warn_from, when(ctx, onset))
                    : expires > 0 ? ctx.getString(R.string.warn_until, when(ctx, expires)) : "";
            String line = "⚠︎  " + event + (when.isEmpty() ? "" : " " + when);
            String detail = best.optString("description_de", "");
            if (detail.isEmpty() || "null".equals(detail)) detail = best.optString("headline_de", event);
            return new Warning(line, detail.trim(), Math.max(1, bestLevel));
        } catch (Exception e) {
            Log.w("tvhome", "alerts: " + e);
            return null;
        }
    }

    /** Our own hint for tomorrow from the Open-Meteo daily forecast, or null when tomorrow looks calm. */
    static Warning tomorrow(Context ctx, JSONObject forecast) {
        try {
            JSONObject d = forecast.getJSONObject("daily");
            int i = 1;
            int code = d.getJSONArray("weather_code").getInt(i);
            double gust = d.getJSONArray("wind_gusts_10m_max").optDouble(i, 0);
            double snow = d.getJSONArray("snowfall_sum").optDouble(i, 0);
            double rain = d.getJSONArray("precipitation_sum").optDouble(i, 0);
            double min = d.getJSONArray("temperature_2m_min").optDouble(i, 99);
            String text;
            if (code >= 95) text = ctx.getString(R.string.hint_thunder);
            else if (gust >= 60) text = ctx.getString(R.string.hint_gale, Math.round(gust));
            else if (snow >= 1) text = ctx.getString(R.string.hint_snow, Math.round(snow));
            else if (code == 56 || code == 57 || code == 66 || code == 67 || (min <= 0.5 && rain >= 0.5))
                text = ctx.getString(R.string.hint_ice);
            else if (rain >= 20) text = ctx.getString(R.string.hint_rain, Math.round(rain));
            else if (min <= -1) text = ctx.getString(R.string.hint_frost, Math.round(min));
            else return null;
            return new Warning(text, text, 0);
        } catch (Exception e) {
            return null;
        }
    }

    private static int level(String severity) {
        switch (severity) {
            case "extreme": return 4;
            case "severe": return 3;
            case "moderate": return 2;
            default: return 1;
        }
    }

    /** "STARKES GEWITTER" → "Starkes Gewitter". */
    private static String title(String s) {
        StringBuilder b = new StringBuilder();
        boolean start = true;
        for (char c : s.toLowerCase(Locale.GERMANY).toCharArray()) {
            b.append(start ? Character.toUpperCase(c) : c);
            start = c == ' ' || c == '-';
        }
        return b.toString();
    }

    /** "18 Uhr", "morgen 6 Uhr", "Do. 6 Uhr". */
    private static String when(Context ctx, long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        Calendar today = Calendar.getInstance();
        int days = (c.get(Calendar.YEAR) - today.get(Calendar.YEAR)) * 366
                + c.get(Calendar.DAY_OF_YEAR) - today.get(Calendar.DAY_OF_YEAR);
        String hour = ctx.getString(R.string.forecast_hour, String.valueOf(c.get(Calendar.HOUR_OF_DAY)));
        if (days == 0) return hour;
        if (days == 1) return ctx.getString(R.string.tomorrow).toLowerCase(Locale.getDefault()) + " " + hour;
        return new SimpleDateFormat("EEE", Locale.getDefault()).format(c.getTime()) + " " + hour;
    }

    private static long time(String iso) {
        if (iso == null || iso.isEmpty() || "null".equals(iso)) return 0;
        try {
            return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT).parse(iso).getTime();
        } catch (Exception e) {
            return 0;
        }
    }
}
