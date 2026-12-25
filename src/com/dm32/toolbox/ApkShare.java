package com.dm32.toolbox;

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
 * 只干一件事：把 cache 里下好的安装包用 content:// 交给系统安装器。
 * targetSdk 33 早就不给 file:// 了（FileUriExposedException），而本项目不带 AndroidX，
 * 用不了 support 的 FileProvider，所以这里自己写一个最小实现：只放开 cache 目录、只读。
 */
public class ApkShare extends ContentProvider {

    public static final String AUTH = "com.dm32.toolbox.apk";

    /** 安装包在 cache 里叫 fileName，这里给出对应的 content:// 地址。 */
    public static Uri uriFor(String fileName) {
        return Uri.parse("content://" + AUTH + "/" + fileName);
    }

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = file(uri);
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override public Cursor query(Uri uri, String[] projection, String sel, String[] selArgs, String sort) {
        File f = file(uri);
        String[] cols = projection != null && projection.length > 0
                ? projection : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            row[i] = OpenableColumns.SIZE.equals(cols[i]) ? (Object) f.length() : (Object) f.getName();
        }
        c.addRow(row);
        return c;
    }

    private File file(Uri uri) {
        String n = uri.getLastPathSegment();
        if (n == null || n.contains("/") || n.contains("..")) throw new IllegalArgumentException("bad name");
        return new File(getContext().getCacheDir(), n);
    }

    @Override public Uri insert(Uri uri, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
