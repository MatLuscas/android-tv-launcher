package io.github.customhome.launcher.clock;

import android.content.Context;
import android.service.dreams.DreamService;
import android.util.Log;

import io.github.customhome.launcher.R;

/**
 * Screensaver: the clock screen (ClockScreen) with Bing's photos, clock, date, weather and the song playing.
 * Pick it in Settings, or `settings put secure screensaver_components io.github.customhome.launcher/io.github.customhome.launcher.clock.ClockDream`.
 */
public class ClockDream extends DreamService {
    /** True while the screensaver shows; the pause screen then stays away (PauseWatcher). */
    public static volatile boolean dreaming;
    private final ClockScreen screen = new ClockScreen(this);

    /**
     * The screensaver starts after screensaver_min idle minutes. Philips sets the delay back to 7 days on
     * every boot; the launcher puts it back when its media listener connects (right after boot) and when
     * the home screen starts.
     */
    public static void keepDelay(Context ctx) {
        int min = ctx.getResources().getInteger(R.integer.screensaver_min);
        if (min <= 0 || !android.provider.Settings.System.canWrite(ctx)) return;
        try {
            int want = min * 60_000;
            android.content.ContentResolver cr = ctx.getContentResolver();
            if (android.provider.Settings.System.getInt(cr, android.provider.Settings.System.SCREEN_OFF_TIMEOUT,
                    -1) != want) {
                android.provider.Settings.System.putInt(cr, android.provider.Settings.System.SCREEN_OFF_TIMEOUT, want);
                Log.i("tvhome", "screensaver delay set to " + min + " min");
            }
        } catch (Exception e) {
            Log.w("tvhome", "screensaver delay: " + e);
        }
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);   // any key wakes the TV back to where it was
        setFullscreen(true);
        setScreenBright(false);
        setContentView(R.layout.dream_clock);
        screen.attach(getWindow().getDecorView());
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        dreaming = true;
        screen.start();
    }

    @Override
    public void onDreamingStopped() {
        dreaming = false;
        screen.pause();
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        screen.detach();
        super.onDetachedFromWindow();
    }
}
