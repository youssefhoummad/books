package com.temzit.books;

/** Pure language-choice logic (no Android classes, so it is unit-tested on a plain JVM). */
final class Lang {
    static final int AR = 0, EN = 1, SYSTEM = 2;
    /** True when the UI should be Arabic (RTL). System choice follows the phone only for Arabic or English; anything else falls back to Arabic. */
    static boolean arabic(int pref, String systemLang) {
        if (pref == EN) return false;
        if (pref == AR) return true;
        return !"en".equals(systemLang);
    }
}
