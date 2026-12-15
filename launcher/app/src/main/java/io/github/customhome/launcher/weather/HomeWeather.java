package io.github.customhome.launcher.weather;

import android.app.Activity;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Background;
import io.github.customhome.launcher.core.Config;
import io.github.customhome.launcher.core.Net;
import io.github.customhome.launcher.home.HomeScreen;
import io.github.customhome.launcher.home.TopBarPart;
import io.github.customhome.launcher.menu.Menus;
import io.github.customhome.launcher.photo.Night;
import io.github.customhome.launcher.ui.Fonts;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Locale;

/** The weather on the home screen: the line at the top, official warnings, and the forecast card under it. */
public final class HomeWeather implements TopBarPart {
    private static final long REFRESH_MS = 30 * 60_000L;

    private final HomeScreen home;
    private final Activity activity;
    private final Menus menus;
    private final Handler handler;
    private final float density;
    private final TextView weather;
    private final String weatherUrl, weatherPlace, weatherLat, weatherLon;
    /** When the weather was last fetched (elapsedRealtime), successfully or not. */
    private long weatherAt = -REFRESH_MS;
    private boolean weatherLoading;
    /** The last Open-Meteo answer (current, hourly and daily), for the forecast card. */
    private volatile JSONObject forecastJson;
    /** The current weather, for greetings like "Draußen regnet's"; -1 until known. */
    private volatile int codeNow = -1, tempNow = -99;
    /** An official DWD warning, or our own hint for tomorrow; shown in the greeting line and the forecast card. */
    private volatile WeatherAlerts.Warning warning;

    public HomeWeather(HomeScreen home, Menus menus, Handler handler, TextView weather, Config cfg) {
        this.home = home;
        activity = home.activity();
        this.menus = menus;
        this.handler = handler;
        this.weather = weather;
        weatherUrl = Weather.url(cfg, true);
        weatherPlace = cfg.weatherPlace;
        weatherLat = cfg.weatherLatitude;
        weatherLon = cfg.weatherLongitude;
        density = activity.getResources().getDisplayMetrics().density;
    }

    /** Refreshes the weather line at most every 30 minutes, off the main thread. */
    public int code() {
        return codeNow;
    }

    public int temperature() {
        return tempNow;
    }

    public WeatherAlerts.Warning warning() {
        return warning;
    }

    /** Only for the test_warning hook; the next reading replaces it. */
    public void setWarning(WeatherAlerts.Warning w) {
        warning = w;
    }

    @Override
    public void refresh() {
        if (weatherUrl == null || weatherLoading) return;
        long now = SystemClock.elapsedRealtime();
        if (now - weatherAt < REFRESH_MS) return;
        weatherAt = now;
        weatherLoading = true;
        Background.run(() -> {
            String text = null;
            try {
                JSONObject all = new JSONObject(Net.text(weatherUrl));
                forecastJson = all;
                Night.saveSun(activity, all);
                JSONObject cur = all.getJSONObject("current");
                codeNow = cur.getInt("weather_code");
                tempNow = (int) Math.round(cur.getDouble("temperature_2m"));
                text = Weather.line(cur, weatherPlace);
                String rain = Weather.rainHint(activity, all);
                if (rain != null) text += "  ·  " + rain;
            } catch (Exception e) {
                // Offline or the service is down: keep the last reading, retry in 5 minutes.
                Log.w("tvhome", "weather: " + e);
            }
            WeatherAlerts.Warning w = WeatherAlerts.official(activity, weatherLat, weatherLon);
            if (w == null && forecastJson != null) w = WeatherAlerts.tomorrow(activity, forecastJson);
            final WeatherAlerts.Warning newWarning = w;
            final String result = text;
            handler.post(() -> {
                weatherLoading = false;
                boolean changed = (warning == null) != (newWarning == null)
                        || (newWarning != null && !newWarning.line.equals(warning.line));
                warning = newWarning;
                if (changed) home.updateGreeting();
                if (result == null) {
                    weatherAt -= REFRESH_MS - 5 * 60_000L;
                    return;
                }
                weather.setText(result);
                weather.setVisibility(View.VISIBLE);
            });
        });
    }

    /** The forecast card under the weather: the next hours, then the next days. Uses the last reading. */
    public void showForecast() {
        JSONObject all = forecastJson;
        if (all == null) return;
        LinearLayout panel = menus.card();
        final Menus.GlassMenu popup = menus.create(panel, ViewGroup.LayoutParams.WRAP_CONTENT);
        menus.darken(panel);
        try {
            WeatherAlerts.Warning w = warning;
            if (w != null) {
                panel.addView(menus.heading(activity.getString(R.string.warn_title)));
                TextView t = new TextView(activity);
                t.setText(w.level > 0 ? w.line.replace("\u26A0\uFE0E  ", "") + "\n" + w.detail : w.detail);
                Fonts.detail(t);
                t.setTextColor(0xF2FFC46B);
                t.setMaxWidth((int) (420 * density));
                t.setPadding((int) (4 * density), 0, 0, (int) (6 * density));
                panel.addView(t);
            }
            // The heading for the hours carries the next sunset, or after dark the next sunrise.
            String sun = "";
            JSONObject d = all.getJSONObject("daily");
            String nowIso = all.getJSONObject("current").getString("time");
            JSONArray sets = d.optJSONArray("sunset"), rises = d.optJSONArray("sunrise");
            if (sets != null && rises != null && sets.length() > 1) {
                if (nowIso.compareTo(sets.getString(0)) < 0) {
                    sun = activity.getString(R.string.sunset, sets.getString(0).substring(11, 16));
                } else {
                    String rise = nowIso.compareTo(rises.getString(0)) < 0 ? rises.getString(0) : rises.getString(1);
                    sun = activity.getString(R.string.sunrise, rise.substring(11, 16));
                }
            }
            panel.addView(menus.heading(activity.getString(R.string.forecast_hours) + (sun.isEmpty() ? "" : "  ·  "
                    + sun)));
            LinearLayout hours = new LinearLayout(activity);
            hours.setOrientation(LinearLayout.HORIZONTAL);
            JSONObject h = all.getJSONObject("hourly");
            JSONArray times = h.getJSONArray("time");
            String now = all.getJSONObject("current").getString("time").substring(0, 13);
            int start = 0;
            while (start < times.length() && times.getString(start).substring(0, 13).compareTo(now) <= 0) start++;
            for (int i = start, n = 0; i < times.length() && n < 6; i += 2, n++) {
                String hh = times.getString(i).substring(11, 13);
                hours.addView(forecastCell(activity.getString(R.string.forecast_hour, hh),
                        Weather.icon(h.getJSONArray("weather_code").getInt(i), h.getJSONArray("is_day").optInt(i,
                                1) == 1),
                        Math.round(h.getJSONArray("temperature_2m").getDouble(i)) + "°",
                        h.getJSONArray("precipitation_probability").optInt(i, 0)));
            }
            panel.addView(hours);
            panel.addView(menus.heading(activity.getString(R.string.forecast_days)));
            JSONArray days = d.getJSONArray("time");
            LinearLayout dayRow = new LinearLayout(activity);
            dayRow.setOrientation(LinearLayout.HORIZONTAL);
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            SimpleDateFormat wd = new SimpleDateFormat("EEE", Locale.getDefault());
            for (int i = 1; i < days.length() && i <= 3; i++) {
                String label = i == 1 ? activity.getString(R.string.tomorrow) : wd.format(in.parse(days.getString(i)));
                dayRow.addView(forecastCell(label,
                        Weather.icon(d.getJSONArray("weather_code").getInt(i), true),
                        Math.round(d.getJSONArray("temperature_2m_max").getDouble(i)) + "° / "
                                + Math.round(d.getJSONArray("temperature_2m_min").getDouble(i)) + "°",
                        d.getJSONArray("precipitation_probability_max").optInt(i, 0)));
            }
            // The days share the full width of the hours row instead of bunching up on the left.
            for (int i = 0; i < dayRow.getChildCount(); i++) {
                dayRow.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            panel.addView(dayRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        } catch (Exception e) {
            Log.w("tvhome", "forecast: " + e);
            return;
        }
        menus.closeOnAnyKey(panel, popup);
        // Under the date, so the card covers neither the weather nor the date.
        menus.dropIn(popup, panel, activity.findViewById(R.id.date), Gravity.START);
        panel.requestFocus();
    }

    /** One column: label, icon, temperature and, when it may rain, the chance of rain. */
    private View forecastCell(String label, String icon, String temp, int rain) {
        LinearLayout c = new LinearLayout(activity);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setMinimumWidth((int) (64 * density));
        c.setPadding((int) (6 * density), (int) (2 * density), (int) (6 * density), (int) (6 * density));
        String[] lines = {label, icon, temp, rain >= 20 ? "\uD83D\uDCA7 " + rain + "%" : " "};
        // Time and rain as detail, the temperature as the main line, the weather icon a little larger.
        for (int i = 0; i < lines.length; i++) {
            TextView t = new TextView(activity);
            t.setText(lines[i]);
            if (i == 2) Fonts.body(t);
            else Fonts.detail(t);
            if (i == 1) t.setTextSize(20);
            if (i == 3) t.setTextColor(0xFFA8DDFF);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            t.setPadding(0, i == 0 ? 0 : (int) (2 * density), 0, 0);
            c.addView(t);
        }
        return c;
    }
}
