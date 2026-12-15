package io.github.customhome.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * Confetti falling over the home screen for a few seconds (birthdays, New Year, carnival). It draws
 * only while a burst runs and is idle otherwise, so it costs the TV nothing between bursts.
 */
public final class ConfettiView extends View {
    private static final int PIECES = 70;
    private static final long DURATION_MS = 7000;
    private static final int[] COLORS = {0xFFFFD27A, 0xFFFF7A9C, 0xFF7AD7FF, 0xFFB9FF7A, 0xFFFFFFFF, 0xFFC79BFF};

    private final float[] x = new float[PIECES], y = new float[PIECES], vx = new float[PIECES], vy = new float[PIECES];
    private final float[] spin = new float[PIECES], angle = new float[PIECES], w = new float[PIECES],
            h = new float[PIECES];
    private final int[] color = new int[PIECES];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random();
    private final float density;
    private long start, last;

    public ConfettiView(Context ctx) {
        super(ctx);
        density = ctx.getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
    }

    /** One burst from the top edge. */
    public void burst() {
        if (getWidth() == 0) {
            // A GONE view has no size: show it, and start once it has been laid out.
            setVisibility(VISIBLE);
            post(this::burst);
            return;
        }
        for (int i = 0; i < PIECES; i++) {
            x[i] = random.nextFloat() * getWidth();
            y[i] = -random.nextFloat() * getHeight() * 0.6f;
            vx[i] = (random.nextFloat() - 0.5f) * 60 * density;
            vy[i] = (70 + random.nextFloat() * 90) * density;
            spin[i] = (random.nextFloat() - 0.5f) * 540;
            angle[i] = random.nextFloat() * 360;
            w[i] = (4 + random.nextFloat() * 4) * density;
            h[i] = (7 + random.nextFloat() * 6) * density;
            color[i] = COLORS[random.nextInt(COLORS.length)];
        }
        start = last = SystemClock.uptimeMillis();
        setVisibility(VISIBLE);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (start == 0) return;
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(0.05f, (now - last) / 1000f);
        last = now;
        float t = (now - start) / (float) DURATION_MS;
        if (t >= 1f) {
            start = 0;
            setVisibility(GONE);
            return;
        }
        // Fade out over the last fifth.
        int alpha = t < 0.8f ? 255 : (int) (255 * (1f - (t - 0.8f) / 0.2f));
        for (int i = 0; i < PIECES; i++) {
            x[i] += vx[i] * dt + (float) Math.sin((now + i * 97) / 400.0) * 12 * density * dt;
            y[i] += vy[i] * dt;
            angle[i] += spin[i] * dt;
            if (y[i] > getHeight() + 20 * density) continue;
            paint.setColor(color[i]);
            paint.setAlpha(alpha);
            c.save();
            c.translate(x[i], y[i]);
            c.rotate(angle[i]);
            c.drawRect(-w[i] / 2, -h[i] / 2, w[i] / 2, h[i] / 2, paint);
            c.restore();
        }
        postInvalidateOnAnimation();
    }
}
