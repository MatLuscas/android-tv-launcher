package io.github.customhome.launcher.home;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** The home screen on its way into an app and back. */
final class LaunchAnimation {
    private final Activity activity;
    private final View root;
    private final Handler handler;
    /** True from launchOut until the home screen is back (onResume). */
    private boolean launchedOut;

    LaunchAnimation(Activity activity, View root, Handler handler) {
        this.activity = activity;
        this.root = root;
        this.handler = handler;
    }

    /**
     * The way into an app: the whole home screen zooms back a little and fades to black, drawn as one
     * hardware layer (cheap to scale and fade), starting the moment OK is pressed; then start opens the app.
     * The app starts halfway through: started at once, the window manager took over at the app's first frame
     * and the home screen's animation never got drawn; started at the end, opening felt slow.
     */
    void out(Runnable start) {
        if (launchedOut) return;   // a second OK while on the way out
        launchedOut = true;
        activity.getWindow().setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        root.animate().cancel();
        root.setPivotX(root.getWidth() / 2f);
        root.setPivotY(root.getHeight() / 2f);
        root.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        root.animate().scaleX(0.94f).scaleY(0.94f).alpha(0f).setDuration(200)
                .setInterpolator(new DecelerateInterpolator(1.5f))
                .withEndAction(() -> root.setLayerType(View.LAYER_TYPE_NONE, null)).start();
        // Halfway through: by the time the app has its first frame, the home screen is nearly out.
        handler.postDelayed(start, 100);
        // Should the app never come up (it crashed at start), do not stay black.
        handler.postDelayed(launchTimeout, 4000);
    }

    private final Runnable launchTimeout = this::backIfStillHere;

    private void backIfStillHere() {
        if (launchedOut && activity.hasWindowFocus()) back();
    }

    /** The way back: the home screen grows back into place from the black. */
    void back() {
        handler.removeCallbacks(launchTimeout);
        if (!launchedOut) return;
        launchedOut = false;
        root.animate().cancel();
        root.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        root.setScaleX(0.96f);
        root.setScaleY(0.96f);
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(300)
                .setInterpolator(new DecelerateInterpolator(1.5f))
                .withEndAction(() -> root.setLayerType(View.LAYER_TYPE_NONE, null)).start();
    }
}
