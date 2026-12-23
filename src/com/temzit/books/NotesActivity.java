package com.temzit.books;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Unified list of highlights/notes and bookmarks: for one book (extra "book") or for all books. */
public class NotesActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context b) { super.attachBaseContext(U.wrap(b)); }
    private Db db;
    private long bookId;
    private FrameLayout segw;
    private void buildSeg() {
        segw.removeAllViews();
        segw.addView(U.seg(this, new String[]{U.s(R.string.s002), U.s(R.string.s001)}, tab, new U.IntCb() { public void on(int i) { tab = i; buildSeg(); fill(); } }));
    }
    private int tab = 0;   // 0 highlights and notes, 1 bookmarks
    private LinearLayout list;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final HashMap<Long, PdfRenderer> renderers = new HashMap<>();
    private final HashMap<Long, ParcelFileDescriptor> pfds = new HashMap<>();
    private final HashMap<Long, Db.Book> books = new HashMap<>();

    private int dp(float v) { return U.dp(this, v); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); U.orient(this);
        U.init(this); U.bars(this);
        db = new Db(this);
        bookId = getIntent().getLongExtra("book", -1);
        tab = getIntent().getIntExtra("tab", 0);
        for (Db.Book k : db.books(-1)) books.put(k.id, k);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(U.BG);
        FrameLayout h = new FrameLayout(this);
        boolean ls = getResources().getDisplayMetrics().widthPixels > getResources().getDisplayMetrics().heightPixels;
        h.setPadding(dp(12), dp(ls ? 4 : 8), dp(12), dp(ls ? 4 : 4));
        ImageView back = U.icon(this, R.drawable.ic_back, U.INK, 48, 12, 0);
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        if (ls) back.setBackground(U.round(U.CARD, 24, this));
        h.addView(back, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START | Gravity.CENTER_VERTICAL));
        boolean hasEx = books.get(bookId) != null;
        if (hasEx) {
            ImageView ex = U.icon(this, R.drawable.ic_export, U.INK, 48, 12, 0);
            ex.setContentDescription(U.s(R.string.s253));
            ex.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { ExportHelper.start(NotesActivity.this, books.get(bookId)); } });
            if (ls) ex.setBackground(U.round(U.CARD, 24, this));
            h.addView(ex, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END | Gravity.CENTER_VERTICAL));
        }
        TextView t = new TextView(this);
        Db.Book bk = books.get(bookId);
        t.setText(bk != null ? U.f(R.string.notes_of, U.disp(bk.name)) : U.s(R.string.s255));
        t.setTextSize(bk != null ? 18 : 22); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.INK);
        t.setGravity(Gravity.CENTER); t.setSingleLine(true); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, dp(52), Gravity.CENTER);
        tp.setMargins(dp(64), 0, dp(64), 0);
        if (ls) {
            t.setTextSize(18); t.setMaxWidth(dp(260)); t.setPadding(dp(18), 0, dp(18), 0);
            t.setBackground(U.round(U.CARD, 22, this));
            tp = new FrameLayout.LayoutParams(-2, dp(48), Gravity.START | Gravity.CENTER_VERTICAL);
            tp.setMarginStart(dp(56));
        }
        h.addView(t, tp);
        FrameLayout segw = new FrameLayout(this);
        this.segw = segw; buildSeg();
        if (ls) {
            segw.setPadding(0, 0, 0, 0);
            FrameLayout.LayoutParams sp2 = new FrameLayout.LayoutParams(dp(280), -2, Gravity.END | Gravity.CENTER_VERTICAL);
            sp2.setMarginEnd(dp(hasEx ? 56 : 0));
            h.addView(segw, sp2);
            root.addView(h, new LinearLayout.LayoutParams(-1, -2));
        } else {
            root.addView(h, new LinearLayout.LayoutParams(-1, -2));
            segw.setPadding(dp(16), dp(6), dp(16), dp(8));
            root.addView(segw, new LinearLayout.LayoutParams(-1, -2));
        }
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(4), dp(16), dp(40));
        sv.addView(list);
        LinearLayout.LayoutParams svp = new LinearLayout.LayoutParams(-1, 0, 1);
        if (ls) {
            int hd = dp(56);
            sv.setPadding(0, hd, 0, 0); sv.setClipToPadding(false);
            svp.topMargin = -hd; h.setTranslationZ(dp(4));
        }
        root.addView(sv, svp);
        setContentView(U.center(this, root));
        U.rtl(getWindow().getDecorView());
        cacheDir = new java.io.File(getCacheDir(), "thumbs");
        fill();
        prerender();
    }

    @Override protected void onActivityResult(int req, int res, android.content.Intent data) {
        super.onActivityResult(req, res, data);
        ExportHelper.onResult(this, req, res, data);
    }

    private void fill() {
        list.removeAllViews();
        long last = -2;
        boolean any = false;
        if (tab == 0) {
            for (final Db.Annot a : db.annots(bookId)) {
                any = true;
                if (bookId < 0 && a.book != last) { header(U.disp(a.bookName)); last = a.book; }
                list.addView(annotRow(a));
            }
        } else {
            for (final Db.Mark m : db.bookmarks(bookId)) {
                any = true;
                if (bookId < 0 && m.book != last) { header(U.disp(m.bookName)); last = m.book; }
                list.addView(markRow(m));
            }
        }
        if (!any) {
            TextView e = new TextView(this);
            e.setText(tab == 0 ? U.s(R.string.s256) : U.s(R.string.s257));
            e.setTextColor(U.MUTED); e.setTextSize(15); e.setGravity(Gravity.CENTER); e.setLineSpacing(0, 1.25f);
            e.setPadding(dp(30), dp(80), dp(30), 0);
            list.addView(e);
        }
    }

    private void header(String name) {
        TextView t = new TextView(this);
        t.setText(name); t.setTextSize(14); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.MUTED);
        t.setGravity(Gravity.START); t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START); t.setSingleLine(true); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(14); p.bottomMargin = dp(6); p.setMarginStart(dp(4));
        list.addView(t, p);
    }

    private String when(long ts) { return new SimpleDateFormat("d/M/yyyy", Locale.US).format(new java.util.Date(ts)); }

    private View rowShell() {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(U.round(U.CARD, 22, this));
        r.setPaddingRelative(dp(6), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        r.setLayoutParams(lp);
        return r;
    }

    private View annotRow(final Db.Annot a) {
        LinearLayout r = (LinearLayout) rowShell();
        ImageView th = new ImageView(this);
        th.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable g = new GradientDrawable(); g.setColor(U.PLACEHOLDER); g.setCornerRadius(dp(8));
        th.setBackground(g);
        U.clipRound(th, 10);
        r.setMinimumHeight(dp(92));
        r.addView(th, new LinearLayout.LayoutParams(dp(96), dp(72)));
        loadThumb(th, a.book, a.page, a.x0, a.y0, a.x1, a.y1, 420);
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        GradientDrawable dg = new GradientDrawable(); dg.setShape(GradientDrawable.OVAL); dg.setColor(a.color);
        dot.setBackground(dg);
        top.addView(dot, new LinearLayout.LayoutParams(dp(12), dp(12)));
        TextView pg = new TextView(this);
        pg.setText(U.f(R.string.page_n, a.page + 1) + " · " + when(a.ts)); pg.setTextSize(12); pg.setTextColor(U.MUTED);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, -2); pp.setMarginStart(dp(6));
        top.addView(pg, pp);
        tx.addView(top);
        TextView n = new TextView(this);
        boolean has = a.note != null && !a.note.isEmpty();
        n.setText(has ? a.note : U.s(R.string.s258)); n.setTextSize(has ? 15 : 13); n.setTextColor(has ? U.INK : U.MUTED);
        n.setMaxLines(2); n.setEllipsize(android.text.TextUtils.TruncateAt.END); n.setGravity(Gravity.START); n.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        n.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2); np.topMargin = dp(4);
        tx.addView(n, np);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1); tp.setMarginStart(dp(12));
        r.addView(tx, tp);
        ImageView del = U.icon(this, R.drawable.ic_delete, U.MUTED, 40, 9, 0);
        del.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            confirm(U.s(R.string.s259), new Runnable() { public void run() { db.deleteAnnot(a.id); Backup.auto(NotesActivity.this, db); fill(); } }); } });
        r.addView(del);
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { jump(a.book, a.page); } });
        return swipe(r, new Runnable() { public void run() {
            confirm(U.s(R.string.s259), new Runnable() { public void run() { db.deleteAnnot(a.id); Backup.auto(NotesActivity.this, db); fill(); } }); } },
            new Runnable() { public void run() {
            U.textDialog(NotesActivity.this, U.s(R.string.s260), U.s(R.string.s261), a.note == null ? "" : a.note, true, new U.StrCb() { public void on(String s) {
                db.updateAnnot(a.id, a.color, s); Backup.auto(NotesActivity.this, db); fill(); } }); } });
    }

    private View markRow(final Db.Mark m) {
        LinearLayout r = (LinearLayout) rowShell();
        ImageView th = new ImageView(this);
        th.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable g = new GradientDrawable(); g.setColor(U.PLACEHOLDER); g.setCornerRadius(dp(8));
        th.setBackground(g);
        U.clipRound(th, 10);
        r.setMinimumHeight(dp(92));
        r.addView(th, new LinearLayout.LayoutParams(dp(52), dp(72)));
        loadThumb(th, m.book, m.page, 0, 0, 1, 1, 260);
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView a = new TextView(this);
        a.setText(m.name.isEmpty() ? U.f(R.string.page_n, m.page + 1) : m.name); a.setTextSize(16); a.setTypeface(Typeface.DEFAULT_BOLD); a.setTextColor(U.INK); a.setGravity(Gravity.START); a.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        tx.addView(a);
        TextView d = new TextView(this);
        d.setText((m.name.isEmpty() ? "" : U.f(R.string.page_n, m.page + 1) + " · ") + when(m.ts)); d.setTextSize(12); d.setTextColor(U.MUTED); d.setGravity(Gravity.START); d.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        tx.addView(d);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1); tp.setMarginStart(dp(12));
        r.addView(tx, tp);
        ImageView ed = U.icon(this, R.drawable.ic_edit, U.MUTED, 40, 9, 0);
        ed.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            U.nameDialog(NotesActivity.this, U.s(R.string.s262), m.name, new U.StrCb() { public void on(String s) { db.renameBookmark(m.id, s); Backup.auto(NotesActivity.this, db); fill(); } }); } });
        r.addView(ed);
        ImageView del = U.icon(this, R.drawable.ic_delete, U.MUTED, 40, 9, 0);
        del.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            confirm(U.s(R.string.s263), new Runnable() { public void run() { db.removeBookmarkId(m.id); Backup.auto(NotesActivity.this, db); fill(); } }); } });
        r.addView(del);
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { jump(m.book, m.page); } });
        return swipe(r, new Runnable() { public void run() {
            confirm(U.s(R.string.s263), new Runnable() { public void run() { db.removeBookmarkId(m.id); Backup.auto(NotesActivity.this, db); fill(); } }); } },
            new Runnable() { public void run() {
            U.nameDialog(NotesActivity.this, U.s(R.string.s262), m.name, new U.StrCb() { public void on(String s) { db.renameBookmark(m.id, s); Backup.auto(NotesActivity.this, db); fill(); } }); } });
    }

    /** swipe right (physical) = delete, swipe left = edit; the action runs on release past 35% of the width */
    private View swipe(final View fg, final Runnable onRight, final Runnable onLeft) {
        SwipeRow w = new SwipeRow(this, fg, onRight, onLeft);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        w.setLayoutParams(lp);
        return w;
    }

    private static class SwipeRow extends FrameLayout {
        private final View fg, bgDel, bgEdit; private final Runnable onRight, onLeft;
        private float sx, sy; private boolean drag;
        private final int slop;
        SwipeRow(Context c, View fg, Runnable onRight, Runnable onLeft) {
            super(c);
            this.fg = fg; this.onRight = onRight; this.onLeft = onLeft;
            slop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();
            bgDel = layer(c, 0xFFC96A5B, R.drawable.ic_delete, Gravity.LEFT);
            bgEdit = layer(c, 0xFFA87962, R.drawable.ic_edit, Gravity.RIGHT);
            addView(bgDel, new FrameLayout.LayoutParams(-1, -1));
            addView(bgEdit, new FrameLayout.LayoutParams(-1, -1));
            ViewGroup.LayoutParams lp = fg.getLayoutParams();
            if (lp != null) { fg.setLayoutParams(new FrameLayout.LayoutParams(-1, -2)); }
            addView(fg, new FrameLayout.LayoutParams(-1, -2));
            bgDel.setAlpha(0); bgEdit.setAlpha(0);
        }
        private static View layer(Context c, int color, int icon, int grav) {
            FrameLayout f = new FrameLayout(c);
            f.setBackground(U.round(color, 22, c));
            ImageView i = new ImageView(c);
            i.setImageResource(icon); i.setColorFilter(Color.WHITE);
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(U.dp(c, 26), U.dp(c, 26), grav | Gravity.CENTER_VERTICAL);
            p.leftMargin = U.dp(c, 22); p.rightMargin = U.dp(c, 22);
            f.addView(i, p);
            return f;
        }
        @Override public boolean onInterceptTouchEvent(android.view.MotionEvent e) {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN: sx = e.getRawX(); sy = e.getRawY(); drag = false; break;
                case android.view.MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - sx, dy = e.getRawY() - sy;
                    if (!drag && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                        drag = true; getParent().requestDisallowInterceptTouchEvent(true); return true;
                    }
                    break;
            }
            return false;
        }
        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_MOVE:
                    if (drag) {
                        float dx = e.getRawX() - sx;
                        fg.setTranslationX(dx);
                        float p = Math.min(1f, Math.abs(dx) / (getWidth() * 0.35f));
                        bgDel.setAlpha(dx > 0 ? 0.35f + 0.65f * p : 0); bgEdit.setAlpha(dx < 0 ? 0.35f + 0.65f * p : 0);
                    }
                    return true;
                case android.view.MotionEvent.ACTION_UP: case android.view.MotionEvent.ACTION_CANCEL:
                    if (!drag) return false;
                    float dx = e.getRawX() - sx; drag = false;
                    boolean fire = e.getActionMasked() == android.view.MotionEvent.ACTION_UP && Math.abs(dx) > getWidth() * 0.35f;
                    fg.animate().translationX(0).setDuration(180).start();
                    bgDel.animate().alpha(0).setDuration(180).start(); bgEdit.animate().alpha(0).setDuration(180).start();
                    if (fire) (dx > 0 ? onRight : onLeft).run();
                    return true;
            }
            return drag;
        }
    }

    private void confirm(String msg, final Runnable yes) {
        AlertDialog d = new AlertDialog.Builder(this, U.dialogTheme()).setTitle(msg)
                .setPositiveButton(U.s(R.string.s207), new android.content.DialogInterface.OnClickListener() { @Override public void onClick(android.content.DialogInterface di, int w) { yes.run(); } })
                .setNegativeButton(U.s(R.string.s012), null).create();
        d.show(); U.rtlDialog(d);
    }

    private void jump(long book, int page) {
        if (getCallingActivity() != null) {
            Intent r = new Intent(); r.putExtra("page", page); r.putExtra("book", book);
            setResult(RESULT_OK, r); finish();
        } else {
            Intent i = new Intent(this, ReaderActivity.class);
            i.putExtra("id", book); i.putExtra("goto", page);
            startActivity(i);
        }
    }

    // ---- thumbnail cache: memory (LruCache) + small disk cache; the key holds book id, page count, rectangle and size ----
    private static final android.util.LruCache<String, Bitmap> MEM = new android.util.LruCache<String, Bitmap>((int) Math.max(4L << 20, Runtime.getRuntime().maxMemory() / 12)) {
        @Override protected int sizeOf(String k, Bitmap v) { return v.getByteCount(); }
    };
    private java.io.File cacheDir;
    private volatile boolean destroyed;

    private String thumbKey(long book, int page, float x0, float y0, float x1, float y1, int px) {
        Db.Book b = books.get(book);
        return book + "_" + (b == null ? 0 : b.pages) + "_" + page + "_" + Math.round(x0 * 1000) + "_" + Math.round(y0 * 1000) + "_" + Math.round(x1 * 1000) + "_" + Math.round(y1 * 1000) + "_" + px;
    }

    private Bitmap diskGet(String key) {
        try {
            java.io.File f = new java.io.File(cacheDir, key + ".jpg");
            if (!f.exists()) return null;
            Bitmap bm = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath());
            if (bm == null) f.delete();
            return bm;
        } catch (Throwable t) { return null; }
    }

    private void diskPut(String key, Bitmap bm) {
        try {
            if (!cacheDir.exists()) cacheDir.mkdirs();
            java.io.File[] fs = cacheDir.listFiles();
            if (fs != null && fs.length > 400) {
                java.util.Arrays.sort(fs, new java.util.Comparator<java.io.File>() { public int compare(java.io.File x, java.io.File y) { return Long.compare(x.lastModified(), y.lastModified()); } });
                for (int i = 0; i < 100; i++) fs[i].delete();
            }
            java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(cacheDir, key + ".jpg"));
            bm.compress(Bitmap.CompressFormat.JPEG, 88, o); o.close();
        } catch (Throwable t) { }
    }

    /** shows a cached thumbnail at once; otherwise renders (or reads the disk cache) in the background */
    private void loadThumb(final ImageView iv, final long book, final int page, final float x0, final float y0, final float x1, final float y1, final int px) {
        final String key = thumbKey(book, page, x0, y0, x1, y1, px);
        Bitmap hit = MEM.get(key);
        if (hit != null) { iv.setImageBitmap(hit); return; }
        exec.execute(new Runnable() { @Override public void run() {
            final Bitmap bm = thumb(key, book, page, x0, y0, x1, y1, px);
            if (bm != null) runOnUiThread(new Runnable() { public void run() { iv.setImageBitmap(bm); } });
        } });
    }

    /** renders every thumbnail of the other tab (and the rest) in the background so a tab switch is instant */
    private void prerender() {
        final List<Db.Annot> an = db.annots(bookId);
        final List<Db.Mark> mk = db.bookmarks(bookId);
        exec.execute(new Runnable() { @Override public void run() {
            for (Db.Annot a : an) if (!destroyed) thumb(thumbKey(a.book, a.page, a.x0, a.y0, a.x1, a.y1, 420), a.book, a.page, a.x0, a.y0, a.x1, a.y1, 420);
            for (Db.Mark m : mk) if (!destroyed) thumb(thumbKey(m.book, m.page, 0, 0, 1, 1, 260), m.book, m.page, 0, 0, 1, 1, 260);
        } });
    }

    /** worker thread: memory, then disk, then render; stores into both caches */
    private Bitmap thumb(String key, long book, int page, float x0, float y0, float x1, float y1, int px) {
        Bitmap bm = MEM.get(key);
        if (bm != null) return bm;
        bm = diskGet(key);
        if (bm == null) { bm = render(book, page, x0, y0, x1, y1, px); if (bm != null) diskPut(key, bm); }
        if (bm != null) MEM.put(key, bm);
        return bm;
    }

    private Bitmap render(long book, int page, float X0, float Y0, float X1, float Y1, int px) {
        try {
            PdfRenderer r = renderers.get(book);
            if (r == null) {
                Db.Book b = books.get(book);
                if (b == null) return null;
                ParcelFileDescriptor f = ReaderActivity.open(NotesActivity.this, b.uri);
                r = new PdfRenderer(f); renderers.put(book, r); pfds.put(book, f);
            }
            if (page < 0 || page >= r.getPageCount()) return null;
            PdfRenderer.Page pg = r.openPage(page);
            float rw = Math.max(0.05f, X1 - X0), rh = Math.max(0.05f, Y1 - Y0);
            Bitmap full;
            int fullW, fullH;
            try {
                float asp = pg.getHeight() / (float) Math.max(1, pg.getWidth());
                fullW = Math.min(1600, Math.max(px, Math.round(px / rw)));
                fullH = Math.max(1, Math.round(fullW * asp));
                if ((long) fullW * fullH > 8_000_000L) { float s = (float) Math.sqrt(8_000_000.0 / ((long) fullW * fullH)); fullW = Math.max(1, (int) (fullW * s)); fullH = Math.max(1, (int) (fullH * s)); }
                full = Bitmap.createBitmap(fullW, fullH, Bitmap.Config.ARGB_8888);
                full.eraseColor(Color.WHITE);
                pg.render(full, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            } finally { pg.close(); }   // never leave a page open
            int cx = Math.max(0, Math.round(X0 * fullW)), cy = Math.max(0, Math.round(Y0 * fullH));
            int cw = Math.max(1, Math.min(fullW - cx, Math.round(rw * fullW))), ch = Math.max(1, Math.min(fullH - cy, Math.round(rh * fullH)));
            Bitmap crop = Bitmap.createBitmap(full, cx, cy, cw, ch);
            if (crop != full) full.recycle();
            return crop;
        } catch (Throwable t) { return null; }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        destroyed = true;
        try { db.close(); } catch (Throwable t) { }
        final HashMap<Long, PdfRenderer> rs = new HashMap<>(renderers); final HashMap<Long, ParcelFileDescriptor> fs = new HashMap<>(pfds);
        exec.execute(new Runnable() { @Override public void run() {
            for (PdfRenderer r : rs.values()) try { r.close(); } catch (Throwable t) { }
            for (ParcelFileDescriptor f : fs.values()) try { f.close(); } catch (Throwable t) { }
        } });
        exec.shutdown();
    }
}
