package io.github.zealler9560.googleregion;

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
import java.io.IOException;

/**
 * 极简只读 APK 文件提供器（零 AndroidX 依赖，替代 FileProvider）：
 * 仅暴露模块自有缓存目录 cache/updates/ 下的 .apk 文件，
 * 配合 FLAG_GRANT_READ_URI_PERMISSION 供系统安装器安全读取。
 */
public class UpdateApkProvider extends ContentProvider {

    public static final String AUTHORITY = "io.github.zealler9560.googleregion.updateapk";
    public static final String MIME_APK = "application/vnd.android.package-archive";
    public static final String SUBDIR = "updates";

    public static File updatesDir(Context ctx) {
        return new File(ctx.getCacheDir(), SUBDIR);
    }

    public static Uri uriFor(File apkFile) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(apkFile.getName())
                .build();
    }

    private File resolveApk(Uri uri) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null || uri == null) {
            throw new FileNotFoundException("Invalid context or uri");
        }
        String name = uri.getLastPathSegment();
        if (name == null || name.isEmpty()
                || name.contains("/") || name.contains("\\") || name.contains("..")
                || !name.toLowerCase(java.util.Locale.US).endsWith(".apk")) {
            throw new FileNotFoundException("Invalid apk name");
        }
        File dir = updatesDir(ctx);
        File target = new File(dir, name);
        try {
            String dirCanon = dir.getCanonicalPath();
            String targetCanon = target.getCanonicalPath();
            if (!targetCanon.startsWith(dirCanon + File.separator)) {
                throw new FileNotFoundException("Path escape denied");
            }
        } catch (IOException e) {
            throw new FileNotFoundException("Canonical path check failed");
        }
        if (!target.isFile()) {
            throw new FileNotFoundException("APK not found");
        }
        return target;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return MIME_APK;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File file;
        try {
            file = resolveApk(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = file.getName();
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = file.length();
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode == null || !"r".equals(mode)) {
            throw new SecurityException("Read-only provider");
        }
        File file = resolveApk(uri);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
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
