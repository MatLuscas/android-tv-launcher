package io.github.customhome.launcher.waste;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.util.Log;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Net;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Waste collection days from an iCal calendar, as most towns and collection companies export it for an address
 * (config.xml waste_ical_url; "{year}" in it stands for the year, for calendars that come one per year). The file is
 * kept in the cache directory, so the dates are there offline. All methods block.
 */
public final class Waste {
    private static final String TAG = "TvHome.Waste";
    private static final long REFRESH_MS = 24L * 60 * 60 * 1000;

    public static final class Pickup {
        /** As the calendar names it: "Restmülltonne", "Biotonne", "Papiertonne", "Gelber Sack". */
        public final String bin;
        /** yyyymmdd */
        final String day;

        public Pickup(String bin, String day) {
            this.bin = bin;
            this.day = day;
        }

        Calendar calendar() {
            Calendar c = Calendar.getInstance();
            c.clear();
            c.set(Integer.parseInt(day.substring(0, 4)), Integer.parseInt(day.substring(4, 6)) - 1,
                    Integer.parseInt(day.substring(6, 8)));
            return c;
        }
    }

    private Waste() {
    }

    /** Today's and later pickups, earliest first; from this year's and, in December, next year's calendar. */
    static List<Pickup> upcoming(Context ctx, String url) {
        Calendar now = Calendar.getInstance();
        int year = now.get(Calendar.YEAR);
        List<Pickup> all = new ArrayList<>(year(ctx, url, year));
        if (url.contains("{year}") && now.get(Calendar.MONTH) == Calendar.DECEMBER) all.addAll(year(ctx, url, year + 1));
        String today = String.format(Locale.ROOT, "%04d%02d%02d", year, now.get(Calendar.MONTH) + 1,
                now.get(Calendar.DAY_OF_MONTH));
        List<Pickup> out = new ArrayList<>();
        for (Pickup p : all) if (p.day.compareTo(today) >= 0) out.add(p);
        Collections.sort(out, (a, b) -> a.day.compareTo(b.day));
        return out;
    }

    private static List<Pickup> year(Context ctx, String url, int year) {
        File file = new File(ctx.getCacheDir(), "waste-" + year + ".ics");
        if (!file.isFile() || System.currentTimeMillis() - file.lastModified() > REFRESH_MS) {
            try {
                byte[] data = Net.get(url.replace("{year}", String.valueOf(year)));
                if (new String(data, StandardCharsets.UTF_8).contains("BEGIN:VCALENDAR")) {
                    try (FileOutputStream out = new FileOutputStream(file)) {
                        out.write(data);
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, year + ": " + e);   // offline: the cached file, if any, still answers
            }
        }
        if (!file.isFile()) return Collections.emptyList();
        try {
            Log.i(TAG, year + ": cached " + file.length() + " bytes");
            return parse(new String(Net.readAll(new FileInputStream(file)), StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w(TAG, "parse " + year + ": " + e);
            return Collections.emptyList();
        }
    }

    static List<Pickup> parse(String ics) {
        List<Pickup> out = new ArrayList<>();
        Matcher ev = Pattern.compile("BEGIN:VEVENT(.*?)END:VEVENT", Pattern.DOTALL).matcher(ics);
        Pattern day = Pattern.compile("DTSTART[^:]*:(\\d{8})"), what = Pattern.compile("SUMMARY:([^\\r\\n]+)");
        while (ev.find()) {
            Matcher d = day.matcher(ev.group(1)), s = what.matcher(ev.group(1));
            if (d.find() && s.find()) out.add(new Pickup(s.group(1).trim(), d.group(1)));
        }
        return out;
    }

    /** Short name for the home screen: "Restmüll", "Bio", "Papier", "Gelber Sack". */
    public static String shortName(String bin) {
        String b = bin.toLowerCase(Locale.ROOT);
        if (b.startsWith("rest")) return "Restmüll";
        if (b.startsWith("bio")) return "Bio";
        if (b.startsWith("papier")) return "Papier";
        if (b.contains("gelb")) return "Gelber Sack";
        return bin;
    }

    /** The colour people know the bin by. */
    static int color(String bin) {
        String b = bin.toLowerCase(Locale.ROOT);
        if (b.startsWith("rest")) return 0xFF1E1E1E;
        if (b.startsWith("bio")) return 0xFF8B5A2B;
        if (b.startsWith("papier")) return 0xFF2E9E5B;
        if (b.contains("gelb")) return 0xFFF2C200;
        return 0xFF9E9E9E;
    }

    /** Several bins side by side (a day can have more than one), sizeDp high. */
    static Drawable icons(Context ctx, List<String> bins, float sizeDp) {
        int px = Math.round(sizeDp * ctx.getResources().getDisplayMetrics().density), gap = px / 4;
        Drawable[] layers = new Drawable[bins.size()];
        for (int i = 0; i < layers.length; i++) layers[i] = icon(ctx, bins.get(i), sizeDp);
        LayerDrawable d = new LayerDrawable(layers);
        int width = layers.length * px + (layers.length - 1) * gap;
        for (int i = 0; i < layers.length; i++) {
            d.setLayerSize(i, px, px);
            d.setLayerInsetStart(i, i * (px + gap));
        }
        d.setBounds(0, 0, width, px);
        return d;
    }

    /** The bin (or, for the Gelber Sack, a bag) in its colour with a light outline, sizeDp square. */
    static Drawable icon(Context ctx, String bin, float sizeDp) {
        boolean sack = bin.toLowerCase(Locale.ROOT).contains("gelb");
        Drawable fill = ctx.getDrawable(sack ? R.drawable.ic_sack_fill : R.drawable.ic_bin_fill).mutate();
        fill.setTint(color(bin));
        Drawable edge = ctx.getDrawable(sack ? R.drawable.ic_sack_outline : R.drawable.ic_bin_outline);
        LayerDrawable d = new LayerDrawable(
                new Drawable[] {fill, edge});
        int px = Math.round(sizeDp * ctx.getResources().getDisplayMetrics().density);
        d.setBounds(0, 0, px, px);
        return d;
    }
}
