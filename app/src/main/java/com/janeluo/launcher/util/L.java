package com.janeluo.launcher.util;

import android.util.Log;

/** 轻量日志门面，统一 TAG 前缀。 */
public final class L {
    private static final String TAG = "H6Launcher";
    private static final boolean DEBUG = true;

    public static void d(String msg) { if (DEBUG) Log.d(TAG, msg); }
    public static void i(String msg) { Log.i(TAG, msg); }
    public static void w(String msg) { Log.w(TAG, msg); }
    public static void e(String msg, Throwable t) { Log.e(TAG, msg, t); }
    public static void e(String msg) { Log.e(TAG, msg); }

    private L() {}
}
