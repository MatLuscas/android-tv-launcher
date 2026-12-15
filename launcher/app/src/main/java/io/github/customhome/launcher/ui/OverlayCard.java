package io.github.customhome.launcher.ui;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * A small card at the top right over any app for 15 seconds (the waste reminder, Home Assistant notices); never
 * takes focus or touches. Needs SYSTEM_ALERT_WINDOW, granted by build-and-install.sh with appops.
 */
public final class OverlayCard {
    /** One line of the card: an icon (may be null) and its text. */
    public static final class Line {
        final Drawable icon;
        final CharSequence text;

        public Line(Drawable icon, CharSequence text) {
            this.icon = icon;
            this.text = text;
        }
    }

    private OverlayCard() {}

    /** False when the overlay may not be shown (no permission) or the window manager refused it. */
    public static boolean show(Context ctx, CharSequence label, List<Line> lines) {
        if (!Settings.canDrawOverlays(ctx)) return false;
        float density = ctx.getResources().getDisplayMetrics().density;
        WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * density);
        card.setPadding(p, (int) (12 * density), p, (int) (14 * density));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE61C1C1E);
        bg.setCornerRadius(20 * density);
        bg.setStroke((int) Math.max(1, density), 0x38FFFFFF);
        card.setBackground(bg);
        TextView title = new TextView(ctx);
        title.setText(label);
        Fonts.label(title);
        card.addView(title);
        for (Line line : lines) {
            LinearLayout row = new LinearLayout(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, (int) (6 * density), 0, 0);
            if (line.icon != null) {
                View dot = new View(ctx);
                dot.setBackground(line.icon);
                int ds = (int) (22 * density);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ds, ds);
                dlp.setMarginEnd((int) (10 * density));
                row.addView(dot, dlp);
            }
            TextView t = new TextView(ctx);
            t.setText(line.text);
            Fonts.body(t);
            row.addView(t);
            card.addView(row);
        }
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        lp.setTitle("TvHome card");
        // Top right, where the home screen's buttons are: out of the way of subtitles and player controls.
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.x = (int) (40 * density);
        lp.y = (int) (32 * density);
        try {
            card.setAlpha(0f);
            card.setTranslationY(-12 * density);
            wm.addView(card, lp);
            card.animate().alpha(1f).translationY(0f).setDuration(350).start();
            new Handler(Looper.getMainLooper()).postDelayed(() -> card.animate().alpha(0f).setDuration(400).withEndAction(() -> {
                try {
                    wm.removeView(card);
                } catch (Exception ignored) {
                }
            }).start(), 15_000);
            return true;
        } catch (Exception e) {
            Log.w("tvhome", "overlay card: " + e);
            return false;
        }
    }
}
