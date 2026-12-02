package com.temzit.books;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

class U {
    // palette (from the user's colour sheet)
    static final int PAPER = 0xFFEDE3D2, WALNUT = 0xFF70513E, CLAY = 0xFFA87962, LIGHT_BG = 0xFFF8F5EF,
            DARK_BG = 0xFF1E1E1E, GOLD = 0xFFD4A373, ON_GOLD = 0xFF2A1D14;
    static boolean dark;
    static int CLAY_BAR() { return dark ? 0xFF8C6B4F : CLAY; }
    static String disp(String n) { return n == null ? "" : n.replace('_', ' ').replaceAll("\\s+", " ").trim(); }
    static int BG, CARD, PRIMARY, ON_PRIMARY, INK, MUTED, TRACK, PLACEHOLDER;

    static void init(Context c) {
        int t = Warm.prefs(c).getInt("theme", 0);
        boolean night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        dark = t == 2 || (t == 0 && night);
        if (dark) {
            BG = DARK_BG; CARD = 0xFF2C2825; PRIMARY = GOLD; ON_PRIMARY = ON_GOLD; INK = 0xFFF3EADB; MUTED = 0xFFA99C8C;
            TRACK = 0xFF4A423B; PLACEHOLDER = 0xFF3A3430;
        } else {
            BG = LIGHT_BG; CARD = PAPER; PRIMARY = WALNUT; ON_PRIMARY = Color.WHITE; INK = 0xFF2E2118; MUTED = 0xFF7A6A5E;
            TRACK = 0xFFD6C7AF; PLACEHOLDER = 0xFFDDCFB8;
        }
    }

    static void bars(android.app.Activity a) {
        a.getWindow().setStatusBarColor(BG);
        a.getWindow().setNavigationBarColor(BG);
        int f = a.getWindow().getDecorView().getSystemUiVisibility();
        if (dark) f &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        else f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        a.getWindow().getDecorView().setSystemUiVisibility(f);
    }

    static int dialogTheme() { return dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert; }

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    /** Orientation source of truth. The Configuration passed to the most recent onConfigurationChanged is always
        current, while getResources() can lag behind (seen on a real phone: stale during the callback itself, and
        stale again on the paused activity when returning from another screen). Every activity callback updates it;
        a cold start falls back to the resources, which are fresh at process start. */
    private static Configuration curCfg;
    static void noteCfg(Configuration c) { curCfg = new Configuration(c); }
    static Configuration cfg(android.content.res.Resources r) { return curCfg != null ? curCfg : r.getConfiguration(); }

    static GradientDrawable round(int color, float radiusDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(c, radiusDp * 0.4f));
        return g;
    }
    static void clipRound(View v, final float radiusDp) {
        final float r = dp(v.getContext(), radiusDp * 0.4f);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline o) { o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r); }
        });
        v.setClipToOutline(true);
    }
    static ImageView icon(Context c, int res, int tint, int sizeDp, int padDp, int bgColor) {
        ImageView i = new ImageView(c);
        i.setImageResource(res);
        i.setImageTintList(ColorStateList.valueOf(tint));
        int p = dp(c, padDp);
        i.setPadding(p, p, p, p);
        if (bgColor != 0) { GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(bgColor); i.setBackground(g); }
        i.setLayoutParams(new ViewGroup.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return i;
    }
    static View padEdit(Context c, android.widget.EditText et) {
        et.setBackground(round(CARD, 18, c));
        et.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        et.setTextColor(INK); et.setHintTextColor(MUTED);
        android.widget.FrameLayout w = new android.widget.FrameLayout(c);
        w.setPadding(dp(c, 22), dp(c, 8), dp(c, 22), dp(c, 4));
        w.addView(et, new android.widget.FrameLayout.LayoutParams(-1, -2));
        return w;
    }
    // ---- language: 0 = Arabic, 1 = English, 2 = follow the system (default; only Arabic or English, otherwise Arabic)
    static Context lc;
    static int langPref(Context c) { return Warm.prefs(c).getInt("lang", Lang.SYSTEM); }
    static java.util.Locale localeFor(Context c) {
        String sys = android.content.res.Resources.getSystem().getConfiguration().getLocales().get(0).getLanguage();
        return Lang.arabic(langPref(c), sys) ? new java.util.Locale("ar") : java.util.Locale.ENGLISH;
    }
    /** Wraps an activity base context so resources and layout direction follow the chosen language. */
    static Context wrap(Context base) {
        java.util.Locale l = localeFor(base);
        Configuration cf = new Configuration(base.getResources().getConfiguration());
        cf.setLocale(l); cf.setLayoutDirection(l);
        Context c = base.createConfigurationContext(cf);
        lc = c;
        return c;
    }
    static boolean isRtl() { return lc != null && lc.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL; }
    static String s(int id) { return lc.getString(id); }
    static String f(int id, Object... a) { return String.format(java.util.Locale.US, lc.getString(id), a); }
    static String q(int id, int n) { return String.format(java.util.Locale.US, lc.getResources().getQuantityString(id, n), n); }
    static String ver(Context c) { try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return ""; } }
    /** On tablets, keeps reading-width screens (settings, notes, statistics) centred with a sensible maximum width. */
    static View center(Context c, View v) {
        android.util.DisplayMetrics m = c.getResources().getDisplayMetrics();
        if (Math.min(m.widthPixels, m.heightPixels) / m.density < 600) return v;
        android.widget.FrameLayout f = new android.widget.FrameLayout(c);
        f.setBackgroundColor(BG);
        f.addView(v, new android.widget.FrameLayout.LayoutParams(Math.min(m.widthPixels, dp(c, 680)), -1, Gravity.CENTER_HORIZONTAL));
        return f;
    }
    /** Rotation follows the system auto-rotate setting: the app rotates when auto-rotate is on and stays upright when it is off, on phones and tablets. 5.19: FULL_USER - some phones treat UNSPECIFIED as portrait-locked. */
    static void orient(android.app.Activity a) {
        a.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
    }

    static int dir() { return isRtl() ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR; }   // explicit: LOCALE follows the system default locale, not the in-app language
    static void rtl(View v) { v.setLayoutDirection(dir()); }
    static void rtlDialog(AlertDialog d) {
        d.getWindow().getDecorView().setLayoutDirection(dir());
        Context c = d.getContext();
        GradientDrawable g = new GradientDrawable();
        g.setColor(dark ? 0xFF2A2826 : 0xFFF8F5EF); g.setCornerRadius(dp(c, 28));
        d.getWindow().setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(g, dp(c, 4)));
        int mid = c.getResources().getIdentifier("message", "id", "android");
        View mv = mid != 0 ? d.findViewById(mid) : null;
        if (mv instanceof android.widget.TextView) { ((android.widget.TextView) mv).setTextColor(INK); ((android.widget.TextView) mv).setTextSize(15); mv.setPadding(dp(c, 22), mv.getPaddingTop(), dp(c, 22), mv.getPaddingBottom()); }
        int id = c.getResources().getIdentifier("alertTitle", "id", "android");
        View t = id != 0 ? d.findViewById(id) : null;
        if (t instanceof android.widget.TextView) {
            android.widget.TextView tv = (android.widget.TextView) t;
            tv.setTextColor(dark ? 0xFF9A948C : 0xFF7C766E); tv.setTextSize(15);
            tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            tv.setPadding(dp(c, 22), tv.getPaddingTop(), dp(c, 22), tv.getPaddingBottom());
        }
    }
    static int lerp(int a, int b, float t) {
        return Color.rgb((int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    interface IntCb { void on(int i); }

    /** Segmented selector. */
    static LinearLayout seg(final Context c, final String[] names, final int sel, final IntCb cb) {
        final LinearLayout seg = new LinearLayout(c);
        seg.setBackground(round(CARD, 22, c));
        seg.setPadding(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3));
        for (int i = 0; i < names.length; i++) {
            final int fi = i;
            TextView tv = new TextView(c);
            tv.setText(names[i]); tv.setTextSize(13); tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            boolean on = i == sel;
            tv.setBackground(on ? round(PRIMARY, 19, c) : null);
            tv.setTextColor(on ? ON_PRIMARY : INK);
            tv.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tv.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { cb.on(fi); } });
            seg.addView(tv, new LinearLayout.LayoutParams(0, dp(c, 38), 1));
        }
        return seg;
    }

    interface StrCb { void on(String s); }

    /** text dialog in the shared dialog style; focuses the field and opens the keyboard */
    static void textDialog(final android.app.Activity a, String title, String hint, String initial, boolean multi, final StrCb cb) {
        final android.widget.EditText et = new android.widget.EditText(a);
        et.setHint(hint); et.setText(initial);
        if (multi) { et.setMinLines(3); et.setGravity(Gravity.TOP | Gravity.START); } else et.setSingleLine(true);
        et.setTextDirection(View.TEXT_DIRECTION_ANY_RTL); et.setSelection(et.getText().length());
        AlertDialog d = new AlertDialog.Builder(a, dialogTheme()).setTitle(title).setView(padEdit(a, et))
                .setPositiveButton(U.s(R.string.s165), new android.content.DialogInterface.OnClickListener() { @Override public void onClick(android.content.DialogInterface di, int w) { cb.on(et.getText().toString().trim()); } })
                .setNegativeButton(U.s(R.string.s012), null).create();
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        d.show(); rtlDialog(d);
        et.requestFocus();
        et.postDelayed(new Runnable() { public void run() {
            android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(et, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        } }, 150);
    }

    static void nameDialog(android.app.Activity a, String title, String initial, StrCb cb) {
        textDialog(a, title, U.s(R.string.s308), initial, false, cb);
    }
}
