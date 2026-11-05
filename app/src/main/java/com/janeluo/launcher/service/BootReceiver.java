package com.janeluo.launcher.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.util.L;

/** 开机自启：恢复数据订阅与常驻服务（RECEIVE_BOOT_COMPLETED）。 */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || "android.intent.action.LOCKED_BOOT_COMPLETED".equals(action)) {
            L.i("boot completed — start LauncherService");
            try {
                context.startForegroundService(new Intent(context, LauncherService.class));
            } catch (Throwable t) {
                context.startService(new Intent(context, LauncherService.class));
            }
            DataHub.get().init(context);
        }
    }
}
