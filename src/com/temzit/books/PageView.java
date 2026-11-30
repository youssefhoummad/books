package com.temzit.books;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.OverScroller;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/** Continuous page view: vertical or horizontal smooth scrolling, pinch zoom, background page cache. */
class PageView extends View {
    interface Host { void onTap(); void onPageChanged(int page); void onAnnotTap(Db.Annot a); void onNewArea(int page, float x0, float y0, float x1, float y1); }

    private static final long MAX_PIXELS = 9_000_000L;

    private final PdfRenderer renderer;
    private final ExecutorService exec;
    private final int count;
    private final float[] aspect;      // height / width per page
    private final boolean[] known;
    private float[] start;             // base start per visual slot (length count + 1)
    private float[] size;              // base main-axis size per slot
    private float baseTotal;
    private boolean horizontal, rtl;
    private float zoom = 1f, scrollX, scrollY;
    private int vw, vh;
    private final float gap;
    private int forcedPage = -1, curPage = -1, startPage;
    private boolean laidOut;
    private volatile int visFirst, visLast;
    private boolean scaling, dragging;
    private long lastScroll;
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Host host;
    private final HashMap<Integer, List<Db.Annot>> annots = new HashMap<>();
    private final Paint hlPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean drawing; private int dPage; private float dx0, dy0, dx1, dy1; private int drawColor = 0xFFFFD54F;
    private final RectF pr = new RectF();
    private int paper = Color.WHITE, gapColor = Color.GRAY;

    private final Paint pagePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint bgPaint = new Paint();
    private final RectF r = new RectF();
    private final OverScroller scroller;
    private final ScaleGestureDetector sg;
    private final GestureDetector gd;

    private static class Entry { Bitmap b; int w; Entry(Bitmap b, int w) { this.b = b; this.w = w; } }
    private final LruCache<Integer, Entry> cache;
    private final Set<Integer> inFlight = new HashSet<>();

    PageView(Context c, PdfRenderer renderer, ExecutorService exec, int count, int startPage) {
        super(c);
        this.renderer = renderer; this.exec = exec; this.count = count; this.startPage = startPage;
        aspect = new float[count]; known = new boolean[count];
        gap = U.dp(c, 10);
        long mem = Runtime.getRuntime().maxMemory() / 3;
        final int cap = (int) Math.min(mem, 140L * 1024 * 1024);
        cache = new LruCache<Integer, Entry>(cap) {
            @Override protected int sizeOf(Integer k, Entry e) { return e.b.getByteCount(); }
        };
        scroller = new OverScroller(c, new android.view.animation.DecelerateInterpolator(1.4f));
        sg = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector d) { scaling = true; scroller.forceFinished(true); forcedPage = -1; return true; }
            @Override public boolean onScale(ScaleGestureDetector d) {
                float nz = Math.max(1f, Math.min(4f, zoom * d.getScaleFactor()));
                zoomAbout(nz, d.getFocusX(), d.getFocusY());
                return true;
            }
            @Override public void onScaleEnd(ScaleGestureDetector d) { scaling = false; invalidate(); }
        });
        gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { scroller.forceFinished(true); return true; }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                forcedPage = -1;
                scrollX += dx; scrollY += dy; clamp(); lastScroll = System.currentTimeMillis(); invalidate(); return true;
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                forcedPage = -1;
                scroller.fling(Math.round(scrollX), Math.round(scrollY), Math.round(-vx), Math.round(-vy),
                        minX(), maxX(), minY(), maxY());
                postInvalidateOnAnimation(); return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                scroller.forceFinished(true); forcedPage = -1;
                zoomAbout(zoom < 1.4f ? 2.5f : 1f, e.getX(), e.getY()); return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                if (scaling || host == null) return;
                float[] f = locate(e.getX(), e.getY());
                if (f == null) return;
                drawing = true; dPage = (int) f[0]; dx0 = dx1 = f[1]; dy0 = dy1 = f[2];
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (host == null) return true;
                Db.Annot hit = hitAnnot(e.getX(), e.getY());
                if (hit != null) host.onAnnotTap(hit); else host.onTap();
                return true;
            }
        });
    }

    void setHost(Host h) { host = h; }
    void setDrawColor(int c) { drawColor = c; }
    void setAnnots(List<Db.Annot> l) {
        annots.clear();
        for (Db.Annot a : l) { List<Db.Annot> p = annots.get(a.page); if (p == null) { p = new ArrayList<>(); annots.put(a.page, p); } p.add(a); }
        invalidate();
    }

    private void slotRect(int v, RectF o) {
        if (horizontal) { o.left = start[v] * zoom - scrollX; o.top = -scrollY; o.right = o.left + size[v] * zoom; o.bottom = o.top + vh * zoom; }
        else { o.left = -scrollX; o.top = start[v] * zoom - scrollY; o.right = o.left + vw * zoom; o.bottom = o.top + size[v] * zoom; }
    }
    /** {page, fx, fy} for a view point, or null when it is not on a page */
    private float[] locate(float x, float y) {
        if (start == null || count == 0) return null;
        float base = (horizontal ? scrollX + x : scrollY + y) / zoom;
        int v = slotAt(Math.max(0, base));
        slotRect(v, pr);
        if (!pr.contains(x, y)) return null;
        return new float[]{pageOfSlot(v), (x - pr.left) / pr.width(), (y - pr.top) / pr.height()};
    }
    private float[] clampTo(int page, float x, float y) {
        slotRect(slotOfPage(page), pr);
        return new float[]{Math.max(0f, Math.min(1f, (x - pr.left) / pr.width())), Math.max(0f, Math.min(1f, (y - pr.top) / pr.height()))};
    }
    private Db.Annot hitAnnot(float x, float y) {
        float[] f = locate(x, y);
        if (f == null) return null;
        List<Db.Annot> l = annots.get((int) f[0]);
        if (l == null) return null;
        Db.Annot best = null; float bestA = 1e9f;
        for (Db.Annot a : l) {
            if (f[1] >= a.x0 && f[1] <= a.x1 && f[2] >= a.y0 && f[2] <= a.y1) {
                float area = (a.x1 - a.x0) * (a.y1 - a.y0);
                if (area < bestA) { bestA = area; best = a; }
            }
        }
        return best;
    }
    void setFilter(ColorFilter f) { pagePaint.setColorFilter(f); invalidate(); }
    void setPaper(int p) {
        paper = p;
        gapColor = Color.red(p) + Color.green(p) + Color.blue(p) > 384 ? U.lerp(p, Color.BLACK, 0.12f) : U.lerp(p, Color.WHITE, 0.10f);
        invalidate();
    }
    int pageCount() { return count; }
    int currentPage() { return forcedPage >= 0 ? forcedPage : Math.max(0, curPage); }

    void setMode(boolean horizontal, boolean rtl) {
        int page = currentPage();
        this.horizontal = horizontal; this.rtl = rtl;
        zoom = 1f; scroller.forceFinished(true);
        if (vw > 0) { layout(); scrollToPage(page, false); }
    }

    void loadSizes() { loadChunk(0); }

    private void loadChunk(final int from) {
        if (from >= count || exec.isShutdown()) return;
        try { exec.execute(new Runnable() { @Override public void run() {
            final int to = Math.min(count, from + 40);
            final float[] tmp = new float[to - from];
            for (int i = from; i < to; i++) {
                PdfRenderer.Page pg = null;
                try {
                    pg = renderer.openPage(i);
                    tmp[i - from] = pg.getHeight() / (float) Math.max(1, pg.getWidth());
                } catch (Throwable t) { tmp[i - from] = 1.414f; }
                finally { if (pg != null) try { pg.close(); } catch (Throwable t) { } }
            }
            post(new Runnable() { @Override public void run() {
                boolean changed = false;
                for (int i = from; i < to; i++) {
                    if (Math.abs(aspect[i] - tmp[i - from]) > 0.001f) changed = true;
                    aspect[i] = tmp[i - from]; known[i] = true;
                }
                if (from == 0) { for (int i = to; i < count; i++) aspect[i] = aspect[0]; }
                if (changed && vw > 0) relayoutKeepingAnchor();
                else if (vw > 0 && !laidOut) invalidate();
                loadChunk(to);
            } });
        } }); } catch (java.util.concurrent.RejectedExecutionException e) { }
    }

    private int pageOfSlot(int v) { return rtl && horizontal ? count - 1 - v : v; }
    private int slotOfPage(int p) { return rtl && horizontal ? count - 1 - p : p; }

    private void layout() {
        start = new float[count + 1]; size = new float[count];
        float pos = 0;
        for (int v = 0; v < count; v++) {
            float a = aspect[pageOfSlot(v)];
            if (a <= 0) a = 1.414f;
            size[v] = horizontal ? vh / a : vw * a;
            start[v] = pos;
            pos += size[v] + gap;
        }
        start[count] = pos;
        baseTotal = Math.max(0, pos - gap);
    }

    private int topSlot() {
        float p = (horizontal ? scrollX : scrollY) / zoom;
        return slotAt(p);
    }

    private int slotAt(float basePos) {
        int lo = 0, hi = count - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (start[mid] <= basePos) lo = mid; else hi = mid - 1;
        }
        return lo;
    }

    private void relayoutKeepingAnchor() {
        if (start == null) { layout(); return; }
        int v = topSlot();
        float off = ((horizontal ? scrollX : scrollY) / zoom) - start[v];
        layout();
        float main = (start[v] + off) * zoom;
        if (horizontal) scrollX = main; else scrollY = main;
        clamp(); invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        int page = laidOut ? currentPage() : startPage;
        vw = w; vh = h;
        if (w <= 0 || h <= 0) return;
        layout();
        scrollToPage(page, false);
        laidOut = true;
    }

    private float contentW() { return horizontal ? baseTotal * zoom : vw * zoom; }
    private float contentH() { return horizontal ? vh * zoom : baseTotal * zoom; }
    private int minX() { float w = contentW(); return Math.round(w > vw ? 0 : -(vw - w) / 2f); }
    private int maxX() { float w = contentW(); return Math.round(w > vw ? w - vw : -(vw - w) / 2f); }
    private int minY() { float h = contentH(); return Math.round(h > vh ? 0 : -(vh - h) / 2f); }
    private int maxY() { float h = contentH(); return Math.round(h > vh ? h - vh : -(vh - h) / 2f); }
    private void clamp() {
        scrollX = Math.max(minX(), Math.min(maxX(), scrollX));
        scrollY = Math.max(minY(), Math.min(maxY(), scrollY));
    }

    private void zoomAbout(float nz, float fx, float fy) {
        float f = nz / zoom;
        scrollX = (scrollX + fx) * f - fx;
        scrollY = (scrollY + fy) * f - fy;
        zoom = nz;
        clamp(); invalidate();
    }

    void scrollToPage(int page, boolean animate) {
        if (start == null || page < 0 || page >= count) return;
        int v = slotOfPage(page);
        float tx = scrollX, ty = scrollY;
        if (horizontal) tx = (start[v] + size[v] / 2f) * zoom - vw / 2f;
        else ty = start[v] * zoom;
        tx = Math.max(minX(), Math.min(maxX(), tx));
        ty = Math.max(minY(), Math.min(maxY(), ty));
        forcedPage = page;
        scroller.forceFinished(true);
        if (animate) {
            scroller.startScroll(Math.round(scrollX), Math.round(scrollY), Math.round(tx - scrollX), Math.round(ty - scrollY), 450);
            postInvalidateOnAnimation();
        } else { scrollX = tx; scrollY = ty; invalidate(); }
        if (page != curPage) { curPage = page; if (host != null) host.onPageChanged(page); }
    }

    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollX = scroller.getCurrX(); scrollY = scroller.getCurrY();
            clamp(); lastScroll = System.currentTimeMillis();
            postInvalidateOnAnimation();
        }
    }

    private boolean scrollable() { return (horizontal ? contentW() > vw : contentH() > vh); }

    private void dragTo(MotionEvent e) {
        float len = horizontal ? vw : vh, total = horizontal ? contentW() : contentH();
        float th = Math.max(U.dp(getContext(), 40), len * len / total);
        float pos = (horizontal ? e.getX() : e.getY()) - th / 2f;
        float frac = Math.max(0f, Math.min(1f, pos / Math.max(1f, len - th)));
        float s = frac * (total - len);
        forcedPage = -1; scroller.forceFinished(true);
        if (horizontal) scrollX = s; else scrollY = s;
        clamp(); lastScroll = System.currentTimeMillis(); invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int zone = U.dp(getContext(), 30);
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && scrollable() && e.getPointerCount() == 1) {
            boolean hit = horizontal ? e.getY() > vh - zone : e.getX() > vw - zone;
            if (hit && System.currentTimeMillis() - lastScroll < 1500) { dragging = true; getParent().requestDisallowInterceptTouchEvent(true); }
        }
        if (dragging) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) dragging = false;
            else dragTo(e);
            return true;
        }
        if (drawing) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_MOVE) { float[] f = clampTo(dPage, e.getX(), e.getY()); dx1 = f[0]; dy1 = f[1]; invalidate(); }
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                drawing = false;
                if (a == MotionEvent.ACTION_UP) {
                    float[] f = clampTo(dPage, e.getX(), e.getY()); dx1 = f[0]; dy1 = f[1];
                    float l = Math.min(dx0, dx1), t = Math.min(dy0, dy1), rr = Math.max(dx0, dx1), b = Math.max(dy0, dy1);
                    slotRect(slotOfPage(dPage), pr);
                    float minPx = U.dp(getContext(), 14);
                    if ((rr - l) * pr.width() >= minPx && (b - t) * pr.height() >= minPx && host != null) host.onNewArea(dPage, l, t, rr, b);
                }
                invalidate();
            }
            return true;
        }
        sg.onTouchEvent(e);
        if (!sg.isInProgress()) gd.onTouchEvent(e);
        return true;
    }

    private void updateCurrent() {
        if (forcedPage >= 0) return;
        int v;
        boolean atEnd = (horizontal ? scrollX >= maxX() - 1 : scrollY >= maxY() - 1) && baseTotal * zoom > (horizontal ? vw : vh);
        if (atEnd) v = count - 1;
        else {
            float probe = horizontal ? (scrollX + vw / 2f) : (scrollY + vh * 0.3f);
            v = slotAt(probe / zoom);
        }
        int page = pageOfSlot(v);
        if (page != curPage) { curPage = page; if (host != null) host.onPageChanged(page); }
    }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(gapColor);
        if (start == null || count == 0) return;
        float lo = (horizontal ? scrollX : scrollY) / zoom;
        float hi = lo + (horizontal ? vw : vh) / zoom;
        int first = slotAt(Math.max(0, lo));
        int last = slotAt(Math.max(0, hi));
        visFirst = first; visLast = last;
        for (int v = first; v <= last; v++) {
            int page = pageOfSlot(v);
            if (horizontal) { r.left = start[v] * zoom - scrollX; r.top = -scrollY; r.right = r.left + size[v] * zoom; r.bottom = r.top + vh * zoom; }
            else { r.left = -scrollX; r.top = start[v] * zoom - scrollY; r.right = r.left + vw * zoom; r.bottom = r.top + size[v] * zoom; }
            bgPaint.setColor(paper);
            c.drawRect(r, bgPaint);
            Entry e = cache.get(page);
            if (e != null) c.drawBitmap(e.b, null, r, pagePaint);
            List<Db.Annot> al = annots.get(page);
            if (al != null) for (Db.Annot an : al) drawAnnot(c, an);
            if (drawing && dPage == page) {
                float l = r.left + Math.min(dx0, dx1) * r.width(), t = r.top + Math.min(dy0, dy1) * r.height();
                float rr = r.left + Math.max(dx0, dx1) * r.width(), b = r.top + Math.max(dy0, dy1) * r.height();
                hlPaint.setStyle(Paint.Style.FILL); hlPaint.setColor((drawColor & 0xFFFFFF) | 0x70000000);
                c.drawRoundRect(l, t, rr, b, hlRad(b - t), hlRad(b - t), hlPaint);
                hlPaint.setStyle(Paint.Style.STROKE); hlPaint.setStrokeWidth(U.dp(getContext(), 2)); hlPaint.setColor(drawColor);
                c.drawRoundRect(l, t, rr, b, hlRad(b - t), hlRad(b - t), hlPaint);
                hlPaint.setStyle(Paint.Style.FILL);
            }
            if (!scaling) {
                int need = Math.round(r.width());
                float a = aspect[page] <= 0 ? 1.414f : aspect[page];
                int capW = (int) Math.sqrt(MAX_PIXELS / a);
                need = Math.min(need, capW);
                if (e == null || e.w < need * 0.85f) request(page, need);
            }
        }
        if (!scaling) {
            if (last + 1 < count) prefetch(last + 1);
            if (first - 1 >= 0) prefetch(first - 1);
            if (last + 2 < count) prefetch(last + 2);
        }
        updateCurrent();
        drawBar(c);
    }

    /** corner radius proportional to the rectangle height, kept modest */
    private float hlRad(float h) {
        float dp = U.dp(getContext(), 1);
        return Math.max(2 * dp, Math.min(h * 0.22f, 12 * dp));
    }

    private void drawAnnot(Canvas c, Db.Annot a) {
        float l = r.left + a.x0 * r.width(), t = r.top + a.y0 * r.height(), rr = r.left + a.x1 * r.width(), b = r.top + a.y1 * r.height();
        float rad = hlRad(b - t);
        hlPaint.setStyle(Paint.Style.FILL); hlPaint.setColor((a.color & 0xFFFFFF) | 0x70000000);
        c.drawRoundRect(l, t, rr, b, rad, rad, hlPaint);
        if (a.note != null && !a.note.isEmpty()) {
            float cr = U.dp(getContext(), 9), cx = Math.min(rr, r.right) - cr * 0.2f, cy = Math.max(t, r.top) + cr * 0.2f;
            hlPaint.setColor(Color.WHITE); c.drawCircle(cx, cy, cr, hlPaint);
            hlPaint.setColor(a.color | 0xFF000000); c.drawCircle(cx, cy, cr * 0.62f, hlPaint);
        }
    }

    private void drawBar(Canvas c) {
        if (!scrollable()) return;
        long age = System.currentTimeMillis() - lastScroll;
        float alpha = dragging ? 1f : Math.max(0f, Math.min(1f, 1f - (age - 900) / 300f));
        if (alpha <= 0f) return;
        float len = horizontal ? vw : vh, total = horizontal ? contentW() : contentH();
        float th = Math.max(U.dp(getContext(), 40), len * len / total);
        float pos = (horizontal ? scrollX : scrollY) / (total - len);
        float off = pos * (len - th);
        float w = U.dp(getContext(), dragging ? 6 : 4), m = U.dp(getContext(), 3);
        barPaint.setColor(Color.argb((int) (170 * alpha), 90, 70, 55));
        if (horizontal) r.set(off, vh - m - w, off + th, vh - m); else r.set(vw - m - w, off, vw - m, off + th);
        c.drawRoundRect(r, w / 2f, w / 2f, barPaint);
        if (alpha < 1f) postInvalidateOnAnimation();
    }

    private void prefetch(int v) {
        int page = pageOfSlot(v);
        if (cache.get(page) != null) return;
        float a = aspect[page] <= 0 ? 1.414f : aspect[page];
        int w = horizontal ? Math.round(vh * zoom / a) : Math.round(vw * zoom);
        w = Math.min(w, (int) Math.sqrt(MAX_PIXELS / a));
        request(page, w);
    }

    private void request(final int page, final int w) {
        synchronized (inFlight) { if (!inFlight.add(page)) return; }
        try { exec.execute(new Runnable() { @Override public void run() {
            try {
                int v = slotOfPage(page);
                if (v < visFirst - 3 || v > visLast + 3) return;
                Entry old = cache.get(page);
                if (old != null && old.w >= w * 0.85f) return;
                PdfRenderer.Page pg = renderer.openPage(page);
                try {
                    float a = pg.getHeight() / (float) Math.max(1, pg.getWidth());
                    int ww = Math.max(16, w), hh = Math.max(16, Math.round(ww * a));
                    if ((long) ww * hh > MAX_PIXELS) { float s = (float) Math.sqrt(MAX_PIXELS / (double) ((long) ww * hh)); ww = Math.round(ww * s); hh = Math.round(hh * s); }
                    Bitmap bm = Bitmap.createBitmap(ww, hh, Bitmap.Config.ARGB_8888);
                    bm.eraseColor(Color.WHITE);
                    pg.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    cache.put(page, new Entry(bm, ww));
                } finally { pg.close(); }   // a page left open would make every later openPage fail
                postInvalidateOnAnimation();
            } catch (Throwable t) {
            } finally { synchronized (inFlight) { inFlight.remove(page); } }
        } }); } catch (java.util.concurrent.RejectedExecutionException e) { synchronized (inFlight) { inFlight.remove(page); } }
    }
}
