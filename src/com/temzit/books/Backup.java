package com.temzit.books;

import android.content.Context;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/** Backup of reading data only (progress, shelves, icons, favourites). Never contains the books. */
final class Backup {
    static String key(String fname, int pages) { return fname.trim().toLowerCase(Locale.ROOT) + "|" + pages; }
    static String keyOf(Db.Book b) { return key(b.fname != null && !b.fname.isEmpty() ? b.fname : b.name, b.pages); }

    static String[] PARTS() { return new String[]{U.s(R.string.s000), U.s(R.string.s001), U.s(R.string.s002), U.s(R.string.s003), U.s(R.string.s004)}; }
    static final int ALL = 31;
    static final String[] SETTING_INTS = {"theme", "mode"}, SETTING_BOOLS = {"flip", "hideTitle", "askMarkName"};
    static int mask(Context c) { return Warm.prefs(c).getInt("backupMask", ALL); }

    static String build(Db db) throws Exception { return build(db, ALL); }

    static String build(Db db, int mask) throws Exception {
        JSONObject root = new JSONObject();
        root.put("app", "qari-reading-data");
        root.put("version", 2);
        root.put("parts", mask);
        root.put("exported", System.currentTimeMillis());
        root.put("note", "Reading data only: progress, shelves, shelf icons, favourites, bookmarks, highlights and notes, reading goal and log. Does not contain the books.");
        HashMap<Long, String> shelfName = new HashMap<>();
        JSONArray sh = new JSONArray();
        for (Db.Shelf s : db.shelves()) {
            shelfName.put(s.id, s.name);
            if ((mask & 1) != 0) sh.put(new JSONObject().put("name", s.name).put("icon", s.icon));
        }
        root.put("shelves", sh);
        JSONArray bs = new JSONArray();
        for (Db.Book b : db.books(-1)) {
            JSONObject o = new JSONObject();
            o.put("file", b.fname != null && !b.fname.isEmpty() ? b.fname : b.name);
            o.put("title", b.name);
            o.put("pages", b.pages);
            if ((mask & 1) != 0) {
                o.put("page", b.lastPage);
                o.put("opened", b.lastOpened);
                o.put("fav", b.fav);
                o.put("shelf", b.shelf > 0 && shelfName.containsKey(b.shelf) ? shelfName.get(b.shelf) : "");
                o.put("finished", db.finishedOf(b.id));
            }
            JSONArray mk = new JSONArray();
            if ((mask & 2) != 0) for (Db.Mark m : db.bookmarks(b.id)) mk.put(new JSONObject().put("page", m.page).put("ts", m.ts).put("name", m.name));
            o.put("bookmarks", mk);
            JSONArray an = new JSONArray();
            if ((mask & 4) != 0) for (Db.Annot a : db.annots(b.id)) an.put(new JSONObject().put("page", a.page).put("x0", (double) a.x0).put("y0", (double) a.y0)
                    .put("x1", (double) a.x1).put("y1", (double) a.y1).put("color", a.color).put("note", a.note).put("ts", a.ts));
            o.put("highlights", an);
            bs.put(o);
        }
        root.put("books", bs);
        JSONArray lg = new JSONArray();
        if ((mask & 8) != 0) for (Db.Day d : db.log()) lg.put(new JSONObject().put("day", d.day).put("secs", d.secs).put("pages", d.pages));
        root.put("log", lg);
        android.content.SharedPreferences sp = Warm.prefs(db.ctx());
        if ((mask & 8) != 0) root.put("goal", new JSONObject().put("type", sp.getInt("goalType", 0)).put("pages", sp.getInt("goalPages", 10)).put("minutes", sp.getInt("goalMinutes", 15)));
        if ((mask & 16) != 0) {
            JSONObject st = new JSONObject();
            for (String k : SETTING_INTS) st.put(k, sp.getInt(k, 0));
            for (String k : SETTING_BOOLS) st.put(k, sp.getBoolean(k, false));
            root.put("settings", st);
        }
        return root.toString(1);
    }

    static void write(Context c, Db db, Uri uri) throws Exception { write(c, db, uri, mask(c)); }

    static void write(Context c, Db db, Uri uri, int mask) throws Exception {
        byte[] data = build(db, mask).getBytes("UTF-8");
        try (OutputStream o = c.getContentResolver().openOutputStream(uri, "wt")) { o.write(data); }
    }

    /** Silent auto update of the chosen file; ignores any failure. */
    static void auto(Context c, Db db) {
        try {
            android.content.SharedPreferences p = Warm.prefs(c);
            String u = p.getString("backupUri", null);
            if (u == null || !p.getBoolean("backupAuto", false)) return;
            write(c, db, Uri.parse(u));
        } catch (Throwable t) { }
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    /** parses a backup file; throws when it is not a Qari backup */
    static JSONObject read(Context c, Uri uri) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            byte[] buf = new byte[8192]; int r;
            while ((r = in.read(buf)) != -1) bo.write(buf, 0, r);
        }
        JSONObject root = new JSONObject(bo.toString("UTF-8"));
        if (!"qari-reading-data".equals(root.optString("app"))) throw new Exception("bad");
        return root;
    }

    /** which parts the file actually contains (bit mask over PARTS()) */
    static int available(JSONObject root) {
        int m = 0;
        JSONArray sh = root.optJSONArray("shelves");
        JSONArray bs = root.optJSONArray("books");
        if (sh != null && sh.length() > 0) m |= 1;
        if (bs != null) for (int i = 0; i < bs.length(); i++) {
            JSONObject o = bs.optJSONObject(i);
            if (o == null) continue;
            if (o.has("page")) m |= 1;
            JSONArray mk = o.optJSONArray("bookmarks"), an = o.optJSONArray("highlights");
            if (mk != null && mk.length() > 0) m |= 2;
            if (an != null && an.length() > 0) m |= 4;
        }
        JSONArray lg = root.optJSONArray("log");
        if ((lg != null && lg.length() > 0) || root.optJSONObject("goal") != null) m |= 8;
        if (root.optJSONObject("settings") != null) m |= 16;
        return m;
    }

    /** returns {matched, notFound}; only the parts in mask are applied */
    static int[] restore(Context c, Db db, JSONObject root, int mask) throws Exception {
        android.database.sqlite.SQLiteDatabase sdb = db.getWritableDatabase();
        sdb.beginTransaction();   // all or nothing: a damaged file cannot leave a half-applied import
        try {
            int[] r = restoreInner(c, db, root, mask);
            sdb.setTransactionSuccessful();
            return r;
        } finally { sdb.endTransaction(); }
    }

    private static int[] restoreInner(Context c, Db db, JSONObject root, int mask) throws Exception {
        HashMap<String, Long> shelfByName = new HashMap<>();
        for (Db.Shelf s : db.shelves()) shelfByName.put(s.name, s.id);
        JSONArray sh = root.optJSONArray("shelves");
        if ((mask & 1) != 0 && sh != null) for (int i = 0; i < sh.length(); i++) {
            JSONObject o = sh.optJSONObject(i);
            if (o == null || o.optString("name", "").isEmpty()) continue;
            String n = o.optString("name");
            if (!shelfByName.containsKey(n)) shelfByName.put(n, db.addShelf(n, o.optInt("icon", 0)));
            else db.setShelfIcon(shelfByName.get(n), o.optInt("icon", 0));
        }
        HashMap<String, Db.Book> lib = new HashMap<>();
        for (Db.Book b : db.books(-1)) lib.put(keyOf(b), b);
        int ok = 0, miss = 0;
        JSONArray bs = root.optJSONArray("books");
        if (bs != null) for (int i = 0; i < bs.length(); i++) {
            JSONObject o = bs.optJSONObject(i);
            if (o == null || !o.has("file") || !o.has("pages")) continue;
            Db.Book b = lib.get(key(o.optString("file"), o.optInt("pages")));
            if (b == null) { miss++; continue; }
            ok++;
            if ((mask & 1) != 0 && o.has("page")) {
                long opened = o.optLong("opened", 0);
                if (opened > b.lastOpened) db.restoreProgress(b.id, o.optInt("page", 0), opened);
                if (o.optBoolean("fav", false)) db.setFav(b.id, true);
                String sn = o.optString("shelf", "");
                if (!sn.isEmpty() && shelfByName.containsKey(sn)) db.setShelf(b.id, shelfByName.get(sn));
                String t = o.optString("title", "");
                if (!t.isEmpty() && !t.equals(b.name)) db.rename(b.id, t);
                long fin = o.optLong("finished", 0);
                if (fin > 0 && db.finishedOf(b.id) == 0) db.setFinished(b.id, fin);
            }
            JSONArray mk = o.optJSONArray("bookmarks");
            if ((mask & 2) != 0 && mk != null) for (int j = 0; j < mk.length(); j++) {
                JSONObject m = mk.optJSONObject(j);
                if (m == null || !m.has("page") || m.optInt("page", -1) < 0 || m.optInt("page") >= b.pages) continue;
                db.addBookmark(b.id, m.optInt("page"), m.optLong("ts", 0), m.optString("name", ""));
            }
            JSONArray an = o.optJSONArray("highlights");
            if ((mask & 4) != 0 && an != null) {
                List<Db.Annot> have = db.annots(b.id);
                for (int j = 0; j < an.length(); j++) {
                    JSONObject a = an.optJSONObject(j);
                    if (a == null || !a.has("page") || !a.has("x0") || !a.has("y0") || !a.has("x1") || !a.has("y1")) continue;
                    int pg = a.optInt("page", -1);
                    if (pg < 0 || pg >= b.pages) continue;
                    float x0 = (float) a.optDouble("x0"), y0 = (float) a.optDouble("y0"), x1 = (float) a.optDouble("x1"), y1 = (float) a.optDouble("y1");
                    if (Float.isNaN(x0 + y0 + x1 + y1) || x1 <= x0 || y1 <= y0 || x0 < 0 || y0 < 0 || x1 > 1.001f || y1 > 1.001f) continue;
                    boolean dup = false;
                    for (Db.Annot h : have) if (h.page == pg && Math.abs(h.x0 - x0) < 0.001f && Math.abs(h.y0 - y0) < 0.001f && Math.abs(h.x1 - x1) < 0.001f && Math.abs(h.y1 - y1) < 0.001f) { dup = true; break; }
                    if (!dup) db.addAnnot(b.id, pg, x0, y0, x1, y1, a.optInt("color", 0), a.optString("note", ""), a.optLong("ts", 0));
                }
            }
        }
        if ((mask & 8) != 0) {
            JSONArray lg = root.optJSONArray("log");
            if (lg != null) for (int i = 0; i < lg.length(); i++) {
                JSONObject d = lg.optJSONObject(i);
                if (d == null) continue;
                String day = d.optString("day", "");
                if (!Days.valid(day)) continue;   // never import a day that is not a real date
                db.mergeLog(day, Math.max(0, d.optInt("secs", 0)), Math.max(0, d.optInt("pages", 0)));
            }
            JSONObject g = root.optJSONObject("goal");
            if (g != null) Warm.prefs(c).edit().putInt("goalType", clamp(g.optInt("type", 0), 0, 1)).putInt("goalPages", clamp(g.optInt("pages", 10), 1, 9999)).putInt("goalMinutes", clamp(g.optInt("minutes", 15), 1, 9999)).apply();
        }
        JSONObject st = root.optJSONObject("settings");
        if ((mask & 16) != 0 && st != null) {
            android.content.SharedPreferences.Editor e = Warm.prefs(c).edit();
            for (String k : SETTING_INTS) if (st.has(k)) e.putInt(k, clamp(st.optInt(k, 0), 0, k.equals("theme") ? 2 : 1));
            for (String k : SETTING_BOOLS) if (st.has(k)) e.putBoolean(k, st.optBoolean(k, false));
            e.apply();
        }
        return new int[]{ok, miss};
    }
}
