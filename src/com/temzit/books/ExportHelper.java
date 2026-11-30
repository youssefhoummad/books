package com.temzit.books;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Exports a copy of a book with its highlights, notes and bookmarks as real PDF annotations. */
final class ExportHelper {
    static final int REQ = 91;
    private static Db.Book pending;
    private static volatile boolean cancel;
    private static volatile boolean running;
    private static final Handler H = new Handler(Looper.getMainLooper());

    static void start(Activity a, Db.Book book) {
        if (running) { Toast.makeText(a, "التصدير جارٍ الآن", Toast.LENGTH_SHORT).show(); return; }
        Db db = new Db(a);
        boolean none;
        try { none = db.annots(book.id).isEmpty() && db.bookmarks(book.id).isEmpty(); } finally { db.close(); }
        if (none) {
            Toast.makeText(a, "لا توجد تمييزات أو علامات لتصديرها", Toast.LENGTH_LONG).show();
            return;
        }
        pending = book;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        String n = U.disp(book.name).replaceAll("[\\\\/:*?\"<>|]", " ").trim();
        if (n.toLowerCase().endsWith(".pdf")) n = n.substring(0, n.length() - 4);
        i.putExtra(Intent.EXTRA_TITLE, n + " (بالتمييزات).pdf");
        try { a.startActivityForResult(i, REQ); }
        catch (Exception e) { Toast.makeText(a, "تعذر فتح نافذة الحفظ", Toast.LENGTH_LONG).show(); }
    }

    /** Returns true if the result was ours. */
    static boolean onResult(final Activity a, int req, int res, Intent data) {
        if (req != REQ) return false;
        final Db.Book book = pending; pending = null;
        if (res != Activity.RESULT_OK || data == null || data.getData() == null || book == null) return true;
        run(a, book, data.getData());
        return true;
    }

    private static void run(final Activity a, final Db.Book book, final Uri dst) {
        // never write into the book itself (that would destroy the original)
        if (dst.toString().equals(book.uri)) { Toast.makeText(a, "اختر اسمًا أو مكانًا مختلفًا عن الملف الأصلي", Toast.LENGTH_LONG).show(); return; }
        Db db = new Db(a);
        List<Db.Annot> an; List<Db.Mark> mk;
        try { an = db.annots(book.id); mk = db.bookmarks(book.id); } finally { db.close(); }
        final List<PdfExport.Hl> hls = new ArrayList<>();
        for (Db.Annot x : an) {
            PdfExport.Hl h = new PdfExport.Hl();
            h.page = x.page; h.x0 = x.x0; h.y0 = x.y0; h.x1 = x.x1; h.y1 = x.y1; h.color = x.color;
            h.note = x.note == null ? "" : x.note;
            hls.add(h);
        }
        final List<PdfExport.Mk> mks = new ArrayList<>();
        for (Db.Mark x : mk) {
            PdfExport.Mk m = new PdfExport.Mk();
            m.page = x.page; m.name = x.name == null ? "" : x.name;
            mks.add(m);
        }
        cancel = false; running = true;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = U.dp(a, 22);
        box.setPadding(p, U.dp(a, 8), p, 0);
        final TextView msg = new TextView(a);
        msg.setText("جارٍ تجهيز النسخة…"); msg.setTextSize(15); msg.setTextColor(U.INK);
        box.addView(msg);
        final ProgressBar pb = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(1000);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.topMargin = U.dp(a, 16);
        box.addView(pb, pp);
        final AlertDialog pd = new AlertDialog.Builder(a, U.dialogTheme())
                .setTitle("تصدير نسخة").setView(box).setCancelable(false)
                .setNegativeButton("إلغاء", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) { cancel = true; } }).create();
        pd.show(); U.rtlDialog(pd);

        final PdfExport.Progress pr = new PdfExport.Progress() {
            @Override public void on(final long done, final long total) {
                H.post(new Runnable() { @Override public void run() {
                    pb.setProgress(total <= 0 ? 0 : (int) (1000L * done / total)); } });
            }
            @Override public boolean cancelled() { return cancel; }
        };
        new Thread(new Runnable() { @Override public void run() {
            String outcome = "ok";
            boolean fallback = false;
            try {
                try {
                    ParcelFileDescriptor pfd = ReaderActivity.open(a, book.uri);
                    try {
                        FileInputStream in = new FileInputStream(pfd.getFileDescriptor());
                        OutputStream os = a.getContentResolver().openOutputStream(dst, "wt");
                        if (os == null) throw new java.io.IOException("no output");
                        try { PdfExport.incremental(PdfExport.channelSrc(in.getChannel()), os, hls, mks, "العلامات", pr); os.flush(); }
                        finally { os.close(); }
                    } finally { try { pfd.close(); } catch (Exception ignore) { } }
                } catch (PdfExport.Cancelled c) { throw c;
                } catch (final Exception e) {
                    if (cancel) throw new PdfExport.Cancelled();
                    fallback = true;
                    H.post(new Runnable() { @Override public void run() { msg.setText("الملف لا يقبل الإضافة المباشرة، سيُحوَّل إلى صور مع التمييزات…"); } });
                    imageFallback(a, book, dst, hls, mks, pr);
                }
            } catch (PdfExport.Cancelled c) { outcome = "cancel";
            } catch (Throwable e) { outcome = "fail"; }
            final String oc = outcome; final boolean fb = fallback;
            if (!oc.equals("ok")) { try { android.provider.DocumentsContract.deleteDocument(a.getContentResolver(), dst); } catch (Throwable ignore) { } }
            running = false;
            H.post(new Runnable() { @Override public void run() {
                try { pd.dismiss(); } catch (Exception ignore) { }
                if (a.isFinishing()) return;
                if (oc.equals("cancel")) { Toast.makeText(a, "أُلغي التصدير", Toast.LENGTH_SHORT).show(); return; }
                if (oc.equals("fail")) { Toast.makeText(a, "تعذر التصدير", Toast.LENGTH_LONG).show(); return; }
                done(a, dst, fb);
            } });
        } }).start();
    }

    private static void imageFallback(Activity a, Db.Book book, Uri dst, List<PdfExport.Hl> hls, List<PdfExport.Mk> mks, PdfExport.Progress pr) throws Exception {
        ParcelFileDescriptor pfd = ReaderActivity.open(a, book.uri);
        final PdfRenderer r = new PdfRenderer(pfd);
        try {
            PdfExport.PageSource ps = new PdfExport.PageSource() {
                @Override public int count() { return r.getPageCount(); }
                @Override public PdfExport.PageImg get(int i) {
                    PdfRenderer.Page pg = r.openPage(i);
                    try {
                        int w = 1240, h = Math.max(1, Math.round(1240f * pg.getHeight() / pg.getWidth()));
                        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                        bm.eraseColor(Color.WHITE);
                        pg.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        ByteArrayOutputStream bo = new ByteArrayOutputStream();
                        bm.compress(Bitmap.CompressFormat.JPEG, 85, bo);
                        bm.recycle();
                        PdfExport.PageImg pi = new PdfExport.PageImg();
                        pi.jpeg = bo.toByteArray(); pi.wpx = w; pi.hpx = h;
                        return pi;
                    } finally { pg.close(); }
                }
            };
            OutputStream os = a.getContentResolver().openOutputStream(dst, "wt");
            if (os == null) throw new java.io.IOException("no output");
            try { PdfExport.imagePdf(ps, os, hls, mks, "العلامات", pr); os.flush(); } finally { os.close(); }
        } finally { try { r.close(); } catch (Exception ignore) { } try { pfd.close(); } catch (Exception ignore) { } }
    }

    private static void done(final Activity a, final Uri dst, boolean fallback) {
        String t = "حُفظت النسخة الجديدة. الملف الأصلي لم يتغير.";
        if (fallback) t += "\n\nتنبيه: حُوِّلت الصفحات إلى صور، فلا يمكن تحديد النص في هذه النسخة وقد يكبر حجمها.";
        AlertDialog d = new AlertDialog.Builder(a, U.dialogTheme())
                .setTitle("تم التصدير").setMessage(t)
                .setPositiveButton("مشاركة", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) {
                        Intent s = new Intent(Intent.ACTION_SEND);
                        s.setType("application/pdf");
                        s.putExtra(Intent.EXTRA_STREAM, dst);
                        s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        try { a.startActivity(Intent.createChooser(s, "مشاركة")); } catch (Exception e) { }
                    } })
                .setNegativeButton("حسنًا", null).create();
        d.show(); U.rtlDialog(d);
    }

    // ---------- batch export of whole books into a chosen folder ----------
    static final int REQ_ALL = 92, REQ_NOTED = 93;

    static void pickFolder(Activity a, int req) {
        if (running) { Toast.makeText(a, "التصدير جارٍ الآن", Toast.LENGTH_SHORT).show(); return; }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try { a.startActivityForResult(i, req); }
        catch (Exception e) { Toast.makeText(a, "لا يوجد تطبيق لاختيار المجلدات", Toast.LENGTH_LONG).show(); }
    }

    static boolean onFolderResult(final Activity a, int req, int res, Intent data) {
        if (req != REQ_ALL && req != REQ_NOTED) return false;
        if (res != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        runBatch(a, data.getData(), req == REQ_NOTED);
        return true;
    }

    private static String safeName(String n) {
        n = n.replaceAll("[\\\\/:*?\"<>|]", " ").replaceAll("\\s+", " ").trim();
        if (n.isEmpty()) n = "كتاب";
        if (n.length() > 100) n = n.substring(0, 100).trim();
        return n;
    }

    private static void runBatch(final Activity a, final Uri tree, final boolean noted) {
        Db db = new Db(a);
        final List<Db.Book> books = new ArrayList<>();
        final java.util.HashMap<Long, List<PdfExport.Hl>> hmap = new java.util.HashMap<>();
        final java.util.HashMap<Long, List<PdfExport.Mk>> mmap = new java.util.HashMap<>();
        try {
            for (Db.Book b : db.books(-1)) {
                List<PdfExport.Hl> hl = new ArrayList<>(); List<PdfExport.Mk> mk = new ArrayList<>();
                for (Db.Annot x : db.annots(b.id)) {
                    PdfExport.Hl h = new PdfExport.Hl();
                    h.page = x.page; h.x0 = x.x0; h.y0 = x.y0; h.x1 = x.x1; h.y1 = x.y1; h.color = x.color; h.note = x.note == null ? "" : x.note;
                    hl.add(h);
                }
                for (Db.Mark x : db.bookmarks(b.id)) {
                    PdfExport.Mk m = new PdfExport.Mk(); m.page = x.page; m.name = x.name == null ? "" : x.name; mk.add(m);
                }
                if (noted && hl.isEmpty() && mk.isEmpty()) continue;
                books.add(b); hmap.put(b.id, hl); mmap.put(b.id, mk);
            }
        } finally { db.close(); }
        if (books.isEmpty()) { Toast.makeText(a, noted ? "لا توجد كتب فيها تمييزات أو علامات" : "المكتبة فارغة", Toast.LENGTH_LONG).show(); return; }

        cancel = false; running = true;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = U.dp(a, 22);
        box.setPadding(p, U.dp(a, 8), p, 0);
        final TextView msg = new TextView(a);
        msg.setText("جارٍ التجهيز…"); msg.setTextSize(15); msg.setTextColor(U.INK);
        box.addView(msg);
        final ProgressBar pb = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(books.size());
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.topMargin = U.dp(a, 16);
        box.addView(pb, pp);
        final AlertDialog pd = new AlertDialog.Builder(a, U.dialogTheme())
                .setTitle(noted ? "تصدير الكتب ذات التمييزات والعلامات" : "تصدير كل الكتب").setView(box).setCancelable(false)
                .setNegativeButton("إلغاء", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) { cancel = true; } }).create();
        pd.show(); U.rtlDialog(pd);

        new Thread(new Runnable() { @Override public void run() {
            int ok = 0, fb = 0, bad = 0; boolean stopped = false; String folderName = "";
            try {
                android.content.ContentResolver cr = a.getContentResolver();
                Uri root = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree));
                String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH-mm", java.util.Locale.US).format(new java.util.Date());
                folderName = (noted ? "مكتبة - كتب بالتمييزات " : "مكتبة - كل الكتب ") + stamp;
                Uri dir = android.provider.DocumentsContract.createDocument(cr, root, android.provider.DocumentsContract.Document.MIME_TYPE_DIR, folderName);
                if (dir == null) throw new java.io.IOException("no folder");
                java.util.HashSet<String> used = new java.util.HashSet<>();
                int idx = 0;
                for (final Db.Book b : books) {
                    if (cancel) { stopped = true; break; }
                    idx++;
                    final int fi = idx; final String nm = U.disp(b.name);
                    H.post(new Runnable() { @Override public void run() { msg.setText(fi + " / " + books.size() + "\n" + nm); pb.setProgress(fi - 1); } });
                    String base = safeName(nm), name = base; int k = 2;
                    while (!used.add(name.toLowerCase())) name = base + " (" + (k++) + ")";
                    Uri out = null;
                    try {
                        out = android.provider.DocumentsContract.createDocument(cr, dir, "application/pdf", name + ".pdf");
                        if (out == null) throw new java.io.IOException("create");
                        if (!noted) {
                            ParcelFileDescriptor pfd = ReaderActivity.open(a, b.uri);
                            try (FileInputStream in = new FileInputStream(pfd.getFileDescriptor()); OutputStream os = cr.openOutputStream(out, "wt")) {
                                byte[] buf = new byte[65536]; int r;
                                while ((r = in.read(buf)) > 0) { os.write(buf, 0, r); if (cancel) throw new PdfExport.Cancelled(); }
                            } finally { try { pfd.close(); } catch (Exception ignore) { } }
                        } else {
                            final PdfExport.Progress pr = new PdfExport.Progress() {
                                @Override public void on(long d, long t) { }
                                @Override public boolean cancelled() { return cancel; } };
                            try {
                                ParcelFileDescriptor pfd = ReaderActivity.open(a, b.uri);
                                try (FileInputStream in = new FileInputStream(pfd.getFileDescriptor()); OutputStream os = cr.openOutputStream(out, "wt")) {
                                    PdfExport.incremental(PdfExport.channelSrc(in.getChannel()), os, hmap.get(b.id), mmap.get(b.id), "العلامات", pr);
                                } finally { try { pfd.close(); } catch (Exception ignore) { } }
                            } catch (PdfExport.Cancelled c) { throw c;
                            } catch (Exception e) {
                                if (cancel) throw new PdfExport.Cancelled();
                                imageFallback(a, b, out, hmap.get(b.id), mmap.get(b.id), pr);
                                fb++;
                            }
                        }
                        ok++;
                    } catch (PdfExport.Cancelled c) {
                        stopped = true;
                        if (out != null) try { android.provider.DocumentsContract.deleteDocument(cr, out); } catch (Throwable ignore) { }
                        break;
                    } catch (Throwable e) {
                        bad++;
                        if (out != null) try { android.provider.DocumentsContract.deleteDocument(cr, out); } catch (Throwable ignore) { }
                    }
                }
            } catch (Throwable e) { bad = books.size() - ok; }
            running = false;
            final int fok = ok, ffb = fb, fbad = bad; final boolean fst = stopped; final String fn = folderName;
            H.post(new Runnable() { @Override public void run() {
                try { pd.dismiss(); } catch (Exception ignore) { }
                if (a.isFinishing()) return;
                String t = "صُدِّر " + fok + " من " + books.size() + " كتاب إلى المجلد:\n" + fn;
                if (fst) t += "\n\nأُوقف التصدير قبل الانتهاء.";
                if (ffb > 0) t += "\n\n" + ffb + " كتاب حُوِّل إلى صور مع التمييزات لأن ملفه لا يقبل الإضافة المباشرة (لا يمكن تحديد النص فيه).";
                if (fbad > 0) t += "\n\nتعذر تصدير " + fbad + " كتاب (الملف غير موجود أو لا يمكن قراءته).";
                if (!noted) t += "\n\nالنسخ مطابقة للملفات الأصلية.";
                AlertDialog d = new AlertDialog.Builder(a, U.dialogTheme()).setTitle(fok == 0 ? "تعذر التصدير" : "تم التصدير").setMessage(t)
                        .setPositiveButton("حسنًا", null).create();
                d.show(); U.rtlDialog(d);
            } });
        } }).start();
    }
}
