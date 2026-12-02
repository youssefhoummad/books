package com.temzit.books;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** First-run welcome tour: four short steps, shown once, can be replayed from Settings > About. */
public class IntroActivity extends Activity {
    @Override protected void attachBaseContext(Context b) { super.attachBaseContext(U.wrap(b)); }
    static final String PREF = "intro_done";
    private static final int[] ICONS = {R.drawable.ic_addbook, R.drawable.ic_palette, R.drawable.ic_marker, R.drawable.ic_shelf};
    private static final int[] TITLES = {R.string.intro_t1, R.string.intro_t2, R.string.intro_t3, R.string.intro_t4};
    private static final int[] BODIES = {R.string.intro_b1, R.string.intro_b2, R.string.intro_b3, R.string.intro_b4};
    private int step = 0;
    private FrameLayout holder;

    static boolean shouldShow(Context c) { return !Warm.prefs(c).getBoolean(PREF, false); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); U.orient(this);
        U.init(this); U.bars(this);
        if (b != null) step = b.getInt("step", 0);
        holder = new FrameLayout(this);
        holder.setBackgroundColor(U.BG);
        setContentView(holder);
        U.rtl(getWindow().getDecorView());
        show();
    }
    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); o.putInt("step", step); }
    private android.content.res.Configuration lastCfg;
    @Override public void onConfigurationChanged(android.content.res.Configuration c) { super.onConfigurationChanged(c); lastCfg = new android.content.res.Configuration(c); show(); }
    @Override public void onBackPressed() { if (step > 0) go(-1); else done(); }

    private float downX;
    /** Swipe between pages: toward the next page is leftwards in LTR and rightwards in RTL. */
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) downX = e.getRawX();
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
            float dx = e.getRawX() - downX;
            if (Math.abs(dx) > dp(72)) {
                int dir = (dx < 0) == !U.isRtl() ? 1 : -1;
                if (dir > 0 && step < TITLES.length - 1 || dir < 0 && step > 0) { go(dir); return true; }
            }
        }
        return super.dispatchTouchEvent(e);
    }
    private void go(int d) {
        step += d; show();
        float from = (U.isRtl() ? -1 : 1) * d * dp(60);
        holder.setTranslationX(from); holder.setAlpha(0.4f);
        holder.animate().translationX(0).alpha(1).setDuration(200).start();
    }
    private void done() { Warm.prefs(this).edit().putBoolean(PREF, true).apply(); finish(); }
    private int dp(float v) { return U.dp(this, v); }

    private void show() {
        holder.removeAllViews();
        final int last = TITLES.length - 1;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(24), dp(16), dp(24), dp(24));

        FrameLayout top = new FrameLayout(this);
        TextView skip = new TextView(this);
        skip.setText(U.s(R.string.intro_skip)); skip.setTextSize(15); skip.setTextColor(U.MUTED); skip.setTypeface(Typeface.DEFAULT_BOLD);
        skip.setPadding(dp(12), dp(10), dp(12), dp(10));
        skip.setVisibility(step == last ? View.INVISIBLE : View.VISIBLE);
        skip.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { done(); } });
        top.addView(skip, new FrameLayout.LayoutParams(-2, -2, Gravity.END));
        col.addView(top, new LinearLayout.LayoutParams(-1, -2));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false); sv.setFillViewport(true);
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL); mid.setGravity(Gravity.CENTER);
        FrameLayout disc = new FrameLayout(this);
        disc.setBackground(U.round(U.CARD, 36, this));
        disc.addView(U.icon(this, ICONS[step], U.PRIMARY, 84, 0, 0), new FrameLayout.LayoutParams(dp(84), dp(84), Gravity.CENTER));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(160), dp(160)); dl.bottomMargin = dp(40);
        mid.addView(disc, dl);
        TextView t = new TextView(this);
        t.setText(U.s(TITLES[step])); t.setTextSize(34); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.INK); t.setGravity(Gravity.CENTER);
        mid.addView(t, new LinearLayout.LayoutParams(-1, -2));
        TextView d = new TextView(this);
        d.setText(U.s(BODIES[step])); d.setTextSize(16); d.setTextColor(U.MUTED); d.setGravity(Gravity.CENTER); d.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(16);
        mid.addView(d, bl);
        sv.addView(mid, new FrameLayout.LayoutParams(-1, -2));
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout dots = new LinearLayout(this);
        dots.setGravity(Gravity.CENTER);
        for (int i = 0; i < TITLES.length; i++) {
            View dot = new View(this);
            dot.setBackground(U.round(i == step ? U.PRIMARY : U.TRACK, 5, this));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(i == step ? 24 : 10), dp(10)); p.setMargins(dp(4), 0, dp(4), 0);
            dots.addView(dot, p);
        }
        LinearLayout.LayoutParams dp0 = new LinearLayout.LayoutParams(-1, -2); dp0.topMargin = dp(12); dp0.bottomMargin = dp(18);
        col.addView(dots, dp0);

        TextView next = new TextView(this);
        next.setText(U.s(step == last ? R.string.intro_start : R.string.intro_next)); next.setTextSize(16); next.setTextColor(U.ON_PRIMARY);
        next.setTypeface(Typeface.DEFAULT_BOLD); next.setGravity(Gravity.CENTER);
        next.setBackground(U.round(U.PRIMARY, 28, this));
        next.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (step == last) done(); else go(1); } });
        col.addView(next, new LinearLayout.LayoutParams(-1, dp(56)));

        int w = dp(Math.min((lastCfg != null ? lastCfg : getResources().getConfiguration()).screenWidthDp, 520));
        holder.addView(col, new FrameLayout.LayoutParams(w, -1, Gravity.CENTER_HORIZONTAL));
    }
}
