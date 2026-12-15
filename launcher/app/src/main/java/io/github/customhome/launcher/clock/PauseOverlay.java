package io.github.customhome.launcher.clock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import io.github.customhome.launcher.R;

/**
 * The clock screen over a video that has been paused for a while (started by PauseWatcher). It is a window
 * over the video app, not an activity of its own: the video app stays in front underneath and never learns
 * that it was covered. YouTube reloads a video it had to put away, with an ad in front; under this window it
 * just stays paused. Any key closes it and the video is back exactly as it was. It also closes on its own when
 * the video plays again (from the phone, say), when Home is pressed and when the screen goes off.
 * Needs SYSTEM_ALERT_WINDOW, granted by build-and-install.sh with appops.
 */
public final class PauseOverlay {
    private static final String TAG = "TvHome.Pause";
    private static PauseOverlay showing;

    private final Context ctx;
    private final WindowManager wm;
    private final ClockScreen screen;
    private final FrameLayout root;
    private final Runnable onClosed;
    private boolean closing;

    /** Home and the screen going off close the clock screen: neither reaches the window as a key. */
    private final BroadcastReceiver away = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            close();
        }
    };

    private PauseOverlay(Context ctx, Runnable onClosed) {
        this.ctx = ctx;
        this.onClosed = onClosed;
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        screen = new ClockScreen(ctx);
        root = new FrameLayout(ctx) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                // Every key only wakes the screen; it never reaches the video underneath (OK would press play).
                if (event.getAction() == KeyEvent.ACTION_UP) close();
                return true;
            }
        };
        LayoutInflater.from(ctx).inflate(R.layout.dream_clock, root, true);
        root.setFocusable(true);
    }

    public static boolean isShowing() {
        return showing != null;
    }

    /**
     * Main thread only. False without the overlay permission or when the window manager refused it. onClosed runs
     * once the clock screen goes away again.
     */
    public static boolean show(Context ctx, Runnable onClosed) {
        if (showing != null) return true;
        if (!Settings.canDrawOverlays(ctx)) return false;
        PauseOverlay o = new PauseOverlay(ctx, onClosed);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.OPAQUE);
        lp.setTitle("TvHome pause screen");
        o.screen.attach(o.root);
        o.root.setAlpha(0f);
        try {
            o.wm.addView(o.root, lp);
        } catch (Exception e) {
            Log.w(TAG, "pause screen: " + e);
            o.screen.detach();
            return false;
        }
        IntentFilter f = new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {   // Android 14 insists on it
            ctx.registerReceiver(o.away, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            ctx.registerReceiver(o.away, f);
        }
        o.screen.start();
        o.root.requestFocus();
        o.root.animate().alpha(1f).setDuration(400).start();   // fades in over the video
        showing = o;
        return true;
    }

    /** Closes the clock screen on show, if any. Main thread only. */
    public static void hide() {
        if (showing != null) showing.close();
    }

    private void close() {
        if (closing) return;
        closing = true;
        if (showing == this) showing = null;
        try {
            ctx.unregisterReceiver(away);
        } catch (IllegalArgumentException ignored) {
        }
        screen.pause();
        onClosed.run();
        root.animate().alpha(0f).setDuration(250).withEndAction(() -> {
            try {
                wm.removeView(root);
            } catch (IllegalArgumentException ignored) {
            }
            screen.detach();
        }).start();
    }
}
