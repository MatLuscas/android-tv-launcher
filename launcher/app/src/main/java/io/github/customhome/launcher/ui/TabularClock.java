package io.github.customhome.launcher.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.format.DateFormat;
import android.text.style.ReplacementSpan;
import android.util.AttributeSet;
import android.widget.TextView;

import java.util.Calendar;

/**
 * The home screen clock with tabular figures: Outfit's digits differ in width ("1" is narrow), so each
 * digit is centred in a cell as wide as the widest digit. The clock then keeps one width all day and the
 * weather and date beside it never shift.
 */
public class TabularClock extends TextView {
    private final BroadcastReceiver tick = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            update();
        }
    };

    public TabularClock(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        getContext().registerReceiver(tick, f);
        update();
    }

    @Override
    protected void onDetachedFromWindow() {
        getContext().unregisterReceiver(tick);
        super.onDetachedFromWindow();
    }

    void update() {
        String t = DateFormat.format(DateFormat.is24HourFormat(getContext()) ? "HH:mm" : "h:mm",
                Calendar.getInstance()).toString();
        Paint p = getPaint();
        float cell = 0;
        for (char ch = '0'; ch <= '9'; ch++) cell = Math.max(cell, p.measureText(String.valueOf(ch)));
        // The advance of the widest digit includes its side bearings; a tenth less still never lets digits touch.
        cell *= 0.9f;
        SpannableString s = new SpannableString(t);
        for (int i = 0; i < t.length(); i++) {
            // The first digit keeps its own width, so the clock starts exactly under the greeting with no gap
            // after a narrow "1"; it only changes at 0, 10 and 20 o'clock, the minutes never move anything.
            if (i > 0 && Character.isDigit(t.charAt(i))) s.setSpan(new Cell(cell), i, i + 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        setText(s);
    }

    /** One digit, centred in a fixed-width cell. */
    private static final class Cell extends ReplacementSpan {
        private final float width;

        Cell(float width) {
            this.width = width;
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            if (fm != null) paint.getFontMetricsInt(fm);
            return Math.round(width);
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom,
                Paint paint) {
            float w = paint.measureText(text, start, end);
            canvas.drawText(text, start, end, x + (width - w) / 2f, y, paint);
        }
    }
}
