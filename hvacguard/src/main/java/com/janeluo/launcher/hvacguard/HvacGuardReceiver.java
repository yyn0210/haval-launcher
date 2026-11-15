package com.janeluo.launcher.hvacguard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.util.Log;

/**
 * 诊断入口（adb / 主桌面探针）：
 *   adb shell am broadcast -a com.janeluo.launcher.hvacguard.ACTION_ASSERT
 *   adb shell am broadcast -a com.janeluo.launcher.hvacguard.ACTION_GET
 * 只暴露 assert(2)/get，不暴露 release(1)。
 */
public class HvacGuardReceiver extends BroadcastReceiver {
    static final String ACTION_ASSERT = "com.janeluo.launcher.hvacguard.ACTION_ASSERT";
    static final String ACTION_GET = "com.janeluo.launcher.hvacguard.ACTION_GET";

    @Override public void onReceive(Context c, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        int value = HvacGuardProvider.read(c);
        if (ACTION_ASSERT.equals(action)) {
            try {
                Settings.System.putInt(c.getContentResolver(),
                        HvacGuardProvider.KEY, HvacGuardProvider.VALUE_CREATED);
            } catch (Throwable t) {
                Log.e(HvacGuardProvider.TAG, "broadcast assert failed", t);
            }
            value = HvacGuardProvider.read(c);
        }
        Log.i(HvacGuardProvider.TAG, "broadcast " + action + " value=" + value);
    }
}
