package io.github.customhome.launcher.waste;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Background;
import io.github.customhome.launcher.home.HomeScreen;
import io.github.customhome.launcher.home.TopBarPart;
import io.github.customhome.launcher.menu.Menus;
import io.github.customhome.launcher.ui.Fonts;
import io.github.customhome.launcher.ui.OverlayCard;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The waste pickups on the home screen: the entry beside the date, its card, and the evening reminder over other apps. */
public final class WasteLine implements TopBarPart {
    private static final long REFRESH_MS = 30 * 60_000L;

    private final HomeScreen home;
    private final Activity activity;
    private final Menus menus;
    private final Handler handler;
    private final float density;
    private final TextView waste;
    private final View wasteSep;
    /** Next waste pickups, earliest first; empty until loaded. */
    private volatile List<Waste.Pickup> pickups = Collections.emptyList();
    private long wasteAt = -REFRESH_MS;
    private boolean wasteLoading;

    public WasteLine(HomeScreen home, Menus menus, Handler handler, TextView waste, View wasteSep) {
        this.home = home;
        activity = home.activity();
        this.menus = menus;
        this.handler = handler;
        this.waste = waste;
        this.wasteSep = wasteSep;
        density = activity.getResources().getDisplayMetrics().density;
        activity.registerReceiver(screenOn, new IntentFilter(Intent.ACTION_SCREEN_ON));
    }

    /** The home screen is on show, with this line in view: no reminder needed. */
    public void seen() {
        launcherSeenSinceScreenOn = true;
    }

    public void destroy() {
        handler.removeCallbacks(wasteReminder);
        try {
            activity.unregisterReceiver(screenOn);
        } catch (IllegalArgumentException ignored) {
        }
    }

    /** Reloads the waste calendar at most every 30 minutes (the file itself is refreshed once a day). */
    @Override
    public void refresh() {
        String url = activity.getString(R.string.waste_ical_url).trim();
        if (url.isEmpty() || wasteLoading) return;
        long now = SystemClock.elapsedRealtime();
        if (now - wasteAt < REFRESH_MS && !pickups.isEmpty()) {
            showWasteSummary();   // the date may have moved on (midnight): relabel from what is loaded
            return;
        }
        wasteAt = now;
        wasteLoading = true;
        Background.run(() -> {
            List<Waste.Pickup> list = Waste.upcoming(activity, url);
            handler.post(() -> {
                wasteLoading = false;
                if (!list.isEmpty()) pickups = list;
                showWasteSummary();
                scheduleWasteReminder();
            });
        });
    }

    /** Days from today to the pickup: 0 today, 1 tomorrow. */
    public static int daysUntil(Waste.Pickup p) {
        Calendar today = Calendar.getInstance();
        Calendar t = Calendar.getInstance();
        t.clear();
        t.set(today.get(Calendar.YEAR), today.get(Calendar.MONTH), today.get(Calendar.DAY_OF_MONTH));
        return (int) Math.round((p.calendar().getTimeInMillis() - t.getTimeInMillis()) / 86_400_000.0);
    }

    /** "heute", "morgen", "Mi." (this week) or "Mi., 21.10.". */
    private String whenText(Waste.Pickup p) {
        int d = daysUntil(p);
        if (d == 0) return activity.getString(R.string.today);
        if (d == 1) return activity.getString(R.string.tomorrow);
        Date date = p.calendar().getTime();
        String wd = new SimpleDateFormat("EEE", Locale.getDefault()).format(date);
        return d < 7 ? wd : wd + ", " + new SimpleDateFormat("dd.MM.", Locale.getDefault()).format(date);
    }

    /**
     * The pickups still ahead: from waste_today_until_hour on, today's are done (the bins have been emptied),
     * so the line and the card move on to the next ones.
     */
    private List<Waste.Pickup> pending() {
        boolean todayDone = Calendar.getInstance().get(Calendar.HOUR_OF_DAY) >= activity.getResources().getInteger(R.integer.waste_today_until_hour);
        if (!todayDone) return pickups;
        List<Waste.Pickup> out = new ArrayList<>();
        for (Waste.Pickup p : pickups) if (daysUntil(p) > 0) out.add(p);
        return out;
    }

    /** The earliest pickup day and every bin collected that day. */
    public List<Waste.Pickup> nextDay() {
        List<Waste.Pickup> out = new ArrayList<>();
        for (Waste.Pickup p : pending()) {
            if (!out.isEmpty() && !p.day.equals(out.get(0).day)) break;
            out.add(p);
        }
        return out;
    }

    private void showWasteSummary() {
        List<Waste.Pickup> next = nextDay();
        if (next.isEmpty()) {
            waste.setVisibility(View.GONE);
            wasteSep.setVisibility(View.GONE);
            return;
        }
        List<String> bins = new ArrayList<>();
        StringBuilder names = new StringBuilder();
        for (Waste.Pickup p : next) {
            bins.add(p.bin);
            names.append(names.length() == 0 ? "" : ", ").append(p.bin);
        }
        waste.setCompoundDrawablesRelative(Waste.icons(activity, bins, 15), null, null, null);
        int d = daysUntil(next.get(0));
        // Further off than waste_date_days: just the bin, so the line stays short; the date comes with the day.
        boolean soon = d <= activity.getResources().getInteger(R.integer.waste_date_days);
        waste.setText(soon ? whenText(next.get(0)) : "");
        waste.setCompoundDrawablePadding(soon ? (int) (5 * density) : 0);
        waste.setContentDescription(names + ", " + whenText(next.get(0)));
        waste.setVisibility(View.VISIBLE);
        wasteSep.setVisibility(View.VISIBLE);
        home.updateGreeting();
    }

    /** OK on the waste line: every bin with its next pickup. */
    public void showCard() {
        if (pickups.isEmpty()) return;
        LinearLayout panel = menus.card();
        final Menus.GlassMenu popup = menus.create(panel, menus.width());
        menus.darken(panel);
        panel.addView(menus.heading(activity.getString(R.string.waste_title,
                activity.getString(R.string.waste_place))));
        Map<String, Waste.Pickup> first = new java.util.LinkedHashMap<>();
        for (Waste.Pickup pk : pending()) if (!first.containsKey(pk.bin)) first.put(pk.bin, pk);
        for (Waste.Pickup pk : first.values()) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding((int) (4 * density), (int) (6 * density), (int) (4 * density), (int) (6 * density));
            View dot = new View(activity);
            dot.setBackground(Waste.icon(activity, pk.bin, 22));
            int ds = (int) (22 * density);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ds, ds);
            dlp.setMarginEnd((int) (12 * density));
            row.addView(dot, dlp);
            TextView name = new TextView(activity);
            name.setText(pk.bin);
            Fonts.body(name);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView when = new TextView(activity);
            String w = whenText(pk);
            int d = daysUntil(pk);
            when.setText(d <= 1 ? w : w + (d < 7 ? ", " + new SimpleDateFormat("dd.MM.",
                    Locale.getDefault()).format(pk.calendar().getTime()) : ""));
            Fonts.detail(when);
            if (d <= 1) when.setTextColor(0xFFFFFFFF);
            row.addView(when);
            panel.addView(row);
        }
        menus.closeOnAnyKey(panel, popup);
        menus.dropIn(popup, panel, waste, Gravity.START);
        panel.requestFocus();
    }

    // ---- the reminder over other apps

    /** Set by the screen coming on, cleared once the home screen has been seen since (then the line was in view). */
    private boolean launcherSeenSinceScreenOn = true;
    private long screenOnAt;
    private final Runnable wasteReminder = this::maybeShowWasteReminder;
    private final BroadcastReceiver screenOn = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent intent) {
            screenOnAt = System.currentTimeMillis();
            launcherSeenSinceScreenOn = activity.hasWindowFocus();
            scheduleWasteReminder();
        }
    };

    /**
     * The evening before a pickup: a few minutes after the TV was switched on, or at the reminder hour if it
     * was already on, a small card over whatever app is open. Once per evening, and not when the home screen
     * (with its waste line) has been on screen since the TV came on.
     */
    private void scheduleWasteReminder() {
        handler.removeCallbacks(wasteReminder);
        if (screenOnAt == 0 || launcherSeenSinceScreenOn) return;
        Calendar at = Calendar.getInstance();
        at.set(Calendar.HOUR_OF_DAY, activity.getResources().getInteger(R.integer.waste_reminder_hour));
        at.set(Calendar.MINUTE, 0);
        at.set(Calendar.SECOND, 0);
        long when = Math.max(screenOnAt
                + activity.getResources().getInteger(R.integer.waste_reminder_delay_min) * 60_000L,
                        at.getTimeInMillis());
        long delay = when - System.currentTimeMillis();
        if (delay < 6 * 60 * 60 * 1000L) handler.postDelayed(wasteReminder, Math.max(0, delay));
    }

    private void maybeShowWasteReminder() {
        if (launcherSeenSinceScreenOn) return;
        List<Waste.Pickup> next = nextDay();
        if (next.isEmpty() || daysUntil(next.get(0)) != 1) return;
        if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < activity.getResources().getInteger(R.integer.waste_reminder_hour)) return;
        String key = next.get(0).day;
        SharedPreferences prefs = activity.getSharedPreferences("waste", Context.MODE_PRIVATE);
        if (key.equals(prefs.getString("reminded", null))) return;
        if (showWasteOverlay(next)) prefs.edit().putString("reminded", key).apply();
    }

    public boolean showWasteOverlay(List<Waste.Pickup> bins) {
        List<OverlayCard.Line> lines = new ArrayList<>();
        for (Waste.Pickup pk : bins) {
            lines.add(new OverlayCard.Line(Waste.icon(activity, pk.bin, 22),
                    activity.getString(R.string.waste_reminder_line, pk.bin)));
        }
        return OverlayCard.show(activity, activity.getString(R.string.waste_reminder_label), lines);
    }
}
