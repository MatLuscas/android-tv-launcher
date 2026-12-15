package io.github.customhome.launcher.media;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Android's media sessions, followed for whoever wants to know what plays: the now playing card, the pause screen
 * and the Home Assistant scenes. Needs notification access for MediaListener (granted at install).
 */
public final class MediaSessions {
    public interface Listener {
        /** A session came or went, or one changed its state or its song. Called on the handler's thread. */
        void onSessionsChanged();
    }

    private static final String TAG = "TvHome.Sessions";

    private final ComponentName component;
    private final Context ctx;
    private final Handler handler;
    private final Listener listener;
    private final List<MediaController> controllers = new ArrayList<>();
    private MediaSessionManager manager;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessions = this::follow;
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            listener.onSessionsChanged();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            listener.onSessionsChanged();
        }

        @Override
        public void onSessionDestroyed() {
            // Drop the dead session itself, or it would keep showing a song that is gone.
            try {
                if (manager != null) {
                    follow(manager.getActiveSessions(component));
                    return;
                }
            } catch (SecurityException ignored) {
            }
            listener.onSessionsChanged();
        }
    };

    public MediaSessions(Context ctx, Handler handler, Listener listener) {
        this.ctx = ctx;
        this.handler = handler;
        this.listener = listener;
        component = new ComponentName(ctx, MediaListener.class);
    }

    /** False without notification access. */
    public boolean start() {
        if (manager != null) return true;
        try {
            manager = ctx.getSystemService(MediaSessionManager.class);
            manager.addOnActiveSessionsChangedListener(sessions, component, handler);
            follow(manager.getActiveSessions(component));
            return true;
        } catch (SecurityException e) {
            Log.w(TAG, "no notification access: " + e);
            manager = null;
            return false;
        }
    }

    public void stop() {
        if (manager != null) manager.removeOnActiveSessionsChangedListener(sessions);
        manager = null;
        for (MediaController c : controllers) c.unregisterCallback(callback);
        controllers.clear();
    }

    public boolean running() {
        return manager != null;
    }

    public List<MediaController> controllers() {
        return controllers;
    }

    private void follow(List<MediaController> list) {
        for (MediaController c : controllers) c.unregisterCallback(callback);
        controllers.clear();
        if (list != null) {
            for (MediaController c : list) {
                c.registerCallback(callback, handler);
                controllers.add(c);
            }
        }
        listener.onSessionsChanged();
    }

    /** Buffering counts: the video or song is on its way, nobody stopped it. */
    public static boolean playing(PlaybackState s) {
        return s != null && (s.getState() == PlaybackState.STATE_PLAYING
                || s.getState() == PlaybackState.STATE_BUFFERING);
    }
}
