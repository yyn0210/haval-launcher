package com.janeluo.launcher.hvacguard;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;

/**
 * 代写 home_widget_hvac_create 的 ContentProvider。
 *
 * 关键：本 APK targetSdk=22，配 platform 签名授予的 WRITE_SECURE_SETTINGS，
 * AOSP 9 SettingsProvider 对未知 System 键只告警（targetSdk<=22）而不抛
 * IllegalArgumentException，因此能写入 4038 上普通 targetSdk=28 应用写不了的这个键。
 *
 * 方法：
 *  - "assert"  → 写 2（屏蔽原车空调面板），返回 {value, ok}
 *  - "release" → 写 1（仅主桌面切回灵控球时用），返回 {value, ok}
 *  - "get"     → 只读，返回 {value}
 */
public class HvacGuardProvider extends ContentProvider {
    static final String KEY = "home_widget_hvac_create";
    static final String TAG = "HvacGuard";
    static final int VALUE_CREATED = 2;
    static final int VALUE_CLOSED = 1;

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        if (method == null) method = "get";
        if ("assert".equals(method) || "release".equals(method)) {
            int target = "release".equals(method) ? VALUE_CLOSED : VALUE_CREATED;
            try {
                Settings.System.putInt(getContext().getContentResolver(), KEY, target);
            } catch (Throwable t) {
                Log.e(TAG, "write " + KEY + "=" + target + " failed", t);
            }
            int value = read(getContext());
            out.putInt("value", value);
            out.putBoolean("ok", value == target);
            Log.i(TAG, method + " -> value=" + value + " ok=" + (value == target));
        } else {
            out.putInt("value", read(getContext()));
        }
        return out;
    }

    static int read(Context c) {
        try {
            return Settings.System.getInt(c.getContentResolver(), KEY, -1);
        } catch (Throwable t) {
            return -1;
        }
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) { return null; }

    @Override public String getType(Uri uri) { return null; }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }

    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }

    @Override public int update(Uri uri, ContentValues values, String selection,
            String[] selectionArgs) { return 0; }
}
