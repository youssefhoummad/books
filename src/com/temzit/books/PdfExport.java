package com.temzit.books;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Writes a copy of a PDF that carries the reader's highlights (as real Highlight annotations with the note as contents)
 * and bookmarks (as outline entries). The original bytes are copied unchanged and the additions are appended as an
 * incremental update, so the original is never modified. No Android classes are used here (so it can be tested on a desktop).
 * Not supported by the incremental path (the caller falls back to {@link #imagePdf}): encrypted files, unusual filters
 * on the cross-reference data, and damaged files.
 */
final class PdfExport {
    static final class Hl { int page; float x0, y0, x1, y1; int color; String note = ""; }
    static final class Mk { int page; String name = ""; }
    static final class Unsupported extends Exception { Unsupported(String m) { super(m); } }
    interface Src { long size() throws IOException; int read(long pos, byte[] dst, int off, int len) throws IOException; }
    interface Progress { void on(long done, long total); boolean cancelled(); }
    static final class Cancelled extends Exception { Cancelled() { super("cancelled"); } }

    // ---------------------------------------------------------------- object model
    static final class Name { final String v; Name(String v) { this.v = v; } }
    static final class Ref {
        final int n, g;
        Ref(int n, int g) { this.n = n; this.g = g; }
        @Override public boolean equals(Object o) { return o instanceof Ref && ((Ref) o).n == n && ((Ref) o).g == g; }
        @Override public int hashCode() { return n * 31 + g; }
    }
    static final class Str { final byte[] b; Str(byte[] b) { this.b = b; } }
    static final class Kw { final String v; Kw(String v) { this.v = v; } }
    static final class Stm { final LinkedHashMap<String, Object> d; final long pos; Stm(LinkedHashMap<String, Object> d, long pos) { this.d = d; this.pos = pos; } }
    static final class ParseEx extends RuntimeException { ParseEx(String m) { super(m); } }

    @SuppressWarnings("unchecked") private static LinkedHashMap<String, Object> dict(Object o) { return o instanceof LinkedHashMap ? (LinkedHashMap<String, Object>) o : null; }
    @SuppressWarnings("unchecked") private static List<Object> arr(Object o) { return o instanceof List ? (List<Object>) o : null; }
    private static Name nm(String s) { return new Name(s); }
    private static double num(Object o) throws Unsupported {
        if (o instanceof Long) return (Long) o;
        if (o instanceof Double) return (Double) o;
        throw new Unsupported("number expected");
    }
    private static int intOf(Object o, int def) { return o instanceof Long ? (int) (long) (Long) o : o instanceof Double ? (int) (double) (Double) o : def; }

    // ---------------------------------------------------------------- lexer
    static final class Lx {
        final byte[] b; int p; final int end; boolean full;
        Lx(byte[] b, int p) { this.b = b; this.p = p; this.end = b.length; }
        void ws() {
            while (p < end) {
                int c = b[p] & 0xff;
                if (c == 0 || c == 9 || c == 10 || c == 12 || c == 13 || c == 32) p++;
                else if (c == '%') { while (p < end && b[p] != 10 && b[p] != 13) p++; }
                else break;
            }
        }
        static boolean delim(int c) {
            return c == -1 || c == 0 || c == 9 || c == 10 || c == 12 || c == 13 || c == 32 || c == '(' || c == ')' || c == '<' || c == '>' || c == '[' || c == ']' || c == '{' || c == '}' || c == '/' || c == '%';
        }
        int peek() { return p < end ? b[p] & 0xff : -1; }
        private static int hex(int c) { return c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1; }

        Object value() {
            ws();
            if (p >= end) throw new ParseEx("eof");
            int c = b[p] & 0xff;
            if (c == '<') {
                if (p + 1 < end && b[p + 1] == '<') { p += 2; return dictBody(); }
                p++;
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                int hi = -1;
                while (true) {
                    if (p >= end) throw new ParseEx("eof");
                    int ch = b[p++] & 0xff;
                    if (ch == '>') break;
                    int h = hex(ch);
                    if (h < 0) continue;
                    if (hi < 0) hi = h; else { o.write(hi * 16 + h); hi = -1; }
                }
                if (hi >= 0) o.write(hi * 16);
                return new Str(o.toByteArray());
            }
            if (c == '[') {
                p++;
                ArrayList<Object> l = new ArrayList<>();
                while (true) {
                    ws();
                    if (p >= end) throw new ParseEx("eof");
                    if (b[p] == ']') { p++; break; }
                    Object v = value();
                    if (v instanceof Kw && !"null".equals(((Kw) v).v)) throw new ParseEx("bad array");
                    l.add(v instanceof Kw ? null : v);
                }
                return l;
            }
            if (c == '(') {
                p++;
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                int depth = 1;
                while (true) {
                    if (p >= end) throw new ParseEx("eof");
                    int ch = b[p++] & 0xff;
                    if (ch == '\\') {
                        if (p >= end) throw new ParseEx("eof");
                        int e = b[p++] & 0xff;
                        if (e == 'n') o.write(10); else if (e == 'r') o.write(13); else if (e == 't') o.write(9); else if (e == 'b') o.write(8); else if (e == 'f') o.write(12);
                        else if (e >= '0' && e <= '7') {
                            int v = e - '0', k = 0;
                            while (k < 2 && p < end && b[p] >= '0' && b[p] <= '7') { v = v * 8 + (b[p++] - '0'); k++; }
                            o.write(v & 0xff);
                        } else if (e == 13) { if (p < end && b[p] == 10) p++; }
                        else if (e == 10) { }
                        else o.write(e);
                    } else if (ch == '(') { depth++; o.write(ch); }
                    else if (ch == ')') { if (--depth == 0) break; o.write(ch); }
                    else o.write(ch);
                }
                return new Str(o.toByteArray());
            }
            if (c == '/') {
                p++;
                StringBuilder sb = new StringBuilder();
                while (p < end && !delim(b[p] & 0xff)) {
                    int ch = b[p++] & 0xff;
                    if (ch == '#' && p + 1 < end && hex(b[p] & 0xff) >= 0 && hex(b[p + 1] & 0xff) >= 0) { ch = hex(b[p] & 0xff) * 16 + hex(b[p + 1] & 0xff); p += 2; }
                    sb.append((char) ch);
                }
                return new Name(sb.toString());
            }
            if (c == '>' || c == ']' || c == ')' || c == '{' || c == '}') throw new ParseEx("unexpected");
            int s = p;
            while (p < end && !delim(b[p] & 0xff)) p++;
            if (p >= end && s < end && !full) { /* token may continue past the window */ throw new ParseEx("eof"); }
            String t = new String(b, s, p - s, java.nio.charset.StandardCharsets.ISO_8859_1);
            if (t.isEmpty()) throw new ParseEx("empty");
            char f = t.charAt(0);
            if ((f >= '0' && f <= '9') || f == '+' || f == '-' || f == '.') {
                Object nv;
                try {
                    if (t.indexOf('.') >= 0) nv = Double.parseDouble(t);
                    else { try { nv = Long.parseLong(t.startsWith("+") ? t.substring(1) : t); } catch (NumberFormatException e) { nv = Double.parseDouble(t); } }
                } catch (NumberFormatException e) { throw new ParseEx("number " + t); }
                if (nv instanceof Long && (Long) nv >= 0 && t.charAt(0) != '+') {
                    int save = p;
                    ws();
                    if (p < end && b[p] >= '0' && b[p] <= '9') {
                        int s2 = p;
                        while (p < end && b[p] >= '0' && b[p] <= '9') p++;
                        int e2 = p;
                        ws();
                        if (e2 - s2 <= 5 && p < end && b[p] == 'R' && (p + 1 >= end || delim(b[p + 1] & 0xff))) {
                            int g = Integer.parseInt(new String(b, s2, e2 - s2, java.nio.charset.StandardCharsets.ISO_8859_1));
                            p++;
                            return new Ref((int) (long) (Long) nv, g);
                        }
                    }
                    p = save;
                }
                return nv;
            }
            if ("true".equals(t)) return Boolean.TRUE;
            if ("false".equals(t)) return Boolean.FALSE;
            if ("null".equals(t)) return null;
            return new Kw(t);
        }

        LinkedHashMap<String, Object> dictBody() {
            LinkedHashMap<String, Object> d = new LinkedHashMap<>();
            while (true) {
                ws();
                if (p >= end) throw new ParseEx("eof");
                if (b[p] == '>') {
                    if (p + 1 >= end) throw new ParseEx("eof");
                    if (b[p + 1] == '>') { p += 2; return d; }
                    throw new ParseEx("bad dict");
                }
                Object k = value();
                if (!(k instanceof Name)) throw new ParseEx("dict key");
                Object v = value();
                if (v instanceof Kw) throw new ParseEx("dict value");
                d.put(((Name) k).v, v);
            }
        }
    }

    // ---------------------------------------------------------------- reader state
    private final Src src;
    private final long fileSize;
    private final Map<Integer, long[]> xref = new HashMap<>();     // num -> {type, a, b}
    private final Map<Integer, Object> cache = new HashMap<>();
    private final Map<Integer, Map<Integer, Object>> objStms = new HashMap<>();
    private LinkedHashMap<String, Object> trailer;
    private boolean newestIsStream;
    private long lastStartXref;

    private PdfExport(Src s) throws IOException { src = s; fileSize = s.size(); }

    private void readFully(long pos, byte[] b) throws IOException, Unsupported {
        int o = 0;
        while (o < b.length) { int n = src.read(pos + o, b, o, b.length - o); if (n <= 0) throw new Unsupported("short read"); o += n; }
    }

    /** returns {objNum, value} for the indirect object at the offset; a stream value is a Stm */
    private Object[] readIndirect(long off) throws IOException, Unsupported {
        if (off < 0 || off >= fileSize) throw new Unsupported("bad offset");
        long win = 1 << 15;
        while (true) {
            int len = (int) Math.min(win, fileSize - off);
            byte[] b = new byte[len];
            readFully(off, b);
            try {
                Lx lx = new Lx(b, 0);
                lx.full = len >= fileSize - off;
                Object n = lx.value(), g = lx.value(), kw = lx.value();
                if (!(n instanceof Long) || !(g instanceof Long) || !(kw instanceof Kw) || !"obj".equals(((Kw) kw).v)) throw new Unsupported("not an object");
                Object v = lx.value();
                if (v instanceof Kw) throw new Unsupported("bad object");
                if (v instanceof LinkedHashMap) {
                    lx.ws();
                    if (lx.p + 6 <= lx.end && new String(b, lx.p, 6, java.nio.charset.StandardCharsets.ISO_8859_1).equals("stream")) {
                        int q = lx.p + 6;
                        if (q < len && b[q] == 13) q++;
                        if (q < len && b[q] == 10) q++;
                        v = new Stm(dict(v), off + q);
                    }
                }
                return new Object[]{(int) (long) (Long) n, v};
            } catch (ParseEx e) {
                if (len >= fileSize - off) throw new Unsupported("parse: " + e.getMessage());
                win = win >= (1 << 24) ? fileSize : win * 8;
            }
        }
    }

    private byte[] streamData(Stm s) throws IOException, Unsupported {
        Object l = resolve(s.d.get("Length"));
        int len = intOf(l, -1);
        if (len < 0 || s.pos + len > fileSize) throw new Unsupported("stream length");
        byte[] raw = new byte[len];
        readFully(s.pos, raw);
        Object f = resolve(s.d.get("Filter"));
        List<Object> filters = new ArrayList<>();
        if (f instanceof Name) filters.add(f); else if (arr(f) != null) filters.addAll(arr(f));
        Object dp = resolve(s.d.get("DecodeParms"));
        List<Object> parms = new ArrayList<>();
        if (dict(dp) != null) parms.add(dp); else if (arr(dp) != null) parms.addAll(arr(dp));
        byte[] data = raw;
        for (int i = 0; i < filters.size(); i++) {
            String fn = filters.get(i) instanceof Name ? ((Name) filters.get(i)).v : "";
            if (!fn.equals("FlateDecode") && !fn.equals("Fl")) throw new Unsupported("filter " + fn);
            data = inflate(data);
            LinkedHashMap<String, Object> pm = i < parms.size() ? dict(resolve(parms.get(i))) : null;
            if (pm != null) data = predictor(data, pm);
        }
        return data;
    }

    private static byte[] inflate(byte[] in) throws Unsupported {
        Inflater inf = new Inflater();
        try {
            inf.setInput(in);
            ByteArrayOutputStream o = new ByteArrayOutputStream(in.length * 3);
            byte[] buf = new byte[65536];
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break;
                o.write(buf, 0, n);
            }
            return o.toByteArray();
        } catch (DataFormatException e) { throw new Unsupported("inflate"); }
        finally { inf.end(); }
    }

    private byte[] predictor(byte[] d, LinkedHashMap<String, Object> pm) throws IOException, Unsupported {
        int pred = intOf(resolve(pm.get("Predictor")), 1);
        if (pred <= 1) return d;
        int cols = intOf(resolve(pm.get("Columns")), 1), colors = intOf(resolve(pm.get("Colors")), 1), bpc = intOf(resolve(pm.get("BitsPerComponent")), 8);
        if (pred < 10 || bpc != 8) throw new Unsupported("predictor");
        int bpp = colors, rowLen = cols * colors;
        int rows = d.length / (rowLen + 1);
        byte[] out = new byte[rows * rowLen];
        byte[] prev = new byte[rowLen];
        byte[] cur = new byte[rowLen];
        for (int r = 0; r < rows; r++) {
            int ft = d[r * (rowLen + 1)] & 0xff;
            System.arraycopy(d, r * (rowLen + 1) + 1, cur, 0, rowLen);
            for (int i = 0; i < rowLen; i++) {
                int a = i >= bpp ? cur[i - bpp] & 0xff : 0, b = prev[i] & 0xff, c = i >= bpp ? prev[i - bpp] & 0xff : 0, x = cur[i] & 0xff, v;
                switch (ft) {
                    case 0: v = x; break;
                    case 1: v = x + a; break;
                    case 2: v = x + b; break;
                    case 3: v = x + ((a + b) >> 1); break;
                    case 4: { int pa = Math.abs(b - c), pb = Math.abs(a - c), pc = Math.abs(a + b - 2 * c); v = x + (pa <= pb && pa <= pc ? a : pb <= pc ? b : c); break; }
                    default: throw new Unsupported("png filter");
                }
                cur[i] = (byte) v;
            }
            System.arraycopy(cur, 0, out, r * rowLen, rowLen);
            byte[] t = prev; prev = cur; cur = t;
        }
        return out;
    }

    // ---------------------------------------------------------------- cross-reference chain
    private void readXrefChain() throws IOException, Unsupported {
        int tail = (int) Math.min(2048, fileSize);
        byte[] b = new byte[tail];
        readFully(fileSize - tail, b);
        String s = new String(b, java.nio.charset.StandardCharsets.ISO_8859_1);
        int i = s.lastIndexOf("startxref");
        if (i < 0) throw new Unsupported("no startxref");
        Lx lx = new Lx(b, i + 9); lx.full = true;
        Object o = lx.value();
        if (!(o instanceof Long)) throw new Unsupported("startxref");
        lastStartXref = (Long) o;
        Set<Long> seen = new HashSet<>();
        long off = lastStartXref;
        boolean first = true;
        while (off >= 0 && seen.add(off)) {
            off = readSection(off, first);
            first = false;
        }
        if (trailer == null) throw new Unsupported("no trailer");
    }

    /** returns the Prev offset, or -1 */
    private long readSection(long off, boolean newest) throws IOException, Unsupported {
        if (off < 0 || off >= fileSize) throw new Unsupported("xref offset");
        long win = 1 << 16;
        byte[] head = new byte[(int) Math.min(16, fileSize - off)];
        readFully(off, head);
        String hs = new String(head, java.nio.charset.StandardCharsets.ISO_8859_1).trim();
        if (hs.startsWith("xref")) {
            while (true) {
                int len = (int) Math.min(win, fileSize - off);
                byte[] b = new byte[len];
                readFully(off, b);
                try { return classicSection(b, newest); }
                catch (ParseEx e) {
                    if (len >= fileSize - off) throw new Unsupported("xref parse");
                    win = win >= (1 << 26) ? fileSize : win * 4;
                }
            }
        }
        Object[] r = readIndirect(off);
        if (!(r[1] instanceof Stm)) throw new Unsupported("xref stream");
        Stm st = (Stm) r[1];
        if (newest) newestIsStream = true;
        byte[] d = streamData(st);
        List<Object> w = arr(st.d.get("W"));
        if (w == null || w.size() < 3) throw new Unsupported("W");
        int w0 = intOf(w.get(0), 0), w1 = intOf(w.get(1), 0), w2 = intOf(w.get(2), 0);
        int size = intOf(st.d.get("Size"), 0);
        List<Object> index = arr(st.d.get("Index"));
        if (index == null) { index = new ArrayList<>(); index.add(0L); index.add((long) size); }
        int pos = 0, rec = w0 + w1 + w2;
        if (rec <= 0) throw new Unsupported("W zero");
        for (int k = 0; k + 1 < index.size(); k += 2) {
            int start = intOf(index.get(k), 0), cnt = intOf(index.get(k + 1), 0);
            for (int j = 0; j < cnt; j++) {
                if (pos + rec > d.length) break;
                long t = w0 == 0 ? 1 : rd(d, pos, w0), a = rd(d, pos + w0, w1), c = rd(d, pos + w0 + w1, w2);
                pos += rec;
                if (!xref.containsKey(start + j)) xref.put(start + j, new long[]{t, a, c});
            }
        }
        if (newest) trailer = st.d;
        return st.d.get("Prev") instanceof Long ? (Long) st.d.get("Prev") : st.d.get("Prev") instanceof Double ? (long) (double) (Double) st.d.get("Prev") : -1;
    }

    private static long rd(byte[] d, int p, int n) { long v = 0; for (int i = 0; i < n; i++) v = (v << 8) | (d[p + i] & 0xff); return v; }

    private long classicSection(byte[] b, boolean newest) throws IOException, Unsupported {
        Lx lx = new Lx(b, 0);
        Object k = lx.value();
        if (!(k instanceof Kw) || !"xref".equals(((Kw) k).v)) throw new Unsupported("xref kw");
        while (true) {
            lx.ws();
            if (lx.p >= lx.end) throw new ParseEx("eof");
            if (b[lx.p] == 't') break;
            Object a = lx.value(), c = lx.value();
            if (!(a instanceof Long) || !(c instanceof Long)) throw new Unsupported("subsection");
            int start = (int) (long) (Long) a, cnt = (int) (long) (Long) c;
            for (int i = 0; i < cnt; i++) {
                Object o = lx.value(), g = lx.value(), f = lx.value();
                if (!(o instanceof Long) || !(g instanceof Long) || !(f instanceof Kw)) throw new Unsupported("xref entry");
                String fs = ((Kw) f).v;
                if (fs.equals("n") && !xref.containsKey(start + i)) xref.put(start + i, new long[]{1, (Long) o, (Long) g});
                else if (fs.equals("f") && !xref.containsKey(start + i)) xref.put(start + i, new long[]{0, 0, 0});
            }
        }
        Object t = lx.value();
        if (!(t instanceof Kw) || !"trailer".equals(((Kw) t).v)) throw new Unsupported("trailer kw");
        Object td = lx.value();
        LinkedHashMap<String, Object> tr = dict(td);
        if (tr == null) throw new Unsupported("trailer dict");
        if (newest) trailer = tr;
        Object xs = tr.get("XRefStm");
        if (xs instanceof Long) {
            try { readSection((Long) xs, false); } catch (Unsupported e) { /* hybrid part is optional */ }
        }
        Object pv = tr.get("Prev");
        return pv instanceof Long ? (Long) pv : pv instanceof Double ? (long) (double) (Double) pv : -1;
    }

    // ---------------------------------------------------------------- objects
    private Object resolve(Object o) throws IOException, Unsupported {
        int guard = 0;
        while (o instanceof Ref) { o = getObject(((Ref) o).n); if (++guard > 32) throw new Unsupported("ref loop"); }
        return o;
    }

    private Object getObject(int num) throws IOException, Unsupported {
        if (cache.containsKey(num)) return cache.get(num);
        long[] e = xref.get(num);
        Object v = null;
        if (e == null || e[0] == 0) v = null;
        else if (e[0] == 1) {
            Object[] r = readIndirect(e[1]);
            if ((Integer) r[0] != num) throw new Unsupported("xref mismatch");
            v = r[1];
        } else if (e[0] == 2) {
            int sn = (int) e[1];
            Map<Integer, Object> m = objStms.get(sn);
            if (m == null) {
                Object so = getObject(sn);
                if (!(so instanceof Stm)) throw new Unsupported("objstm");
                Stm st = (Stm) so;
                byte[] d = streamData(st);
                int n = intOf(resolve(st.d.get("N")), 0), first = intOf(resolve(st.d.get("First")), 0);
                m = new HashMap<>();
                Lx h = new Lx(d, 0); h.full = true;
                int[] nums = new int[n], offs = new int[n];
                for (int i = 0; i < n; i++) { nums[i] = intOf(h.value(), -1); offs[i] = intOf(h.value(), -1); }
                for (int i = 0; i < n; i++) {
                    Lx lx = new Lx(d, first + offs[i]); lx.full = true;
                    try { m.put(nums[i], lx.value()); } catch (ParseEx ex) { /* skip a damaged member */ }
                }
                objStms.put(sn, m);
            }
            v = m.get(num);
        }
        cache.put(num, v);
        return v;
    }

    private int nextObjNum() {
        int mx = intOf(trailer.get("Size"), 0);
        for (int k : xref.keySet()) if (k + 1 > mx) mx = k + 1;
        return mx;
    }

    // ---------------------------------------------------------------- pages
    private static final class PageInfo { Ref ref; LinkedHashMap<String, Object> d; double bx0, by0, bx1, by1; int rot; }

    private PageInfo findPage(int idx) throws IOException, Unsupported {
        LinkedHashMap<String, Object> cat = dict(resolve(trailer.get("Root")));
        if (cat == null) throw new Unsupported("catalog");
        Object po = cat.get("Pages");
        if (!(po instanceof Ref)) throw new Unsupported("pages");
        Ref nodeRef = (Ref) po;
        LinkedHashMap<String, Object> node = dict(resolve(nodeRef));
        if (node == null) throw new Unsupported("pages node");
        Map<String, Object> inh = new HashMap<>();
        int i = idx, depth = 0;
        outer:
        while (depth++ < 64) {
            for (String key : new String[]{"MediaBox", "CropBox", "Rotate"}) if (node.containsKey(key)) inh.put(key, node.get(key));
            List<Object> kids = arr(resolve(node.get("Kids")));
            if (kids == null) throw new Unsupported("kids");
            for (Object ko : kids) {
                if (!(ko instanceof Ref)) throw new Unsupported("kid");
                LinkedHashMap<String, Object> kd = dict(resolve(ko));
                if (kd == null) continue;
                boolean isNode = kd.containsKey("Kids");
                int cnt = isNode ? Math.max(0, intOf(resolve(kd.get("Count")), 0)) : 1;
                if (i < cnt) {
                    if (isNode) { node = kd; nodeRef = (Ref) ko; continue outer; }
                    for (String key : new String[]{"MediaBox", "CropBox", "Rotate"}) if (kd.containsKey(key)) inh.put(key, kd.get(key));
                    PageInfo pi = new PageInfo();
                    pi.ref = (Ref) ko; pi.d = kd;
                    List<Object> box = arr(resolve(inh.containsKey("CropBox") ? inh.get("CropBox") : inh.get("MediaBox")));
                    if (box == null || box.size() < 4) box = arr(resolve(inh.get("MediaBox")));
                    if (box == null || box.size() < 4) throw new Unsupported("page box");
                    double a = num(resolve(box.get(0))), b = num(resolve(box.get(1))), c = num(resolve(box.get(2))), d = num(resolve(box.get(3)));
                    pi.bx0 = Math.min(a, c); pi.bx1 = Math.max(a, c); pi.by0 = Math.min(b, d); pi.by1 = Math.max(b, d);
                    int rot = intOf(resolve(inh.get("Rotate")), 0);
                    pi.rot = ((rot % 360) + 360) % 360;
                    if (pi.rot % 90 != 0) pi.rot = 0;
                    if (pi.bx1 - pi.bx0 <= 0 || pi.by1 - pi.by0 <= 0) throw new Unsupported("page size");
                    return pi;
                }
                i -= cnt;
            }
            break;
        }
        throw new Unsupported("page " + idx + " not found");
    }

    // ---------------------------------------------------------------- writing helpers
    private static String fmt(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "0";
        String s = new BigDecimal(v).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        return s.equals("-0") ? "0" : s;
    }

    private static void ser(StringBuilder o, Object v) {
        if (v == null) o.append("null");
        else if (v instanceof Boolean) o.append(((Boolean) v) ? "true" : "false");
        else if (v instanceof Long || v instanceof Integer) o.append(v.toString());
        else if (v instanceof Double) o.append(fmt((Double) v));
        else if (v instanceof Name) {
            o.append('/');
            String s = ((Name) v).v;
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c > 32 && c < 127 && !Lx.delim(c) && c != '#') o.append(c);
                else o.append('#').append(String.format("%02X", (int) c & 0xff));
            }
        } else if (v instanceof Ref) o.append(((Ref) v).n).append(' ').append(((Ref) v).g).append(" R");
        else if (v instanceof Str) {
            o.append('<');
            for (byte x : ((Str) v).b) o.append(String.format("%02X", x & 0xff));
            o.append('>');
        } else if (v instanceof List) {
            o.append(sl((List<?>) v));
        } else if (v instanceof Map) {
            @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) v;
            o.append(sd(m));
        } else throw new IllegalArgumentException("cannot write " + v.getClass());
    }

    /** dictionary serialiser (kept apart so key names are written once) */
    private static String sd(Map<String, Object> d) {
        StringBuilder o = new StringBuilder("<<");
        for (Map.Entry<String, Object> e : d.entrySet()) {
            StringBuilder k = new StringBuilder();
            ser(k, new Name(e.getKey()));
            o.append(k).append(' ');
            Object v = e.getValue();
            if (v instanceof Map) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) v; o.append(sd(m)); }
            else if (v instanceof List) o.append(sl((List<?>) v));
            else ser(o, v);
            o.append('\n');
        }
        return o.append(">>").toString();
    }
    private static String sl(List<?> l) {
        StringBuilder o = new StringBuilder("[");
        boolean f = true;
        for (Object x : l) {
            if (!f) o.append(' ');
            f = false;
            if (x instanceof Map) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) x; o.append(sd(m)); }
            else if (x instanceof List) o.append(sl((List<?>) x));
            else ser(o, x);
        }
        return o.append("]").toString();
    }

    private static LinkedHashMap<String, Object> D() { return new LinkedHashMap<>(); }
    private static Str text(String s) {
        byte[] u = s.getBytes(java.nio.charset.StandardCharsets.UTF_16BE);
        byte[] r = new byte[u.length + 2];
        r[0] = (byte) 0xFE; r[1] = (byte) 0xFF;
        System.arraycopy(u, 0, r, 2, u.length);
        return new Str(r);
    }
    private static List<Object> nums(double... v) { List<Object> l = new ArrayList<>(); for (double x : v) l.add(x); return l; }

    /** collects the objects to be written: number -> serialised body (without "n g obj"/"endobj"), plus stream data */
    private static final class Out {
        final TreeMap<Integer, byte[]> bodies = new TreeMap<>();
        final Map<Integer, Integer> gens = new HashMap<>();
        void put(int n, int gen, String body) { bodies.put(n, body.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1)); gens.put(n, gen); }
        void putStream(int n, Map<String, Object> d, byte[] data) {
            d.put("Length", (long) data.length);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] h = (sd(d) + "\nstream\n").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
            o.write(h, 0, h.length);
            o.write(data, 0, data.length);
            byte[] t = "\nendstream".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
            o.write(t, 0, t.length);
            bodies.put(n, o.toByteArray()); gens.put(n, 0);
        }
    }

    private static String pdfDate(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMddHHmmss", java.util.Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return "D:" + f.format(new java.util.Date(ms)) + "Z";
    }

    /** maps a point of the displayed page (u right, v down, in page units) to the unrotated user space */
    private static double[] toUser(int rot, double bx0, double by0, double bx1, double by1, double u, double v) {
        switch (rot) {
            case 90: return new double[]{bx0 + v, by0 + u};
            case 180: return new double[]{bx1 - u, by0 + v};
            case 270: return new double[]{bx1 - v, by1 - u};
            default: return new double[]{bx0 + u, by1 - v};
        }
    }

    /** creates the Highlight annotation and its appearance stream; returns the annotation's object number */
    private static int addHighlight(Out out, int[] next, Ref pageRef, double bx0, double by0, double bx1, double by1, int rot, Hl h, long now) {
        double W = bx1 - bx0, H = by1 - by0;
        double dw = rot % 180 == 0 ? W : H, dh = rot % 180 == 0 ? H : W;
        double[] p0 = toUser(rot, bx0, by0, bx1, by1, h.x0 * dw, h.y0 * dh), p1 = toUser(rot, bx0, by0, bx1, by1, h.x1 * dw, h.y1 * dh);
        double x0 = Math.min(p0[0], p1[0]), x1 = Math.max(p0[0], p1[0]), y0 = Math.min(p0[1], p1[1]), y1 = Math.max(p0[1], p1[1]);
        double r = ((h.color >> 16) & 0xff) / 255.0, g = ((h.color >> 8) & 0xff) / 255.0, b = (h.color & 0xff) / 255.0;
        int apNum = next[0]++, annNum = next[0]++;
        LinkedHashMap<String, Object> ap = D();
        ap.put("Type", nm("XObject")); ap.put("Subtype", nm("Form"));
        ap.put("BBox", nums(x0, y0, x1, y1));
        LinkedHashMap<String, Object> gs = D(); gs.put("Type", nm("ExtGState")); gs.put("ca", 0.45); gs.put("BM", nm("Multiply"));
        LinkedHashMap<String, Object> egs = D(); egs.put("G0", gs);
        LinkedHashMap<String, Object> res = D(); res.put("ExtGState", egs);
        ap.put("Resources", res);
        String cs = "/G0 gs " + fmt(r) + " " + fmt(g) + " " + fmt(b) + " rg " + fmt(x0) + " " + fmt(y0) + " " + fmt(x1 - x0) + " " + fmt(y1 - y0) + " re f\n";
        out.putStream(apNum, ap, cs.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        LinkedHashMap<String, Object> an = D();
        an.put("Type", nm("Annot")); an.put("Subtype", nm("Highlight"));
        an.put("Rect", nums(x0, y0, x1, y1));
        an.put("QuadPoints", nums(x0, y1, x1, y1, x0, y0, x1, y0));
        an.put("C", nums(r, g, b));
        an.put("CA", 0.45);
        an.put("F", 4L);
        if (h.note != null && !h.note.isEmpty()) an.put("Contents", text(h.note));
        an.put("T", text(U.s(R.string.s264)));
        an.put("M", new Str(pdfDate(now).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1)));
        LinkedHashMap<String, Object> apd = D(); apd.put("N", new Ref(apNum, 0));
        an.put("AP", apd);
        an.put("P", pageRef);
        out.put(annNum, 0, sd(an));
        return annNum;
    }

    /** outline group "title" with one child per bookmark. rootNum is the Outlines root (new or existing) */
    private static void addOutline(Out out, int[] next, int groupNum, int rootNum, List<Mk> marks, List<Ref> pageRefs, String title, Ref prevSibling) {
        int n = marks.size();
        int firstChild = next[0];
        next[0] += n;
        LinkedHashMap<String, Object> g = D();
        g.put("Title", text(title));
        g.put("Parent", new Ref(rootNum, 0));
        if (prevSibling != null) g.put("Prev", prevSibling);
        if (n > 0) { g.put("First", new Ref(firstChild, 0)); g.put("Last", new Ref(firstChild + n - 1, 0)); g.put("Count", (long) n); }
        out.put(groupNum, 0, sd(g));
        for (int i = 0; i < n; i++) {
            LinkedHashMap<String, Object> c = D();
            Mk m = marks.get(i);
            c.put("Title", text(m.name == null || m.name.isEmpty() ? U.f(R.string.page_n, m.page + 1) : m.name));
            c.put("Parent", new Ref(groupNum, 0));
            if (i > 0) c.put("Prev", new Ref(firstChild + i - 1, 0));
            if (i < n - 1) c.put("Next", new Ref(firstChild + i + 1, 0));
            List<Object> dest = new ArrayList<>();
            dest.add(pageRefs.get(i)); dest.add(nm("XYZ")); dest.add(null); dest.add(null); dest.add(null);
            c.put("Dest", dest);
            out.put(firstChild + i, 0, sd(c));
        }
    }

    // ---------------------------------------------------------------- public: incremental update
    /**
     * Copies the source unchanged to out, then appends the annotations and outline entries.
     * Throws Unsupported when the file cannot be updated safely (the caller then uses {@link #imagePdf}).
     */
    static void incremental(Src src, OutputStream dst, List<Hl> hls, List<Mk> marks, String groupTitle, Progress pr) throws Exception {
        PdfExport x = new PdfExport(src);
        x.readXrefChain();
        if (x.trailer.containsKey("Encrypt")) throw new Unsupported("encrypted");
        if (!(x.trailer.get("Root") instanceof Ref)) throw new Unsupported("root");
        long now = System.currentTimeMillis();
        Out out = new Out();
        int[] next = {x.nextObjNum()};
        // modified page dicts
        Map<Integer, PageInfo> pages = new HashMap<>();
        Map<Integer, List<Object>> newAnnots = new TreeMap<>();
        for (Hl h : hls) {
            PageInfo pi = pages.get(h.page);
            if (pi == null) { pi = x.findPage(h.page); pages.put(h.page, pi); }
            int an = addHighlight(out, next, pi.ref, pi.bx0, pi.by0, pi.bx1, pi.by1, pi.rot, h, now);
            List<Object> l = newAnnots.get(h.page);
            if (l == null) { l = new ArrayList<>(); newAnnots.put(h.page, l); }
            l.add(new Ref(an, 0));
        }
        for (Map.Entry<Integer, List<Object>> e : newAnnots.entrySet()) {
            PageInfo pi = pages.get(e.getKey());
            LinkedHashMap<String, Object> nd = new LinkedHashMap<>(pi.d);
            List<Object> all = new ArrayList<>();
            Object old = x.resolve(nd.get("Annots"));
            if (arr(old) != null) all.addAll(arr(old));
            else if (old != null) throw new Unsupported("annots");
            all.addAll(e.getValue());
            nd.put("Annots", all);
            long[] en = x.xref.get(pi.ref.n);
            out.put(pi.ref.n, en != null && en[0] == 1 ? (int) en[2] : 0, sd(nd));
        }
        // outline + catalog
        if (!marks.isEmpty()) {
            LinkedHashMap<String, Object> cat = new LinkedHashMap<>(x.dict(x.resolve(x.trailer.get("Root"))));
            List<Mk> ms = new ArrayList<>();
            List<Ref> prefs = new ArrayList<>();
            for (Mk m : marks) {
                PageInfo pi = pages.get(m.page);
                if (pi == null) { pi = x.findPage(m.page); pages.put(m.page, pi); }
                ms.add(m); prefs.add(pi.ref);
            }
            int groupNum = next[0]++;
            Object oo = cat.get("Outlines");
            LinkedHashMap<String, Object> root = oo instanceof Ref ? x.dict(x.resolve(oo)) : null;
            int rootNum;
            Ref prevSibling = null;
            if (root != null && root.get("Last") instanceof Ref) {
                rootNum = ((Ref) oo).n;
                root = new LinkedHashMap<>(root);
                prevSibling = (Ref) root.get("Last");
                LinkedHashMap<String, Object> last = x.dict(x.resolve(prevSibling));
                if (last == null) throw new Unsupported("outline last");
                last = new LinkedHashMap<>(last);
                last.put("Next", new Ref(groupNum, 0));
                long[] le = x.xref.get(prevSibling.n);
                out.put(prevSibling.n, le != null && le[0] == 1 ? (int) le[2] : 0, sd(last));
                root.put("Last", new Ref(groupNum, 0));
                int oc = intOf(x.resolve(root.get("Count")), 0);
                root.put("Count", (long) (Math.max(oc, 0) + 1 + ms.size()));
                long[] re = x.xref.get(rootNum);
                out.put(rootNum, re != null && re[0] == 1 ? (int) re[2] : 0, sd(root));
            } else {
                if (oo instanceof Ref) { rootNum = ((Ref) oo).n; } else { rootNum = next[0]++; cat.put("Outlines", new Ref(rootNum, 0)); }
                LinkedHashMap<String, Object> nr = new LinkedHashMap<>();
                nr.put("Type", nm("Outlines"));
                nr.put("First", new Ref(groupNum, 0));
                nr.put("Last", new Ref(groupNum, 0));
                nr.put("Count", (long) (1 + ms.size()));
                long[] re = x.xref.get(rootNum);
                out.put(rootNum, re != null && re[0] == 1 ? (int) re[2] : 0, sd(nr));
            }
            addOutline(out, next, groupNum, rootNum, ms, prefs, groupTitle, prevSibling);
            {
                Ref cr = (Ref) x.trailer.get("Root");
                long[] ce = x.xref.get(cr.n);
                out.put(cr.n, ce != null && ce[0] == 1 ? (int) ce[2] : 0, sd(cat));
            }
        }
        if (out.bodies.isEmpty()) throw new Unsupported("nothing to write");

        // copy the original bytes unchanged
        long total = x.fileSize;
        byte[] buf = new byte[1 << 16];
        long pos = 0;
        while (pos < total) {
            if (pr != null && pr.cancelled()) throw new Cancelled();
            int n = src.read(pos, buf, 0, (int) Math.min(buf.length, total - pos));
            if (n <= 0) throw new IOException("read");
            dst.write(buf, 0, n);
            pos += n;
            if (pr != null) pr.on(pos, total);
        }
        byte[] last = new byte[1];
        x.readFully(total - 1, last);
        long base = total;
        ByteArrayOutputStream upd = new ByteArrayOutputStream();
        if (last[0] != 10 && last[0] != 13) { upd.write(10); }
        base = total + upd.size();
        TreeMap<Integer, Long> offs = new TreeMap<>();
        for (Map.Entry<Integer, byte[]> e : out.bodies.entrySet()) {
            offs.put(e.getKey(), base + upd.size());
            byte[] h = (e.getKey() + " " + out.gens.get(e.getKey()) + " obj\n").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
            upd.write(h, 0, h.length);
            upd.write(e.getValue(), 0, e.getValue().length);
            byte[] t = "\nendobj\n".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
            upd.write(t, 0, t.length);
        }
        int size = next[0];
        LinkedHashMap<String, Object> tr = D();
        tr.put("Root", x.trailer.get("Root"));
        if (x.trailer.get("Info") instanceof Ref) tr.put("Info", x.trailer.get("Info"));
        if (x.trailer.get("ID") != null) tr.put("ID", x.trailer.get("ID"));
        tr.put("Prev", x.lastStartXref);
        long xrefPos = base + upd.size();
        if (x.newestIsStream) {
            int xn = size++;
            offs.put(xn, xrefPos);
            ByteArrayOutputStream d = new ByteArrayOutputStream();
            List<Object> index = new ArrayList<>();
            Integer runStart = null, runPrev = null;
            for (Map.Entry<Integer, Long> e : offs.entrySet()) {
                int k = e.getKey();
                if (runStart == null) { runStart = k; runPrev = k; }
                else if (k == runPrev + 1) runPrev = k;
                else { index.add((long) runStart); index.add((long) (runPrev - runStart + 1)); runStart = k; runPrev = k; }
                long o = e.getValue();
                d.write(1);
                d.write((int) (o >> 24) & 0xff); d.write((int) (o >> 16) & 0xff); d.write((int) (o >> 8) & 0xff); d.write((int) o & 0xff);
                int gen = k == xn ? 0 : out.gens.get(k);
                d.write(gen >> 8 & 0xff); d.write(gen & 0xff);
            }
            index.add((long) runStart); index.add((long) (runPrev - runStart + 1));
            tr.put("Type", nm("XRef"));
            tr.put("Size", (long) size);
            List<Object> w = new ArrayList<>(); w.add(1L); w.add(4L); w.add(2L);
            tr.put("W", w);
            tr.put("Index", index);
            byte[] data = d.toByteArray();
            tr.put("Length", (long) data.length);
            byte[] h = (xn + " 0 obj\n" + sd(tr) + "\nstream\n").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
            upd.write(h, 0, h.length);
            upd.write(data, 0, data.length);
            byte[] t = "\nendstream\nendobj\n".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
            upd.write(t, 0, t.length);
        } else {
            StringBuilder xs = new StringBuilder("xref\n");
            for (Map.Entry<Integer, Long> e : offs.entrySet())
                xs.append(e.getKey()).append(" 1\n").append(String.format("%010d %05d n \n", e.getValue(), out.gens.get(e.getKey())));
            tr.put("Size", (long) size);
            xs.append("trailer\n").append(sd(tr)).append("\n");
            byte[] xb = xs.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
            upd.write(xb, 0, xb.length);
        }
        byte[] se = ("startxref\n" + xrefPos + "\n%%EOF\n").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        upd.write(se, 0, se.length);
        dst.write(upd.toByteArray());
        dst.flush();
    }

    // ---------------------------------------------------------------- public: image-based fallback
    static final class PageImg { byte[] jpeg; int wpx, hpx; }
    interface PageSource { int count(); PageImg get(int i) throws Exception; }

    /**
     * Fallback for files that cannot be updated in place: each page becomes a JPEG image page (text is no longer selectable),
     * with the same real annotations and outline entries.
     */
    static void imagePdf(PageSource ps, OutputStream dst, List<Hl> hls, List<Mk> marks, String groupTitle, Progress pr) throws Exception {
        int n = ps.count();
        long now = System.currentTimeMillis();
        Map<Integer, List<Hl>> byPage = new TreeMap<>();
        for (Hl h : hls) { if (h.page < 0 || h.page >= n) continue; List<Hl> l = byPage.get(h.page); if (l == null) { l = new ArrayList<>(); byPage.put(h.page, l); } l.add(h); }
        // object layout: 1 catalog, 2 pages, then per page: page, content, image, (apStream, annot)*
        int[] pageNum = new int[n];
        int cursor = 3;
        for (int i = 0; i < n; i++) { pageNum[i] = cursor; cursor += 3; List<Hl> l = byPage.get(i); if (l != null) cursor += 2 * l.size(); }
        int outlineRoot = cursor, group = cursor + 1;
        List<Mk> ms = new ArrayList<>();
        for (Mk m : marks) if (m.page >= 0 && m.page < n) ms.add(m);
        int total = cursor - 1 + (ms.isEmpty() ? 0 : 2 + ms.size());
        long[] offs = new long[total + 1];
        java.io.ByteArrayOutputStream hdr = new ByteArrayOutputStream();
        final long[] written = {0};
        OutputStream o = new OutputStream() {
            @Override public void write(int b) throws IOException { dst.write(b); written[0]++; }
            @Override public void write(byte[] b, int off, int len) throws IOException { dst.write(b, off, len); written[0] += len; }
        };
        o.write("%PDF-1.7\n%\u00e2\u00e3\u00cf\u00d3\n".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        // catalog + pages
        LinkedHashMap<String, Object> cat = D();
        cat.put("Type", nm("Catalog")); cat.put("Pages", new Ref(2, 0));
        if (!ms.isEmpty()) cat.put("Outlines", new Ref(outlineRoot, 0));
        offs[1] = written[0]; writeObj(o, 1, sd(cat));
        List<Object> kids = new ArrayList<>();
        for (int i = 0; i < n; i++) kids.add(new Ref(pageNum[i], 0));
        LinkedHashMap<String, Object> pg = D();
        pg.put("Type", nm("Pages")); pg.put("Kids", kids); pg.put("Count", (long) n);
        offs[2] = written[0]; writeObj(o, 2, sd(pg));
        for (int i = 0; i < n; i++) {
            if (pr != null) { if (pr.cancelled()) throw new Cancelled(); pr.on(i, n); }
            PageImg im = ps.get(i);
            double W = im.wpx * 72.0 / 150.0, H = im.hpx * 72.0 / 150.0;
            int a = pageNum[i];
            List<Hl> hl = byPage.get(i);
            // annotations are built into a temporary Out so numbers stay inside the planned range
            Out ao = new Out();
            int[] nx = {a + 3};
            List<Object> annRefs = new ArrayList<>();
            if (hl != null) for (Hl h : hl) annRefs.add(new Ref(addHighlight(ao, nx, new Ref(a, 0), 0, 0, W, H, 0, h, now), 0));
            LinkedHashMap<String, Object> p = D();
            p.put("Type", nm("Page")); p.put("Parent", new Ref(2, 0));
            p.put("MediaBox", nums(0, 0, W, H));
            LinkedHashMap<String, Object> xo = D(); xo.put("Im0", new Ref(a + 2, 0));
            LinkedHashMap<String, Object> res = D(); res.put("XObject", xo);
            p.put("Resources", res);
            p.put("Contents", new Ref(a + 1, 0));
            if (!annRefs.isEmpty()) p.put("Annots", annRefs);
            offs[a] = written[0]; writeObj(o, a, sd(p));
            LinkedHashMap<String, Object> cd = D();
            byte[] cs = ("q " + fmt(W) + " 0 0 " + fmt(H) + " 0 0 cm /Im0 Do Q\n").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
            offs[a + 1] = written[0]; writeStream(o, a + 1, cd, cs);
            LinkedHashMap<String, Object> id = D();
            id.put("Type", nm("XObject")); id.put("Subtype", nm("Image")); id.put("Width", (long) im.wpx); id.put("Height", (long) im.hpx);
            id.put("ColorSpace", nm("DeviceRGB")); id.put("BitsPerComponent", 8L); id.put("Filter", nm("DCTDecode"));
            offs[a + 2] = written[0]; writeStream(o, a + 2, id, im.jpeg);
            for (Map.Entry<Integer, byte[]> e : ao.bodies.entrySet()) { offs[e.getKey()] = written[0]; writeRaw(o, e.getKey(), e.getValue()); }
        }
        if (!ms.isEmpty()) {
            Out oo = new Out();
            int[] nx = {group + 1};
            List<Ref> prefs = new ArrayList<>();
            for (Mk m : ms) prefs.add(new Ref(pageNum[m.page], 0));
            LinkedHashMap<String, Object> nr = D();
            nr.put("Type", nm("Outlines")); nr.put("First", new Ref(group, 0)); nr.put("Last", new Ref(group, 0)); nr.put("Count", (long) (1 + ms.size()));
            oo.put(outlineRoot, 0, sd(nr));
            addOutline(oo, nx, group, outlineRoot, ms, prefs, groupTitle, null);
            for (Map.Entry<Integer, byte[]> e : oo.bodies.entrySet()) { offs[e.getKey()] = written[0]; writeRaw(o, e.getKey(), e.getValue()); }
        }
        long xpos = written[0];
        StringBuilder xs = new StringBuilder("xref\n0 " + (total + 1) + "\n0000000000 65535 f \n");
        for (int i = 1; i <= total; i++) xs.append(String.format("%010d 00000 n \n", offs[i]));
        LinkedHashMap<String, Object> tr = D();
        tr.put("Size", (long) (total + 1)); tr.put("Root", new Ref(1, 0));
        xs.append("trailer\n").append(sd(tr)).append("\nstartxref\n").append(xpos).append("\n%%EOF\n");
        o.write(xs.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        dst.flush();
    }

    private static void writeObj(OutputStream o, int n, String body) throws IOException {
        o.write((n + " 0 obj\n" + body + "\nendobj\n").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
    }
    private static void writeRaw(OutputStream o, int n, byte[] body) throws IOException {
        o.write((n + " 0 obj\n").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        o.write(body);
        o.write("\nendobj\n".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
    }
    private static void writeStream(OutputStream o, int n, Map<String, Object> d, byte[] data) throws IOException {
        d.put("Length", (long) data.length);
        o.write((n + " 0 obj\n" + sd(d) + "\nstream\n").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        o.write(data);
        o.write("\nendstream\nendobj\n".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
    }

    /** Src over a FileChannel-like random access */
    static Src channelSrc(final java.nio.channels.FileChannel ch) {
        return new Src() {
            @Override public long size() throws IOException { return ch.size(); }
            @Override public int read(long pos, byte[] dst, int off, int len) throws IOException { return ch.read(ByteBuffer.wrap(dst, off, len), pos); }
        };
    }
}
