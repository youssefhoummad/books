package com.temzit.books;

public class LangTest {
    static int fails = 0;
    static void eq(boolean got, boolean want, String what) { if (got != want) { fails++; System.out.println("FAIL " + what); } else System.out.println("PASS " + what); }
    public static void main(String[] a) {
        eq(Lang.arabic(Lang.AR, "en"), true, "explicit Arabic on an English phone");
        eq(Lang.arabic(Lang.EN, "ar"), false, "explicit English on an Arabic phone");
        eq(Lang.arabic(Lang.SYSTEM, "ar"), true, "system Arabic -> Arabic");
        eq(Lang.arabic(Lang.SYSTEM, "en"), false, "system English -> English");
        eq(Lang.arabic(Lang.SYSTEM, "fr"), true, "system French -> falls back to Arabic");
        eq(Lang.arabic(Lang.SYSTEM, "es"), true, "system Spanish -> falls back to Arabic");
        eq(Lang.arabic(Lang.SYSTEM, ""), true, "unknown system language -> Arabic");
        System.exit(fails == 0 ? 0 : 1);
    }
}
