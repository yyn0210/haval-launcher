package com.janeluo.launcher.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.util.HomeSwitcher;
import com.janeluo.launcher.util.L;

/**
 * 开机自启：恢复数据订阅与常驻服务（RECEIVE_BOOT_COMPLETED）。
 *
 * 2026-11-09：与灵控球一致——用户选过「设为默认桌面」时，开机重新申明首选 HOME 并把桌面拉到前台，
 * 避免 ROM 清掉偏好或先起了原桌面。未 opt-in（点过「暂不」/已切回灵控球）不做任何抢占。
 */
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
            ensureHomeOnBoot(context);
        }
    }

    private void ensureHomeOnBoot(Context context) {
        try {
            if (!HomeSwitcher.optedIn(context)) return;
            HomeSwitcher.applyOnBoot(context);
            Intent home = new Intent(context, HomeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            // BOOT_COMPLETED 在系统桌面起来之后才下发，这里是「补一刀」，保证落在简洛桌面
            context.startActivity(home);
            L.i("boot: start HomeActivity (default home opt-in)");
        } catch (Throwable t) {
            L.e("boot ensure home", t);
        }
    }
}
