package io.github.customhome.launcher.home;

import android.content.Context;
import android.content.res.Resources;

import io.github.customhome.launcher.R;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Random;

/**
 * The line above the clock. Birthdays and holidays (the German ones) have their own; other days take turns
 * between the time of day, something that fits the moment (weekday, weather) and a short line from
 * res/values/greetings.xml. "{n}" in a line is the names ("Anna & Ben").
 */
public final class Greetings {
    enum Mood { NORMAL, HOLIDAY, PARTY, WARNING }

    static final class Line {
        final String text;
        final Mood mood;

        Line(String text, Mood mood) {
            this.text = text;
            this.mood = mood;
        }
    }

    private static final Random RANDOM = new Random();

    /**
     * Who an ordinary line greets: "Anna & Ben" half the time, otherwise the other order, one of you,
     * "ihr zwei" or nobody ("") – from names written as "A & B".
     */
    static String who(String names) {
        String[] p = names.split("\\s*&\\s*");
        if (p.length != 2) return names;
        switch (RANDOM.nextInt(10)) {
            case 0: return p[1] + " & " + p[0];
            case 1: return p[0];
            case 2: return p[1];
            case 3: return "ihr zwei";
            case 4: case 5: return "";
            default: return names;
        }
    }

    /** Puts the names in for the \u0000 placeholder; with nobody, takes the comma or space before it away too. */
    static String fillNames(String line, String who) {
        if (!who.isEmpty()) return line.replace("\u0000", who);
        return line.replaceAll(",?\\s*\u0000", "").replaceAll("\\s+([!?.])", "$1").trim();
    }

    private Greetings() {
    }

    /** A birthday or holiday line for this day, or null on an ordinary day. */
    static Line special(Context ctx, Calendar day, String names) {
        Resources res = ctx.getResources();
        int month = day.get(Calendar.MONTH) + 1, dom = day.get(Calendar.DAY_OF_MONTH),
                hour = day.get(Calendar.HOUR_OF_DAY);
        // Birthdays: "Name|yyyy-MM-dd".
        for (String entry : res.getStringArray(R.array.birthdays)) {
            String[] p = entry.split("\\|");
            if (p.length != 2 || p[1].length() != 10) continue;
            int y = Integer.parseInt(p[1].substring(0, 4)), m = Integer.parseInt(p[1].substring(5, 7)),
                    d = Integer.parseInt(p[1].substring(8, 10));
            if (m == month && d == dom) {
                return new Line(res.getString(R.string.greet_birthday, day.get(Calendar.YEAR) - y, p[0]), Mood.PARTY);
            }
            Calendar tomorrow = (Calendar) day.clone();
            tomorrow.add(Calendar.DAY_OF_MONTH, 1);
            if (m == tomorrow.get(Calendar.MONTH) + 1 && d == tomorrow.get(Calendar.DAY_OF_MONTH) && hour >= 12) {
                return new Line(res.getString(R.string.greet_birthday_tomorrow, p[0]), Mood.NORMAL);
            }
        }
        String h = holiday(day);
        if (h == null) return null;
        int id = res.getIdentifier("greet_" + h, "string", ctx.getPackageName());
        if (id == 0) return null;
        boolean party = h.equals("newyear") || h.equals("carnival") || (h.equals("silvester") && hour >= 18);
        return new Line(res.getString(id).replace("{n}", names), party ? Mood.PARTY : Mood.HOLIDAY);
    }

    /** The key of the holiday or special day (greet_<key> in strings), or null. */
    static String holiday(Calendar day) {
        int y = day.get(Calendar.YEAR), m = day.get(Calendar.MONTH) + 1, d = day.get(Calendar.DAY_OF_MONTH);
        if (m == 1 && d == 1) return "newyear";
        if (m == 2 && d == 14) return "valentine";
        if (m == 5 && d == 1) return "mayday";
        if (m == 10 && d == 3) return "unity";
        if (m == 10 && d == 31) return "halloween";
        if (m == 11 && d == 1) return "allsaints";
        if (m == 12 && d == 6) return "nikolaus";
        if (m == 12 && (d == 24 || d == 25 || d == 26)) return "christmas";
        if (m == 12 && d == 31) return "silvester";
        int offset = daysFromEaster(y, day);
        if (offset == -52 || offset == -48) return "carnival";      // Weiberfastnacht, Rosenmontag
        if (offset == -2) return "goodfriday";
        if (offset == 0 || offset == 1) return "easter";
        if (offset == 39) return "ascension";
        if (offset == 49 || offset == 50) return "pentecost";
        if (offset == 60) return "corpuschristi";
        // Advent Sundays: the four Sundays before the 25th of December.
        if (day.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY && (m == 11 || m == 12)) {
            Calendar xmas = Calendar.getInstance();
            xmas.clear();
            xmas.set(y, Calendar.DECEMBER, 25);
            long days = (xmas.getTimeInMillis() - midnight(day).getTimeInMillis()) / 86_400_000L;
            if (days >= 1 && days <= 28) return "advent" + (4 - (int) ((days - 1) / 7));
        }
        return null;
    }

    /** One of the ordinary lines: mostly the time of day, otherwise the moment or a short line. */
    static Line ordinary(Context ctx, Calendar now, String names, int weatherCode, int temp) {
        Resources res = ctx.getResources();
        int hour = now.get(Calendar.HOUR_OF_DAY);
        String slot = hour < 5 || hour >= 22 ? "nacht" : hour < 11 ? "morgen" : hour < 17 ? "tag" : "abend";
        int roll = RANDOM.nextInt(5);
        if (roll >= 2) {
            List<String> pool = new ArrayList<>(moment(ctx, now, weatherCode, temp));
            if (roll == 2 && !pool.isEmpty()) return new Line(pool.get(RANDOM.nextInt(pool.size())).replace("{n}",
                    names), Mood.NORMAL);
            pool.clear();
            for (String s : res.getStringArray(R.array.greeting_lines)) {
                int colon = s.indexOf(':');
                String tag = colon > 0 && colon < 7 ? s.substring(0, colon) : "";
                if (tag.isEmpty() || tag.equals(slot)) pool.add(tag.isEmpty() ? s : s.substring(colon + 1));
            }
            if (!pool.isEmpty() && roll >= 3) return new Line(pool.get(RANDOM.nextInt(pool.size())).replace("{n}",
                    names), Mood.NORMAL);
        }
        return null;   // the caller shows the time-of-day greeting
    }

    /** Lines that fit right now: the weekday and the weather. */
    private static List<String> moment(Context ctx, Calendar now, int code, int temp) {
        Resources res = ctx.getResources();
        List<String> out = new ArrayList<>();
        int hour = now.get(Calendar.HOUR_OF_DAY), wd = now.get(Calendar.DAY_OF_WEEK);
        if (wd == Calendar.FRIDAY && hour >= 16) out.add(res.getString(R.string.greet_friday));
        if (wd == Calendar.SATURDAY) out.add(res.getString(R.string.greet_saturday));
        if (wd == Calendar.SUNDAY) out.add(res.getString(R.string.greet_sunday));
        if (wd == Calendar.MONDAY && hour < 12) out.add(res.getString(R.string.greet_monday));
        if (code >= 0) {
            boolean rain = code >= 51 && code <= 67 || code >= 80 && code <= 82 || code >= 95;
            boolean snow = code >= 71 && code <= 77 || code == 85 || code == 86;
            if (snow) out.add(res.getString(R.string.greet_snow));
            else if (rain) out.add(res.getString(R.string.greet_rain));
            if (temp <= 2 && temp > -60) out.add(res.getString(R.string.greet_cold, temp));
            if (code <= 1 && temp >= 22 && hour >= 9 && hour < 19) out.add(res.getString(R.string.greet_sunny, temp));
        }
        return out;
    }

    private static int daysFromEaster(int year, Calendar day) {
        // Anonymous Gregorian algorithm (Meeus/Jones/Butcher).
        int a = year % 19, b = year / 100, c = year % 100, d = b / 4, e = b % 4, f = (b + 8) / 25, g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30, i = c / 4, k = c % 4, l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451, month = (h + l - 7 * m + 114) / 31, dom = ((h + l - 7 * m + 114) % 31) + 1;
        Calendar easter = Calendar.getInstance();
        easter.clear();
        easter.set(year, month - 1, dom);
        return (int) Math.round((midnight(day).getTimeInMillis() - easter.getTimeInMillis()) / 86_400_000.0);
    }

    private static Calendar midnight(Calendar day) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH));
        return c;
    }
}
