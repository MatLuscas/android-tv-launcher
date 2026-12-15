package io.github.customhome.launcher.home;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import io.github.customhome.launcher.BuildConfig;
import io.github.customhome.launcher.R;
import io.github.customhome.launcher.ui.ConfettiView;
import io.github.customhome.launcher.waste.Waste;
import io.github.customhome.launcher.waste.WasteLine;
import io.github.customhome.launcher.weather.HomeWeather;
import io.github.customhome.launcher.weather.WeatherAlerts;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** The line above the clock (Greetings): who it greets, a weather warning, tomorrow's bins, confetti on a birthday. */
final class GreetingLine {
    private final Activity activity;
    private final TextView greeting;
    private final HomeWeather homeWeather;
    private final WasteLine wasteLine;
    private final Handler handler;
    private final ConfettiView confetti;

    GreetingLine(Activity activity, FrameLayout root, TextView greeting, HomeWeather homeWeather, WasteLine wasteLine,
                 Handler handler) {
        this.activity = activity;
        this.greeting = greeting;
        this.homeWeather = homeWeather;
        this.wasteLine = wasteLine;
        this.handler = handler;
        confetti = new ConfettiView(activity);
        confetti.setVisibility(View.GONE);
        confetti.setTranslationZ(50 * activity.getResources().getDisplayMetrics().density);
        root.addView(confetti, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** The ordinary line picked last ("" for the time-of-day greeting), when, and for which time of day. */
    private String greetChoice;
    private long greetPickedAt;
    private int greetSlot;
    private Greetings.Mood greetMood = Greetings.Mood.NORMAL;
    private long lastConfetti = -10 * 60_000L;
    /** From the test_date hook: the day to greet as, and until when. */
    private Calendar testDate;
    private long testDateUntil;

    private Calendar greetingNow() {
        if (testDate != null && SystemClock.elapsedRealtime() < testDateUntil) return (Calendar) testDate.clone();
        return Calendar.getInstance();
    }

    void update() {
        Calendar now = greetingNow();
        int hour = now.get(Calendar.HOUR_OF_DAY);
        int res;
        if (hour < 5) res = R.string.good_night;
        else if (hour < 12) res = R.string.good_morning;
        else if (hour < 17) res = R.string.good_afternoon;
        else if (hour < 22) res = R.string.good_evening;
        else res = R.string.good_night;
        String names = activity.getString(R.string.greeting_names).trim();
        String text = names.isEmpty() ? activity.getString(res) : activity.getString(res) + ", " + names;
        Greetings.Mood mood = Greetings.Mood.NORMAL;
        Greetings.Line special = Greetings.special(activity, now, names);
        List<Waste.Pickup> next = wasteLine.nextDay();
        WeatherAlerts.Warning w = homeWeather.warning();
        if (w != null && (special == null || w.level >= 3)) {
            // A weather warning beats jokes and the bins (those still show next to the date).
            text = text + "  ·  " + w.line;
            mood = Greetings.Mood.WARNING;
        } else if (special != null) {
            text = special.text;
            mood = special.mood;
        } else if (!next.isEmpty() && WasteLine.daysUntil(next.get(0)) == 1
                && hour >= activity.getResources().getInteger(R.integer.waste_reminder_hour)) {
            // From the reminder hour on, the evening before a pickup: "… · Morgen wird Papier geholt".
            StringBuilder bins = new StringBuilder();
            for (int i = 0; i < next.size(); i++) {
                bins.append(i == 0 ? "" : i == next.size() - 1 ? " und "
                        : ", ").append(Waste.shortName(next.get(i).bin));
            }
            text += "  ·  " + activity.getString(R.string.waste_greeting, bins);
        } else {
            // Ordinary days take turns, but a line stays for 20 minutes instead of changing on every look.
            long t = SystemClock.elapsedRealtime();
            if (greetChoice == null || res != greetSlot || t - greetPickedAt > 20 * 60_000L) {
                // Who is greeted takes turns too: both, one of you, "ihr zwei", or nobody by name.
                String who = Greetings.who(names);
                Greetings.Line line = Greetings.ordinary(activity, now, "\u0000", homeWeather.code(),
                        homeWeather.temperature());
                String pick = line == null ? activity.getString(res) + ", \u0000" : line.text;
                greetChoice = Greetings.fillNames(pick, who);
                greetPickedAt = t;
                greetSlot = res;
            }
            text = greetChoice;
        }
        greeting.setText(text);
        greetMood = mood;
        greeting.setTextColor(mood == Greetings.Mood.WARNING ? 0xF2FFC46B : mood == Greetings.Mood.PARTY ? 0xFFFFD27A
                : mood == Greetings.Mood.HOLIDAY ? 0xE6FFE9B8 : 0x8CFFFFFF);
    }

    /**
     * Test hooks, see docs/einrichtung.md: `--ez test_waste_overlay true` shows the reminder card 5 s later,
     * `--es test_warning "Sturmböen bis 18 Uhr"` a made-up warning for a minute, `--es test_date 2026-10-25T20:00`
     * greets as on that day for a minute. Only in a debug build: this activity is open to every app on the TV.
     */
    void applyTestHooks(Intent intent) {
        if (!BuildConfig.DEBUG) return;
        if (intent.getBooleanExtra("test_waste_overlay", false)) {
            handler.postDelayed(() -> wasteLine.showWasteOverlay(wasteLine.nextDay()), 5000);
        }
        String tw = intent.getStringExtra("test_warning");
        if (tw != null) {
            final WeatherAlerts.Warning test = new WeatherAlerts.Warning("\u26A0\uFE0E  " + tw, "Test: " + tw, 2);
            homeWeather.setWarning(test);
            update();
            handler.postDelayed(() -> {
                if (homeWeather.warning() == test) {
                    homeWeather.setWarning(null);
                    update();
                }
            }, 60_000L);
        }
        String d = intent.getStringExtra("test_date");
        if (d == null) return;
        try {
            Calendar c = Calendar.getInstance();
            c.setTime(new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ROOT).parse(d));
            testDate = c;
            testDateUntil = SystemClock.elapsedRealtime() + 60_000L;
            // Back to today's greeting exactly when the test ends, not at some later minute tick.
            handler.postDelayed(() -> {
                greetChoice = null;
                update();
            }, 60_000L + 200);
            greetChoice = null;
            lastConfetti = -10 * 60_000L;
            update();
            celebrate();
        } catch (Exception ignored) {
        }
    }

    /** Birthdays, New Year, carnival: a burst of confetti when the home screen shows, at most every 10 minutes. */
    void celebrate() {
        if (greetMood != Greetings.Mood.PARTY || confetti == null) return;
        long t = SystemClock.elapsedRealtime();
        if (t - lastConfetti < 10 * 60_000L) return;
        lastConfetti = t;
        confetti.burst();
    }
}
