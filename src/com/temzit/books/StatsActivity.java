package com.temzit.books;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;

/** Daily goal, streak and totals for today, this week, this year, and finished books. */
public class StatsActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context b) { super.attachBaseContext(U.wrap(b)); }
    private Db db;
    private LinearLayout col;
    private int metric;   // 0 pages, 1 minutes

    private int dp(float v) { return U.dp(this, v); }

    @Override protected void onDestroy() { super.onDestroy(); try { db.close(); } catch (Throwable t) { } }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); U.orient(this);
        U.init(this); U.bars(this);
        db = new Db(this);
        metric = Stats.goalType(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(U.BG);
        FrameLayout h = new FrameLayout(this);
        boolean ls = getResources().getDisplayMetrics().widthPixels > getResources().getDisplayMetrics().heightPixels;
        h.setPadding(dp(12), dp(ls ? 2 : 8), dp(12), dp(ls ? 0 : 4));
        ImageView back = U.icon(this, R.drawable.ic_back, U.INK, 48, 12, 0);
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        h.addView(back, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START | Gravity.CENTER_VERTICAL));
        TextView t = new TextView(this);
        t.setText(U.s(R.string.s281)); t.setTextSize(22); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.INK); t.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, dp(ls ? 44 : 52), Gravity.CENTER);
        tp.setMargins(dp(64), 0, dp(64), 0);
        if (ls) {
            t.setTextSize(20); t.setPadding(dp(20), 0, dp(20), 0); t.setBackground(U.round(U.CARD, 22, this));
            back.setBackground(U.round(U.CARD, 24, this));
            tp = new FrameLayout.LayoutParams(-2, dp(48), Gravity.START | Gravity.CENTER_VERTICAL);
            tp.setMarginStart(dp(56));
            h.setPadding(dp(12), dp(4), dp(12), dp(4));
        }
        h.addView(t, tp);
        root.addView(h, new LinearLayout.LayoutParams(-1, -2));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(8), dp(16), dp(40));
        sv.addView(col);
        LinearLayout.LayoutParams svp = new LinearLayout.LayoutParams(-1, 0, 1);
        if (ls) { int hd = dp(56); sv.setPadding(0, hd, 0, 0); sv.setClipToPadding(false); svp.topMargin = -hd; h.setTranslationZ(dp(4)); }
        root.addView(sv, svp);
        setContentView(U.center(this, root));
        U.rtl(getWindow().getDecorView());
        build();
    }

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(U.round(U.CARD, 22, this));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        if (title != null) {
            TextView t = new TextView(this);
            t.setText(title); t.setTextSize(15); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.INK); t.setGravity(Gravity.START); t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.bottomMargin = dp(10);
            c.addView(t, p);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        col.addView(c, lp);
        return c;
    }

    private TextView txt(String s, int size, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color); t.setGravity(Gravity.START); t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private View stat(String big, String label) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.addView(txt(big, 24, true, U.INK));
        c.addView(txt(label, 12, false, U.MUTED));
        return c;
    }

    private View statRow(View... v) {
        LinearLayout r = new LinearLayout(this);
        for (View x : v) r.addView(x, new LinearLayout.LayoutParams(0, -2, 1));
        return r;
    }

    private void build() {
        col.removeAllViews();
        final List<Db.Day> all = db.log();
        HashMap<String, Db.Day> m = Stats.map(all);
        Db.Day td = Stats.today(m);
        int tp = td == null ? 0 : td.pages, ts = td == null ? 0 : td.secs;

        // today + goal + streak
        LinearLayout c = card(U.s(R.string.s282));
        c.addView(statRow(stat(String.valueOf(tp), U.s(R.string.s283)), stat(String.valueOf(Math.round(ts / 60f)), U.s(R.string.s284)), stat(String.valueOf(Stats.streak(this, m)), U.s(R.string.s285))));
        ProgressBarView pb = new ProgressBarView(this, Stats.progress(this, td));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, dp(10)); pp.topMargin = dp(14);
        c.addView(pb, pp);
        boolean met = Stats.met(this, td);
        TextView g = txt(met ? U.f(R.string.goal_met, Stats.goalText(this)) : U.f(R.string.goal_today, Stats.goalText(this)), 13, false, met ? U.PRIMARY : U.MUTED);
        if (met) g.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2); gp.topMargin = dp(8);
        c.addView(g, gp);
        TextView bs = txt(U.f(R.string.best_streak, Stats.bestStreak(this, all)), 13, false, U.MUTED);
        c.addView(bs);

        // metric switch
        LinearLayout sw = new LinearLayout(this);
        sw.addView(U.seg(this, new String[]{U.s(R.string.s174), U.s(R.string.s175)}, metric, new U.IntCb() { public void on(int i) { metric = i; build(); } }), new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams swp = new LinearLayout.LayoutParams(-1, -2); swp.bottomMargin = dp(12);
        col.addView(sw, swp);

        // week
        Calendar ws = Stats.weekStart();
        String[] dn = {U.s(R.string.s289), U.s(R.string.s290), U.s(R.string.s291), U.s(R.string.s292), U.s(R.string.s293), U.s(R.string.s294), U.s(R.string.s295)};
        float[] wv = new float[7]; int wp = 0, wsecs = 0, wdays = 0;
        for (int i = 0; i < 7; i++) {
            Db.Day d = m.get(Stats.dayKey(ws));
            if (d != null) { wp += d.pages; wsecs += d.secs; if (d.pages > 0 || d.secs >= 60) wdays++; }
            wv[i] = d == null ? 0 : (metric == 0 ? d.pages : d.secs / 60f);
            ws.add(Calendar.DAY_OF_YEAR, 1);
        }
        int todayIdx = (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) + 5) % 7;
        LinearLayout wk = card(U.s(R.string.s296));
        wk.addView(statRow(stat(String.valueOf(wp), U.s(R.string.s283)), stat(String.valueOf(Math.round(wsecs / 60f)), U.s(R.string.s284)), stat(String.valueOf(wdays), U.s(R.string.s297))));
        float goalLine = metric == Stats.goalType(this) ? Stats.goalValue(this) : 0;
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(150)); bp.topMargin = dp(12);
        wk.addView(new BarsView(this, wv, dn, todayIdx, goalLine), bp);

        // year
        Calendar now = Calendar.getInstance();
        int year = now.get(Calendar.YEAR);
        float[] mv = new float[12]; int yp = 0, ysecs = 0, ydays = 0;
        for (Db.Day d : all) {
            if (!d.day.startsWith(year + "-")) continue;
            int mo = Days.month(d.day);
            if (mo < 0) continue;   // a day that is not a real date cannot be placed on the chart
            mv[mo] += metric == 0 ? d.pages : d.secs / 60f;
            yp += d.pages; ysecs += d.secs; if (d.pages > 0 || d.secs >= 60) ydays++;
        }
        String[] mn = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12"};
        LinearLayout yr = card(U.f(R.string.this_year_n, year));
        yr.addView(statRow(stat(String.valueOf(yp), U.s(R.string.s283)), stat(Stats.minutesText(ysecs).replace(U.s(R.string.s299), U.s(R.string.s300)), U.s(R.string.s301)), stat(String.valueOf(ydays), U.s(R.string.s297))));
        LinearLayout.LayoutParams yb = new LinearLayout.LayoutParams(-1, dp(130)); yb.topMargin = dp(12);
        yr.addView(new BarsView(this, mv, mn, now.get(Calendar.MONTH), 0), yb);
        TextView ym = txt(U.s(R.string.s302), 11, false, U.MUTED);
        yr.addView(ym);

        // finished books
        int fy = 0, fall = 0;
        for (long ts2 : db.finishedTimes()) {
            fall++;
            Calendar c2 = Calendar.getInstance(); c2.setTimeInMillis(ts2);
            if (c2.get(Calendar.YEAR) == year) fy++;
        }
        LinearLayout fb = card(U.s(R.string.s303));
        fb.addView(statRow(stat(String.valueOf(fy), U.s(R.string.s304)), stat(String.valueOf(fall), U.s(R.string.s305))));
        TextView note = txt(U.s(R.string.s306), 11, false, U.MUTED);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2); np.topMargin = dp(8);
        fb.addView(note, np);
        TextView s2 = txt(U.s(R.string.s307), 11, false, U.MUTED);
        col.addView(s2);
    }

    /** simple rounded progress bar */
    static class ProgressBarView extends View {
        private final float p; private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG); private final RectF r = new RectF();
        ProgressBarView(Context c, float p) { super(c); this.p = p; }
        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), w = getWidth(), rad = h / 2f;
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            paint.setColor(U.TRACK); r.set(0, 0, w, h); c.drawRoundRect(r, rad, rad, paint);
            if (p > 0) {
                float fw = Math.max(h, w * p);
                paint.setColor(U.PRIMARY);
                if (rtl) r.set(w - fw, 0, w, h); else r.set(0, 0, fw, h);
                c.drawRoundRect(r, rad, rad, paint);
            }
        }
    }

    /** bar chart; labels under bars; optional dashed goal line; highlights the current bar */
    static class BarsView extends View {
        private final float[] v; private final String[] lab; private final int cur; private final float goal;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG); private final RectF r = new RectF();
        BarsView(Context c, float[] v, String[] lab, int cur, float goal) { super(c); this.v = v; this.lab = lab; this.cur = cur; this.goal = goal; }
        @Override protected void onDraw(Canvas c) {
            int n = v.length; float w = getWidth(), h = getHeight();
            float labH = U.dp(getContext(), 20), top = U.dp(getContext(), 6);
            float max = goal; for (float x : v) max = Math.max(max, x); if (max <= 0) max = 1;
            float slot = w / n, bw = Math.min(slot * 0.56f, U.dp(getContext(), 26));
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            float chart = h - labH - top;
            paint.setTextAlign(Paint.Align.CENTER); paint.setTextSize(U.dp(getContext(), 11));
            for (int i = 0; i < n; i++) {
                int pos = rtl ? n - 1 - i : i;
                float cx = slot * pos + slot / 2f;
                float bh = Math.max(v[i] > 0 ? U.dp(getContext(), 4) : U.dp(getContext(), 2), chart * v[i] / max);
                paint.setColor(v[i] > 0 ? (i == cur ? U.PRIMARY : U.CLAY_BAR()) : U.TRACK);
                r.set(cx - bw / 2f, top + chart - bh, cx + bw / 2f, top + chart);
                float rad = Math.min(bw / 2f, U.dp(getContext(), 6));
                c.drawRoundRect(r, rad, rad, paint);
                paint.setColor(i == cur ? U.INK : U.MUTED);
                paint.setTypeface(i == cur ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                c.drawText(lab[i], cx, h - U.dp(getContext(), 4), paint);
            }
            if (goal > 0) {
                float y = top + chart - chart * goal / max;
                paint.setColor(U.MUTED); paint.setStrokeWidth(U.dp(getContext(), 1));
                for (float x = 0; x < w; x += U.dp(getContext(), 9)) c.drawLine(x, y, Math.min(w, x + U.dp(getContext(), 5)), y, paint);
            }
        }
    }
}
