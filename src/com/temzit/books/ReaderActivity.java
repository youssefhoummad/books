package com.temzit.books;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.content.Intent;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ReaderActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context b) { super.attachBaseContext(U.wrap(b)); }
    private Db db;
    private Db.Book book;
    private PdfRenderer renderer;
    private ParcelFileDescriptor pfd;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private int count, cur = -1;
    private PageView zoom;
    private FrameLayout root;
    private View topBar, bottomBar;
    private TextView pageText;
    private boolean controls = true;
    private ImageView markBtn;
    private final java.util.HashSet<Integer> counted = new java.util.HashSet<>();
    private long lastActive = System.currentTimeMillis();
    private int pendingSecs = 0, pendingPages = 0;
    private boolean resumed;
    static final int[] HL = {0xFFFFD54F, 0xFF9CCC65, 0xFF64B5F6, 0xFFF48FB1, 0xFFFFB74D};

    static ParcelFileDescriptor open(Context c, String uriStr) throws Exception {
        Uri u = Uri.parse(uriStr);
        if ("file".equals(u.getScheme())) return ParcelFileDescriptor.open(new File(u.getPath()), ParcelFileDescriptor.MODE_READ_ONLY);
        return c.getContentResolver().openFileDescriptor(u, "r");
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); U.orient(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        U.init(this);
        db = new Db(this);
        book = db.getBook(getIntent().getLongExtra("id", -1));
        if (book == null) { finish(); return; }
        try {
            pfd = open(this, book.uri);
            renderer = new PdfRenderer(pfd);
            count = renderer.getPageCount();
            if (count <= 0) throw new IllegalStateException("empty");
        } catch (Throwable t) {
            Toast.makeText(this, U.s(R.string.s265), Toast.LENGTH_LONG).show();
            try { if (renderer != null) renderer.close(); } catch (Throwable t2) { }
            try { if (pfd != null) pfd.close(); } catch (Throwable t2) { }
            renderer = null; pfd = null;
            finish(); return;
        }
        if (count != book.pages) db.setPages(book.id, count);
        buildUi();
        counted.add(Math.max(0, Math.min(book.lastPage, count - 1)));
        applyWarm();
        zoom.setMode(Warm.mode(this) == 1, Warm.flip(this));
        zoom.loadSizes();
    }

    private void buildUi() {
        root = new FrameLayout(this);
        int gt = getIntent().getIntExtra("goto", -1);
        int start = Math.max(0, Math.min(gt >= 0 ? gt : book.lastPage, count - 1));
        zoom = new PageView(this, renderer, exec, count, start);
        root.addView(zoom, new FrameLayout.LayoutParams(-1, -1));
        zoom.setHost(new PageView.Host() {
            @Override public void onTap() { setControls(!controls); }
            @Override public void onPageChanged(int page) { pageChanged(page); }
            @Override public void onAnnotTap(Db.Annot a) { annotDialog(a.id); }
            @Override public void onNewArea(int page, float x0, float y0, float x1, float y1) {
                long id = db.addAnnot(book.id, page, x0, y0, x1, y1, HL[hlIdx()], "", System.currentTimeMillis());
                zoom.setAnnots(db.annots(book.id));
                annotDialog(id);
            }
        });
        zoom.setAnnots(db.annots(book.id));
        zoom.setDrawColor(HL[hlIdx()]);

        // top bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackground(U.round(0xE670513E, 28, this));
        top.setElevation(U.dp(this, 6));
        View back = U.icon(this, R.drawable.ic_back, Color.WHITE, 48, 12, 0);
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        top.addView(back);
        TextView title = new TextView(this);
        title.setText(U.disp(book.name));
        title.setTextColor(Color.WHITE); title.setTextSize(16); title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setTextDirection(View.TEXT_DIRECTION_ANY_RTL); title.setGravity(Gravity.START); title.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        markBtn = (ImageView) U.icon(this, R.drawable.ic_mark_off, Color.WHITE, 48, 12, 0);
        markBtn.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { toggleMark(); } });
        top.addView(markBtn);
        View nts = U.icon(this, R.drawable.ic_notes, Color.WHITE, 48, 12, 0);
        nts.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            Intent i = new Intent(ReaderActivity.this, NotesActivity.class); i.putExtra("book", book.id);
            startActivityForResult(i, 77); } });
        top.addView(nts);
        View pal = U.icon(this, R.drawable.ic_palette, Color.WHITE, 48, 12, 0);
        pal.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showWarmDialog(); } });
        top.addView(pal);
        topBar = top;
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        int mg = U.dp(this, 12);
        tl.setMargins(mg, mg, mg, 0);
        root.addView(top, tl);

        // bottom bar
        LinearLayout bot = new LinearLayout(this);
        bot.setOrientation(LinearLayout.VERTICAL);
        bot.setBackground(U.round(0xE670513E, 28, this));
        bot.setElevation(U.dp(this, 6));
        bot.setPadding(U.dp(this, 12), U.dp(this, 4), U.dp(this, 12), U.dp(this, 4));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        View prev = U.icon(this, R.drawable.ic_back, Color.WHITE, 44, 10, 0);
        prev.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { go(cur - 1); } });
        View next = U.icon(this, R.drawable.ic_fwd, Color.WHITE, 44, 10, 0);
        next.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { go(cur + 1); } });
        pageText = new TextView(this);
        pageText.setTextColor(Color.WHITE); pageText.setTextSize(15); pageText.setGravity(Gravity.CENTER);
        pageText.setTypeface(Typeface.DEFAULT_BOLD);
        pageText.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { askPage(); } });
        row.addView(prev);
        row.addView(pageText, new LinearLayout.LayoutParams(0, U.dp(this, 44), 1));
        row.addView(next);
        bot.addView(row, new LinearLayout.LayoutParams(-1, -2));
        bottomBar = bot;
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        bl.setMargins(mg, 0, mg, mg);
        root.addView(bot, bl);

        setContentView(root);
        U.rtl(getWindow().getDecorView());
        adjustBars();
    }

    /** The configuration as of the latest onConfigurationChanged call; getResources() lags behind during the callback itself. */
    private android.content.res.Configuration lastCfg;
    private android.content.res.Configuration cfg() { return lastCfg != null ? lastCfg : getResources().getConfiguration(); }

    private boolean land() {
        android.content.res.Configuration c = cfg();
        return c.screenWidthDp > c.screenHeightDp && c.screenHeightDp < 520;
    }

    /** Landscape: slimmer top bar and a compact centred bottom bar so the page keeps its height. */
    private void adjustBars() {
        if (topBar == null || bottomBar == null) return;
        boolean l = land();
        int mg = U.dp(this, l ? 6 : 12);
        FrameLayout.LayoutParams tl = (FrameLayout.LayoutParams) topBar.getLayoutParams();
        tl.setMargins(mg, mg, mg, 0);
        topBar.setLayoutParams(tl);
        FrameLayout.LayoutParams bl = (FrameLayout.LayoutParams) bottomBar.getLayoutParams();
        bl.width = l ? U.dp(this, 320) : -1;
        bl.gravity = l ? (Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL) : Gravity.BOTTOM;
        bl.setMargins(mg, 0, mg, mg);
        bottomBar.setLayoutParams(bl);
        bottomBar.setPadding(U.dp(this, 12), U.dp(this, l ? 0 : 4), U.dp(this, 12), U.dp(this, l ? 0 : 4));
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        lastCfg = new android.content.res.Configuration(c);   // the parameter is current; getResources() lags behind during the callback
        adjustBars();
    }

    private void setControls(boolean on) {
        controls = on;
        int vis = on ? View.VISIBLE : View.GONE;
        topBar.setVisibility(vis); bottomBar.setVisibility(vis);
    }

    private void applyWarm() {
        int paper = Warm.paper(this);
        root.setBackgroundColor(paper);
        zoom.setPaper(paper);
        zoom.setFilter(Warm.filter(this));
        boolean dark = Warm.idx(this) == Warm.NIGHT;
        int flags = getWindow().getDecorView().getSystemUiVisibility();
        getWindow().setStatusBarColor(paper);
        getWindow().setNavigationBarColor(paper);
        if (dark) flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        else flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    private void go(int page) {
        if (page < 0 || page >= count) return;
        zoom.scrollToPage(page, true);
    }

    private void pageChanged(int page) {
        cur = page;
        lastActive = System.currentTimeMillis();
        pageText.setText((page + 1) + " / " + count);
        refreshMark();
        final int pg = page;
        handler.postDelayed(new Runnable() { @Override public void run() {
            if (cur == pg && resumed && counted.add(pg)) pendingPages++;
        } }, 2500);
        handler.removeCallbacks(saver);
        handler.postDelayed(saver, 500);
    }

    private final android.os.Handler handler = new android.os.Handler();
    private final Runnable ticker = new Runnable() { @Override public void run() {
        if (resumed && System.currentTimeMillis() - lastActive < 60000) pendingSecs += 5;
        if (pendingSecs >= 30) flushLog();
        handler.postDelayed(this, 5000);
    } };
    private void flushLog() {
        if (pendingSecs > 0 || pendingPages > 0) { db.addLog(Stats.dayKey(System.currentTimeMillis()), pendingSecs, pendingPages); pendingSecs = 0; pendingPages = 0; }
    }
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) { lastActive = System.currentTimeMillis(); return super.dispatchTouchEvent(e); }

    private int hlIdx() { return Math.max(0, Math.min(HL.length - 1, Warm.prefs(this).getInt("hlColor", 0))); }

    private void refreshMark() {
        if (markBtn == null || cur < 0) return;
        markBtn.setImageResource(db.hasBookmark(book.id, cur) ? R.drawable.ic_mark_on : R.drawable.ic_mark_off);
    }
    private void toggleMark() {
        if (cur < 0) return;
        if (db.hasBookmark(book.id, cur)) { db.removeBookmark(book.id, cur); Toast.makeText(this, U.f(R.string.bm_removed, cur + 1), Toast.LENGTH_SHORT).show(); }
        else if (Warm.prefs(this).getBoolean("askMarkName", false)) {
            final int pg = cur;
            U.nameDialog(this, U.s(R.string.s262), "", new U.StrCb() { public void on(String s) {
                db.addBookmark(book.id, pg, System.currentTimeMillis(), s); refreshMark(); Backup.auto(ReaderActivity.this, db); } });
            return;
        }
        else { db.addBookmark(book.id, cur, System.currentTimeMillis()); Toast.makeText(this, U.f(R.string.bm_added, cur + 1), Toast.LENGTH_SHORT).show(); }
        refreshMark(); Backup.auto(this, db);
    }

    private void annotDialog(final long id) {
        final Db.Annot a = db.getAnnot(id);
        if (a == null) return;
        final int[] col = {a.color};
        final boolean[] gone = {false};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(U.dp(this, 22), U.dp(this, 4), U.dp(this, 22), 0);
        final LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final Runnable paint = new Runnable() { public void run() {
            row.removeAllViews();
            for (int i = 0; i < HL.length; i++) {
                final int c = HL[i];
                View dot = new View(ReaderActivity.this);
                GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(c);
                g.setStroke(U.dp(ReaderActivity.this, c == col[0] ? 3 : 1), c == col[0] ? U.INK : 0x33000000);
                dot.setBackground(g);
                dot.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                    col[0] = c; for (int k = 0; k < HL.length; k++) if (HL[k] == c) Warm.prefs(ReaderActivity.this).edit().putInt("hlColor", k).apply();
                    zoom.setDrawColor(c); db.updateAnnot(id, c, a.note); zoom.setAnnots(db.annots(book.id)); run();
                } });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(U.dp(ReaderActivity.this, 40), U.dp(ReaderActivity.this, 40));
                lp.setMarginEnd(U.dp(ReaderActivity.this, 10));
                row.addView(dot, lp);
            }
        } };
        paint.run();
        box.addView(row, new LinearLayout.LayoutParams(-1, -2));
        final EditText et = new EditText(this);
        et.setHint(U.s(R.string.s261)); et.setText(a.note);
        et.setMinLines(3); et.setGravity(Gravity.TOP | Gravity.START);
        et.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        et.setBackground(U.round(U.CARD, 18, this));
        et.setPadding(U.dp(this, 14), U.dp(this, 12), U.dp(this, 14), U.dp(this, 12));
        et.setTextColor(U.INK); et.setHintTextColor(U.MUTED);
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, -2); ep.topMargin = U.dp(this, 14);
        box.addView(et, ep);
        AlertDialog d = new AlertDialog.Builder(this, U.dialogTheme())
                .setTitle(U.f(R.string.hl_on_page, a.page + 1)).setView(box)
                .setPositiveButton(U.s(R.string.s165), null)
                .setNegativeButton(U.s(R.string.s207), new android.content.DialogInterface.OnClickListener() { @Override public void onClick(android.content.DialogInterface di, int w) {
                    gone[0] = true; db.deleteAnnot(id); zoom.setAnnots(db.annots(book.id)); Backup.auto(ReaderActivity.this, db); } })
                .create();
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() { @Override public void onDismiss(android.content.DialogInterface di) {
            if (gone[0]) return;
            db.updateAnnot(id, col[0], et.getText().toString().trim());
            zoom.setAnnots(db.annots(book.id)); Backup.auto(ReaderActivity.this, db);
        } });
        d.show(); U.rtlDialog(d);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (ExportHelper.onResult(this, req, res, data)) return;
        if (req == 77) {
            zoom.setAnnots(db.annots(book.id)); refreshMark();
            if (res == RESULT_OK && data != null && data.hasExtra("page")) {
                final int p = data.getIntExtra("page", 0);
                zoom.post(new Runnable() { @Override public void run() { zoom.scrollToPage(p, false); } });
            }
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true; lastActive = System.currentTimeMillis();
        handler.removeCallbacks(ticker); handler.postDelayed(ticker, 5000);
        if (!Warm.prefs(this).getBoolean("hlHint", false)) {
            Warm.prefs(this).edit().putBoolean("hlHint", true).apply();
            Toast.makeText(this, U.s(R.string.s269), Toast.LENGTH_LONG).show();
        }
    }
    private final Runnable saver = new Runnable() { @Override public void run() { if (book != null && cur >= 0) db.setProgress(book.id, cur); } };

    private void askPage() {
        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setHint(U.f(R.string.page_hint, count));
        et.setTextDirection(View.TEXT_DIRECTION_ANY_RTL); et.setSingleLine(true);
        AlertDialog d = new AlertDialog.Builder(this, U.dialogTheme())
                .setTitle(U.s(R.string.s271)).setView(U.padEdit(this, et))
                .setPositiveButton(U.s(R.string.s272), new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface di, int w) {
                        try { go(Integer.parseInt(et.getText().toString().trim()) - 1); } catch (Exception e) { }
                    } })
                .setNegativeButton(U.s(R.string.s012), null).create();
        d.show(); U.rtlDialog(d);
    }

    private void showWarmDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = U.dp(this, 20);
        box.setPadding(p, p, p, p);
        box.setBackground(U.round(U.BG, 28, this));
        TextView t = new TextView(this);
        t.setText(U.s(R.string.s273)); t.setTextSize(18); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.INK);
        t.setGravity(Gravity.START); t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        box.addView(t);

        final LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(U.round(U.CARD, 22, this));
        final String[] mn = {U.s(R.string.s274), U.s(R.string.s275)};
        final TextView[] mv = new TextView[2];
        for (int mi = 0; mi < 2; mi++) {
            TextView tv = new TextView(this);
            tv.setText(mn[mi]); tv.setTextSize(14); tv.setGravity(Gravity.CENTER);
            mv[mi] = tv;
            seg.addView(tv, new LinearLayout.LayoutParams(0, U.dp(this, 40), 1));
        }
        final Runnable paintSeg = new Runnable() { @Override public void run() {
            int m = Warm.mode(ReaderActivity.this);
            for (int k = 0; k < 2; k++) {
                mv[k].setBackground(k == m ? U.round(U.PRIMARY, 20, ReaderActivity.this) : null);
                mv[k].setTextColor(k == m ? U.ON_PRIMARY : U.INK);
                mv[k].setTypeface(k == m ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        } };
        paintSeg.run();
        for (int mi = 0; mi < 2; mi++) {
            final int fmi = mi;
            mv[mi].setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                Warm.prefs(ReaderActivity.this).edit().putInt("mode", fmi).apply();
                paintSeg.run();
                zoom.setMode(fmi == 1, Warm.flip(ReaderActivity.this));
            } });
        }
        LinearLayout.LayoutParams sgl = new LinearLayout.LayoutParams(-1, -2);
        sgl.topMargin = U.dp(this, 14);
        box.addView(seg, sgl);

        final LinearLayout sw = new LinearLayout(this);
        sw.setOrientation(LinearLayout.HORIZONTAL);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(sw);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2);
        hl.topMargin = U.dp(this, 14);
        box.addView(hs, hl);

        final TextView il = new TextView(this);
        il.setText(U.s(R.string.s276)); il.setTextColor(U.MUTED); il.setTextSize(14); il.setGravity(Gravity.START); il.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        final SeekBar ib = new SeekBar(this);
        ib.setMax(100);
        ib.setProgress(Warm.intensity(this));
        ib.setProgressTintList(android.content.res.ColorStateList.valueOf(U.GOLD));
        ib.setThumbTintList(android.content.res.ColorStateList.valueOf(U.GOLD));
        ib.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int pr, boolean user) {
                if (!user) return;
                Warm.prefs(ReaderActivity.this).edit().putInt("warm_int", pr).apply();
                applyWarm();
                fillSwatches(sw);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2);
        ll.topMargin = U.dp(this, 16);
        box.addView(il, ll);
        box.addView(ib, new LinearLayout.LayoutParams(-1, -2));

        Switch fl = new Switch(this);
        fl.setText(U.s(R.string.s187));
        fl.setTextColor(U.INK); fl.setTextSize(15);
        fl.setChecked(Warm.flip(this));
        fl.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                Warm.prefs(ReaderActivity.this).edit().putBoolean("flip", on).apply();
                zoom.setMode(Warm.mode(ReaderActivity.this) == 1, on);
            } });
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.topMargin = U.dp(this, 16);
        box.addView(fl, fp);

        final AlertDialog[] dh = new AlertDialog[1];
        TextView ex = new TextView(this);
        ex.setText(U.s(R.string.s253)); ex.setTextSize(15); ex.setTextColor(U.INK);
        ex.setGravity(Gravity.CENTER); ex.setBackground(U.round(U.CARD, 22, this));
        ex.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (dh[0] != null) dh[0].dismiss();
            ExportHelper.start(ReaderActivity.this, book); } });
        LinearLayout.LayoutParams xp = new LinearLayout.LayoutParams(-1, U.dp(this, 44));
        xp.topMargin = U.dp(this, 16);
        box.addView(ex, xp);

        fillSwatches(sw);
        android.widget.ScrollView dsv = new android.widget.ScrollView(this);
        dsv.setVerticalScrollBarEnabled(false);
        dsv.addView(box);
        final AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_NoActionBar).setView(dsv).create();
        d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        d.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        d.getWindow().setGravity(Gravity.BOTTOM);
        WindowManager.LayoutParams lp = d.getWindow().getAttributes();
        lp.y = U.dp(this, 10);
        dh[0] = d;
        d.show();
        d.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.94f), ViewGroup.LayoutParams.WRAP_CONTENT);
        U.rtlDialog(d);
    }

    private void fillSwatches(final LinearLayout sw) {
        sw.removeAllViews();
        int sel = Warm.idx(this);
        for (int i = 0; i < Warm.NAMES().length; i++) {
            final int idx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            int pd = U.dp(this, 6);
            cell.setPadding(pd, 0, pd, 0);
            View dot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            int col = i == 0 ? Color.WHITE : (i == Warm.NIGHT ? Warm.COLORS[i] : U.lerp(Color.WHITE, Warm.COLORS[i], Warm.intensity(this) / 100f));
            g.setColor(col);
            g.setStroke(U.dp(this, i == sel ? 3 : 1), i == sel ? U.GOLD : 0xFFC9D1D9);
            dot.setBackground(g);
            cell.addView(dot, new LinearLayout.LayoutParams(U.dp(this, 48), U.dp(this, 48)));
            TextView n = new TextView(this);
            n.setText(Warm.NAMES()[i]); n.setTextSize(12); n.setGravity(Gravity.CENTER);
            n.setTextColor(i == sel ? U.GOLD : U.MUTED);
            cell.addView(n, new LinearLayout.LayoutParams(U.dp(this, 64), -2));
            cell.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                Warm.prefs(ReaderActivity.this).edit().putInt("warm_idx", idx).apply();
                applyWarm(); fillSwatches(sw);
            } });
            sw.addView(cell);
        }
    }

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_VOLUME_DOWN) { go(cur + 1); return true; }
        if (k == KeyEvent.KEYCODE_VOLUME_UP) { go(cur - 1); return true; }
        return super.onKeyDown(k, e);
    }
    @Override public boolean onKeyUp(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_UP) return true;
        return super.onKeyUp(k, e);
    }

    @Override public void finish() {
        super.finish();
        overridePendingTransition(R.anim.hold, R.anim.leave);
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false; handler.removeCallbacks(ticker); flushLog();
        if (book != null && cur >= 0) { db.setProgress(book.id, cur); Backup.auto(this, db); }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        flushLog();
        try { db.close(); } catch (Throwable t) { }
        final PdfRenderer r = renderer; final ParcelFileDescriptor f = pfd;
        exec.execute(new Runnable() { @Override public void run() {
            try { if (r != null) r.close(); } catch (Throwable t) { }
            try { if (f != null) f.close(); } catch (Throwable t) { }
        } });
        exec.shutdown();
    }
}
