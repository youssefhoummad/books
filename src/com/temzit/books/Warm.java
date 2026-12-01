package com.temzit.books;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;

/** Page background presets. Applied as a colour filter over the rendered page, so it works for text and scanned PDFs. */
class Warm {
    static String[] NAMES() { return new String[]{U.s(R.string.s309), U.s(R.string.s310), U.s(R.string.s311), U.s(R.string.s312), U.s(R.string.s313), U.s(R.string.s314), U.s(R.string.s315)}; }
    static final int[] COLORS = {0xFFFFFFFF, 0xFFF5EBD3, 0xFFFBF1DC, 0xFFF0D9A8, 0xFFE8C48A, 0xFFF2D6C6, 0xFF2A2018};
    static final int NIGHT = 6;
    static final int NIGHT_FG = 0xFFE6D3B3;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("reader", Context.MODE_PRIVATE); }
    static int idx(Context c) { return prefs(c).getInt("warm_idx", 1); }
    static int intensity(Context c) { return prefs(c).getInt("warm_int", 100); }
    static int mode(Context c) { return prefs(c).getInt("mode", 0); }
    static boolean flip(Context c) { return prefs(c).getBoolean("flip", false); }

    /** Colour a blank (white) page becomes. */
    static int paper(Context c) {
        int i = idx(c);
        if (i == 0) return Color.WHITE;
        if (i == NIGHT) return COLORS[NIGHT];
        return U.lerp(Color.WHITE, COLORS[i], intensity(c) / 100f);
    }

    static ColorMatrixColorFilter filter(Context c) {
        int i = idx(c);
        if (i == 0) return null;
        if (i == NIGHT) {
            int bg = COLORS[NIGHT], fg = NIGHT_FG;
            float[] m = new float[20];
            m[0] = (Color.red(bg) - Color.red(fg)) / 255f; m[4] = Color.red(fg);
            m[6] = (Color.green(bg) - Color.green(fg)) / 255f; m[9] = Color.green(fg);
            m[12] = (Color.blue(bg) - Color.blue(fg)) / 255f; m[14] = Color.blue(fg);
            m[18] = 1;
            return new ColorMatrixColorFilter(new ColorMatrix(m));
        }
        int p = paper(c);
        float[] m = new float[20];
        m[0] = Color.red(p) / 255f; m[6] = Color.green(p) / 255f; m[12] = Color.blue(p) / 255f; m[18] = 1;
        return new ColorMatrixColorFilter(new ColorMatrix(m));
    }
}
