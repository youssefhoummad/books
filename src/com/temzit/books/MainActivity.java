package com.temzit.books;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

public class MainActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context b) { super.attachBaseContext(U.wrap(b)); }
    private static final int REQ_PICK = 7, REQ_TREE = 8, REQ_EXPORT = 9, REQ_IMPORT = 10;
    private static final long NONE = -9;
    private Db db;
    private int tab = 0;
    private int homeFilter = 0, homeSort = 0;
    private boolean homeList;
    private int favFilter = 0, favSort = 0;
    private long shelfView = NONE;   // NONE = shelves list; -1 all; 0 unsorted; else shelf id
    private boolean searching;
    private String query = "";
    private final LinkedHashSet<Long> sel = new LinkedHashSet<>();
    private FrameLayout content;
    private LinearLayout nav;
    private View fab;
    private final LruCache<String, Bitmap> covers = new LruCache<>(60);
    private int searchReturnTab = 0;
    private long lastKey = Long.MIN_VALUE;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); U.orient(this);
        U.init(this);
        U.bars(this);
        db = new Db(this);
        if (b != null) { tab = b.getInt("tab", 0); shelfView = b.getLong("shelfView", NONE); }
        buildShell();
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        U.diag(this, "onCreate metrics=" + dm.widthPixels + "x" + dm.heightPixels + " land=" + land());
        render();
        if (b == null) handleIntent(getIntent());
        if (b == null && IntroActivity.shouldShow(this) && (getIntent() == null || Intent.ACTION_MAIN.equals(getIntent().getAction())))
            startActivity(new Intent(this, IntroActivity.class));
    }

    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); o.putInt("tab", tab); o.putLong("shelfView", shelfView); }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); handleIntent(i); }
    @Override protected void onResume() { super.onResume(); render(); }
    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        U.diag(this, "onConfigurationChanged orient=" + c.orientation + " cfg=" + c.screenWidthDp + "x" + c.screenHeightDp + " metrics=" + m.widthPixels + "x" + m.heightPixels);
        render();
        U.diag(this, "render done rail=" + rail());
    }

    @Override public void onBackPressed() {
        if (!sel.isEmpty()) { sel.clear(); render(); }
        else if (searching) { searching = false; query = ""; tab = searchReturnTab; render(); }
        else if (tab == 1 && shelfView != NONE) { shelfView = NONE; render(); }
        else if (tab != 0) { tab = 0; render(); }
        else super.onBackPressed();
    }

    private int cols() {
        float wdp = getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;
        if (rail()) wdp -= 92;
        return Math.max(3, (int) (wdp / 118));
    }

    /** Tablet: smallest screen side is at least 600 dp. */
    private boolean tablet() {
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        return Math.min(m.widthPixels, m.heightPixels) / m.density >= 600;
    }
    /** The navigation lives in a side rail on landscape phones and on tablets. */
    private boolean rail() { return land() || tablet(); }
    /** Landscape phone: short screen, navigation becomes a side rail. */
    private boolean land() {
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        return m.widthPixels > m.heightPixels && m.heightPixels / m.density < 520;
    }
    /** Bottom padding that clears the floating bar in portrait; small in landscape. */
    private int botPad(int portraitDp) { return dp(rail() ? 20 : portraitDp); }

    private void layoutNav() {
        FrameLayout.LayoutParams nl = (FrameLayout.LayoutParams) nav.getLayoutParams();
        FrameLayout.LayoutParams cl = (FrameLayout.LayoutParams) content.getLayoutParams();
        if (fab != null && tablet() && !land()) {
            FrameLayout.LayoutParams fl = (FrameLayout.LayoutParams) fab.getLayoutParams();
            fl.setMargins(dp(18), 0, dp(18), dp(24)); fab.setLayoutParams(fl);
        }
        if (rail()) {
            nav.setOrientation(LinearLayout.VERTICAL);
            nav.setGravity(Gravity.CENTER);
            nl.width = dp(76); nl.height = -2; nl.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
            nl.setMargins(dp(8), dp(8), dp(8), dp(8)); nl.setMarginStart(dp(8)); nl.setMarginEnd(0);
            nav.setPadding(0, dp(8), 0, dp(8));
            ((android.graphics.drawable.GradientDrawable) nav.getBackground()).setCornerRadius(dp(28));
            cl.setMargins(0, 0, 0, 0); cl.setMarginStart(dp(92)); cl.setMarginEnd(0);
        } else {
            nav.setOrientation(LinearLayout.HORIZONTAL);
            nav.setGravity(Gravity.CENTER_VERTICAL);
            nl.width = -1; nl.height = dp(68); nl.gravity = Gravity.BOTTOM;
            nl.setMargins(dp(14), 0, dp(14), dp(12)); nl.setMarginStart(dp(14)); nl.setMarginEnd(dp(14));
            nav.setPadding(0, 0, 0, 0);
            ((android.graphics.drawable.GradientDrawable) nav.getBackground()).setCornerRadius(dp(40));
            cl.setMargins(0, 0, 0, 0); cl.setMarginStart(0); cl.setMarginEnd(0);
        }
        nav.setLayoutParams(nl); content.setLayoutParams(cl);
    }

    private int dp(float v) { return U.dp(this, v); }

    // ---------- shell: content + floating nav + add button ----------
    private void buildShell() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(U.BG);
        content = new FrameLayout(this);
        frame.addView(content, new FrameLayout.LayoutParams(-1, -1));

        nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        { android.graphics.drawable.GradientDrawable ng = new android.graphics.drawable.GradientDrawable(); ng.setColor(U.CARD); ng.setCornerRadius(dp(40)); nav.setBackground(ng); }
        nav.setElevation(dp(8));
        FrameLayout.LayoutParams nl = new FrameLayout.LayoutParams(-1, dp(68), Gravity.BOTTOM);
        nl.setMargins(dp(14), 0, dp(14), dp(12));
        frame.addView(nav, nl);

        LinearLayout f = new LinearLayout(this);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.setBackground(U.round(U.GOLD, 28, this));
        f.setElevation(dp(6));
        f.setPaddingRelative(dp(22), 0, dp(16), 0);
        f.addView(U.icon(this, R.drawable.ic_add, U.ON_GOLD, 28, 0, 0));
        TextView ft = new TextView(this);
        ft.setText(U.s(R.string.s038)); ft.setTextColor(U.ON_GOLD); ft.setTextSize(16); ft.setTypeface(Typeface.DEFAULT_BOLD);
        ft.setPaddingRelative(0, 0, dp(8), 0);
        f.addView(ft);
        f.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { addDialog(); } });
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(-2, dp(56), Gravity.BOTTOM | Gravity.END);
        fl.setMargins(dp(18), 0, dp(18), dp(92));
        frame.addView(f, fl);
        fab = f;

        setContentView(frame);
        U.rtl(getWindow().getDecorView());
    }

    private void addDialog() {
        show(dlg().setTitle(U.s(R.string.s039)).setItems(new String[]{U.s(R.string.s040), U.s(R.string.s041)}, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) { if (which == 0) pick(); else pickFolder(); } }));
    }

    private void buildNav() {
        nav.removeAllViews();
        layoutNav();
        boolean ls = rail();
        int[] icons = {R.drawable.ic_home, R.drawable.ic_shelf, R.drawable.ic_star, R.drawable.ic_settings};
        int[] iconsO = {R.drawable.ic_home_o, R.drawable.ic_shelf_o, R.drawable.ic_star_n, R.drawable.ic_settings_o};
        String[] names = {U.s(R.string.s042), U.s(R.string.s043), U.s(R.string.s044), U.s(R.string.s004)};
        for (int i = 0; i < 4; i++) {
            final int fi = i;
            boolean on = !searching && tab == i;
            LinearLayout it = new LinearLayout(this);
            it.setOrientation(LinearLayout.VERTICAL);
            it.setGravity(Gravity.CENTER);
            ImageView ic = U.icon(this, on ? icons[i] : iconsO[i], on ? U.PRIMARY : U.MUTED, 24, 0, 0);
            FrameLayout holder = new FrameLayout(this);
                        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER);
            holder.addView(ic, ip);
            it.addView(holder, new LinearLayout.LayoutParams(dp(56), dp(32)));
            TextView t = new TextView(this);
            t.setText(names[i]); t.setTextSize(11); t.setGravity(Gravity.CENTER);
            t.setTextColor(on ? U.INK : U.MUTED);
            t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            it.addView(t, new LinearLayout.LayoutParams(-2, -2));
            it.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                sel.clear(); searching = false; query = "";
                if (tab == fi && fi == 1) shelfView = NONE;
                tab = fi; if (fi != 1) shelfView = NONE;
                render();
            } });
            nav.addView(it, ls ? new LinearLayout.LayoutParams(-1, dp(60)) : new LinearLayout.LayoutParams(0, -1, 1));
        }
    }

    private void render() {
        if (content == null) return;
        selRefresh.clear(); hdrCol = null; hdrMaker = null;
        buildNav();
        View body;
        if (searching) body = searchView();
        else if (tab == 0) body = homeView();
        else if (tab == 1) body = shelfView == NONE ? shelvesView() : shelfBooksView();
        else if (tab == 2) body = favView();
        else body = settingsView();
        long key = (searching ? 9 : tab) * 100000L + shelfView;
        View old = content.getChildCount() > 0 ? content.getChildAt(0) : null;
        View sOld = key == lastKey && old != null ? findScroller(old) : null;
        final int sy = sOld instanceof ScrollView ? sOld.getScrollY() : 0;
        final int gp = sOld instanceof GridView ? ((GridView) sOld).getFirstVisiblePosition() : 0;
        final int gt = sOld instanceof GridView && ((GridView) sOld).getChildCount() > 0 ? ((GridView) sOld).getChildAt(0).getTop() : 0;
        overlayHeader(body);
        content.removeAllViews();
        content.addView(body, new FrameLayout.LayoutParams(-1, -1));
        if (sOld != null) {
            final View sNew = findScroller(body);
            if (sNew instanceof ScrollView) { final ScrollView svn = (ScrollView) sNew; svn.post(new Runnable() { public void run() { svn.scrollTo(0, sy); } }); }
            else if (sNew instanceof GridView) { final GridView gv = (GridView) sNew; gv.post(new Runnable() { public void run() { gv.setSelectionFromTop(gp, gt); } }); }
        }
        if (key != lastKey) {
            lastKey = key;
            body.setAlpha(0f); body.setTranslationY(dp(10));
            body.animate().alpha(1f).translationY(0).setDuration(200).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
        boolean showFab = false;
        fab.setVisibility(showFab ? View.VISIBLE : View.GONE);
    }

    interface HdrMaker { View make(); }
    private final ArrayList<Runnable> selRefresh = new ArrayList<>();
    private LinearLayout hdrCol;
    private HdrMaker hdrMaker;

    /** Update selection visuals in place: swap the header and refresh only the book cells. */
    private void selChanged() {
        if (hdrCol == null || hdrMaker == null) { render(); return; }
        hdrCol.removeViewAt(0);
        View nh = hdrMaker.make();
        hdrCol.addView(nh, 0, new LinearLayout.LayoutParams(-1, -2));
        if (land()) nh.setTranslationZ(dp(4));
        for (Runnable r : new ArrayList<>(selRefresh)) r.run();
    }

    private View findScroller(View v) {
        if (v instanceof ScrollView || v instanceof GridView) return v;
        if (v instanceof ViewGroup) { ViewGroup g = (ViewGroup) v; for (int i = 0; i < g.getChildCount(); i++) { View r = findScroller(g.getChildAt(i)); if (r != null) return r; } }
        return null;
    }

    private void refresh() { render(); }

    // ---------- common pieces ----------
    private View hdr(String title, View startV, View endV) {
        FrameLayout h = new FrameLayout(this);
        TextView t = new TextView(this);
        t.setText(title); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.INK);
        t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
        if (land()) {
            // landscape: two small chips (title, buttons) with an empty gap between them
            h.setPadding(dp(8), dp(4), dp(8), dp(4));
            t.setTextSize(20); t.setGravity(Gravity.CENTER);
            t.setPadding(dp(20), 0, dp(20), 0);
            t.setBackground(U.round(U.CARD, 22, this));
            FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-2, dp(48), Gravity.START | Gravity.CENTER_VERTICAL);
            tp.setMarginStart(dp(startV != null ? 56 : 0));
            h.addView(t, tp);
            if (startV != null) { startV.setBackground(U.round(U.CARD, 24, this)); h.addView(startV, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START | Gravity.CENTER_VERTICAL)); }
            if (endV != null) { endV.setBackground(U.round(U.CARD, 24, this)); h.addView(endV, new FrameLayout.LayoutParams(endV instanceof LinearLayout ? -2 : dp(48), dp(48), Gravity.END | Gravity.CENTER_VERTICAL)); }
            return h;
        }
        h.setPadding(dp(12), dp(8), dp(12), dp(4));
        t.setTextSize(24); t.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, dp(52), Gravity.CENTER);
        tp.setMargins(dp(104), 0, dp(104), 0);
        h.addView(t, tp);
        if (startV != null) h.addView(startV, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START | Gravity.CENTER_VERTICAL));
        if (endV != null) h.addView(endV, new FrameLayout.LayoutParams(endV instanceof LinearLayout ? -2 : dp(48), dp(48), Gravity.END | Gravity.CENTER_VERTICAL));
        return h;
    }

    /** Landscape: the header floats over the list, which scrolls under the two chips. */
    private void overlayHeader(View body) {
        if (!land() || !(body instanceof LinearLayout)) return;
        LinearLayout b = (LinearLayout) body;
        if (b.getChildCount() < 2) return;
        View h = b.getChildAt(0), sc = b.getChildAt(1);
        View sv = findScroller(sc);
        if (sv == null) return;
        int hd = dp(56);
        sv.setPadding(sv.getPaddingLeft(), sv.getPaddingTop() + hd, sv.getPaddingRight(), sv.getPaddingBottom());
        ((ViewGroup) sv).setClipToPadding(false);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) sc.getLayoutParams();
        lp.topMargin = -hd;
        sc.setLayoutParams(lp);
        h.setTranslationZ(dp(4));
    }

    private ImageView ib(int res, final Runnable r) {
        ImageView i = U.icon(this, res, U.INK, 48, 12, 0);
        i.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { r.run(); } });
        return i;
    }

    private View selectionBar(final List<Db.Book> data) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(U.round(U.CARD, 28, this));
        bar.setPadding(dp(6), 0, dp(6), 0);
        bar.addView(ib(R.drawable.ic_close, new Runnable() { public void run() { sel.clear(); selChanged(); } }));
        TextView t = new TextView(this);
        t.setText(U.f(R.string.n_selected, sel.size())); t.setTextSize(16); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.INK);
        t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        bar.addView(t, new LinearLayout.LayoutParams(0, -1, 1));
        TextView all = new TextView(this);
        all.setText(U.s(R.string.s046)); all.setTextSize(14); all.setTextColor(U.PRIMARY); all.setTypeface(Typeface.DEFAULT_BOLD);
        all.setGravity(Gravity.CENTER); all.setPadding(dp(10), 0, dp(10), 0);
        all.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (sel.size() == data.size()) sel.clear(); else for (Db.Book b : data) sel.add(b.id);
            selChanged(); } });
        bar.addView(all, new LinearLayout.LayoutParams(-2, -1));
        bar.addView(ib(R.drawable.ic_star, new Runnable() { public void run() { selFav(); } }));
        bar.addView(ib(R.drawable.ic_shelf, new Runnable() { public void run() { selMove(); } }));
        bar.addView(ib(R.drawable.ic_delete, new Runnable() { public void run() { selDelete(); } }));
        FrameLayout w = new FrameLayout(this);
        w.setPadding(dp(12), dp(land() ? 4 : 10), dp(12), dp(4));
        w.addView(bar, new FrameLayout.LayoutParams(-1, dp(land() ? 48 : 56)));
        return w;
    }

    private void selFav() {
        boolean allFav = true;
        for (long id : sel) { Db.Book b = db.getBook(id); if (b != null && !b.fav) allFav = false; }
        for (long id : sel) db.setFav(id, !allFav);
        Toast.makeText(this, allFav ? U.s(R.string.s047) : U.s(R.string.s048), Toast.LENGTH_SHORT).show();
        sel.clear(); render();
    }

    private void selMove() {
        final List<Db.Shelf> shelves = db.shelves();
        String[] items = new String[shelves.size() + 2];
        items[0] = U.s(R.string.s049);
        for (int i = 0; i < shelves.size(); i++) items[i + 1] = shelves.get(i).name;
        items[items.length - 1] = U.s(R.string.s050);
        show(dlg().setTitle(U.f(R.string.move_n, sel.size())).setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                if (which == shelves.size() + 1) { newShelfFor(new ArrayList<>(sel)); return; }
                long s = which == 0 ? 0 : shelves.get(which - 1).id;
                for (long id : sel) db.setShelf(id, s);
                sel.clear(); render();
            } }));
    }

    private void selDelete() {
        show(dlg().setTitle(U.q(R.plurals.remove_n_q, sel.size())).setMessage(U.s(R.string.s055))
                .setPositiveButton(U.s(R.string.s056), new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) {
                    for (long id : sel) removeBook(db.getBook(id));
                    sel.clear(); render();
                } }).setNegativeButton(U.s(R.string.s012), null));
    }

    private void removeBook(Db.Book b) {
        if (b == null) return;
        db.removeBook(b.id);
        if (b.cover != null) new File(b.cover).delete();
        // delete only the copy this app made; never a file the user owns elsewhere
        try {
            if (b.uri.startsWith("file:")) {
                File f = new File(Uri.parse(b.uri).getPath()).getCanonicalFile();
                File own = new File(getFilesDir(), "books").getCanonicalFile();
                if (f.getPath().startsWith(own.getPath() + File.separator)) f.delete();
            }
        } catch (Exception e) { }
        // cached spread pages and list thumbnails of this book
        File[] cv = new File(getFilesDir(), "covers").listFiles();
        if (cv != null) for (File o : cv) if (o.getName().startsWith("pg_" + b.id + "_")) o.delete();
        File[] th = new File(getCacheDir(), "thumbs").listFiles();
        if (th != null) for (File o : th) if (o.getName().startsWith(b.id + "_")) o.delete();
    }

    private TextView sectionTitle(String s) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(18); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.INK);
        t.setGravity(Gravity.START); t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        return t;
    }

    private View tile(int icon, String name, String sub, final Runnable click, final Runnable longClick, int heightDp) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(U.round(U.CARD, 22, this));
        t.setPadding(dp(8), dp(8), dp(8), dp(8));
        t.addView(U.icon(this, icon, U.PRIMARY, 34, 3, 0));
        TextView n = new TextView(this);
        n.setText(name); n.setTextSize(14); n.setTypeface(Typeface.DEFAULT_BOLD); n.setTextColor(U.INK);
        n.setGravity(Gravity.CENTER); n.setMaxLines(1); n.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(n, new LinearLayout.LayoutParams(-1, -2));
        if (sub != null) {
            TextView s = new TextView(this);
            s.setText(sub); s.setTextSize(12); s.setTextColor(U.MUTED); s.setGravity(Gravity.CENTER);
            t.addView(s, new LinearLayout.LayoutParams(-1, -2));
        }
        t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { click.run(); } });
        if (longClick != null) t.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { longClick.run(); return true; } });
        t.setLayoutParams(new LinearLayout.LayoutParams(0, dp(heightDp), 1));
        return t;
    }

    private View spacer(int w) { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(dp(w), 1)); return v; }

    private Bitmap cover(String path) {
        if (path == null) return null;
        Bitmap b = covers.get(path);
        if (b == null) { b = BitmapFactory.decodeFile(path); if (b != null) covers.put(path, b); }
        return b;
    }

    private String progressText(Db.Book b) {
        int pct = pct(b);
        if (b.lastOpened <= 0) return U.q(R.plurals.pages_unopened, b.pages);
        if (b.lastPage >= b.pages - 1 && b.pages > 1) return U.s(R.string.s058);
        return U.f(R.string.page_of_pct, b.lastPage + 1, b.pages, pct);
    }
    private int pct(Db.Book b) { return b.pages <= 1 ? 0 : Math.round(100f * b.lastPage / (b.pages - 1)); }

    private ProgressBar bar(Db.Book b, int hDp) {
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100); pb.setProgress(b.lastOpened > 0 ? pct(b) : 0);
        pb.setProgressTintList(android.content.res.ColorStateList.valueOf(U.PRIMARY));
        pb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(U.TRACK));
        pb.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(hDp)));
        return pb;
    }

    // ---------- Home ----------
    private View homeView() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        hdrCol = col;
        hdrMaker = new HdrMaker() { public View make() { return homeHdr(); } };
        col.addView(homeHdr());
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout in = new LinearLayout(this);
        in.setOrientation(LinearLayout.VERTICAL);
        in.setPadding(dp(16), dp(8), dp(16), botPad(120));
        in.setClipChildren(false); sv.setClipChildren(false); sv.setClipToPadding(false);
        sv.addView(in);
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        homeBody(in);
        return col;
    }

    private View homeHdr() {
        if (!sel.isEmpty()) return selectionBar(db.books(-1));
        LinearLayout acts = new LinearLayout(this);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        acts.addView(ib(R.drawable.ic_search, new Runnable() { public void run() { searchReturnTab = 0; searching = true; focusSearch = true; render(); } }), new LinearLayout.LayoutParams(dp(48), dp(48)));
        acts.addView(ib(R.drawable.ic_addbook, new Runnable() { public void run() { addDialog(); } }), new LinearLayout.LayoutParams(dp(48), dp(48)));
        return hdr(U.s(R.string.s060), null, acts);
    }

    private void homeBody(final LinearLayout in) {
        final List<Db.Book> all = db.books(-1);
        Db.Book last = null;
        for (Db.Book b : all) if (b.lastOpened > 0 && (last == null || b.lastOpened > last.lastOpened)) last = b;
        if (last != null) in.addView(continueCard(last));

        // shelves tiles
        LinearLayout sh = new LinearLayout(this);
        sh.setOrientation(LinearLayout.HORIZONTAL);
        FrameLayout shHead = new FrameLayout(this);
        shHead.addView(sectionTitle(U.s(R.string.s061)), new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL));
        LinearLayout va = new LinearLayout(this);
        va.setGravity(Gravity.CENTER_VERTICAL);
        va.setPaddingRelative(dp(4), dp(8), dp(8), dp(8));
        TextView vat = new TextView(this);
        vat.setText(U.s(R.string.s062)); vat.setTextSize(14); vat.setTextColor(U.PRIMARY);
        va.addView(vat);
        va.addView(U.icon(this, R.drawable.ic_chev, U.PRIMARY, 20, 0, 0));
        va.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { tab = 1; shelfView = NONE; render(); } });
        shHead.addView(va, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = dp(20);
        in.addView(shHead, hp);
        List<Db.Shelf> shelves = db.shelves();
        java.util.HashMap<Long, Integer> cnt = counts(all);
        int shown = 0;
        for (final Db.Shelf s : shelves) {
            if (shown >= 3) break;
            if (shown > 0) sh.addView(spacer(10));
            sh.addView(tile(shelfIcon(s.icon), s.name, U.q(R.plurals.books_n, (cnt.containsKey(s.id) ? cnt.get(s.id) : 0)),
                    new Runnable() { public void run() { tab = 1; shelfView = s.id; render(); } }, null, 96));
            shown++;
        }
        if (shown < 3) {
            if (shown > 0) sh.addView(spacer(10));
            sh.addView(tile(R.drawable.ic_add, shelves.isEmpty() ? U.s(R.string.s064) : U.s(R.string.s065), null, new Runnable() { public void run() { newShelfFor(null); } }, null, 96));
            shown++;
        }
        while (shown < 3) { sh.addView(spacer(10)); View e = new View(this); e.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1)); sh.addView(e); shown++; }
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = dp(10);
        in.addView(sh, sp);

        // library (vertical, filter + sort)
        FrameLayout lh = new FrameLayout(this);
        lh.addView(sectionTitle(U.s(R.string.s060)), new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL));
        LinearLayout lacts = new LinearLayout(this);
        lacts.addView(ib(homeList ? R.drawable.ic_grid : R.drawable.ic_list, new Runnable() { public void run() { homeList = !homeList; Warm.prefs(MainActivity.this).edit().putBoolean("homeList", homeList).apply(); render(); } }), new LinearLayout.LayoutParams(dp(48), dp(48)));
        lacts.addView(ib(R.drawable.ic_filter, new Runnable() { public void run() { homeFilterDialog(); } }), new LinearLayout.LayoutParams(dp(48), dp(48)));
        lh.addView(lacts, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
        LinearLayout.LayoutParams lhp = new LinearLayout.LayoutParams(-1, -2);
        lhp.topMargin = dp(16);
        in.addView(lh, lhp);
        final List<Db.Book> lib = new ArrayList<>();
        for (Db.Book bk : all) {
            boolean done = bk.lastOpened > 0 && (bk.pages <= 1 || bk.lastPage >= bk.pages - 1);
            boolean unread = bk.lastOpened == 0;
            boolean ok = homeFilter == 0 || (homeFilter == 1 && !done && !unread) || (homeFilter == 2 && done) || (homeFilter == 3 && unread);
            if (ok) lib.add(bk);
        }
        java.util.Collections.sort(lib, new java.util.Comparator<Db.Book>() {
            public int compare(Db.Book x, Db.Book y) {
                if (homeSort == 1) return x.name.compareToIgnoreCase(y.name);
                if (homeSort == 2) return Long.compare(y.id, x.id);
                return Long.compare(y.lastOpened, x.lastOpened);
            } });
        if (lib.isEmpty()) {
            TextView e = new TextView(this);
            e.setText(all.isEmpty() ? U.s(R.string.s066) : U.s(R.string.s067)); e.setTextColor(U.MUTED); e.setTextSize(15); e.setGravity(Gravity.CENTER);
            e.setPadding(0, dp(30), 0, dp(30));
            in.addView(e, new LinearLayout.LayoutParams(-1, -2));
        }
        homeList = Warm.prefs(this).getBoolean("homeList", false);
        if (homeList) { for (Db.Book bk : lib) in.addView(listHolder(bk)); }
        int n = homeList ? lib.size() : cols();
        for (int i = 0; i < lib.size() && !homeList; i += n) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL); r.setClipChildren(false);
            for (int j = 0; j < n; j++) {
                FrameLayout cell = new FrameLayout(this); cell.setClipChildren(false);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
                cp.setMargins(dp(6), dp(6), dp(6), dp(6));
                if (i + j < lib.size()) {
                    final Db.Book cb = lib.get(i + j);
                    final FrameLayout fcell = cell;
                    fcell.addView(card(cb, lib));
                    selRefresh.add(new Runnable() { public void run() { fcell.removeAllViews(); fcell.addView(card(cb, lib)); } });
                }
                r.addView(cell, cp);
            }
            in.addView(r, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private boolean dlgFav;
    private void homeFilterDialog() {
        final boolean fav = dlgFav; dlgFav = false;
        final int curF = fav ? favFilter : homeFilter, curS = fav ? favSort : homeSort;
        final String[] items = {U.s(R.string.s046), U.s(R.string.s068), U.s(R.string.s069), U.s(R.string.s070), U.s(R.string.s071), U.s(R.string.s072), U.s(R.string.s073)};
        String[] shown = new String[items.length];
        for (int i = 0; i < items.length; i++) {
            boolean on = i < 4 ? i == curF : (i - 4) == curS;
            shown[i] = (on ? "✓  " : "      ") + items[i];
        }
        show(dlg().setTitle(U.s(R.string.s074)).setItems(shown, new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int w) {
                if (fav) { if (w < 4) favFilter = w; else favSort = w - 4; } else { if (w < 4) homeFilter = w; else homeSort = w - 4; }
                render();
            } }));
    }

    private java.util.HashMap<Long, Integer> counts(List<Db.Book> all) {
        java.util.HashMap<Long, Integer> cnt = new java.util.HashMap<>();
        for (Db.Book b : all) cnt.put(b.shelf, cnt.containsKey(b.shelf) ? cnt.get(b.shelf) + 1 : 1);
        return cnt;
    }

    private View continueCard(final Db.Book b) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(U.round(U.CARD, 24, this));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView lab = new TextView(this);
        lab.setText(U.s(R.string.s075)); lab.setTextSize(12); lab.setTextColor(U.MUTED); lab.setGravity(Gravity.START); lab.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        TextView t = new TextView(this);
        t.setText(U.disp(b.name)); t.setTextSize(20); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.INK);
        t.setMaxLines(3); t.setEllipsize(TextUtils.TruncateAt.END); t.setGravity(Gravity.START); t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        t.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        TextView sub = new TextView(this);
        sub.setText(U.f(R.string.page_of, b.lastPage + 1, b.pages)); sub.setTextSize(13); sub.setTextColor(U.MUTED); sub.setGravity(Gravity.START); sub.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        TextView pc = new TextView(this);
        pc.setText(U.f(R.string.pct_done, pct(b))); pc.setTextSize(13); pc.setTextColor(U.INK); pc.setGravity(Gravity.START); pc.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        tx.addView(lab); tx.addView(t); tx.addView(sub);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, dp(6));
        bl.topMargin = dp(12);
        ProgressBar pb = bar(b, 6);
        tx.addView(pb, bl);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-2, -2);
        pl.topMargin = dp(6);
        tx.addView(pc, pl);
        View book;
        boolean stacked = false;
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(U.PLACEHOLDER);
        Bitmap bm = cover(b.cover);
        if (bm != null) iv.setImageBitmap(bm);
        if (b.pages < 1) {
            U.clipRound(iv, 14);
            book = iv;
            row.addView(book, new LinearLayout.LayoutParams(dp(72), dp(96)));
        } else {
            // open book: two facing pages of the current spread
            int p = Math.min(b.lastPage, b.pages - 1);
            int first = (p + 1 < b.pages) ? p : Math.max(0, p - 1);     // pair (first, first+1)
            boolean rtl = Warm.flip(this);
            final int leftIdx = rtl ? first + 1 : first, rightIdx = rtl ? first : first + 1;
            OpenBookView obv = new OpenBookView(this);
            loadSpread(b, leftIdx, rightIdx, obv);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setGravity(Gravity.CENTER_HORIZONTAL);
            row.addView(obv, new LinearLayout.LayoutParams(-1, -2));
            stacked = true;
        }
        LinearLayout.LayoutParams txp;
        if (stacked) { txp = new LinearLayout.LayoutParams(-1, -2); txp.topMargin = dp(6); }
        else { txp = new LinearLayout.LayoutParams(0, -2, 1); txp.setMarginStart(dp(14)); }
        if (stacked) {
            tx.removeAllViews();
            FrameLayout top = new FrameLayout(this);
            top.addView(lab, new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL));
            sub.setGravity(Gravity.CENTER); pc.setGravity(Gravity.END);
            sub.setSingleLine(true); pc.setSingleLine(true);
            top.addView(sub, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
            top.addView(pc, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
            LinearLayout.LayoutParams topp = new LinearLayout.LayoutParams(-1, -2);
            topp.bottomMargin = dp(4);
            row.addView(top, 0, topp);
            LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(-1, -2);
            trp.topMargin = dp(8);
            row.addView(t, trp);
            LinearLayout.LayoutParams pbp = new LinearLayout.LayoutParams(-1, dp(6));
            pbp.topMargin = dp(10);
            row.addView(pb, pbp);
        } else row.addView(tx, txp);
        f.addView(row, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.END);
        cp.setMargins(0, dp(14), dp(14), 0);
        f.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openBook(b.id); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        return wrap(f, lp);
    }

    private View listRow(final Db.Book b) {
        final boolean selected = sel.contains(b.id);
        final boolean selecting = !sel.isEmpty();
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(10), dp(10), dp(10), dp(10));
        android.graphics.drawable.GradientDrawable bg = U.round(U.CARD, 22, this);
        if (selected) bg.setStroke(dp(3), U.PRIMARY);
        r.setBackground(bg);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(U.PLACEHOLDER);
        Bitmap bm = cover(b.cover);
        if (bm != null) iv.setImageBitmap(bm);
        U.clipRound(iv, 14);
        r.addView(iv, new LinearLayout.LayoutParams(dp(54), dp(72)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(U.disp(b.name)); t.setTextSize(15); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.INK);
        t.setMaxLines(2); t.setEllipsize(TextUtils.TruncateAt.END); t.setGravity(Gravity.START); t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        t.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        tx.addView(t);
        ProgressBar pb = bar(b, 4);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, dp(4));
        pl.topMargin = dp(8);
        tx.addView(pb, pl);
        TextView s = new TextView(this);
        s.setText(progressText(b) + (b.fav ? "  ★" : "")); s.setTextSize(12); s.setTextColor(U.MUTED); s.setGravity(Gravity.START); s.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        s.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
        sl.topMargin = dp(6);
        tx.addView(s, sl);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
        tp.setMarginStart(dp(12)); tp.setMarginEnd(dp(8));
        r.addView(tx, tp);
        if (selecting) r.addView(U.icon(this, selected ? R.drawable.ic_check : R.drawable.ic_add, selected ? U.ON_PRIMARY : 0x00000000, 30, 5, selected ? U.PRIMARY : 0x33808080), new LinearLayout.LayoutParams(dp(30), dp(30)));
        else {
            ImageView more = U.icon(this, R.drawable.ic_more, U.INK, 36, 6, 0);
            more.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { bookMenu(b); } });
            r.addView(more, new LinearLayout.LayoutParams(dp(36), dp(36)));
        }
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { if (!sel.isEmpty()) toggle(b.id); else openBook(b.id); } });
        r.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { toggle(b.id); return true; } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(5), 0, dp(5));
        r.setLayoutParams(lp);
        return r;
    }

    private View listHolder(final Db.Book b) {
        final FrameLayout h = new FrameLayout(this);
        h.addView(listRow(b));
        h.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        selRefresh.add(new Runnable() { public void run() { h.removeAllViews(); h.addView(listRow(b)); } });
        return h;
    }

    private View padEdit(EditText et) {
        et.setBackground(U.round(U.CARD, 18, this));
        et.setPadding(dp(16), dp(12), dp(16), dp(12));
        et.setTextColor(U.INK); et.setHintTextColor(U.MUTED);
        FrameLayout w = new FrameLayout(this);
        w.setPadding(dp(22), dp(8), dp(22), dp(4));
        w.addView(et, new FrameLayout.LayoutParams(-1, -2));
        return w;
    }

    private void loadSpread(final Db.Book b, final int li, final int ri, final OpenBookView obv) {
        final File cd = new File(getFilesDir(), "covers"); cd.mkdirs();
        final File lf = new File(cd, "pg_" + b.id + "_" + li + ".jpg"), rf = new File(cd, "pg_" + b.id + "_" + ri + ".jpg");
        boolean ok = true;
        if (lf.exists()) { Bitmap c = BitmapFactory.decodeFile(lf.getAbsolutePath()); if (c != null) obv.setPages(c, null); else ok = false; } else ok = false;
        if (rf.exists()) { Bitmap c = BitmapFactory.decodeFile(rf.getAbsolutePath()); if (c != null) obv.setPages(null, c); else ok = false; } else ok = false;
        if (ok) return;
        new Thread(new Runnable() { @Override public void run() {
            try {
                File[] old = cd.listFiles();
                if (old != null) for (File o : old) if ((o.getName().startsWith("pg_" + b.id + "_") && !o.equals(lf) && !o.equals(rf)) || o.getName().startsWith("cur_")) o.delete();
                ParcelFileDescriptor pfd = ReaderActivity.open(MainActivity.this, b.uri);
                final Bitmap lb, rb;
                try {
                    PdfRenderer r = new PdfRenderer(pfd);
                    try { lb = renderPage(r, li, lf); rb = renderPage(r, ri, rf); } finally { r.close(); }
                } finally { pfd.close(); }
                runOnUiThread(new Runnable() { public void run() { obv.setPages(lb, rb); } });
            } catch (Throwable t) { }
        } }).start();
    }

    private Bitmap renderPage(PdfRenderer r, int idx, File f) {
        try {
            if (idx < 0 || idx >= r.getPageCount()) return null;
            PdfRenderer.Page page = r.openPage(idx);
            Bitmap bm;
            try {
                int w = 520, h = Math.max(1, Math.round(w * (page.getHeight() / (float) Math.max(1, page.getWidth()))));
                bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                bm.eraseColor(Color.WHITE);
                page.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            } finally { page.close(); }
            try (FileOutputStream fo = new FileOutputStream(f)) { bm.compress(Bitmap.CompressFormat.JPEG, 92, fo); }
            return bm;
        } catch (Throwable t) { return null; }
    }

    private View wrap(View v, LinearLayout.LayoutParams lp) { v.setLayoutParams(lp); return v; }

    private View recentCell(final Db.Book b) {
        FrameLayout f = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(U.PLACEHOLDER);
        Bitmap bm = cover(b.cover);
        if (bm != null) iv.setImageBitmap(bm);
        f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        TextView t = new TextView(this);
        t.setText(U.disp(b.name)); t.setTextSize(12); t.setTextColor(Color.WHITE); t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setMaxLines(2); t.setEllipsize(TextUtils.TruncateAt.END); t.setGravity(Gravity.CENTER);
        t.setBackgroundColor(0xB3000000);
        t.setPadding(dp(6), dp(5), dp(6), dp(5));
        t.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        if (!Warm.prefs(this).getBoolean("hideTitle", false)) f.addView(t, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        TextView bd = new TextView(this);
        bd.setText(pct(b) + "%"); bd.setTextSize(11); bd.setTypeface(Typeface.DEFAULT_BOLD);
        bd.setTextColor(U.ON_PRIMARY); bd.setBackground(U.round(U.PRIMARY, 12, this));
        bd.setPadding(dp(6), dp(2), dp(6), dp(2));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        bp.setMargins(dp(6), dp(6), dp(6), 0);
        f.addView(bd, bp);
        U.clipRound(f, 18);
        f.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openBook(b.id); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(92), dp(120));
        lp.setMarginEnd(dp(14));
        f.setLayoutParams(lp);
        return f;
    }

    // ---------- Shelves ----------
    private View shelvesView() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(hdr(U.s(R.string.s043), null, ib(R.drawable.ic_add, new Runnable() { public void run() { newShelfFor(null); } })));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout in = new LinearLayout(this);
        in.setOrientation(LinearLayout.VERTICAL);
        in.setPadding(dp(18), dp(14), dp(18), botPad(140));
        sv.addView(in);
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        List<Db.Book> all = db.books(-1);
        java.util.HashMap<Long, Integer> cnt = counts(all);
        List<Db.Shelf> shelves = db.shelves();
        for (final Db.Shelf sh : shelves)
            in.addView(shelfSection(shelfIcon(sh.icon), sh.name, db.books(sh.id),
                    new Runnable() { public void run() { shelfView = sh.id; render(); } },
                    new Runnable() { public void run() { shelfMenu(sh.id); } }));
        int unsorted = cnt.containsKey(0L) ? cnt.get(0L) : 0;
        if (!shelves.isEmpty() || unsorted > 0)
            in.addView(shelfSection(shelfIcon(0), U.s(R.string.s049), db.books(0), new Runnable() { public void run() { shelfView = 0; render(); } }, null));
        in.addView(shelfRow(R.drawable.ic_add, U.s(R.string.s065), null, new Runnable() { public void run() { newShelfFor(null); } }, null, true));
        TextView hint = new TextView(this);
        hint.setText(U.s(R.string.s077));
        hint.setTextSize(12); hint.setTextColor(U.MUTED); hint.setGravity(Gravity.START); hint.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-2, -2); hlp.topMargin = dp(10);
        in.addView(hint, hlp);
        return col;
    }

    private int shelfIcon(int idx) {
        int r = getResources().getIdentifier("sh_" + idx, "drawable", getPackageName());
        return r != 0 ? r : R.drawable.sh_0;
    }

    private View shelfSection(int icon, String name, List<Db.Book> books, final Runnable open, final Runnable longClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(U.round(U.CARD, 22, this));
        card.setPadding(dp(16), dp(16), dp(16), dp(18));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(U.icon(this, icon, U.ON_PRIMARY, 42, 9, U.PRIMARY));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView n = new TextView(this);
        n.setText(name); n.setTextSize(16); n.setTypeface(Typeface.DEFAULT_BOLD); n.setTextColor(U.INK); n.setGravity(Gravity.START); n.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        n.setSingleLine(true); n.setEllipsize(TextUtils.TruncateAt.END);
        TextView c = new TextView(this);
        c.setText(U.q(R.plurals.books_n, books.size())); c.setTextSize(12); c.setTextColor(U.MUTED); c.setGravity(Gravity.START); c.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        tx.addView(n); tx.addView(c);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
        tp.setMarginStart(dp(12));
        head.addView(tx, tp);
        LinearLayout all = new LinearLayout(this);
        all.setGravity(Gravity.CENTER_VERTICAL);
        all.setBackground(U.round(U.BG, 20, this));
        all.setPaddingRelative(dp(12), 0, dp(8), 0);   // was 6 on the text side and 12 on the chevron side: a bit more on the text side, a bit less on the chevron side
        TextView at = new TextView(this);
        at.setText(U.s(R.string.s078)); at.setTextSize(13); at.setTypeface(Typeface.DEFAULT_BOLD); at.setTextColor(U.PRIMARY);
        all.addView(at);
        all.addView(U.icon(this, R.drawable.ic_chev, U.PRIMARY, 22, 0, 0));
        head.addView(all, new LinearLayout.LayoutParams(-2, dp(36)));
        card.addView(head, new LinearLayout.LayoutParams(-1, -2));
        View.OnClickListener oc = new View.OnClickListener() { @Override public void onClick(View v) { open.run(); } };
        all.setOnClickListener(oc); tx.setOnClickListener(oc);
        if (longClick != null) head.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { longClick.run(); return true; } });
        // latest read books of this shelf
        List<Db.Book> sorted = new ArrayList<>(books);
        java.util.Collections.sort(sorted, new java.util.Comparator<Db.Book>() {
            public int compare(Db.Book x, Db.Book y) { return Long.compare(y.lastOpened, x.lastOpened); } });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(16);
        if (sorted.isEmpty()) {
            TextView e = new TextView(this);
            e.setText(U.s(R.string.s079)); e.setTextSize(13); e.setTextColor(U.MUTED); e.setGravity(Gravity.START); e.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            card.addView(e, rp);
        } else {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(this);
            hs.addView(row);
            for (int i = 0; i < Math.min(8, sorted.size()); i++) row.addView(recentCell(sorted.get(i)));
            card.addView(hs, rp);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(22);
        card.setLayoutParams(lp);
        return card;
    }

    private View shelfRow(int icon, String name, String sub, final Runnable click, final Runnable longClick, boolean dashed) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable g = U.round(dashed ? 0 : U.CARD, 22, this);
        if (dashed) g.setStroke(dp(2), U.TRACK);
        r.setBackground(g);
        r.setPadding(dp(14), 0, dp(14), 0);
        r.addView(U.icon(this, icon, U.ON_PRIMARY, 46, 11, U.PRIMARY));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView n = new TextView(this);
        n.setText(name); n.setTextSize(16); n.setTypeface(Typeface.DEFAULT_BOLD); n.setTextColor(U.INK); n.setGravity(Gravity.START); n.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        n.setSingleLine(true); n.setEllipsize(TextUtils.TruncateAt.END);
        tx.addView(n);
        if (sub != null) {
            TextView t = new TextView(this);
            t.setText(sub); t.setTextSize(13); t.setTextColor(U.MUTED); t.setGravity(Gravity.START); t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            tx.addView(t);
        }
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
        tp.setMarginStart(dp(14));
        r.addView(tx, tp);
        if (!dashed) r.addView(U.icon(this, R.drawable.ic_chev, U.MUTED, 24, 0, 0));
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { click.run(); } });
        if (longClick != null) r.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { longClick.run(); return true; } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(76));
        lp.bottomMargin = dp(16);
        r.setLayoutParams(lp);
        return r;
    }

    private static String[] ICON_NAMES() { return new String[]{U.s(R.string.s080), U.s(R.string.s081), U.s(R.string.s082), U.s(R.string.s083), U.s(R.string.s084), U.s(R.string.s085), U.s(R.string.s086), U.s(R.string.s087), U.s(R.string.s088), U.s(R.string.s089), U.s(R.string.s090), U.s(R.string.s091), U.s(R.string.s092), U.s(R.string.s093), U.s(R.string.s094), U.s(R.string.s095), U.s(R.string.s096), U.s(R.string.s097), U.s(R.string.s098), U.s(R.string.s099), U.s(R.string.s100), U.s(R.string.s101), U.s(R.string.s102), U.s(R.string.s103), U.s(R.string.s104), U.s(R.string.s105), U.s(R.string.s106), U.s(R.string.s107), U.s(R.string.s108), U.s(R.string.s109), U.s(R.string.s110), U.s(R.string.s111), U.s(R.string.s112), U.s(R.string.s113), U.s(R.string.s114), U.s(R.string.s115), U.s(R.string.s116), U.s(R.string.s117), U.s(R.string.s118), U.s(R.string.s119), U.s(R.string.s120), U.s(R.string.s121), U.s(R.string.s122), U.s(R.string.s123), U.s(R.string.s124), U.s(R.string.s125), U.s(R.string.s126), U.s(R.string.s127), U.s(R.string.s128), U.s(R.string.s129), U.s(R.string.s130), U.s(R.string.s131), U.s(R.string.s132), U.s(R.string.s133), U.s(R.string.s134), U.s(R.string.s135), U.s(R.string.s136), U.s(R.string.s137), U.s(R.string.s138), U.s(R.string.s139), U.s(R.string.s140), U.s(R.string.s141), U.s(R.string.s142), U.s(R.string.s143), U.s(R.string.s144), U.s(R.string.s145), U.s(R.string.s146), U.s(R.string.s147), U.s(R.string.s148), U.s(R.string.s149), U.s(R.string.s150), U.s(R.string.s151), U.s(R.string.s152), U.s(R.string.s153), U.s(R.string.s154), U.s(R.string.s155), U.s(R.string.s156), U.s(R.string.s157), U.s(R.string.s158), U.s(R.string.s159), U.s(R.string.s160), U.s(R.string.s161), U.s(R.string.s162)}; }

    interface ShelfCb { void done(String name, int icon); }

    private void shelfDialog(String title, String name, boolean withName, int icon, final ShelfCb cb) {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), 0, dp(16), dp(8));
        final EditText et = new EditText(this);
        if (withName) {
            et.setHint(U.s(R.string.s163)); et.setSingleLine(true); et.setText(name);
            et.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
            outer.addView(padEdit(et), new LinearLayout.LayoutParams(-1, -2));
        }
        final TextView lab = new TextView(this);
        lab.setTextSize(13); lab.setGravity(Gravity.START); lab.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        lab.setTextColor(0xFF8A8A8A);
        LinearLayout.LayoutParams lbp = new LinearLayout.LayoutParams(-1, -2);
        lbp.topMargin = dp(8); lbp.bottomMargin = dp(6); lbp.setMarginStart(dp(22));
        outer.addView(lab, lbp);
        final int[] chosen = {icon};
        final List<ImageView> cells = new ArrayList<>();
        final Runnable paint = new Runnable() { public void run() {
            lab.setText(U.f(R.string.icon_is, ICON_NAMES()[chosen[0]]));
            for (int i = 0; i < cells.size(); i++) {
                boolean on = i == chosen[0];
                cells.get(i).setBackground(U.round(on ? U.PRIMARY : 0x22808080, 22, MainActivity.this));
                cells.get(i).setImageTintList(android.content.res.ColorStateList.valueOf(on ? U.ON_PRIMARY : U.INK));
            }
        } };
        int per = 6;
        for (int rI = 0; rI < ICON_NAMES().length; rI += per) {
            LinearLayout row = new LinearLayout(this);
            for (int i = rI; i < Math.min(ICON_NAMES().length, rI + per); i++) {
                final int fi = i;
                ImageView iv = new ImageView(this);
                iv.setImageResource(shelfIcon(i));
                iv.setPadding(dp(9), dp(9), dp(9), dp(9));
                iv.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { chosen[0] = fi; paint.run(); } });
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, dp(44), 1);
                ip.setMargins(dp(3), dp(3), dp(3), dp(3));
                row.addView(iv, ip);
                cells.add(iv);
            }
            box.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        paint.run();
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        outer.addView(sv, new LinearLayout.LayoutParams(-1, dp(170)));
        show(dlg().setTitle(title).setView(outer)
                .setPositiveButton(U.s(R.string.s165), new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) {
                    String n = et.getText().toString().trim();
                    cb.done(n, chosen[0]);
                } }).setNegativeButton(U.s(R.string.s012), null));
    }

    private String shelfName(long id) {
        if (id == -1) return U.s(R.string.s166);
        if (id == 0) return U.s(R.string.s049);
        for (Db.Shelf s : db.shelves()) if (s.id == id) return s.name;
        return "";
    }

    private View shelfBooksView() {
        final List<Db.Book> data = db.books(shelfView);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        hdrCol = col;
        hdrMaker = new HdrMaker() { public View make() {
            if (!sel.isEmpty()) return selectionBar(data);
            View more = shelfView > 0 ? ib(R.drawable.ic_more, new Runnable() { public void run() { shelfMenu(shelfView); } }) : null;
            return hdr(shelfName(shelfView), ib(R.drawable.ic_back, new Runnable() { public void run() { shelfView = NONE; render(); } }), more);
        } };
        col.addView(hdrMaker.make());
        col.addView(bookGrid(data, U.s(R.string.s167)), new LinearLayout.LayoutParams(-1, 0, 1));
        return col;
    }

    // ---------- Favourites ----------
    private View favView() {
        final List<Db.Book> data = new ArrayList<>();
        for (Db.Book bk : db.books(-1)) {
            if (!bk.fav) continue;
            boolean done = bk.lastOpened > 0 && (bk.pages <= 1 || bk.lastPage >= bk.pages - 1);
            boolean unread = bk.lastOpened == 0;
            if (favFilter == 0 || (favFilter == 1 && !done && !unread) || (favFilter == 2 && done) || (favFilter == 3 && unread)) data.add(bk);
        }
        java.util.Collections.sort(data, new java.util.Comparator<Db.Book>() {
            public int compare(Db.Book x, Db.Book y) {
                if (favSort == 1) return x.name.compareToIgnoreCase(y.name);
                if (favSort == 2) return Long.compare(y.id, x.id);
                return Long.compare(y.lastOpened, x.lastOpened);
            } });
        homeList = Warm.prefs(this).getBoolean("homeList", false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        hdrCol = col;
        hdrMaker = new HdrMaker() { public View make() {
            if (!sel.isEmpty()) return selectionBar(data);
            LinearLayout acts = new LinearLayout(MainActivity.this);
            acts.addView(ib(homeList ? R.drawable.ic_grid : R.drawable.ic_list, new Runnable() { public void run() { homeList = !homeList; Warm.prefs(MainActivity.this).edit().putBoolean("homeList", homeList).apply(); render(); } }), new LinearLayout.LayoutParams(dp(48), dp(48)));
            acts.addView(ib(R.drawable.ic_filter, new Runnable() { public void run() { dlgFav = true; homeFilterDialog(); } }), new LinearLayout.LayoutParams(dp(48), dp(48)));
            return hdr(U.s(R.string.s044), null, acts);
        } };
        col.addView(hdrMaker.make());
        String empty = U.s(R.string.s168);
        if (homeList && !data.isEmpty()) {
            ScrollView sv = new ScrollView(this);
            sv.setVerticalScrollBarEnabled(false);
            LinearLayout in = new LinearLayout(this);
            in.setOrientation(LinearLayout.VERTICAL);
            in.setPadding(dp(16), dp(8), dp(16), botPad(130));
            for (Db.Book bk : data) in.addView(listHolder(bk));
            sv.addView(in);
            col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        } else col.addView(bookGrid(data, favFilter == 0 ? empty : U.s(R.string.s067), favCols()), new LinearLayout.LayoutParams(-1, 0, 1));
        return col;
    }

    // ---------- Search ----------
    private boolean focusSearch;

    private View searchView() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        if (!sel.isEmpty()) {
            final List<Db.Book> d = filtered();
            col.addView(selectionBar(d));
            col.addView(bookGrid(d, U.s(R.string.s169)), new LinearLayout.LayoutParams(-1, 0, 1));
            return col;
        }
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(4));
        row.addView(ib(R.drawable.ic_back, new Runnable() { public void run() { searching = false; query = ""; tab = searchReturnTab; render(); } }));
        final EditText et = new EditText(this);
        et.setHint(U.s(R.string.s170)); et.setSingleLine(true); et.setText(query);
        et.setTextColor(U.INK); et.setHintTextColor(U.MUTED);
        et.setBackground(U.round(U.CARD, 24, this));
        et.setPadding(dp(16), 0, dp(16), 0);
        et.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        row.addView(et, new LinearLayout.LayoutParams(0, dp(48), 1));
        col.addView(row, new LinearLayout.LayoutParams(-1, -2));
        if (focusSearch) {
            focusSearch = false;
            et.requestFocus();
            et.postDelayed(new Runnable() { public void run() {
                try {
                    et.requestFocus();
                    android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (im != null) im.showSoftInput(et, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                } catch (Throwable t) { }
            } }, 250);
        }
        final FrameLayout holder = new FrameLayout(this);
        col.addView(holder, new LinearLayout.LayoutParams(-1, 0, 1));
        holder.addView(bookGrid(filtered(), U.s(R.string.s169)));
        et.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {
                query = e.toString();
                holder.removeAllViews();
                holder.addView(bookGrid(filtered(), U.s(R.string.s169)));
            }
        });
        return col;
    }

    private List<Db.Book> filtered() {
        List<Db.Book> out = new ArrayList<>();
        String[] words = query.trim().toLowerCase().split("\\s+");
        for (Db.Book b : db.books(-1)) {
            String n = (b.name + " " + U.disp(b.name)).toLowerCase();
            boolean ok = true;
            for (String w : words) if (!w.isEmpty() && !n.contains(w)) ok = false;
            if (ok) out.add(b);
        }
        return out;
    }

    // ---------- Settings ----------
    /** segmented selector that updates its own pill in place (no page re-render, no jump) */
    private View liveSeg(final String[] names, int sel, final U.IntCb cb) {
        final FrameLayout w = new FrameLayout(this);
        final U.IntCb[] self = new U.IntCb[1];
        self[0] = new U.IntCb() { public void on(int i) {
            w.removeAllViews(); w.addView(U.seg(MainActivity.this, names, i, self[0])); cb.on(i); } };
        w.addView(U.seg(this, names, sel, self[0]));
        return w;
    }

    private View goalCard() {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        final TextView val = new TextView(this), line = new TextView(this);
        final Runnable refresh = new Runnable() { public void run() {
            int type = Stats.goalType(MainActivity.this);
            val.setText(Stats.goalText(MainActivity.this));
            java.util.HashMap<String, Db.Day> m = Stats.map(db.log());
            Db.Day td = Stats.today(m);
            line.setText(U.f(R.string.today_line, (td == null ? 0 : (type == 0 ? td.pages : Math.round(td.secs / 60f))), Stats.goalValue(MainActivity.this), Stats.streak(MainActivity.this, m)));
        } };
        goalRefresh = refresh;
        g.addView(liveSeg(new String[]{U.s(R.string.s174), U.s(R.string.s175)}, Stats.goalType(this), new U.IntCb() {
            public void on(int i) { Stats.setGoal(MainActivity.this, i, Stats.goalValue(MainActivity.this, i)); refresh.run(); } }));
        LinearLayout st = new LinearLayout(this);
        st.setGravity(Gravity.CENTER_VERTICAL);
        TextView lab = new TextView(this);
        lab.setText(U.s(R.string.s176)); lab.setTextColor(U.INK); lab.setTextSize(14); lab.setGravity(Gravity.START); lab.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        st.addView(lab, new LinearLayout.LayoutParams(0, -2, 1));
        val.setTextColor(U.INK); val.setTextSize(15); val.setTypeface(Typeface.DEFAULT_BOLD); val.setGravity(Gravity.CENTER);
        View minus = stepBtn("\u2212", -5), plus = stepBtn("+", 5);
        st.addView(plus, new LinearLayout.LayoutParams(dp(40), dp(40)));
        st.addView(val, new LinearLayout.LayoutParams(dp(84), -2));
        st.addView(minus, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2); sp.topMargin = dp(12);
        g.addView(st, sp);
        line.setTextColor(U.MUTED); line.setTextSize(13); line.setGravity(Gravity.START);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(10);
        g.addView(line, lp);
        refresh.run();
        LinearLayout br = new LinearLayout(this);
        br.addView(bkBtn(U.s(R.string.s177), new Runnable() { public void run() { startActivity(new android.content.Intent(MainActivity.this, StatsActivity.class)); } }), new LinearLayout.LayoutParams(0, dp(44), 1));
        br.addView(spacer(10));
        br.addView(bkBtn(U.s(R.string.s178), new Runnable() { public void run() { startActivity(new android.content.Intent(MainActivity.this, NotesActivity.class)); } }), new LinearLayout.LayoutParams(0, dp(44), 1));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2); bp.topMargin = dp(14);
        g.addView(br, bp);
        return card(U.s(R.string.s179), null, g);
    }
    private Runnable goalRefresh;

    private View stepBtn(String s, final int d) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(20); t.setGravity(Gravity.CENTER); t.setTextColor(U.INK);
        t.setBackground(U.round(U.TRACK, 20, this));
        t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            int ty = Stats.goalType(MainActivity.this);
            Stats.setGoal(MainActivity.this, ty, Math.max(5, Stats.goalValue(MainActivity.this) + d)); if (goalRefresh != null) goalRefresh.run(); } });
        return t;
    }

    private View settingsView() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(hdr(U.s(R.string.s004), null, null));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout in = new LinearLayout(this);
        in.setOrientation(LinearLayout.VERTICAL);
        in.setPadding(dp(16), dp(8), dp(16), botPad(130));
        sv.addView(in);
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        in.addView(card("اللغة · Language", null, U.seg(this, new String[]{"العربية", "English", U.s(R.string.s181)}, U.langPref(this), new U.IntCb() {
            public void on(int i) { Warm.prefs(MainActivity.this).edit().putInt("lang", i).apply(); recreate(); } })));
        in.addView(card(U.s(R.string.s180), null, U.seg(this, new String[]{U.s(R.string.s181), U.s(R.string.s182), U.s(R.string.s183)}, Warm.prefs(this).getInt("theme", 0), new U.IntCb() {
            public void on(int i) { Warm.prefs(MainActivity.this).edit().putInt("theme", i).apply(); recreate(); } })));
        in.addView(card(U.s(R.string.s184), null, liveSeg(new String[]{U.s(R.string.s185), U.s(R.string.s186)}, Warm.mode(this), new U.IntCb() {
            public void on(int i) { Warm.prefs(MainActivity.this).edit().putInt("mode", i).apply(); } })));
        Switch sw = new Switch(this);
        sw.setText(U.s(R.string.s187));
        sw.setTextColor(U.INK); sw.setTextSize(14);
        sw.setChecked(Warm.flip(this));
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { Warm.prefs(MainActivity.this).edit().putBoolean("flip", on).apply(); } });
        in.addView(card(null, null, sw));
        Switch ht = new Switch(this);
        ht.setText(U.s(R.string.s188));
        ht.setTextColor(U.INK); ht.setTextSize(14);
        ht.setChecked(Warm.prefs(this).getBoolean("hideTitle", false));
        ht.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { Warm.prefs(MainActivity.this).edit().putBoolean("hideTitle", on).apply(); } });
        in.addView(card(null, null, ht));
        Switch an = new Switch(this);
        an.setText(U.s(R.string.s189));
        an.setTextColor(U.INK); an.setTextSize(14);
        an.setChecked(Warm.prefs(this).getBoolean("askMarkName", false));
        an.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { Warm.prefs(MainActivity.this).edit().putBoolean("askMarkName", on).apply(); } });
        in.addView(card(null, null, an));
        in.addView(goalCard());
        LinearLayout bk = new LinearLayout(this);
        bk.setOrientation(LinearLayout.VERTICAL);
        TextView bn = new TextView(this);
        bn.setText(U.s(R.string.s190));
        bn.setTextColor(U.MUTED); bn.setTextSize(13); bn.setGravity(Gravity.START); bn.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START); bn.setLineSpacing(0, 1.2f);
        bk.addView(bn);
        LinearLayout br = new LinearLayout(this);
        br.addView(bkBtn(U.s(R.string.s191), new Runnable() { public void run() { backupExport(); } }), new LinearLayout.LayoutParams(0, dp(44), 1));
        br.addView(spacer(10));
        br.addView(bkBtn(U.s(R.string.s192), new Runnable() { public void run() { backupImport(); } }), new LinearLayout.LayoutParams(0, dp(44), 1));
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(-1, -2); brp.topMargin = dp(12);
        bk.addView(br, brp);
        final boolean hasFile = Warm.prefs(this).getString("backupUri", null) != null;
        Switch as = new Switch(this);
        as.setText(hasFile ? U.s(R.string.s193) : U.s(R.string.s194));
        as.setTextColor(U.INK); as.setTextSize(14); as.setEnabled(hasFile);
        as.setChecked(hasFile && Warm.prefs(this).getBoolean("backupAuto", false));
        as.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { Warm.prefs(MainActivity.this).edit().putBoolean("backupAuto", on).apply(); if (on) Backup.auto(MainActivity.this, db); } });
        LinearLayout.LayoutParams asp = new LinearLayout.LayoutParams(-1, -2); asp.topMargin = dp(12);
        bk.addView(as, asp);
        in.addView(card(U.s(R.string.s195), null, bk));
        LinearLayout xb = new LinearLayout(this);
        xb.setOrientation(LinearLayout.VERTICAL);
        TextView xn = new TextView(this);
        xn.setText(U.s(R.string.s196));
        xn.setTextColor(U.MUTED); xn.setTextSize(13); xn.setGravity(Gravity.START); xn.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START); xn.setLineSpacing(0, 1.2f);
        xb.addView(xn);
        LinearLayout.LayoutParams x1 = new LinearLayout.LayoutParams(-1, dp(44)); x1.topMargin = dp(12);
        xb.addView(bkBtn(U.s(R.string.s026), new Runnable() { public void run() { ExportHelper.pickFolder(MainActivity.this, ExportHelper.REQ_NOTED); } }), x1);
        LinearLayout.LayoutParams x2 = new LinearLayout.LayoutParams(-1, dp(44)); x2.topMargin = dp(10);
        xb.addView(bkBtn(U.s(R.string.s027), new Runnable() { public void run() { ExportHelper.pickFolder(MainActivity.this, ExportHelper.REQ_ALL); } }), x2);
        in.addView(card(U.s(R.string.s197), null, xb));
        TextView about = new TextView(this);
        about.setText(U.f(R.string.about_text, U.ver(this)));
        about.setTextColor(U.MUTED); about.setTextSize(13); about.setGravity(Gravity.START); about.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        about.setLineSpacing(0, 1.2f);
        in.addView(card(U.s(R.string.s199), null, about));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, dp(44)); tp.topMargin = dp(4);
        in.addView(bkBtn(U.s(R.string.intro_replay), new Runnable() { public void run() { startActivity(new Intent(MainActivity.this, IntroActivity.class)); } }), tp);
        return U.center(this, col);
    }

    private View bkBtn(String t, final Runnable r) {
        TextView b = new TextView(this);
        b.setText(t); b.setTextSize(13); b.setTypeface(Typeface.DEFAULT_BOLD); b.setTextColor(U.ON_PRIMARY); b.setGravity(Gravity.CENTER);
        b.setBackground(U.round(U.PRIMARY, 40, this));
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { r.run(); } });
        return b;
    }

    private View card(String title, String sub, View inner) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(U.round(U.CARD == U.PAPER ? 0xFFF1E9DA : 0xFF262321, 22, this));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        if (title != null) {
            TextView t = new TextView(this);
            t.setText(title); t.setTextSize(15); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.INK); t.setGravity(Gravity.START); t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
            tp.bottomMargin = dp(10);
            c.addView(t, tp);
        }
        c.addView(inner, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    // ---------- Book grid with selection ----------
    private int favCols() {
        float wdp = getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;
        if (rail()) wdp -= 92;
        return wdp < 600 ? 2 : Math.max(3, (int) (wdp / 200f));   // phones: 2 big columns; wider screens adapt
    }
    private View bookGrid(final List<Db.Book> data, String emptyMsg) { return bookGrid(data, emptyMsg, cols()); }
    private View bookGrid(final List<Db.Book> data, String emptyMsg, int ncols0) {
        FrameLayout f = new FrameLayout(this);
        final GridView grid = new GridView(this);
        final int ncols = ncols0;
        grid.setNumColumns(ncols);
        int sp = dp(ncols <= 2 ? 8 : 12);
        grid.setHorizontalSpacing(sp); grid.setVerticalSpacing(sp);
        grid.setPadding(sp, sp / 2, sp, botPad(130));
        grid.setClipToPadding(false); grid.setClipChildren(false);
        grid.setSelector(android.R.color.transparent);
        grid.setVerticalScrollBarEnabled(false);
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return data.size(); }
            @Override public Object getItem(int i) { return data.get(i); }
            @Override public long getItemId(int i) { return data.get(i).id; }
            @Override public View getView(int pos, View cv, ViewGroup parent) { return card(data.get(pos), data, ncols); }
        });
        f.addView(grid, new FrameLayout.LayoutParams(-1, -1));
        selRefresh.add(new Runnable() { public void run() { ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged(); } });
        if (data.isEmpty()) {
            TextView e = new TextView(this);
            e.setText(emptyMsg); e.setTextColor(U.MUTED); e.setTextSize(16); e.setGravity(Gravity.CENTER);
            e.setPadding(dp(40), 0, dp(40), dp(80));
            f.addView(e, new FrameLayout.LayoutParams(-1, -1));
        }
        return f;
    }

    private View card(final Db.Book b, final List<Db.Book> data) { return card(b, data, cols()); }
    private View card(final Db.Book b, final List<Db.Book> data, int n) {
        int sp = dp(n <= 2 ? 8 : 12);
        int cw = ((getResources().getDisplayMetrics().widthPixels - (rail() ? dp(92) : 0)) - sp * (n + 1)) / n;
        final boolean selected = sel.contains(b.id);
        final boolean selecting = !sel.isEmpty();
        final boolean hide = Warm.prefs(this).getBoolean("hideTitle", false);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = U.round(U.CARD, 22, this);
        if (selected) bg.setStroke(dp(3), U.PRIMARY);
        if (hide) card.setBackground(null); else card.setBackground(bg);
        card.setClipChildren(false);
        FrameLayout cf = new FrameLayout(this);
        if (hide) { cf.setBackgroundColor(U.PLACEHOLDER); cf.setElevation(dp(5)); }
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(U.PLACEHOLDER);
        Bitmap bm = cover(b.cover);
        if (bm != null) iv.setImageBitmap(bm);
        cf.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        U.clipRound(cf, 22);
        if (selected) {
            View dim = new View(this); dim.setBackgroundColor(0x55000000);
            cf.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        }
        if (hide) {
            if (selecting) {
                ImageView ck = U.icon(this, selected ? R.drawable.ic_check : R.drawable.ic_add, selected ? U.ON_PRIMARY : 0x00000000, 30, 5, selected ? U.PRIMARY : 0x66000000);
                FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP | Gravity.START);
                ml.setMargins(dp(8), dp(8), dp(8), 0);
                cf.addView(ck, ml);
            }
        } else if (!selecting) {
            ImageView more = U.icon(this, R.drawable.ic_more, Color.WHITE, 26, 4, 0x99000000);
            FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP | Gravity.END);
            ml.setMargins(dp(6), dp(6), dp(6), 0);
            cf.addView(more, ml);
            more.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { bookMenu(b); } });
        } else {
            ImageView ck = U.icon(this, selected ? R.drawable.ic_check : R.drawable.ic_add, selected ? U.ON_PRIMARY : 0x00000000, 30, 5, selected ? U.PRIMARY : 0x66000000);
            FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP | Gravity.START);
            ml.setMargins(dp(8), dp(8), dp(8), 0);
            cf.addView(ck, ml);
        }
        if (b.fav) {
            ImageView st = U.icon(this, R.drawable.ic_star, U.GOLD, 30, 5, 0x99000000);
            FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.BOTTOM | Gravity.END);
            sl.setMargins(dp(8), 0, dp(8), dp(8));
            cf.addView(st, sl);
        }
        if (hide) card.setPadding(dp(5), dp(3), dp(5), 0);
        card.addView(cf, new LinearLayout.LayoutParams(-1, (cw - (hide ? dp(10) : 0)) * 4 / 3));
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        int p = dp(12);
        info.setPadding(p, p - dp(2), p, p);
        TextView t = new TextView(this);
        t.setText(U.disp(b.name)); t.setTextSize(14); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(U.INK);
        t.setMaxLines(2); t.setEllipsize(TextUtils.TruncateAt.END); t.setMinLines(2);
        t.setGravity(Gravity.START); t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START); t.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        if (!hide) info.addView(t);
        ProgressBar pb = bar(b, 4);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, dp(4));
        pl.topMargin = dp(8);
        pb.setLayoutParams(pl);
        info.addView(pb);
        TextView s = new TextView(this);
        s.setText(progressText(b)); s.setTextSize(12); s.setTextColor(U.MUTED); s.setGravity(Gravity.START); s.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        s.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
        sl.topMargin = dp(6);
        info.addView(s, sl);
        if (!hide) card.addView(info, new LinearLayout.LayoutParams(-1, -2));
        else {
            LinearLayout fr = new LinearLayout(this);
            fr.setGravity(Gravity.CENTER_VERTICAL);
            fr.setPaddingRelative(dp(0), dp(8), dp(2), dp(4));
            TextView bd = new TextView(this);
            bd.setTextSize(12); bd.setTypeface(Typeface.DEFAULT_BOLD);
            bd.setTextDirection(View.TEXT_DIRECTION_LTR);
            if (b.lastOpened == 0) {
                bd.setText(U.s(R.string.s200)); bd.setTextColor(U.ON_PRIMARY);
                bd.setPadding(dp(10), dp(3), dp(10), dp(3));
                bd.setBackground(U.round(U.PRIMARY, 60, this));
            } else { bd.setText(pct(b) + "%"); bd.setTextColor(U.MUTED); bd.setTextSize(13); }
            fr.addView(bd, new LinearLayout.LayoutParams(-2, -2));
            View gap = new View(this);
            fr.addView(gap, new LinearLayout.LayoutParams(0, 1, 1));
            if (!selecting) {
                ImageView mo = U.icon(this, R.drawable.ic_more, U.MUTED, 30, 4, 0);
                mo.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { bookMenu(b); } });
                fr.addView(mo, new LinearLayout.LayoutParams(dp(30), dp(30)));
            }
            card.addView(fr, new LinearLayout.LayoutParams(-1, -2));
        }
        card.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (!sel.isEmpty()) { toggle(b.id); } else openBook(b.id); } });
        card.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { toggle(b.id); return true; } });
        return card;
    }

    private void toggle(long id) { if (!sel.remove(id)) sel.add(id); selChanged(); }

    // ---------- dialogs ----------
    private AlertDialog.Builder dlg() { return new AlertDialog.Builder(this, U.dialogTheme()); }
    private void show(AlertDialog.Builder b) { AlertDialog d = b.create(); d.show(); U.rtlDialog(d); }

    private void newShelfFor(final List<Long> move) {
        shelfDialog(U.s(R.string.s065), "", true, 0, new ShelfCb() { public void done(String n, int icon) {
            if (n.isEmpty()) return;
            long id = db.addShelf(n, icon);
            if (move != null) for (long m : move) db.setShelf(m, id);
            sel.clear();
            render();
        } });
    }

    private void shelfMenu(final long id) {
        final String nm = shelfName(id);
        show(dlg().setTitle(nm).setItems(new String[]{U.s(R.string.s201), U.s(R.string.s202), U.s(R.string.s203)}, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                if (which == 0) {
                    final EditText et = new EditText(MainActivity.this);
                    et.setText(nm); et.setSingleLine(true); et.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
                    show(dlg().setTitle(U.s(R.string.s201)).setView(padEdit(et))
                            .setPositiveButton(U.s(R.string.s165), new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d2, int w) {
                                String n = et.getText().toString().trim();
                                if (!n.isEmpty()) { db.renameShelf(id, n); render(); }
                            } }).setNegativeButton(U.s(R.string.s012), null));
                } else if (which == 1) {
                    int cur = 0;
                    for (Db.Shelf x : db.shelves()) if (x.id == id) cur = x.icon;
                    shelfDialog(U.s(R.string.s204), null, false, cur, new ShelfCb() { public void done(String n, int icon) { db.setShelfIcon(id, icon); render(); } });
                } else {
                    show(dlg().setTitle(U.s(R.string.s205)).setMessage(U.s(R.string.s206))
                            .setPositiveButton(U.s(R.string.s207), new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d2, int w) {
                                db.deleteShelf(id); if (shelfView == id) shelfView = NONE; render();
                            } }).setNegativeButton(U.s(R.string.s012), null));
                }
            } }));
    }

    private void bookMenu(final Db.Book b) {
        show(dlg().setTitle(U.disp(b.name)).setItems(new String[]{U.s(R.string.s208), b.fav ? U.s(R.string.s209) : U.s(R.string.s210), U.s(R.string.s211), U.s(R.string.s212), U.s(R.string.s213), U.s(R.string.s214)}, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                if (which == 0) { sel.add(b.id); render(); }
                else if (which == 1) { db.setFav(b.id, !b.fav); render(); }
                else if (which == 2) { sel.clear(); sel.add(b.id); selMove(); }
                else if (which == 3) {
                    final EditText et = new EditText(MainActivity.this);
                    et.setText(b.name); et.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
                    show(dlg().setTitle(U.s(R.string.s215)).setView(padEdit(et))
                            .setPositiveButton(U.s(R.string.s165), new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d2, int w) {
                                String n = et.getText().toString().trim();
                                if (!n.isEmpty()) { db.rename(b.id, n); render(); }
                            } }).setNegativeButton(U.s(R.string.s012), null));
                } else if (which == 4) { db.setProgress(b.id, 0); render(); }
                else {
                    show(dlg().setTitle(U.s(R.string.s216)).setMessage(U.s(R.string.s217))
                            .setPositiveButton(U.s(R.string.s056), new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d2, int w) {
                                removeBook(b); render();
                            } }).setNegativeButton(U.s(R.string.s012), null));
                }
            } }));
    }

    // ---------- import ----------
    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(i, REQ_PICK); }
        catch (Exception e) { Toast.makeText(this, U.s(R.string.s218), Toast.LENGTH_LONG).show(); }
    }

    private void pickFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(i, REQ_TREE); }
        catch (Exception e) { Toast.makeText(this, U.s(R.string.s021), Toast.LENGTH_LONG).show(); }
    }

    private void collectPdfs(Uri tree, String docId, List<Uri> out, int depth) {
        if (depth > 12) return;
        Uri children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        List<String[]> dirs = new ArrayList<>();
        try (Cursor c = getContentResolver().query(children, new String[]{
                android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
                android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            while (c != null && c.moveToNext()) {
                String id = c.getString(0), mime = c.getString(1), name = c.getString(2);
                if (android.provider.DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) dirs.add(new String[]{id});
                else if ("application/pdf".equals(mime) || (name != null && name.toLowerCase().endsWith(".pdf")))
                    out.add(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id));
            }
        } catch (Exception e) { }
        for (String[] d : dirs) collectPdfs(tree, d[0], out, depth + 1);
    }

    private void importFolder(final Uri tree) {
        try { getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception e) { }
        final long shelf = shelfView > 0 ? shelfView : 0;
        Toast.makeText(this, U.s(R.string.s219), Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() { @Override public void run() {
            List<Uri> uris = new ArrayList<>();
            collectPdfs(tree, android.provider.DocumentsContract.getTreeDocumentId(tree), uris, 0);
            final int total = uris.size();
            int ok = 0, fresh = 0;
            for (int i = 0; i < uris.size(); i++) {
                Uri u = uris.get(i);
                boolean had = db.findByUri(u.toString()) > 0;
                if (importUri(u, shelf, true, true) > 0) { ok++; if (!had) fresh++; }
                if (i % 5 == 4) runOnUiThread(new Runnable() { @Override public void run() { render(); } });
            }
            final int nf = fresh;
            runOnUiThread(new Runnable() { @Override public void run() {
                render();
                Toast.makeText(MainActivity.this, total == 0 ? U.s(R.string.s220) : U.f(R.string.added_from, nf, total), Toast.LENGTH_LONG).show();
            } });
        } }).start();
    }

    @Override protected void onStop() { super.onStop(); Backup.auto(this, db); }

    /** checkbox dialog over Backup.PARTS(); only the bits in avail are shown */
    private void pickParts(String title, String ok, int initial, final int avail, final IntPick cb) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(4), dp(22), 0);
        final android.widget.CheckBox[] cbs = new android.widget.CheckBox[Backup.PARTS().length];
        for (int i = 0; i < cbs.length; i++) {
            if ((avail & (1 << i)) == 0) continue;
            android.widget.CheckBox c = new android.widget.CheckBox(this);
            c.setText(Backup.PARTS()[i]); c.setTextSize(15); c.setTextColor(U.INK);
            c.setChecked((initial & (1 << i)) != 0);
            c.setButtonTintList(android.content.res.ColorStateList.valueOf(U.PRIMARY));
            c.setPadding(dp(8), dp(6), dp(8), dp(6));
            cbs[i] = c;
            box.addView(c, new LinearLayout.LayoutParams(-1, -2));
        }
        show(dlg().setTitle(title).setView(box).setNegativeButton(U.s(R.string.s012), null)
            .setPositiveButton(ok, new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) {
                int m = 0; for (int i = 0; i < cbs.length; i++) if (cbs[i] != null && cbs[i].isChecked()) m |= 1 << i;
                if (m == 0) { Toast.makeText(MainActivity.this, U.s(R.string.s223), Toast.LENGTH_SHORT).show(); return; }
                cb.on(m); } }));
    }
    interface IntPick { void on(int mask); }

    private void backupExport() {
        pickParts(U.s(R.string.s224), U.s(R.string.s225), Backup.mask(this), Backup.ALL, new IntPick() { public void on(int m) {
            Warm.prefs(MainActivity.this).edit().putInt("backupMask", m).apply();
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "qari-reading-data.json");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try { startActivityForResult(i, REQ_EXPORT); } catch (Exception e) { Toast.makeText(MainActivity.this, U.s(R.string.s226), Toast.LENGTH_LONG).show(); }
        } });
    }
    private void backupImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("*/*");
        try { startActivityForResult(i, REQ_IMPORT); } catch (Exception e) { Toast.makeText(this, U.s(R.string.s218), Toast.LENGTH_LONG).show(); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (ExportHelper.onFolderResult(this, req, res, data)) return;
        if (req == REQ_EXPORT && res == RESULT_OK && data != null && data.getData() != null) {
            Uri u = data.getData();
            try {
                try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); Warm.prefs(this).edit().putString("backupUri", u.toString()).apply(); }
                catch (Exception e) { Warm.prefs(this).edit().remove("backupUri").putBoolean("backupAuto", false).apply(); }
                Backup.write(this, db, u);
                Toast.makeText(this, U.s(R.string.s227), Toast.LENGTH_LONG).show();
            } catch (Exception e) { Toast.makeText(this, U.s(R.string.s015), Toast.LENGTH_LONG).show(); }
            render(); return;
        }
        if (req == REQ_IMPORT && res == RESULT_OK && data != null && data.getData() != null) {
            try {
                final org.json.JSONObject root = Backup.read(this, data.getData());
                final int avail = Backup.available(root);
                if (avail == 0) { show(dlg().setTitle(U.s(R.string.s228)).setMessage(U.s(R.string.s229)).setPositiveButton(U.s(R.string.s020), null)); return; }
                pickParts(U.s(R.string.s230), U.s(R.string.s231), avail, avail, new IntPick() { public void on(int m) {
                    try {
                        int[] r = Backup.restore(MainActivity.this, db, root, m);
                        boolean st = (m & 16) != 0;
                        render();
                        String msg = (r[0] > 0 ? U.f(R.string.imp_applied, r[0]) : "") + (r[1] > 0 ? U.f(R.string.imp_missing, r[1]) : "");
                        if (msg.isEmpty()) msg = U.s(R.string.s235);
                        final boolean re = st;
                        show(dlg().setTitle(U.s(R.string.s236)).setMessage(msg).setPositiveButton(U.s(R.string.s020), new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) { if (re) recreate(); } }));
                    } catch (Exception e) { show(dlg().setTitle(U.s(R.string.s237)).setMessage(U.s(R.string.s238)).setPositiveButton(U.s(R.string.s020), null)); }
                } });
            } catch (Exception e) { show(dlg().setTitle(U.s(R.string.s237)).setMessage(U.s(R.string.s239)).setPositiveButton(U.s(R.string.s020), null)); }
            return;
        }
        if (req == REQ_TREE && res == RESULT_OK && data != null && data.getData() != null) { importFolder(data.getData()); return; }
        if (req != REQ_PICK || res != RESULT_OK || data == null) return;
        final List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        final long shelf = shelfView > 0 ? shelfView : 0;
        Toast.makeText(this, U.s(R.string.s240), Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() { @Override public void run() {
            int ok = 0;
            for (Uri u : uris) if (importUri(u, shelf, true, false) > 0) ok++;
            final int n = ok;
            runOnUiThread(new Runnable() { @Override public void run() {
                render();
                Toast.makeText(MainActivity.this, n == 0 ? U.s(R.string.s241) : U.f(R.string.added_n_of, n, uris.size()), Toast.LENGTH_SHORT).show();
            } });
        } }).start();
    }

    /** Opens or imports PDFs that arrive from "open with" (VIEW) or the share sheet (SEND / SEND_MULTIPLE). */
    private void handleIntent(final Intent i) {
        if (i == null) return;
        String act = i.getAction();
        final ArrayList<Uri> uris = new ArrayList<>();
        final ArrayList<Uri> alts = new ArrayList<>();
        if (Intent.ACTION_VIEW.equals(act)) {
            if (i.getData() != null) uris.add(i.getData());
        } else if (Intent.ACTION_SEND.equals(act) || Intent.ACTION_SEND_MULTIPLE.equals(act)) {
            try {
                if (Intent.ACTION_SEND.equals(act)) {
                    Object o = i.getExtras() != null ? i.getExtras().get(Intent.EXTRA_STREAM) : null;
                    if (o instanceof Uri) uris.add((Uri) o);
                } else {
                    ArrayList<Uri> l = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                    if (l != null) uris.addAll(l);
                }
            } catch (Throwable t) { }
            try {
                android.content.ClipData cd = i.getClipData();
                if (cd != null) for (int k = 0; k < cd.getItemCount(); k++) { Uri u = cd.getItemAt(k).getUri(); if (u != null) { if (uris.isEmpty()) uris.add(u); else if (!uris.contains(u)) alts.add(u); } }
            } catch (Throwable t) { }
            try {
                CharSequence tx = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
                if (tx != null && uris.isEmpty()) { String t = tx.toString().trim(); if (t.startsWith("content://") || t.startsWith("file://")) uris.add(Uri.parse(t)); }
            } catch (Throwable t) { }
            if (i.getData() != null && !uris.contains(i.getData())) alts.add(i.getData());
        } else return;
        i.setAction(Intent.ACTION_MAIN);
        if (uris.isEmpty()) { Toast.makeText(this, U.s(R.string.s242), Toast.LENGTH_LONG).show(); return; }
        final boolean single = uris.size() == 1;
        new Thread(new Runnable() { @Override public void run() {
            final ArrayList<Long> ids = new ArrayList<>();
            int bad = 0;
            for (Uri u : uris) {
                long id = importShared(u);
                if (id <= 0 && single) for (Uri alt : alts) { id = importShared(alt); if (id > 0) break; }
                if (id > 0) ids.add(id); else bad++;
            }
            final int failed = bad;
            runOnUiThread(new Runnable() { @Override public void run() {
                if (isFinishing()) return;
                if (ids.isEmpty()) { Toast.makeText(MainActivity.this, U.s(R.string.s243) + (lastErr.isEmpty() ? "" : " (" + lastErr + ")"), Toast.LENGTH_LONG).show(); return; }
                if (single) { openBook(ids.get(0)); return; }
                tab = 0; searching = false; render();
                Toast.makeText(MainActivity.this, U.f(R.string.added_lib, ids.size()) + (failed > 0 ? U.f(R.string.and_failed, failed) : ""), Toast.LENGTH_LONG).show();
            } });
        } }).start();
    }

    private volatile String lastErr = "";

    /**
     * Shared / "open with" files: the sender's access is temporary, so first copy the bytes into
     * private app storage while that access is still valid, then import the private copy.
     */
    private long importShared(Uri u) {
        lastErr = "";
        File f = null;
        String stg = "a";
        try {
            if (u == null) { lastErr = U.s(R.string.s247); return -1; }
            long ex = db.findByUri(u.toString());
            if (ex > 0) return ex;
            stg = "b";
            File dir = new File(getFilesDir(), "books"); dir.mkdirs();
            f = File.createTempFile("bk_", ".pdf", dir);
            stg = "c";
            long total = -1;
            StringBuilder why = new StringBuilder();
            android.content.ContentResolver cr = getContentResolver();
            String sch = u.getScheme();
            for (int m = 0; m < 4 && total < 0; m++) {
                InputStream in = null; ParcelFileDescriptor pfd = null; android.content.res.AssetFileDescriptor afd = null;
                try {
                    if (m == 0) in = cr.openInputStream(u);
                    else if (m == 1) { pfd = cr.openFileDescriptor(u, "r"); if (pfd != null) in = new java.io.FileInputStream(pfd.getFileDescriptor()); }
                    else if (m == 2) { afd = cr.openAssetFileDescriptor(u, "r"); if (afd != null) in = afd.createInputStream(); }
                    else if ("file".equals(sch) && u.getPath() != null) in = new java.io.FileInputStream(new File(u.getPath()));
                    if (in == null) continue;
                    long n = 0;
                    try (OutputStream out = new FileOutputStream(f)) {
                        byte[] buf = new byte[65536]; int r;
                        while ((r = in.read(buf)) != -1) { out.write(buf, 0, r); n += r; }
                    }
                    total = n;
                } catch (Throwable t) {
                    if (why.length() < 160) why.append(m).append(':').append(t.getClass().getSimpleName()).append(' ');
                } finally {
                    try { if (in != null) in.close(); } catch (Throwable t) { }
                    try { if (afd != null) afd.close(); } catch (Throwable t) { }
                    try { if (pfd != null) pfd.close(); } catch (Throwable t) { }
                }
            }
            if (total < 0) {
                lastErr = (sch == null ? "?" : sch) + " " + (u.getAuthority() == null ? "" : u.getAuthority()) + " " + why.toString().trim();
                f.delete(); f = null;
                return -1;
            }
            stg = "d";
            if (total < 8) { lastErr = U.s(R.string.s248); f.delete(); return -1; }
            String name = displayName(u);
            stg = "e";
            Uri fu = Uri.fromFile(f);
            ParcelFileDescriptor p2 = null; PdfRenderer r = null;
            long id = -1;
            try {
                p2 = ReaderActivity.open(this, fu.toString());
                r = new PdfRenderer(p2);
                int pages = r.getPageCount();
                if (pages <= 0) { lastErr = U.s(R.string.s249); f.delete(); return -1; }
                id = db.addBook(fu.toString(), name, pages, 0);
                db.setFname(id, name);
                try {
                    PdfRenderer.Page pg = r.openPage(0);
                    try {
                        int w = 360, h = Math.max(1, Math.round(w * (pg.getHeight() / (float) Math.max(1, pg.getWidth()))));
                        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                        bm.eraseColor(Color.WHITE);
                        pg.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        File cd = new File(getFilesDir(), "covers"); cd.mkdirs();
                        File cf = new File(cd, id + ".jpg");
                        try (FileOutputStream fo = new FileOutputStream(cf)) { bm.compress(Bitmap.CompressFormat.JPEG, 82, fo); }
                        db.setCover(id, cf.getAbsolutePath());
                    } finally { pg.close(); }
                } catch (Throwable t) { }
            } catch (SecurityException t) { lastErr = U.s(R.string.s250); f.delete(); return -1;
            } catch (Throwable t) { lastErr = U.s(R.string.s251); f.delete(); return -1;
            } finally {
                try { if (r != null) r.close(); } catch (Throwable t) { }
                try { if (p2 != null) p2.close(); } catch (Throwable t) { }
            }
            return id;
        } catch (Throwable e) {
            String em = e.getMessage() == null ? "" : e.getMessage().replaceAll("\\s+", " "); if (em.length() > 50) em = em.substring(0, 50);
            lastErr = U.s(R.string.s252) + stg + " " + e.getClass().getSimpleName() + " " + em;
        }
        if (f != null) f.delete();
        return -1;
    }

    private void openBook(long id) {
        Intent i = new Intent(this, ReaderActivity.class);
        i.putExtra("id", id);
        startActivity(i);
        overridePendingTransition(R.anim.enter, R.anim.hold);
    }

    private String displayName(Uri u) {
        String n = null;
        if ("content".equals(u.getScheme())) {
            try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) n = c.getString(0);
            } catch (Exception e) { }
        }
        if (n == null) n = u.getLastPathSegment();
        if (n == null) n = U.s(R.string.s022);
        if (n.toLowerCase().endsWith(".pdf")) n = n.substring(0, n.length() - 4);
        return n;
    }

    private long importUri(Uri u, long shelf, boolean persistable, boolean viaTree) {
        File copied = null;
        try {
            long ex = db.findByUri(u.toString());
            if (ex > 0) return ex;
            String name = displayName(u);
            boolean keep = viaTree;
            if (!viaTree && "content".equals(u.getScheme())) {
                try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); keep = true; }
                catch (Exception e) { keep = false; }
            }
            if (!keep && !"file".equals(u.getScheme())) {
                File dir = new File(getFilesDir(), "books"); dir.mkdirs();
                File f = File.createTempFile("bk_", ".pdf", dir);
                copied = f;
                try (InputStream in = getContentResolver().openInputStream(u); OutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[65536]; int r;
                    while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                }
                u = Uri.fromFile(f); copied = f;
                long ex2 = db.findByUri(u.toString());
                if (ex2 > 0) return ex2;
            }
            ParcelFileDescriptor pfd = null;
            PdfRenderer r = null;
            try {
                pfd = ReaderActivity.open(this, u.toString());
                r = new PdfRenderer(pfd);
            } catch (Throwable t) {
                // unreadable or password-protected: do not keep the private copy we just made
                try { if (r != null) r.close(); } catch (Throwable t2) { }
                try { if (pfd != null) pfd.close(); } catch (Throwable t2) { }
                if (copied != null) copied.delete();
                return -1;
            }
            long id = -1;
            try {
                int pages = r.getPageCount();
                if (pages <= 0) { if (copied != null) copied.delete(); return -1; }
                id = db.addBook(u.toString(), name, pages, shelf);
                db.setFname(id, name);
                PdfRenderer.Page pg = r.openPage(0);
                Bitmap bm;
                try {
                    int w = 360, h = Math.max(1, Math.round(w * (pg.getHeight() / (float) Math.max(1, pg.getWidth()))));
                    bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    bm.eraseColor(Color.WHITE);
                    pg.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                } finally { pg.close(); }
                File cd = new File(getFilesDir(), "covers"); cd.mkdirs();
                File cf = new File(cd, id + ".jpg");
                try (FileOutputStream fo = new FileOutputStream(cf)) { bm.compress(Bitmap.CompressFormat.JPEG, 82, fo); }
                db.setCover(id, cf.getAbsolutePath());
            } catch (Throwable t) { }
            finally {
                try { r.close(); } catch (Throwable t) { }
                try { pfd.close(); } catch (Throwable t) { }
            }
            return id;
        } catch (Throwable t) { if (copied != null) copied.delete(); return -1; }
    }
}
