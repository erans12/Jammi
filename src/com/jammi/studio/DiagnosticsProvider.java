package com.jammi.studio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/**
 * Read-only access to diagnostics reports for the Share sheet. Not exported: another app can read a report only
 * through the one-time URI grant of the share intent. Serves plain file names from cache/diagnostics and nothing else.
 */
public final class DiagnosticsProvider extends ContentProvider {
    static final String DIR = "diagnostics";

    static String authority(android.content.Context c) { return c.getPackageName() + ".diagnostics"; }

    static File dir(android.content.Context c) { return new File(c.getCacheDir(), DIR); }

    static Uri uri(android.content.Context c, File f) { return new Uri.Builder().scheme("content").authority(authority(c)).appendPath(f.getName()).build(); }

    File file(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (uri.getPathSegments().size() != 1 || !DiagText.safeReportName(name)) throw new FileNotFoundException("not a diagnostics report");
        File f = new File(dir(getContext()), name);
        if (!f.isFile()) throw new FileNotFoundException(name);
        return f;
    }

    @Override public boolean onCreate() { Diag.init(getContext().getFilesDir()); return true; }

    /** 0.11 sprint: which app read which report and how large it was, so an empty file at the receiver can be traced. */
    static void logAccess(String op, String caller, File f) { Diag.log("app", "diagnostics-provider", "op", op, "caller", caller, "file", f.getName(), "bytes", f.length()); }

    String caller() { try { String p = getCallingPackage(); return p == null ? "?" : p; } catch (RuntimeException e) { return "?"; } }

    @Override public String getType(Uri uri) { return "text/plain"; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && !mode.equals("r")) throw new SecurityException("read-only");
        File f = file(uri);
        logAccess("open", caller(), f);
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        File f;
        try { f = file(uri); } catch (FileNotFoundException e) { Diag.log("app", "diagnostics-provider", "op", "query", "caller", caller(), "error", String.valueOf(e)); return null; }
        logAccess("query", caller(), f);
        String[] cols = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor c = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) row[i] = OpenableColumns.DISPLAY_NAME.equals(cols[i]) ? f.getName() : OpenableColumns.SIZE.equals(cols[i]) ? (Object) f.length() : null;
        c.addRow(row);
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException("read-only"); }

    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException("read-only"); }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException("read-only"); }
}
