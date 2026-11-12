package com.janeluo.launcher.data;

import android.content.Context;
import android.provider.Settings;

import com.janeluo.launcher.util.L;

/**
 * 首页空调组件登记（2026-11-11，屏蔽原车空调面板的唯一有效机制）。
 *
 * 实车触发链（1920×720 / 4038，adb 日志实证）：
 *  桌面组件写空调 → ECU 把 FUNCTION_HVAC_HMI_DISPLAY 置 2 →
 *  GwmVehicle 的值回调读 Settings.System.home_widget_hvac_create：
 *    !=2（当前=1）→ enterHvacByEnginePowerState → 拉起 com.gwmv3.vehicle HvacActivity；
 *    ==2 且非息屏/TOD/状态栏展开 → 不拉面板（GwmVehicle "hvacWidgetStatus = 2" 实测）。
 *
 * 灵控球同源：SceneManagerV3V3E.openHvacWindow() 写 2、closeHvacWindow() 写 1。
 *
 * 权限现实：SettingsProvider 对未知 System 键只放行 system/shell/root 或 priv-app
 * （warnOrThrowForUndesiredSecureSettingsMutationForTargetSdk）。普通 platform 签名
 * APK 写入会抛 IllegalArgumentException（灵控球能写是因为 sharedUserId=system）。
 * 因此本写入是 best-effort；当前交付以一次性
 *   adb shell settings put system home_widget_hvac_create 2
 * 预置为准（settings DB 持久，重启不丢），onResume 的写 2 在 priv-app/sharedUserId
 * 形态下会自动接管。注意绝不能写 1：写 1 就会恢复弹面板。
 *
 * 已废弃路径（实车证伪，勿再加回）：
 *  - gwmv3.intent.sidemenu_showing 是 protected broadcast，普通应用发送被 SecurityException 拒；
 *  - com.gwm.app.hvac 在本固件不存在，CLOSE_CUSTOM_VIEW 无人接收。
 */
public final class HvacWidgetBridge {
    /** 原车 Settings.System 键：首页空调组件是否已创建（2=已创建，1=关闭）。 */
    public static final String KEY_CREATE = "home_widget_hvac_create";
    /** GwmVehicle 判定「首页空调组件已创建」的值。 */
    private static final int VALUE_CREATED = 2;
    /** 撤销登记（切回灵控球时）的值。 */
    private static final int VALUE_CLOSED = 1;

    private HvacWidgetBridge() {}

    /**
     * 登记/撤销首页空调组件。active=true 写 2（屏蔽原车面板），false 写 1（还原）。
     * 仅两个调用点：HomeActivity.onResume(true)、switchBackToLingkongqiu(false)。
     */
    public static void setHomeWidgetActive(Context c, boolean active) {
        if (c == null) return;
        try {
            Settings.System.putInt(c.getContentResolver(),
                    KEY_CREATE, active ? VALUE_CREATED : VALUE_CLOSED);
            L.i("hvac widget create=" + (active ? VALUE_CREATED : VALUE_CLOSED));
        } catch (Throwable t) {
            // 固件 SettingsProvider 不放行普通应用时走到这里；值由 adb 预置，不影响屏蔽生效
            L.w("hvac widget create write failed: " + t);
        }
    }
}
