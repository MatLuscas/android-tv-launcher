package io.github.customhome.launcher.media;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.ui.Backdrop;
import io.github.customhome.launcher.ui.EqualizerDrawable;
import io.github.customhome.launcher.ui.Fonts;
import io.github.customhome.launcher.ui.GlassDrawable;

/**
 * The now playing card above the dock: album art, song with moving bars, artist, a progress bar and
 * previous / play-pause / next buttons on a glass card. OK on a button does that; holding OK opens the
 * music app. Up leaves for the top buttons, Down for the dock (see MainActivity).
 */
public final class NowPlayingCard extends LinearLayout {
    public interface Exits {
        void up();

        void down();
    }

    private final float density;
    private final LinearLayout info;
    private final Handler handler;
    private final CoverArt cover;
    private final TextView title, artist;
    private final Progress progress;
    private final ImageView prev, toggle, next;
    private final EqualizerDrawable equalizer;
    private NowPlaying.Track track;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            if (track != null && track.playing && getVisibility() == VISIBLE) handler.postDelayed(this, 1000);
        }
    };

    public NowPlayingCard(Context ctx, Backdrop backdrop, Handler handler, Exits exits) {
        super(ctx);
        this.handler = handler;
        density = ctx.getResources().getDisplayMetrics().density;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(8), dp(8), dp(10), dp(8));
        setBackground(new GlassDrawable(this, backdrop, dp(18), density));
        setVisibility(GONE);
        setAlpha(0f);

        // Cover and title together: OK on them opens the app (its player screen when it has one).
        info = new LinearLayout(ctx);
        info.setOrientation(HORIZONTAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.setPadding(dp(4), dp(4), dp(4), dp(4));
        info.setFocusable(true);
        info.setClickable(true);
        GradientDrawable infoOn = new GradientDrawable();
        infoOn.setColor(0x38FFFFFF);
        infoOn.setStroke(Math.max(1, dp(1)), 0x80FFFFFF);
        infoOn.setCornerRadius(dp(12));
        StateListDrawable infoBg = new StateListDrawable();
        infoBg.addState(new int[] {android.R.attr.state_focused}, infoOn);
        infoBg.addState(new int[] {}, new android.graphics.drawable.ColorDrawable(0));
        info.setBackground(infoBg);
        info.setOnClickListener(v -> {
            if (track != null) NowPlaying.open(getContext(), track);
        });
        addView(info);

        ImageView art = new ImageView(ctx);
        cover = new CoverArt(art, dp(44));
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        info.addView(art, new LayoutParams(dp(44), dp(44)));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(VERTICAL);
        texts.setPadding(dp(10), 0, dp(12), 0);
        title = Fonts.line(ctx, 15, 500, 0xFFFFFFFF);
        equalizer = new EqualizerDrawable(density, ColorStateList.valueOf(0xFFFFFFFF));
        equalizer.setBounds(0, 0, equalizer.getIntrinsicWidth(), equalizer.getIntrinsicHeight());
        title.setCompoundDrawablesRelative(null, null, equalizer, null);
        title.setCompoundDrawablePadding(dp(10));
        artist = Fonts.line(ctx, 13, 400, 0xB3FFFFFF);
        artist.setPadding(0, dp(2), 0, 0);
        progress = new Progress(ctx);
        texts.addView(title, new LayoutParams(dp(170), LayoutParams.WRAP_CONTENT));
        texts.addView(artist, new LayoutParams(dp(170), LayoutParams.WRAP_CONTENT));
        LayoutParams plp = new LayoutParams(dp(170), dp(3));
        plp.topMargin = dp(7);
        texts.addView(progress, plp);
        info.addView(texts);

        prev = button(ctx, backdrop, R.drawable.ic_prev);
        toggle = button(ctx, backdrop, R.drawable.ic_pause);
        next = button(ctx, backdrop, R.drawable.ic_next);
        prev.setOnClickListener(v -> {
            if (track != null) NowPlaying.previous(track);
        });
        toggle.setOnClickListener(v -> {
            if (track != null) NowPlaying.toggle(getContext(), track);
        });
        next.setOnClickListener(v -> {
            if (track != null) NowPlaying.next(track);
        });
        View.OnLongClickListener open = v -> {
            if (track != null) NowPlaying.open(getContext(), track);
            return true;
        };
        View.OnKeyListener keys = (v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    exits.up();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    exits.down();
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (v == prev) info.requestFocus();
                    return v == prev || v == info;    // cover and title are the left end
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    return v == next;    // and so does the right end
                default:
                    return false;
            }
        };
        int gap = dp(6);
        info.setOnLongClickListener(open);
        info.setOnKeyListener(keys);
        for (ImageView b : new ImageView[] {prev, toggle, next}) {
            b.setOnLongClickListener(open);
            b.setOnKeyListener(keys);
            LayoutParams lp = new LayoutParams(dp(34), dp(34));
            lp.leftMargin = b == prev ? 0 : gap;
            addView(b, lp);
        }
    }

    /** Shows the track (dimmed and still while paused), or hides the card for null. */
    public void bind(NowPlaying.Track t) {
        track = t;
        handler.removeCallbacks(tick);
        if (t == null) {
            equalizer.stop();
            return;
        }
        title.setText(t.title);
        artist.setText(t.artist);
        artist.setVisibility(t.artist.isEmpty() ? GONE : VISIBLE);
        cover.show(t);
        toggle.setImageResource(t.playing ? R.drawable.ic_pause : R.drawable.ic_play);
        // Weiterschauen has only play (it opens the app): skipping makes no sense for a closed app.
        prev.setVisibility(t.resumeOnly ? GONE : VISIBLE);
        next.setVisibility(t.resumeOnly ? GONE : VISIBLE);
        // The bars only while playing: paused, the still dots looked like a menu button.
        if (t.playing) {
            equalizer.start();
            title.setCompoundDrawablesRelative(null, null, equalizer, null);
        } else {
            equalizer.stop();
            title.setCompoundDrawablesRelative(null, null, null, null);
        }
        progress.setVisibility(t.duration > 0 ? VISIBLE : INVISIBLE);
        updateProgress();
        if (t.playing) handler.postDelayed(tick, 1000);
    }

    public boolean hasTrack() {
        return track != null;
    }

    /** The button Down from the top bar lands on. */
    public View defaultButton() {
        return toggle;
    }

    public void stop() {
        handler.removeCallbacks(tick);
        equalizer.stop();
    }

    private void updateProgress() {
        if (track == null || track.duration <= 0) return;
        long pos = track.position();
        progress.set(pos < 0 ? 0f : pos / (float) track.duration);
    }

    private ImageView button(Context ctx, Backdrop backdrop, int icon) {
        ImageView b = new ImageView(ctx);
        b.setImageResource(icon);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setFocusable(true);
        b.setClickable(true);
        GradientDrawable on = new GradientDrawable();
        on.setShape(GradientDrawable.OVAL);
        on.setColor(0xF5FFFFFF);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] {android.R.attr.state_focused}, on);
        bg.addState(new int[] {}, new GlassDrawable(b, backdrop, dp(26), density));
        b.setBackground(bg);
        b.setImageTintList(new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}},
                new int[] {0xFF111111, 0xFFFFFFFF}));
        return b;
    }

    private int dp(int v) {
        return Math.round(v * density);
    }

    /** A thin rounded track with a white fill. */
    private static final class Progress extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float fraction;

        Progress(Context ctx) {
            super(ctx);
        }

        void set(float f) {
            fraction = Math.max(0f, Math.min(1f, f));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), w = getWidth();
            r.set(0, 0, w, h);
            paint.setColor(0x40FFFFFF);
            c.drawRoundRect(r, h / 2, h / 2, paint);
            r.set(0, 0, Math.max(h, w * fraction), h);
            paint.setColor(0xFFFFFFFF);
            c.drawRoundRect(r, h / 2, h / 2, paint);
        }
    }
}
