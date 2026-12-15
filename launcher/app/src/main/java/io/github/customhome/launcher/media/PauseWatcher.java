package io.github.customhome.launcher.media;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.clock.ClockDream;
import io.github.customhome.launcher.clock.PauseOverlay;
import io.github.customhome.launcher.remote.InputKeyService;

import java.util.HashSet;
import java.util.Set;

/**
 * Starts the pause screen (PauseOverlay) when a video app has been paused for pause_screen_min minutes,
 * and closes it when that video plays again (config.xml pause_screen_apps are the video apps). Until then it
 * keeps the screensaver away: the screensaver would put the video app away, and YouTube then reloads the
 * video with an ad in front; the pause screen leaves it paused underneath. Music is
 * different: music apps keep the screen on, so Android never starts the screensaver over them; when music
 * plays or is paused and no key was pressed for pause_screen_min minutes (InputKeyService counts), the
 * pause screen shows with the song. Runs in the media listener, so it works while another app is on screen.
 */
public final class PauseWatcher implements Watcher {
    private static final String TAG = "TvHome.Pause";
    private final Context ctx;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> apps = new HashSet<>();
    private final MediaSessions sessions;
    private String pausedPkg;
    /**
     * Held from the pause on and for as long as the pause screen shows, so the screensaver never comes over the
     * video: it starts the moment nothing holds the screen on, even before the pause screen's window is drawn.
     */
    private final PowerManager.WakeLock noDream;
    /** True while the pause screen on show was started for a paused video (it closes when that plays). */
    private boolean shownForVideo;
    private final Runnable show = this::showIfStillPaused;
    /** When the screen last came on: switching the TV on counts as using it (the power key never reaches InputKeyService). */
    private volatile long awakeSince = SystemClock.elapsedRealtime();
    private final BroadcastReceiver screenOn = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            awakeSince = SystemClock.elapsedRealtime();
        }
    };
    private final Runnable idleCheck = new Runnable() {
        @Override
        public void run() {
            checkMusicIdle();
            handler.postDelayed(this, 30_000);
        }
    };

    PauseWatcher(Context ctx) {
        this.ctx = ctx;
        for (String p : ctx.getResources().getStringArray(R.array.pause_screen_apps)) apps.add(p);
        sessions = new MediaSessions(ctx, handler, this::check);
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        @SuppressWarnings("deprecation")   // the bright lock is the one that holds off the screensaver without dimming
        PowerManager.WakeLock lock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "TvHome:pause");
        lock.setReferenceCounted(false);
        noDream = lock;
    }

    @Override
    public void start() {
        int min = ctx.getResources().getInteger(R.integer.pause_screen_min);
        if (min <= 0 || apps.isEmpty() || !sessions.start()) return;
        handler.postDelayed(idleCheck, 30_000);
        ctx.registerReceiver(screenOn, new android.content.IntentFilter(Intent.ACTION_SCREEN_ON));
    }

    @Override
    public void stop() {
        handler.removeCallbacks(show);
        handler.removeCallbacks(idleCheck);
        noDream.release();
        sessions.stop();
        try {
            ctx.unregisterReceiver(screenOn);
        } catch (IllegalArgumentException ignored) {
        }
    }

    /** The paused video app, or null when a video plays or none is paused. */
    private String paused() {
        String found = null;
        for (MediaController c : sessions.controllers()) {
            if (!apps.contains(c.getPackageName())) continue;
            PlaybackState s = c.getPlaybackState();
            if (s == null) continue;
            if (MediaSessions.playing(s)) return null;
            if (s.getState() == PlaybackState.STATE_PAUSED) found = c.getPackageName();
        }
        return found;
    }

    private void check() {
        String p = paused();
        if (p == null) {
            pausedPkg = null;
            handler.removeCallbacks(show);
            if (!PauseOverlay.isShowing()) noDream.release();
            if (PauseOverlay.isShowing() && shownForVideo && videoPlaying()) PauseOverlay.hide();   // playing again: the video comes back
            return;
        }
        if (p.equals(pausedPkg)) return;
        pausedPkg = p;
        handler.removeCallbacks(show);
        long delay = ctx.getResources().getInteger(R.integer.pause_screen_min) * 60_000L;
        handler.postDelayed(show, delay);
        // A little longer than the wait: should the pause screen not come, the screensaver still does.
        if (!PauseOverlay.isShowing()) noDream.acquire(delay + 30_000L);
        Log.i(TAG, p + " paused");
    }

    private boolean videoPlaying() {
        for (MediaController c : sessions.controllers()) {
            if (!apps.contains(c.getPackageName())) continue;
            if (MediaSessions.playing(c.getPlaybackState())) return true;
        }
        return false;
    }

    /** A music app (anything not in pause_screen_apps) playing, or paused in the last hour. */
    private boolean musicOn() {
        for (MediaController c : sessions.controllers()) {
            if (apps.contains(c.getPackageName()) || c.getMetadata() == null) continue;
            PlaybackState s = c.getPlaybackState();
            if (s == null) continue;
            if (MediaSessions.playing(s)) return true;
            if (s.getState() == PlaybackState.STATE_PAUSED
                    && SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime() < 60 * 60_000L) return true;
        }
        return false;
    }

    private void checkMusicIdle() {
        long last = InputKeyService.lastKeyAt;
        if (last == 0 || PauseOverlay.isShowing() || videoPlaying() || !musicOn()) return;
        long idle = SystemClock.elapsedRealtime() - Math.max(last, awakeSince);
        if (idle < ctx.getResources().getInteger(R.integer.pause_screen_min) * 60_000L) return;
        start(false, "music idle");
    }

    private void start(boolean forVideo, String why) {
        // The screensaver already shows the clock; and with the screen off there is nobody to show it to.
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        if (ClockDream.dreaming || (pm != null && !pm.isInteractive())) return;
        if (PauseOverlay.show(ctx, noDream::release)) {
            noDream.acquire();   // until the pause screen closes
            shownForVideo = forVideo;
            Log.i(TAG, "pause screen: " + why);
        } else {
            Log.w(TAG, "pause screen: no overlay permission or refused");
        }
    }

    private void showIfStillPaused() {
        if (pausedPkg == null || !pausedPkg.equals(paused()) || PauseOverlay.isShowing()) return;
        start(true, "over " + pausedPkg);
        if (!PauseOverlay.isShowing()) noDream.release();   // no pause screen: the screensaver may come
    }
}
