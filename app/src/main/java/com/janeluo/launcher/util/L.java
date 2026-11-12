package com.janeluo.launcher.util;

import android.util.Log;

/** 轻量日志门面，统一 TAG 前缀。 */
public final class L {
    private static final String TAG = "H6Launcher";
    private static final boolean DEBUG = true;

    public static void d(String msg) {
        if (DEBUG) Log.d(TAG, msg);
        ProbeLog.log("D", msg);
    }
    public static void i(String msg) { Log.i(TAG, msg); ProbeLog.log("I", msg); }
    public static void w(String msg) { Log.w(TAG, msg); ProbeLog.log("W", msg); }
    public static void e(String msg, Throwable t) { Log.e(TAG, msg, t); ProbeLog.log("E", msg, t); }
    public static void e(String msg) { Log.e(TAG, msg); ProbeLog.log("E", msg); }

    private L() {}
}
