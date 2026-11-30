package com.temzit.books;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

class Db extends SQLiteOpenHelper {
    static class Book {
        long id; String uri; String name; String fname; int pages; int lastPage; long lastOpened; long shelf; String cover; boolean fav;
    }
    static class Shelf { long id; String name; int icon; }

    private final Context appCtx;
    Db(Context c) { super(c, "qari.db", null, 7); appCtx = c.getApplicationContext(); }
    Context ctx() { return appCtx; }

    @Override public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE books(_id INTEGER PRIMARY KEY AUTOINCREMENT, uri TEXT UNIQUE, name TEXT, pages INTEGER, last_page INTEGER DEFAULT 0, last_opened INTEGER DEFAULT 0, added INTEGER, shelf INTEGER DEFAULT 0, cover TEXT, fav INTEGER DEFAULT 0, fname TEXT)");
        d.execSQL("CREATE TABLE shelves(_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, pos INTEGER, icon INTEGER DEFAULT 0)");
        addCol(d, "books", "finished", "INTEGER DEFAULT 0");
        extra(d);
    }
    /** adds a column only when it is missing, so an upgrade can never fail on a half-migrated database */
    private static void addCol(SQLiteDatabase d, String table, String col, String def) {
        boolean has = false;
        Cursor k = d.rawQuery("PRAGMA table_info(" + table + ")", null);
        try { while (k.moveToNext()) if (col.equals(k.getString(1))) { has = true; break; } } finally { k.close(); }
        if (!has) d.execSQL("ALTER TABLE " + table + " ADD COLUMN " + col + " " + def);
    }
    private void extra(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE IF NOT EXISTS bookmarks(_id INTEGER PRIMARY KEY AUTOINCREMENT, book INTEGER, page INTEGER, ts INTEGER, name TEXT)");
        d.execSQL("CREATE TABLE IF NOT EXISTS annots(_id INTEGER PRIMARY KEY AUTOINCREMENT, book INTEGER, page INTEGER, x0 REAL, y0 REAL, x1 REAL, y1 REAL, color INTEGER, note TEXT, ts INTEGER)");
        d.execSQL("CREATE TABLE IF NOT EXISTS reading_log(day TEXT PRIMARY KEY, secs INTEGER DEFAULT 0, pages INTEGER DEFAULT 0)");
    }
    @Override public void onUpgrade(SQLiteDatabase d, int o, int n) { if (o < 2) addCol(d, "books", "fav", "INTEGER DEFAULT 0"); if (o < 3) addCol(d, "shelves", "icon", "INTEGER DEFAULT 0");
        if (o < 5) addCol(d, "books", "fname", "TEXT");
        if (o < 6) { addCol(d, "books", "finished", "INTEGER DEFAULT 0"); extra(d); }
        if (o < 7) addCol(d, "bookmarks", "name", "TEXT");
        if (o < 4) { int[] m = {0,2,11,12,20,24,33,9,25,28,40,53,38,16,37,62,32,45,23,4,1,6,55,46}; StringBuilder sb = new StringBuilder("UPDATE shelves SET icon = CASE icon"); for (int i = 0; i < m.length; i++) sb.append(" WHEN ").append(i).append(" THEN ").append(m[i]); sb.append(" ELSE 0 END"); d.execSQL(sb.toString()); } }

    private Book read(Cursor c) {
        Book b = new Book();
        b.id = c.getLong(0); b.uri = c.getString(1); b.name = c.getString(2); b.pages = c.getInt(3);
        b.lastPage = c.getInt(4); b.lastOpened = c.getLong(5); b.shelf = c.getLong(7); b.cover = c.getString(8); b.fav = c.getInt(9) == 1; b.fname = c.getColumnCount() > 10 ? c.getString(10) : null;
        return b;
    }

    long findByUri(String uri) {
        Cursor c = getReadableDatabase().rawQuery("SELECT _id FROM books WHERE uri=?", new String[]{uri});
        try { return c.moveToFirst() ? c.getLong(0) : -1; } finally { c.close(); }
    }

    long addBook(String uri, String name, int pages, long shelf) {
        ContentValues v = new ContentValues();
        v.put("uri", uri); v.put("name", name); v.put("pages", pages);
        v.put("added", System.currentTimeMillis()); v.put("shelf", shelf);
        return getWritableDatabase().insert("books", null, v);
    }

    void setFname(long id, String f) {
        ContentValues v = new ContentValues(); v.put("fname", f);
        getWritableDatabase().update("books", v, "_id=?", new String[]{String.valueOf(id)});
    }
    void restoreProgress(long id, int page, long opened) {
        ContentValues v = new ContentValues(); v.put("last_page", page); v.put("last_opened", opened);
        getWritableDatabase().update("books", v, "_id=?", new String[]{String.valueOf(id)});
    }

    void setCover(long id, String path) {
        ContentValues v = new ContentValues(); v.put("cover", path);
        getWritableDatabase().update("books", v, "_id=?", new String[]{String.valueOf(id)});
    }

    Book getBook(long id) {
        Cursor c = getReadableDatabase().rawQuery("SELECT * FROM books WHERE _id=?", new String[]{String.valueOf(id)});
        try { return c.moveToFirst() ? read(c) : null; } finally { c.close(); }
    }

    /** filter: -1 all, 0 unsorted, otherwise shelf id */
    List<Book> books(long filter) {
        String sel = filter < 0 ? null : "shelf=" + filter;
        Cursor c = getReadableDatabase().query("books", null, sel, null, null, null,
                "CASE WHEN last_opened>0 THEN last_opened ELSE added END DESC");
        List<Book> out = new ArrayList<>();
        try { while (c.moveToNext()) out.add(read(c)); } finally { c.close(); }
        return out;
    }

    void setFav(long id, boolean f) {
        ContentValues v = new ContentValues(); v.put("fav", f ? 1 : 0);
        getWritableDatabase().update("books", v, "_id=?", new String[]{String.valueOf(id)});
    }
    void setProgress(long id, int page) {
        ContentValues v = new ContentValues(); v.put("last_page", page); v.put("last_opened", System.currentTimeMillis());
        getWritableDatabase().update("books", v, "_id=?", new String[]{String.valueOf(id)});
        getWritableDatabase().execSQL("UPDATE books SET finished=? WHERE _id=? AND finished=0 AND pages>1 AND ?>=pages-1",
                new Object[]{System.currentTimeMillis(), id, page});
    }
    void setPages(long id, int pages) {
        ContentValues v = new ContentValues(); v.put("pages", pages);
        getWritableDatabase().update("books", v, "_id=?", new String[]{String.valueOf(id)});
    }
    void rename(long id, String name) {
        ContentValues v = new ContentValues(); v.put("name", name);
        getWritableDatabase().update("books", v, "_id=?", new String[]{String.valueOf(id)});
    }
    void setShelf(long id, long shelf) {
        ContentValues v = new ContentValues(); v.put("shelf", shelf);
        getWritableDatabase().update("books", v, "_id=?", new String[]{String.valueOf(id)});
    }
    void removeBook(long id) {
        SQLiteDatabase d = getWritableDatabase();
        String[] a = {String.valueOf(id)};
        d.beginTransaction();
        try {
            d.delete("books", "_id=?", a);
            d.delete("bookmarks", "book=?", a);
            d.delete("annots", "book=?", a);
            d.setTransactionSuccessful();
        } finally { d.endTransaction(); }
    }

    List<Shelf> shelves() {
        Cursor c = getReadableDatabase().query("shelves", null, null, null, null, null, "pos, _id");
        List<Shelf> out = new ArrayList<>();
        try { while (c.moveToNext()) { Shelf s = new Shelf(); s.id = c.getLong(0); s.name = c.getString(1); s.icon = c.getInt(3); out.add(s); } }
        finally { c.close(); }
        return out;
    }
    void setShelfIcon(long id, int icon) {
        ContentValues v = new ContentValues(); v.put("icon", icon);
        getWritableDatabase().update("shelves", v, "_id=?", new String[]{String.valueOf(id)});
    }
    long addShelf(String name, int icon) {
        ContentValues v = new ContentValues(); v.put("name", name); v.put("icon", icon); v.put("pos", System.currentTimeMillis() / 1000);
        return getWritableDatabase().insert("shelves", null, v);
    }
    void renameShelf(long id, String name) {
        ContentValues v = new ContentValues(); v.put("name", name);
        getWritableDatabase().update("shelves", v, "_id=?", new String[]{String.valueOf(id)});
    }
    void deleteShelf(long id) {
        ContentValues v = new ContentValues(); v.put("shelf", 0);
        getWritableDatabase().update("books", v, "shelf=?", new String[]{String.valueOf(id)});
        getWritableDatabase().delete("shelves", "_id=?", new String[]{String.valueOf(id)});
    }

    // ---------- bookmarks ----------
    static class Mark { long id, book; String bookName, name = ""; int page; long ts; }
    boolean hasBookmark(long book, int page) {
        Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM bookmarks WHERE book=? AND page=?", new String[]{String.valueOf(book), String.valueOf(page)});
        try { return c.moveToFirst(); } finally { c.close(); }
    }
    void renameBookmark(long id, String name) {
        ContentValues v = new ContentValues(); v.put("name", name == null ? "" : name.trim());
        getWritableDatabase().update("bookmarks", v, "_id=?", new String[]{String.valueOf(id)});
    }
    void addBookmark(long book, int page, long ts) { addBookmark(book, page, ts, ""); }
    void addBookmark(long book, int page, long ts, String name) {
        if (hasBookmark(book, page)) return;
        ContentValues v = new ContentValues(); v.put("book", book); v.put("page", page); v.put("ts", ts); v.put("name", name == null ? "" : name.trim());
        getWritableDatabase().insert("bookmarks", null, v);
    }
    void removeBookmark(long book, int page) {
        getWritableDatabase().delete("bookmarks", "book=? AND page=?", new String[]{String.valueOf(book), String.valueOf(page)});
    }
    void removeBookmarkId(long id) { getWritableDatabase().delete("bookmarks", "_id=?", new String[]{String.valueOf(id)}); }
    /** book < 0: all books */
    List<Mark> bookmarks(long book) {
        String sql = "SELECT m._id, m.book, b.name, m.page, m.ts, m.name FROM bookmarks m JOIN books b ON b._id=m.book" + (book >= 0 ? " WHERE m.book=" + book : "") + " ORDER BY b.name COLLATE NOCASE, m.page";
        Cursor c = getReadableDatabase().rawQuery(sql, null);
        List<Mark> out = new ArrayList<>();
        try { while (c.moveToNext()) { Mark m = new Mark(); m.id = c.getLong(0); m.book = c.getLong(1); m.bookName = c.getString(2); m.page = c.getInt(3); m.ts = c.getLong(4); m.name = c.getString(5) == null ? "" : c.getString(5); out.add(m); } }
        finally { c.close(); }
        return out;
    }

    // ---------- highlights / notes ----------
    static class Annot { long id, book, ts; String bookName; int page; float x0, y0, x1, y1; int color; String note; }
    private Annot readAnnot(Cursor c) {
        Annot a = new Annot();
        a.id = c.getLong(0); a.book = c.getLong(1); a.page = c.getInt(2); a.x0 = c.getFloat(3); a.y0 = c.getFloat(4); a.x1 = c.getFloat(5); a.y1 = c.getFloat(6);
        a.color = c.getInt(7); a.note = c.getString(8); if (a.note == null) a.note = ""; a.ts = c.getLong(9); a.bookName = c.getString(10);
        return a;
    }
    long addAnnot(long book, int page, float x0, float y0, float x1, float y1, int color, String note, long ts) {
        ContentValues v = new ContentValues(); v.put("book", book); v.put("page", page);
        v.put("x0", x0); v.put("y0", y0); v.put("x1", x1); v.put("y1", y1); v.put("color", color); v.put("note", note); v.put("ts", ts);
        return getWritableDatabase().insert("annots", null, v);
    }
    void updateAnnot(long id, int color, String note) {
        ContentValues v = new ContentValues(); v.put("color", color); v.put("note", note);
        getWritableDatabase().update("annots", v, "_id=?", new String[]{String.valueOf(id)});
    }
    void deleteAnnot(long id) { getWritableDatabase().delete("annots", "_id=?", new String[]{String.valueOf(id)}); }
    Annot getAnnot(long id) {
        Cursor c = getReadableDatabase().rawQuery("SELECT a._id,a.book,a.page,a.x0,a.y0,a.x1,a.y1,a.color,a.note,a.ts,b.name FROM annots a JOIN books b ON b._id=a.book WHERE a._id=?", new String[]{String.valueOf(id)});
        try { return c.moveToFirst() ? readAnnot(c) : null; } finally { c.close(); }
    }
    List<Annot> annots(long book) {
        String sql = "SELECT a._id,a.book,a.page,a.x0,a.y0,a.x1,a.y1,a.color,a.note,a.ts,b.name FROM annots a JOIN books b ON b._id=a.book" + (book >= 0 ? " WHERE a.book=" + book : "") + " ORDER BY b.name COLLATE NOCASE, a.page, a.y0";
        Cursor c = getReadableDatabase().rawQuery(sql, null);
        List<Annot> out = new ArrayList<>();
        try { while (c.moveToNext()) out.add(readAnnot(c)); } finally { c.close(); }
        return out;
    }

    // ---------- reading log ----------
    static class Day { String day; int secs, pages; }
    void addLog(String day, int secs, int pages) {
        if (secs <= 0 && pages <= 0) return;
        SQLiteDatabase d = getWritableDatabase();
        d.execSQL("INSERT OR IGNORE INTO reading_log(day, secs, pages) VALUES(?,0,0)", new Object[]{day});
        d.execSQL("UPDATE reading_log SET secs=secs+?, pages=pages+? WHERE day=?", new Object[]{secs, pages, day});
    }
    void mergeLog(String day, int secs, int pages) {
        SQLiteDatabase d = getWritableDatabase();
        d.execSQL("INSERT OR IGNORE INTO reading_log(day, secs, pages) VALUES(?,0,0)", new Object[]{day});
        d.execSQL("UPDATE reading_log SET secs=MAX(secs,?), pages=MAX(pages,?) WHERE day=?", new Object[]{secs, pages, day});
    }
    List<Day> log() {
        Cursor c = getReadableDatabase().rawQuery("SELECT day, secs, pages FROM reading_log ORDER BY day", null);
        List<Day> out = new ArrayList<>();
        try { while (c.moveToNext()) { Day x = new Day(); x.day = c.getString(0); x.secs = c.getInt(1); x.pages = c.getInt(2); out.add(x); } }
        finally { c.close(); }
        return out;
    }
    /** completion timestamps (finished date, or last opened for books finished before this feature) */
    List<Long> finishedTimes() {
        Cursor c = getReadableDatabase().rawQuery("SELECT CASE WHEN finished>0 THEN finished ELSE last_opened END FROM books WHERE pages>1 AND (finished>0 OR (last_opened>0 AND last_page>=pages-1))", null);
        List<Long> out = new ArrayList<>();
        try { while (c.moveToNext()) out.add(c.getLong(0)); } finally { c.close(); }
        return out;
    }
    void setFinished(long id, long ts) {
        ContentValues v = new ContentValues(); v.put("finished", ts);
        getWritableDatabase().update("books", v, "_id=?", new String[]{String.valueOf(id)});
    }
    long finishedOf(long id) {
        Cursor c = getReadableDatabase().rawQuery("SELECT finished FROM books WHERE _id=?", new String[]{String.valueOf(id)});
        try { return c.moveToFirst() ? c.getLong(0) : 0; } finally { c.close(); }
    }
}
