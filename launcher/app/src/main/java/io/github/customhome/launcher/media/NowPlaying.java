package io.github.customhome.launcher.media;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Apps;
import io.github.customhome.launcher.core.Background;


/**
 * What is playing in any music app (Spotify, YouTube Music, ...), from Android's media sessions.
 * Needs notification access for MediaListener (granted at install); without it, start() does nothing.
 * Reports the playing session first, else a paused one, else nothing. Spotify's session on the TV also follows
 * what the account plays elsewhere, so music is left out while its owner is out of the house (setAway).
 */
public final class NowPlaying {
    private static final String TAG = "TvHome.NowPlaying";
    /** A song paused longer than this is no longer shown: you've moved on to something else. */
    private static final long PAUSED_FOR_MS = 2 * 60 * 60_000L;
    /** A paused video stays as "watch on" for this long (config.xml pause_screen_apps are the video apps). */
    private static final long VIDEO_PAUSED_FOR_MS = 12 * 60 * 60_000L;
    private java.util.Set<String> videoApps;
    /** From Home Assistant; for the whole process, so the screensaver knows it from its first frame. */
    private static volatile boolean away;
    private boolean awayApplied;

    public static final class Track {
        public final String title, artist;
        final Bitmap art;
        public final boolean playing;
        final MediaController controller;
        /** Song length in ms, or 0 when the app doesn't say. */
        final long duration;
        /** True when art is the song's cover; false when it is only the app's icon (DISPLAY_ICON). */
        final boolean artIsCover;
        /** The app it plays in. */
        final String pkg;
        /**
         * "Weiterschauen": the last video, remembered after its app closed its session (Netflix and ZDF do
         * when you leave them). controller is null; play opens the app.
         */
        public final boolean resumeOnly;

        public Track(String title, String artist, Bitmap art, boolean artIsCover, boolean playing,
                MediaController controller,
              long duration) {
            this.title = title;
            this.artist = artist;
            this.art = art;
            this.artIsCover = artIsCover;
            this.playing = playing;
            this.controller = controller;
            this.duration = duration;
            this.pkg = controller.getPackageName();
            this.resumeOnly = false;
        }

        public Track(String title, String subtitle, Bitmap art, String pkg) {
            this.title = title;
            this.artist = subtitle;
            this.art = art;
            this.artIsCover = art != null;
            this.playing = false;
            this.controller = null;
            this.duration = 0;
            this.pkg = pkg;
            this.resumeOnly = true;
        }

        /** Where playback is now, in ms, extrapolated from the session's last update; -1 when unknown. */
        long position() {
            if (controller == null) return -1;
            PlaybackState s = controller.getPlaybackState();
            if (s == null || s.getPosition() < 0) return -1;
            long pos = s.getPosition();
            if (s.getState() == PlaybackState.STATE_PLAYING) {
                pos += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
            }
            return duration > 0 ? Math.min(pos, duration) : pos;
        }
    }

    public interface Listener {
        /** Called on the handler's thread; null when nothing is playing or paused. */
        void onNowPlaying(Track track);
    }

    private final Context ctx;
    private final Handler handler;
    private final Listener listener;
    private final MediaSessions sessions;
    /** Re-checks when a paused song runs out its PAUSED_FOR_MS, since no callback fires then. */
    private final Runnable recheck = this::publish;

    public NowPlaying(Context ctx, Handler handler, Listener listener) {
        this.ctx = ctx;
        this.handler = handler;
        this.listener = listener;
        sessions = new MediaSessions(ctx, handler, this::publish);
    }

    static boolean hasAccess(Context ctx) {
        String enabled = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
        return enabled != null && enabled.contains(new ComponentName(ctx, MediaListener.class).flattenToString());
    }

    public void start() {
        if (hasAccess(ctx)) sessions.start();
    }

    public void stop() {
        handler.removeCallbacks(recheck);
        sessions.stop();
    }

    /** Call on the handler's thread. */
    public void setAway(boolean nowAway) {
        away = nowAway;
        if (sessions.running() && awayApplied != nowAway) publish();
    }

    private void publish() {
        handler.removeCallbacks(recheck);
        awayApplied = away;
        MediaController best = null;
        boolean bestPlaying = false;
        long pausedLeft = -1;   // ms until the paused candidate expires
        if (videoApps == null) videoApps = new java.util.HashSet<>(java.util.Arrays.asList(
                ctx.getResources().getStringArray(R.array.pause_screen_apps)));
        for (MediaController c : sessions.controllers()) {
            PlaybackState s = c.getPlaybackState();
            if (s == null || c.getMetadata() == null) continue;
            int st = s.getState();
            if (videoApps.contains(c.getPackageName())) rememberVideo(c, s);
            else if (away) continue;
            boolean playing = MediaSessions.playing(s);
            boolean paused = st == PlaybackState.STATE_PAUSED;
            if (paused) {
                long keep = videoApps.contains(c.getPackageName()) ? VIDEO_PAUSED_FOR_MS : PAUSED_FOR_MS;
                long left = keep - (SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime());
                if (left <= 0) paused = false;   // paused too long ago: gone
                else if (best == null) pausedLeft = left;
            }
            if (playing && !bestPlaying) {
                best = c;
                bestPlaying = true;
            } else if (paused && best == null) {
                best = c;
            }
        }
        if (best == null) {
            listener.onNowPlaying(lastVideo());
            return;
        }
        if (!bestPlaying && pausedLeft > 0) handler.postDelayed(recheck, pausedLeft + 500);
        MediaMetadata m = best.getMetadata();
        String title = first(m, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE);
        if (title.isEmpty()) {
            listener.onNowPlaying(null);
            return;
        }
        String artist = first(m, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_ARTIST,
                MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        Bitmap art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        boolean cover = art != null;
        if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        listener.onNowPlaying(new Track(title, artist, art, cover, bestPlaying, best,
                Math.max(0, m.getLong(MediaMetadata.METADATA_KEY_DURATION))));
    }

    // ---- Weiterschauen ---------------------------------------------------------------------------

    private SharedPreferences videoPrefs() {
        return ctx.getSharedPreferences("last_video", Context.MODE_PRIVATE);
    }

    /** Keeps the video a video app shows (title, subtitle, picture), or forgets it once it has played to the end. */
    private void rememberVideo(MediaController c, PlaybackState s) {
        MediaMetadata m = c.getMetadata();
        String title = first(m, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE);
        if (title.isEmpty()) return;
        long duration = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        int st = s.getState();
        if ((st == PlaybackState.STATE_STOPPED || st == PlaybackState.STATE_NONE)
                && duration > 0 && s.getPosition() >= duration - 60_000L) {
            videoPrefs().edit().clear().apply();   // watched to the end: nothing to go on with
            return;
        }
        if (st != PlaybackState.STATE_PLAYING && st != PlaybackState.STATE_PAUSED
                && st != PlaybackState.STATE_BUFFERING) return;
        String subtitle = first(m, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_ARTIST);
        SharedPreferences p = videoPrefs();
        boolean same = title.equals(p.getString("title", null)) && c.getPackageName().equals(p.getString("pkg", null));
        p.edit().putString("pkg", c.getPackageName()).putString("title", title).putString("subtitle", subtitle)
                .putLong("at", System.currentTimeMillis()).apply();
        Bitmap art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        java.io.File f = new java.io.File(ctx.getCacheDir(), "last_video.png");
        if (!same || !f.isFile()) {
            if (art == null) {
                f.delete();
                return;
            }
            final Bitmap copy = art;
            Background.run(() -> {
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                    copy.compress(Bitmap.CompressFormat.PNG, 100, out);
                } catch (Exception e) {
                    Log.w(TAG, "last video art: " + e);
                }
            });
        }
    }

    /** The remembered video, for at most VIDEO_PAUSED_FOR_MS, while its app is still installed; else null. */
    private Track lastVideo() {
        SharedPreferences p = videoPrefs();
        String pkg = p.getString("pkg", null), title = p.getString("title", null);
        if (pkg == null || title == null) return null;
        if (System.currentTimeMillis() - p.getLong("at", 0) > VIDEO_PAUSED_FOR_MS) return null;
        String app;
        try {
            app = ctx.getPackageManager().getApplicationLabel(ctx.getPackageManager().getApplicationInfo(pkg,
                    0)).toString();
        } catch (Exception e) {
            return null;
        }
        Bitmap art = null;
        java.io.File f = new java.io.File(ctx.getCacheDir(), "last_video.png");
        if (f.isFile()) art = BitmapFactory.decodeFile(f.getPath());
        if (art == null) {
            try {
                Drawable d = ctx.getPackageManager().getApplicationBanner(pkg);
                if (d == null) d = ctx.getPackageManager().getApplicationIcon(pkg);
                art = drawableToBitmap(d);
            } catch (Exception ignored) {
            }
        }
        return new Track(title, ctx.getString(R.string.watch_on, app), art, pkg);
    }

    private static Bitmap drawableToBitmap(Drawable d) {
        int w = Math.max(1, d.getIntrinsicWidth()), h = Math.max(1, d.getIntrinsicHeight());
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(b);
        d.setBounds(0, 0, w, h);
        d.draw(c);
        return b;
    }

    private static String first(MediaMetadata m, String... keys) {
        for (String k : keys) {
            CharSequence v = m.getText(k);
            if (v != null && v.toString().trim().length() > 0) return v.toString().trim();
        }
        return "";
    }

    /**
     * Play or pause. A paused video is resumed in its app: video apps let their player go once you leave
     * them, so a play sent from the home screen would go nowhere. Music plays on in the background.
     */
    static void toggle(Context ctx, Track t) {
        if (t.resumeOnly) {
            open(ctx, t);
            return;
        }
        if (t.playing) {
            t.controller.getTransportControls().pause();
            return;
        }
        String pkg = t.controller.getPackageName();
        boolean video = java.util.Arrays.asList(ctx.getResources().getStringArray(R.array.pause_screen_apps)).contains(pkg);
        // Music: play on in the background, through the app's session as it is now (the card's may be gone).
        MediaController live = video ? null : pausedSession(ctx, pkg);
        if (live != null) {
            live.getTransportControls().play();
            return;
        }
        open(ctx, t);
        // The app builds a new player (and media session) when it opens: find that session and press play
        // once it is ready, retrying for a few seconds. An app that resumes on its own is left alone.
        resumeWhenReady(ctx.getApplicationContext(), pkg, new Handler(android.os.Looper.getMainLooper()), 0);
    }

    /** The app's media session if it is there now and paused, else null. */
    private static MediaController pausedSession(Context ctx, String pkg) {
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            for (MediaController c : msm.getActiveSessions(new ComponentName(ctx, MediaListener.class))) {
                PlaybackState st = c.getPlaybackState();
                if (pkg.equals(c.getPackageName()) && st != null
                        && st.getState() == PlaybackState.STATE_PAUSED) return c;
            }
        } catch (Exception e) {
            Log.w(TAG, "sessions: " + e);
        }
        return null;
    }

    private static void resumeWhenReady(Context ctx, String pkg, Handler h, int attempt) {
        if (attempt >= 12) return;
        h.postDelayed(() -> {
            try {
                MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
                for (MediaController c : msm.getActiveSessions(new ComponentName(ctx, MediaListener.class))) {
                    if (!pkg.equals(c.getPackageName())) continue;
                    PlaybackState s = c.getPlaybackState();
                    int st = s == null ? -1 : s.getState();
                    if (MediaSessions.playing(s)) return;   // done
                    if (st == PlaybackState.STATE_PAUSED || st == PlaybackState.STATE_STOPPED) {
                        c.getTransportControls().play();
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "resume: " + e);
            }
            resumeWhenReady(ctx, pkg, h, attempt + 1);
        }, attempt == 0 ? 1200 : 500);
    }

    static void previous(Track t) {
        if (t.controller == null) return;
        t.controller.getTransportControls().skipToPrevious();
    }

    static void next(Track t) {
        if (t.controller == null) return;
        t.controller.getTransportControls().skipToNext();
    }

    /** The app's own player screen, or failing that its launch activity. */
    static void open(Context ctx, Track t) {
        PendingIntent pi = t.controller == null ? null : t.controller.getSessionActivity();
        try {
            if (pi != null) {
                pi.send();
                return;
            }
        } catch (PendingIntent.CanceledException ignored) {
        }
        Intent i = Apps.launchIntent(ctx, t.pkg);
        if (i != null) ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
