package com.janeluo.launcher.ui;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.util.L;

/**
 * 桌面协同广播（SYS-03 DockReceiver 同集合）：
 * CLOSE_CUSTOM_VIEW / CLOSE_SYSTEM_DIALOGS → 收起全部浮层；
 * CHANGE_HOME_COMPONENT → 若切回原桌面则收起浮层；
 * INSTALL/UNINSTALL_SHORTCUT（APP-05，含 com.android.launcher.action.* 兼容）→ 快捷方式写库；
 * USB/媒体挂载 → 通知壁纸 U 盘来源刷新。
 */
public class DockReceiver extends BroadcastReceiver {
    public static final String CHANGE_HOME = "com.gwm.app.gwmscenelauncher.CHANGE_HOME_COMPONENT";
    public static final int EVENT_USB_REFRESH = 431;

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        L.i("DockReceiver: " + action);
        switch (action) {
            case "com.gwm.intent.action.CLOSE_CUSTOM_VIEW":
            case "com.gwm.intent.action.CLOSE_APP":
            case Intent.ACTION_CLOSE_SYSTEM_DIALOGS:
                EventCenter.sendEvent(429, action); // 429=关闭浮层（进程内约定）
                break;
            case CHANGE_HOME:
                ComponentName target = intent.getParcelableExtra("component");
                if (target != null && !"com.janeluo.launcher".equals(target.getPackageName())) {
                    EventCenter.sendEvent(429, action);
                }
                break;
            case "com.gwm.voice.action.DOCK_CLICK":
            case "com.android.systemui.intent.action.DOCK_CLICK":
                // 语音助手唤醒通道①：原车 Dock / 系统 UI 语音按钮
                handleDockClick(context, intent);
                break;
            case "com.gwm.dynamiclauncher.action.INSTALL_SHORTCUT":
            case "com.android.launcher.action.INSTALL_SHORTCUT":
                handleInstallShortcut(context, intent);
                break;
            case "com.gwm.dynamiclauncher.action.UNINSTALL_SHORTCUT":
            case "com.android.launcher.action.UNINSTALL_SHORTCUT":
                handleUninstallShortcut(context, intent);
                break;
            case Intent.ACTION_MEDIA_MOUNTED:
            case "android.hardware.usb.action.USB_DEVICE_ATTACHED":
                EventCenter.sendEvent(EVENT_USB_REFRESH, null);
                break;
            default: break;
        }
    }

    /** 语音入口广播：转给语音助手（通道①），并把 icon_type 记进诊断。 */
    private void handleDockClick(Context ctx, Intent intent) {
        try {
            com.janeluo.launcher.voice.VoiceAssistant va =
                    com.janeluo.launcher.voice.VoiceAssistant.get();
            va.init(ctx);
            va.start();
            String iconType = intent.getStringExtra("icon_type");
            if (iconType == null) iconType = intent.getStringExtra("iconType");
            va.wakeFromDock(intent.getAction(), iconType);
        } catch (Throwable t) {
            L.e("dock click -> voice", t);
        }
    }

    /** 快捷方式写库：extras INTENT/NAME/ICON（itemType=1 写 favorites，默认页首个空位） */
    private void handleInstallShortcut(Context ctx, Intent intent) {
        try {
            Intent launch = intent.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT);
            String name = intent.getStringExtra(Intent.EXTRA_SHORTCUT_NAME);
            android.graphics.Bitmap icon = intent.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON);
            if (launch == null) return;
            String pkg = launch.getPackage() != null ? launch.getPackage()
                    : (launch.getComponent() != null ? launch.getComponent().getPackageName() : "");
            com.janeluo.launcher.persist.LauncherDb db = com.janeluo.launcher.persist.LauncherDb.get(ctx);
            com.janeluo.launcher.persist.LauncherDb.Favorite f = new com.janeluo.launcher.persist.LauncherDb.Favorite();
            f.itemType = 1;
            f.title = name != null ? name : pkg;
            f.intent = launch.toUri(0);
            byte[] blob = null;
            if (icon != null) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                icon.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, bos);
                blob = bos.toByteArray();
            }
            f.icon = blob;
            f.spanX = 1; f.spanY = 1;
            int maxScreen = db.maxScreen();
            int[] pos = findFirstFree(ctx, maxScreen, 1, 1);
            f.screen = pos[0]; f.cellX = pos[1]; f.cellY = pos[2];
            db.insertFavorite(f);
            EventCenter.sendEvent(430, "shortcut_installed"); // 430=布局外部变更（进程内约定）
        } catch (Throwable t) {
            L.e("install shortcut", t);
        }
    }

    /** 找默认页/末页首个空位（简化：逐页扫描 favorites 格位） */
    private int[] findFirstFree(Context ctx, int maxScreen, int sx, int sy) {
        com.janeluo.launcher.persist.LauncherDb db = com.janeluo.launcher.persist.LauncherDb.get(ctx);
        boolean[][] occ = new boolean[4][12];
        for (com.janeluo.launcher.persist.LauncherDb.Favorite f : db.loadFavorites()) {
            for (int y = f.cellY; y < Math.min(4, f.cellY + Math.max(1, f.spanY)); y++)
                for (int x = f.cellX; x < Math.min(12, f.cellX + Math.max(1, f.spanX)); x++)
                    if (y < 4 && x < 12) occ[y][x] = true;
        }
        for (int s = 0; s <= maxScreen; s++) {
            for (int y = 0; y + sy <= 4; y++)
                for (int x = 0; x + sx <= 12; x++) {
                    boolean free = true;
                    for (int yy = y; yy < y + sy && free; yy++)
                        for (int xx = x; xx < x + sx && free; xx++) free = !occ[yy][xx];
                    if (free) return new int[]{s, x, y};
                }
        }
        return new int[]{maxScreen + 1, 0, 0};
    }

    private void handleUninstallShortcut(Context ctx, Intent intent) {
        try {
            String name = intent.getStringExtra(Intent.EXTRA_SHORTCUT_NAME);
            if (name == null) return;
            android.net.Uri uri = android.net.Uri.parse("content://" + com.janeluo.launcher.persist.LauncherProvider.AUTHORITY + "/favorites");
            ctx.getContentResolver().delete(uri, "itemType=1 AND title=?", new String[]{name});
        } catch (Throwable t) {
            L.e("uninstall shortcut", t);
        }
    }
}
