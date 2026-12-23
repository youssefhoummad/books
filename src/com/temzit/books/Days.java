package com.temzit.books;

import java.util.Calendar;

/** Reading-log day keys (yyyy-MM-dd). Pure Java, so the validation is unit-tested on a plain JVM. */
final class Days {
    private Days() { }

    /** True only for a real yyyy-MM-dd day. A damaged or hand-edited backup can carry anything, so callers
        validate before indexing an array with a month or a day. */
    static boolean valid(String day) {
        if (day == null || day.length() != 10) return false;
        if (day.charAt(4) != '-' || day.charAt(7) != '-') return false;
        try {
            int y = Integer.parseInt(day.substring(0, 4));
            int m = Integer.parseInt(day.substring(5, 7));
            int d = Integer.parseInt(day.substring(8, 10));
            if (m < 1 || m > 12 || d < 1 || d > 31) return false;
            Calendar c = Calendar.getInstance();
            c.setLenient(false);
            c.set(y, m - 1, d, 12, 0, 0);
            c.getTimeInMillis();   // throws when the day does not exist (2026-02-30)
            return true;
        } catch (Exception e) { return false; }
    }

    /** Month index 0..11 of a valid day, or -1 for anything else. */
    static int month(String day) {
        if (!valid(day)) return -1;
        return Integer.parseInt(day.substring(5, 7)) - 1;
    }
}
