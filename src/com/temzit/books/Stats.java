package com.temzit.books;

import android.content.Context;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/** Daily goal, streak and totals, computed from the reading log. */
final class Stats {
    static String dayKey(long ms) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date(ms)); }
    static String dayKey(Calendar c) { return dayKey(c.getTimeInMillis()); }

    // goal: type 0 = pages, 1 = minutes
    static int goalType(Context c) { return Warm.prefs(c).getInt("goalType", 0); }
    static int goalValue(Context c) { return goalValue(c, goalType(c)); }
    static int goalValue(Context c, int type) { return Math.max(1, Warm.prefs(c).getInt(type == 0 ? "goalPages" : "goalMinutes", type == 0 ? 10 : 15)); }
    static void setGoal(Context c, int type, int value) {
        Warm.prefs(c).edit().putInt("goalType", type).putInt(type == 0 ? "goalPages" : "goalMinutes", Math.max(1, value)).apply();
    }
    static String goalText(Context c) { int t = goalType(c), v = goalValue(c); return (t == 0 ? U.q(R.plurals.pages_n, v) : U.f(R.string.min_n, v)); }

    static boolean met(Context c, Db.Day d) {
        if (d == null) return false;
        return goalType(c) == 0 ? d.pages >= goalValue(c) : d.secs >= goalValue(c) * 60;
    }
    /** progress 0..1 of today's goal */
    static float progress(Context c, Db.Day d) {
        if (d == null) return 0;
        float v = goalType(c) == 0 ? d.pages : d.secs / 60f;
        return Math.min(1f, v / goalValue(c));
    }

    static HashMap<String, Db.Day> map(List<Db.Day> l) {
        HashMap<String, Db.Day> m = new HashMap<>();
        for (Db.Day d : l) m.put(d.day, d);
        return m;
    }

    static Db.Day today(HashMap<String, Db.Day> m) { return m.get(dayKey(System.currentTimeMillis())); }

    /** consecutive days that met the goal; today only counts once it is met, and does not break the streak while still open */
    static int streak(Context c, HashMap<String, Db.Day> m) {
        Calendar cal = Calendar.getInstance();
        int n = 0;
        if (met(c, m.get(dayKey(cal)))) n++;
        cal.add(Calendar.DAY_OF_YEAR, -1);
        while (met(c, m.get(dayKey(cal)))) { n++; cal.add(Calendar.DAY_OF_YEAR, -1); }
        return n;
    }

    static int bestStreak(Context c, List<Db.Day> all) {
        int best = 0, run = 0; String prev = null;
        for (Db.Day d : all) {
            if (!met(c, d)) { run = 0; prev = null; continue; }
            if (prev != null && nextDay(prev).equals(d.day)) run++; else run = 1;
            prev = d.day; if (run > best) best = run;
        }
        return best;
    }
    private static String nextDay(String day) {
        try {
            Calendar c = Calendar.getInstance();
            c.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(day));
            c.add(Calendar.DAY_OF_YEAR, 1);
            return dayKey(c);
        } catch (Exception e) { return ""; }
    }

    /** Monday of the current week */
    static Calendar weekStart() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 12);
        int dow = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7;   // Monday = 0
        c.add(Calendar.DAY_OF_YEAR, -dow);
        return c;
    }

    static String minutesText(int secs) {
        int m = Math.round(secs / 60f);
        if (m < 60) return U.f(R.string.min_n, m);
        int h = m / 60, r = m % 60;
        return r == 0 ? U.f(R.string.hour_n, h) : U.f(R.string.h_and_m, h, r);
    }
}
