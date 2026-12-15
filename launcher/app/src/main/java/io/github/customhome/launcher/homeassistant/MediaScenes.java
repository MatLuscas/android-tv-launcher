package io.github.customhome.launcher.homeassistant;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import io.github.customhome.launcher.media.MediaSessions;
import io.github.customhome.launcher.media.Watcher;
import io.github.customhome.launcher.photo.Night;
import io.github.customhome.launcher.remote.InputKeyService;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Home Assistant scenes for watching: when a video starts in Netflix and the other video apps
 * (homeassistant.json media.apps), media.play runs, on pause media.pause, and when the video ends or the app
 * closes media.stop. Playing starts its scene at once; pause has to hold a second (longer while the remote is
 * seeking, see InputKeyService) and stop a few seconds, so seeking or a short buffer does nothing. Videos the app
 * says are shorter than five minutes (trailers, previews) don't count. Netflix names no video at all and already
 * "plays" its intro when it opens, so for Netflix opening the app is enough to start the scene. Switching the TV
 * off is not the end of a film: the stop scene stays out then. Runs in the media listener, next to PauseWatcher.
 */
public final class MediaScenes implements Watcher {
    private static final String TAG = "TvHome.HAMedia";
    private static final String PLAYING = "playing", PAUSED = "paused", STOPPED = "stopped";
    private static final long SETTLE_MS = 4000;
    private static final long SETTLE_PLAY_MS = 300;
    /** Pausing: a moment, so the light doesn't flash up for a pause that is only skipping a scene. */
    private static final long SETTLE_PAUSE_MS = 1000;
    /** A pause this soon after left, right or the spool keys is the player seeking (InputKeyService): no light. */
    private static final long SEEK_QUIET_MS = 10_000;
    private static final long MIN_VIDEO_MS = 5 * 60_000L;

    private final Context ctx;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final MediaSessions sessions;
    private HomeAssistant.Settings settings;
    /** The state the scenes were last run for, and the one waiting to settle. */
    private String done, pending;
    private String app;

    private final Runnable settle = this::settled;
    public MediaScenes(Context ctx) {
        this.ctx = ctx;
        sessions = new MediaSessions(ctx, handler, this::check);
    }

    @Override
    public void start() {
        if (sessions.running() || !sessions.start()) return;
        done = current();   // whatever plays now was already there: no scene for it
        if (settings != null) Log.i(TAG, "watching " + settings.mediaApps + ", now " + done);
    }

    @Override
    public void stop() {
        handler.removeCallbacks(settle);
        sessions.stop();
    }

    /** Playing beats paused beats stopped, over all the watched apps; notes which app and video. */
    private String current() {
        String state = STOPPED;
        if (settings == null) return state;
        for (MediaController c : sessions.controllers()) {
            if (!settings.mediaApps.contains(c.getPackageName())) continue;
            PlaybackState s = c.getPlaybackState();
            if (s == null) continue;
            MediaMetadata m = c.getMetadata();
            long duration = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
            if (duration > 0 && duration < MIN_VIDEO_MS) continue;   // a trailer or a preview
            String here = MediaSessions.playing(s) ? PLAYING : s.getState() == PlaybackState.STATE_PAUSED ? PAUSED
                    : STOPPED;
            if (here.equals(STOPPED) || (here.equals(PAUSED) && !state.equals(STOPPED))) continue;
            state = here;
            app = c.getPackageName();
            if (state.equals(PLAYING)) break;
        }
        return state;
    }

    /** The settings are looked at again each time, so a homeassistant.json pushed while the TV runs counts at once. */
    private void check() {
        settings = HomeAssistant.settings(ctx);
        if (settings != null && !settings.media()) settings = null;
        String now = current();
        if (now.equals(pending)) return;
        handler.removeCallbacks(settle);
        pending = now.equals(done) ? null : now;
        if (pending != null) {
            handler.postDelayed(settle, pending.equals(PLAYING) ? SETTLE_PLAY_MS : pending.equals(PAUSED)
                    ? SETTLE_PAUSE_MS : SETTLE_MS);
        }
    }

    private void settled() {
        if (PAUSED.equals(pending)) {
            // Still seeking: wait until the keys have been quiet a while, then look again.
            long quiet = InputKeyService.lastSeekAt + SEEK_QUIET_MS - SystemClock.elapsedRealtime();
            if (InputKeyService.lastSeekAt > 0 && quiet > 0) {
                handler.postDelayed(settle, quiet);
                return;
            }
        }
        String state = pending;
        pending = null;
        if (state == null || !state.equals(current()) || state.equals(done)) return;
        String from = done;
        done = state;
        HomeAssistant.Settings s = HomeAssistant.settings(ctx);   // picks up a newly pushed file
        if (s == null) return;
        android.os.PowerManager pm = (android.os.PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        boolean screenOn = pm == null || pm.isInteractive();
        String entity = state.equals(PLAYING) ? s.onPlay : state.equals(PAUSED) ? s.onPause : s.onStop;
        // The switches in the settings menu: the film scene (play and stop), the brighter light while paused.
        boolean wanted = HaPrefs.on(ctx, state.equals(PAUSED) ? HaPrefs.PAUSE : HaPrefs.FILM);
        // Back from a pause with the pause light off: nothing was changed, so nothing to undo.
        if (state.equals(PLAYING) && PAUSED.equals(from) && !HaPrefs.on(ctx, HaPrefs.PAUSE)) wanted = false;
        boolean scene = wanted && !entity.isEmpty() && (screenOn || !state.equals(STOPPED))
                && (!HaPrefs.on(ctx, HaPrefs.DARK) || Night.now(ctx));
        Log.i(TAG, from + " → " + state + " in " + app + (scene ? ", running " + entity : ""));
        if (scene) net.execute(() -> HomeAssistant.run(s, entity));
    }
}
