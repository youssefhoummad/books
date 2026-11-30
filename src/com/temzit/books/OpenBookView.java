package com.temzit.books;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Open book: dark cover with thickness, paper-stack edges, two facing pages, gutter shadow, drop shadow. */
final class OpenBookView extends View {
    private static final float W = 250f, H = 176f, PAD = 16f, EXTRA = 8f; // units: dp when the book is 250 dp wide
    private Bitmap left, right;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);

    OpenBookView(Context c) { super(c); setLayerType(LAYER_TYPE_SOFTWARE, null); }

    void setPages(Bitmap l, Bitmap r) { if (l != null) left = l; if (r != null) right = r; invalidate(); }

    private float scale(int widthPx) {
        float d = getResources().getDisplayMetrics().density;
        float bookPx = Math.min(widthPx - 2 * PAD * d, 270f * d);
        return bookPx / W; // px per unit
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        float s = scale(w);
        setMeasuredDimension(w, Math.round((H + 2 * PAD + EXTRA) * s));
    }

    private void layer(Canvas c, float s, float ox, float oy, float x0, float y0, float x1, float y1, float r, int color) {
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(color);
        c.drawRoundRect(new RectF(ox + x0 * s, oy + y0 * s, ox + x1 * s, oy + y1 * s), r * s, r * s, p);
    }

    /** inner = true for the side next to the spine (smaller margin). Page is fitted whole inside a paper margin. */
    private void drawPage(Canvas c, Bitmap bm, RectF dst, boolean leftPage, float s) {
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(bm == null ? 0xFFFFFFFF : (0xFF000000 | bm.getPixel(1, 1)));
        c.drawRect(dst, p);
        if (bm == null) return;
        float mOuter = 7f * s, mInner = 4f * s, mV = 6f * s;
        RectF in = new RectF(dst.left + (leftPage ? mOuter : mInner), dst.top + mV, dst.right - (leftPage ? mInner : mOuter), dst.bottom - mV);
        float r = Math.min(in.width() / bm.getWidth(), in.height() / bm.getHeight());
        float w = bm.getWidth() * r, h = bm.getHeight() * r;
        RectF to = new RectF(in.centerX() - w / 2, in.centerY() - h / 2, in.centerX() + w / 2, in.centerY() + h / 2);
        c.drawBitmap(bm, null, to, p);
    }

    @Override protected void onDraw(Canvas c) {
        float s = scale(getWidth());
        float ox = (getWidth() - W * s) / 2f, oy = PAD * s;
        // cover with drop shadow
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(U.dark ? 0xFF8A6450 : 0xFF262628);
        p.setShadowLayer(14f * s, 0, 7f * s, 0x66000000);
        c.drawRoundRect(new RectF(ox, oy, ox + W * s, oy + H * s), 7f * s, 7f * s, p);
        p.clearShadowLayer();
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1f, 0.8f * s)); p.setColor(U.dark ? 0xFFA58570 : 0xFF3A3A3E);
        c.drawRoundRect(new RectF(ox + 0.5f * s, oy + 0.5f * s, ox + (W - 0.5f) * s, oy + (H - 0.5f) * s), 6.5f * s, 6.5f * s, p);
        // paper stack edges
        layer(c, s, ox, oy, 3.5f, 4f, W - 3.5f, H - 4.5f, 1.5f, 0xFFBEBEBC);
        layer(c, s, ox, oy, 4.3f, 4.4f, W - 4.3f, H - 5.5f, 1.5f, 0xFFD6D6D4);
        layer(c, s, ox, oy, 5.0f, 4.8f, W - 5.0f, H - 6.5f, 1.5f, 0xFFE9E9E7);
        // pages
        float px0 = ox + 5.8f * s, py0 = oy + 5.2f * s, px1 = ox + (W - 5.8f) * s, py1 = oy + (H - 7.5f) * s;
        float cx = (px0 + px1) / 2f;
        drawPage(c, left, new RectF(px0, py0, cx, py1), true, s);
        drawPage(c, right, new RectF(cx, py0, px1, py1), false, s);
        c.save();
        c.clipRect(px0, py0, px1, py1);
        // gutter shadow fading both ways
        float S = 34f * s;
        int n = 16; int[] cols = new int[n + 1]; float[] pos = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float t = i / (float) n, dist = Math.abs(t - 0.5f) * 2f * S;
            float a = 0.24f * (float) Math.exp(-Math.pow(dist / (S * 0.4f), 2));
            cols[i] = ((int) (a * 255) << 24); pos[i] = t;
        }
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(cx - S, 0, cx + S, 0, cols, pos, Shader.TileMode.CLAMP));
        c.drawRect(cx - S, py0, cx + S, py1, p);
        // outer edge shading
        float e = 10f * s;
        int[] ec = {0x1C000000, 0x10000000, 0x07000000, 0x02000000, 0x00000000}; float[] ep = {0f, .25f, .5f, .75f, 1f};
        p.setShader(new LinearGradient(px0, 0, px0 + e, 0, ec, ep, Shader.TileMode.CLAMP));
        c.drawRect(px0, py0, px0 + e, py1, p);
        p.setShader(new LinearGradient(px1, 0, px1 - e, 0, ec, ep, Shader.TileMode.CLAMP));
        c.drawRect(px1 - e, py0, px1, py1, p);
        p.setShader(null);
        // centre line
        p.setColor(0x4082807A);
        float lw = Math.max(1f, 0.9f * s);
        c.drawRect(cx - lw / 2f, py0, cx + lw / 2f, py1, p);
        c.restore();
    }
}
