package com.ylc.anyphone;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Indirilen guncelleme APK'sini kurulum ekranina paylasmak icin kucuk bir saglayici.
 * (FileProvider yerine, ek bagimlilik olmadan.)
 */
public class ApkProvider extends ContentProvider {

    public static final String AUTHORITY = "com.ylc.anyphone.apk";
    public static final String FILE_NAME = "update.apk";

    public static File apkFile(Context c) {
        return new File(c.getCacheDir(), FILE_NAME);
    }

    public static Uri uri() {
        return Uri.parse("content://" + AUTHORITY + "/" + FILE_NAME);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context c = getContext();
        if (c == null) throw new FileNotFoundException("context yok");
        return ParcelFileDescriptor.open(apkFile(c), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
