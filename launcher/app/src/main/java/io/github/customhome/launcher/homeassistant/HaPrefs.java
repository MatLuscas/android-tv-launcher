package io.github.customhome.launcher.homeassistant;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The Home Assistant switches from the launcher's settings menu (Zuhause): each automation can be turned off on
 * the TV without editing homeassistant.json. Kept per TV in SharedPreferences; unset means the file decides
 * (on, except "only when dark", which follows media.only_when_dark).
 */
public final class HaPrefs {
    public static final String FILM = "film", PAUSE = "pause_light", BED = "bed_lights", NOTIFY = "notify",
            DREAM = "dream", DARK = "only_dark";

    private HaPrefs() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("homeassistant", Context.MODE_PRIVATE);
    }

    public static boolean on(Context ctx, String key) {
        boolean def = true;
        if (key.equals(DARK)) {
            HomeAssistant.Settings s = HomeAssistant.settings(ctx);
            def = s != null && s.onlyWhenDark;
        }
        return prefs(ctx).getBoolean(key, def);
    }

    public static void set(Context ctx, String key, boolean on) {
        prefs(ctx).edit().putBoolean(key, on).apply();
    }
}
