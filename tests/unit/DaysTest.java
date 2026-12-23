package com.temzit.books;

/** Plain-JVM test of the reading-log day validation (no Android classes). */
public class DaysTest {
    private static int n = 0;
    private static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError("FAILED: " + what); }

    public static void main(String[] a) {
        check(Days.valid("2026-12-23"), "a real day is valid");
        check(Days.valid("2024-02-29"), "29 February of a leap year is valid");
        check(!Days.valid("2026-02-29"), "29 February of a common year is not");
        check(!Days.valid("2026-13-05"), "month 13 is not a month");
        check(!Days.valid("2026-00-09"), "month 0 is not a month");
        check(!Days.valid("2026-01-00"), "day 0 is not a day");
        check(!Days.valid("2026-01-32"), "day 32 is not a day");
        check(!Days.valid("2026-1-5"), "an unpadded day is not a key");
        check(!Days.valid("2026/01/05"), "another separator is not a key");
        check(!Days.valid("2026-01-05 "), "a trailing character is not a key");
        check(!Days.valid(""), "an empty string is not a day");
        check(!Days.valid(null), "null is not a day");
        check(Days.month("2026-12-23") == 11, "December is month index 11");
        check(Days.month("2026-01-01") == 0, "January is month index 0");
        check(Days.month("2026-13-05") == -1, "no month index for an impossible month");
        check(Days.month("bad") == -1, "no month index for junk");
        System.out.println("DaysTest: " + n + " checks passed");
    }
}
