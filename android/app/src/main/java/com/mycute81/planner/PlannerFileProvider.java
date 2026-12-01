package com.mycute81.planner;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * 카메라로 찍은 사진을 파일 URI 대신 content:// URI로 건네주기 위한 아주 작은 제공자입니다.
 * (안드로이드 7 이상에서는 카메라 앱에 file:// 경로를 주면 FileUriExposedException이 납니다)
 *
 * - 사진은 앱 캐시 폴더(cache/capture)에만 잠깐 쓰이고, 시스템이 정리합니다.
 * - manifest에 exported=false + grantUriPermissions=true로 등록해 두고,
 *   MainActivity가 ACTION_IMAGE_CAPTURE 인텐트에 읽기/쓰기 권한을 붙여 카메라 앱에만 열어 줍니다.
 */
public class PlannerFileProvider extends ContentProvider {

    public static final String AUTHORITY = "com.mycute81.planner.files";

    public static Uri uriFor(File file) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(file.getName())
                .build();
    }

    private File fileFor(Uri uri) {
        String name = (uri != null && uri.getLastPathSegment() != null) ? uri.getLastPathSegment() : "photo.jpg";
        name = name.replace('/', '_').replace("..", "_");
        Context ctx = getContext();
        File base = (ctx != null) ? ctx.getCacheDir() : new File("/data/local/tmp");
        File dir = new File(base, "capture");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, name);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f = fileFor(uri);
        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{ OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE };
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = f.getName();
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.length();
            else row[i] = null;
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return "image/jpeg";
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

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = fileFor(uri);
        return ParcelFileDescriptor.open(f,
                ParcelFileDescriptor.MODE_READ_WRITE
                        | ParcelFileDescriptor.MODE_CREATE
                        | ParcelFileDescriptor.MODE_TRUNCATE);
    }
}
