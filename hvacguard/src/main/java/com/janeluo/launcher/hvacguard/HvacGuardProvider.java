package com.janeluo.launcher.hvacguard;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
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
 *
 * 调用方校验（2026-11-18 修正）：
 *  旧版用 signature 级自定义权限保护 provider。但 Android 只在「请求方安装时」
 *  解析并授予签名权限：若主桌面先装、guard 后装，主桌面拿不到 GUARD 授权，
 *  ContentResolver.call 直接 SecurityException —— 表现为屏蔽静默失效。
 *  改为 provider 不设权限，在 call() 内按「调用方包名 + 与 guard 同签名」校验：
 *  包名唯一且同平台签名，效果等价，且不再依赖安装顺序。
 *  root/system/shell（adb 诊断）直接放行。
 */
public class HvacGuardProvider extends ContentProvider {
    static final String KEY = "home_widget_hvac_create";
    static final String TAG = "HvacGuard";
    static final int VALUE_CREATED = 2;
    static final int VALUE_CLOSED = 1;
    /** 唯一允许的第三方调用方：主桌面。 */
    static final String LAUNCHER_PACKAGE = "com.janeluo.launcher";

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        if (!callerAllowed()) {
            out.putBoolean("denied", true);
            out.putInt("value", read(getContext()));
            Log.w(TAG, "call denied: uid=" + Binder.getCallingUid() + " method=" + method);
            return out;
        }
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

    /**
     * 调用方校验：root/system/shell 放行；其他必须是主桌面包名，且与本 APK 同签名。
     * 这样即使签名权限没在安装时授予，也不会阻断正常调用。
     */
    private boolean callerAllowed() {
        int uid = Binder.getCallingUid();
        if (uid == 0 || uid == 1000 || uid == 2000) return true; // root / system / shell
        Context c = getContext();
        if (c == null) return false;
        try {
            PackageManager pm = c.getPackageManager();
            String[] pkgs = pm.getPackagesForUid(uid);
            if (pkgs == null) return false;
            for (String pkg : pkgs) {
                if (LAUNCHER_PACKAGE.equals(pkg)) {
                    return pm.checkSignatures(pkg, c.getPackageName())
                            == PackageManager.SIGNATURE_MATCH;
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "caller check failed", t);
        }
        return false;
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
