package io.github.customhome.launcher.core;

import android.content.Context;
import android.content.res.Resources;

import io.github.customhome.launcher.R;

import java.util.Arrays;
import java.util.List;

/** The launcher's settings from res/values/config.xml, with your own values from launcher/local on top. */
public final class Config {
    public final List<String> dockApps;
    public final List<String> hiddenApps;
    public final String liveTvPackage;
    public final int columns;
    public final int gridColumns;
    public final int rowsBelowDock;
    public final boolean dreamPhotos;
    public final boolean nowPlaying;
    public final boolean homePhoto;
    /** Open-Meteo location for the weather line; an empty latitude hides it. */
    public final String weatherLatitude;
    public final String weatherLongitude;
    public final String weatherPlace;

    private Config(Resources res) {
        dockApps = Arrays.asList(res.getStringArray(R.array.dock_apps));
        hiddenApps = Arrays.asList(res.getStringArray(R.array.hidden_apps));
        liveTvPackage = res.getString(R.string.live_tv_package).trim();
        columns = Math.max(1, res.getInteger(R.integer.columns));
        gridColumns = Math.max(1, res.getInteger(R.integer.grid_columns));
        rowsBelowDock = Math.max(0, res.getInteger(R.integer.rows_below_dock));
        dreamPhotos = res.getBoolean(R.bool.dream_photos);
        nowPlaying = res.getBoolean(R.bool.now_playing);
        homePhoto = res.getBoolean(R.bool.home_photo);
        weatherLatitude = res.getString(R.string.weather_latitude).trim();
        weatherLongitude = res.getString(R.string.weather_longitude).trim();
        weatherPlace = res.getString(R.string.weather_place).trim();
    }

    public static Config load(Context ctx) {
        return new Config(ctx.getResources());
    }
}
