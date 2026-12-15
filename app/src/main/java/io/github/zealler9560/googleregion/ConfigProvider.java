package io.github.zealler9560.googleregion;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import java.util.Map;

/**
 * 配置通道（v2.3）：部分 ROM 上目标进程读不了模块的 shared_prefs
 * （SELinux 拦截，XSharedPreferences 拿到空表），语言开关等设置
 * 因此永远不生效。改走 ContentProvider Binder 通道：目标进程在
 * Application.attach 后 query 本 Provider 拿全量键值。
 * 只暴露区域伪装配置本身，无账号/隐私数据。
 */
public class ConfigProvider extends ContentProvider {

    public static final String AUTHORITY =
            "io.github.zealler9560.googleregion.config";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        MatrixCursor cursor = new MatrixCursor(new String[]{"key", "value"});
        try {
            SharedPreferences sp = getContext().getSharedPreferences(
                    RegionConfig.PREFS_NAME, android.content.Context.MODE_PRIVATE);
            for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                cursor.addRow(new Object[]{e.getKey(), String.valueOf(e.getValue())});
            }
        } catch (Throwable ignored) {
        }
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return "vnd.android.cursor.dir/config";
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
    public int update(Uri uri, ContentValues values, String selection,
                      String[] selectionArgs) {
        return 0;
    }
}
