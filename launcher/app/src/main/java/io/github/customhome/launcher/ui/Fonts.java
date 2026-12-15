package io.github.customhome.launcher.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.widget.TextView;

import io.github.customhome.launcher.R;

import java.util.HashMap;
import java.util.Map;

/**
 * Outfit at a given weight, made once and reused. Outfit is a variable font: every
 * fontVariationSettings on a TextView (in XML too) builds a new Typeface from the font file, which
 * costs the TV milliseconds per text view, so a menu or a screen of tiles paid it dozens of times.
 */
public final class Fonts {
    private static final Map<Integer, Typeface> CACHE = new HashMap<>();

    private Fonts() {
    }

    static Typeface outfit(Context ctx, int weight) {
        Typeface t = CACHE.get(weight);
        if (t == null) {
            TextView probe = new TextView(ctx);
            probe.setTypeface(ctx.getResources().getFont(R.font.outfit));
            probe.setFontVariationSettings("'wght' " + weight);
            t = probe.getPaint().getTypeface();
            CACHE.put(weight, t);
        }
        return t;
    }

    public static void apply(TextView v, int weight) {
        v.setTypeface(outfit(v.getContext(), weight));
    }

    /** One line of text that ends in … when it does not fit, for the cards above the dock. */
    public static TextView line(Context ctx, float sp, int weight, int color) {
        TextView t = new TextView(ctx);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        apply(t, weight);
        return t;
    }

    // The menus' type scale, so every menu reads alike.

    /** Section heading ("NETZWERK", "NÄCHSTE STUNDEN"): 11sp capitals, 500, muted, spaced. */
    public static void label(TextView v) {
        v.setTextSize(11);
        v.setAllCaps(true);
        v.setLetterSpacing(0.18f);
        v.setTextColor(0x8CFFFFFF);
        apply(v, 500);
    }

    /** Main line (menu rows, network name, temperatures, a measured value): 15sp, 500, white. */
    public static void body(TextView v) {
        v.setTextSize(15);
        v.setTextColor(0xFFFFFFFF);
        apply(v, 500);
    }

    /** Detail (signal, times, rain, ping, status): 13sp, 400, slightly muted. */
    public static void detail(TextView v) {
        v.setTextSize(13);
        v.setTextColor(0xCCFFFFFF);
        apply(v, 400);
    }
}
