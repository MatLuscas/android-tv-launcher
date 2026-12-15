package io.github.customhome.launcher.weather;

import android.content.Context;
import android.util.Log;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Config;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Locale;

/** Reading Open-Meteo's answers, for the home screen (HomeWeather) and the clock screen. */
public final class Weather {
    private Weather() {}

    /** The address for the current weather and, with forecast on, the hours and days and rain to come. */
    public static String url(Config cfg, boolean forecast) {
        if (cfg.weatherLatitude.isEmpty() || cfg.weatherLongitude.isEmpty()) return null;
        String url = "https://api.open-meteo.com/v1/forecast?latitude=" + cfg.weatherLatitude
                + "&longitude=" + cfg.weatherLongitude + "&current=temperature_2m,weather_code,is_day&timezone=auto";
        if (!forecast) return url;
        return url + "&hourly=temperature_2m,weather_code,precipitation_probability,is_day"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                + ",precipitation_sum,snowfall_sum,wind_gusts_10m_max,sunrise,sunset"
                + "&minutely_15=precipitation&forecast_minutely_15=12&forecast_days=4";
    }

    /** "☀️  12°  ·  Berlin" from the answer's "current" part. */
    public static String line(JSONObject current, String place) throws JSONException {
        return icon(current.getInt("weather_code"), current.optInt("is_day", 1) == 1)
                + "  " + Math.round(current.getDouble("temperature_2m")) + "°"
                + (place.isEmpty() ? "" : "  ·  " + place);
    }

    /** WMO weather code to an emoji. */
    static String icon(int code, boolean day) {
        if (code == 0) return day ? "\u2600\uFE0F" : "\uD83C\uDF19";                  // clear: sun / moon
        if (code <= 2) return day ? "\u26C5" : "\u2601\uFE0F";                          // partly cloudy
        if (code == 3) return "\u2601\uFE0F";                                           // overcast
        // Fog as a cloud: older Android emoji fonts draw the fog emoji as a plain grey box.
        if (code == 45 || code == 48) return "\u2601\uFE0F";                           // fog
        if (code >= 51 && code <= 57) return "\uD83C\uDF26\uFE0F";                      // drizzle
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return "\u2744\uFE0F"; // snow
        if (code >= 95) return "\u26C8\uFE0F";                                          // thunderstorm
        return "\uD83C\uDF27\uFE0F";                                                    // rain and showers
    }

    /**
     * "Regen in etwa 20 Min." when it is dry now and rain (0.1 mm or more in a quarter hour) comes within two
     * hours, "Regen hört in etwa 30 Min. auf" when it rains and stops within the hour; else null.
     */
    static String rainHint(Context ctx, JSONObject all) {
        try {
            JSONObject q = all.getJSONObject("minutely_15");
            JSONArray times = q.getJSONArray("time"), rain = q.getJSONArray("precipitation");
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ROOT);
            long now = System.currentTimeMillis();
            int cur = -1;
            for (int i = 0; i < times.length(); i++) {
                if (f.parse(times.getString(i)).getTime() <= now) cur = i;
            }
            if (cur < 0) return null;
            boolean wetNow = rain.optDouble(cur, 0) >= 0.1;
            for (int i = cur + 1; i < times.length(); i++) {
                boolean wet = rain.optDouble(i, 0) >= 0.1;
                if (wet == wetNow) continue;
                long min = (f.parse(times.getString(i)).getTime() - now) / 60_000L;
                if (!wetNow && min > 120) return null;
                if (wetNow && min > 60) return null;
                int rounded = (int) Math.max(5, Math.round(min / 5.0) * 5);
                return ctx.getString(wetNow ? R.string.rain_stops : R.string.rain_soon, rounded);
            }
        } catch (Exception e) {
            Log.w("tvhome", "rain: " + e);
        }
        return null;
    }
}
