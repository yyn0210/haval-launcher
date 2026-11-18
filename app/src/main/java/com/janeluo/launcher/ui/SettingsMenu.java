package com.janeluo.launcher.ui;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.adapter.AdbWifiClient;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.LocalStats;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 桌面设置菜单（P6，2026-11-06 重构）：360px 玻璃面板，图标 + 文案 + 尾部状态。
 * 演示模式用「开/关」胶囊代替系统 Switch，整行可点；行驶锁只置灰必要项。
 */
public class SettingsMenu extends LinearLayout
        implements com.janeluo.launcher.data.EventCenter.EventInterface {
    private final HomeActivity home;
    private View switchHomeItem, resetItem, editItem;
    private TextView demoTrailing;
    private TextView pullTrailing;
    private TextView themeTrailing;
    private TextView adbTrailing;
    private TextView statsTrailing;
    private boolean demo;

    public SettingsMenu(HomeActivity home) {
        super(home);
        this.home = home;
        setOrientation(VERTICAL);
        setPadding(Ui.px(12), Ui.px(10), Ui.px(12), Ui.px(12));
        setBackground(new SurfaceDrawable(Theme.LEVEL_PANEL, Ui.px(24)));
        setElevation(Ui.px(20));
        demo = DataHub.get().demoMode();

        TextView title = new TextView(home);
        title.setText("桌面设置");
        Design.label(title, 14f, Theme.inkTertiary());
        title.setPadding(Ui.px(14), Ui.px(8), Ui.px(14), Ui.px(8));
        addView(title);

        // 默认桌面：与灵控球一致——点一下直接写系统首选 HOME，不再只打开系统设置
        row(Icons.HOME, "设为默认桌面", chevron(), v -> {
            home.closeOverlayNow();
            home.setAsDefaultHome();
        });
        addDivider();

        switchHomeItem = row(Icons.HOME, home.getString(R.string.menu_switch_home), chevron(), v -> {
            if (DataHub.get().drivingLocked()) {
                home.toast(home.getString(R.string.toast_driving_lock));
                return;
            }
            home.switchBackToLingkongqiu();
            home.closeOverlay();
        });

        editItem = row(Icons.EDIT, "编辑桌面", chevron(), v -> {
            home.closeOverlayNow();
            home.tryEnterEdit();
        });
        addDivider();

        // 下拉通知栏：系统默认（GwmSystemUI）/ 桌面控制中心
        LinearLayout pullRow = rowBase(Icons.BELL, "下拉通知栏");
        pullTrailing = new TextView(home);
        Design.label(pullTrailing, 12f, Theme.accent());
        pullTrailing.setPadding(Ui.px(12), Ui.px(5), Ui.px(12), Ui.px(5));
        addRowTrailing(pullRow, pullTrailing);
        pullRow.setOnClickListener(v -> {
            boolean system = !DataHub.get().pullSystemPanel();
            DataHub.get().setPullSystemPanel(system);
            home.toast("下拉通知栏：" + (system ? "系统默认" : "桌面控制中心"));
            renderPullPanel();
        });
        addView(pullRow);
        addDivider();

        // 桌面主题：浅色 / 深色 / 自动（自动跟随大灯，与灵控球一致）
        LinearLayout themeRow = rowBase(Icons.SUN, "桌面主题");
        themeTrailing = new TextView(home);
        Design.label(themeTrailing, 12f, Theme.accent());
        themeTrailing.setPadding(Ui.px(12), Ui.px(5), Ui.px(12), Ui.px(5));
        addRowTrailing(themeRow, themeTrailing);
        themeRow.setOnClickListener(v -> showThemePicker());
        addView(themeRow);
        addDivider();

        LinearLayout demoRow = rowBase(Icons.GAUGE, home.getString(R.string.menu_demo_mode));
        demoTrailing = new TextView(home);
        Design.label(demoTrailing, 12f, Theme.accent());
        demoTrailing.setPadding(Ui.px(12), Ui.px(5), Ui.px(12), Ui.px(5));
        addRowTrailing(demoRow, demoTrailing);
        demoRow.setOnClickListener(v -> {
            demo = !demo;
            DataHub.get().setDemoMode(demo);
            home.toast(home.getString(demo ? R.string.toast_demo_on : R.string.toast_demo_off));
            renderDemo();
        });
        addView(demoRow);
        addDivider();

        row(Icons.APPS, "布局预设", chevron(), v -> GlassDialog.menu(home, "布局预设",
                new String[]{"越野版（当前）", "经典六卡", "极简地图"}, -1,
                which -> home.applyLayoutPreset(which)));
        addDivider();

        LinearLayout statsRow = rowBase(Icons.GAUGE, "本地统计");
        statsTrailing = new TextView(home);
        Design.label(statsTrailing, Design.T_MICRO, Theme.accent());
        statsTrailing.setPadding(Ui.px(12), Ui.px(5), Ui.px(12), Ui.px(5));
        addRowTrailing(statsRow, statsTrailing);
        statsRow.setOnClickListener(v -> GlassDialog.menu(home, "本地统计",
                new String[]{"开启本地统计", "关闭本地统计", "查看统计", "清空统计"},
                LocalStats.enabled(home) ? 0 : 1, which -> {
                    if (which == 0) {
                        LocalStats.setEnabled(home, true);
                        home.toast("本地统计：开");
                    } else if (which == 1) {
                        LocalStats.setEnabled(home, false);
                        home.toast("本地统计：关");
                    } else if (which == 2) {
                        GlassDialog.info(home, "本地统计", LocalStats.summary(home));
                    } else {
                        LocalStats.clear(home);
                        home.toast("本地统计已清空");
                    }
                    renderStats();
                }));
        addView(statsRow);
        addDivider();

        resetItem = row(Icons.REFRESH, home.getString(R.string.menu_reset_layout), null, v -> home.resetLayout());
        addDivider();
        row(Icons.IMAGE, "更换壁纸", chevron(), v -> {
            home.closeOverlay();
            home.openWallpaperPicker();
        });
        addDivider();

        // WiFi ADB 调试：走 aptiv.system 的 SettingFactoryUSBMode(2)，一键让 adbd 监听 5555
        LinearLayout adbRow = rowBase(Icons.WIFI, "WiFi ADB 调试");
        adbTrailing = new TextView(home);
        Design.label(adbTrailing, 12f, Theme.accent());
        adbTrailing.setPadding(Ui.px(12), Ui.px(5), Ui.px(12), Ui.px(5));
        addRowTrailing(adbRow, adbTrailing);
        adbRow.setOnClickListener(v -> enableWifiAdb());
        addView(adbRow);
        addDivider();
        // 数据探针：实车联调快照 + 事件/日志 + 手机扫码下载
        row(Icons.PROBE, "数据探针", chevron(), v -> {
            home.closeOverlayNow();
            home.showProbe();
        });
        addDivider();
        // 语音助手：总开关 / 六条唤醒通道 / 唤醒词 / 后端 / 播报 / 诊断
        row(Icons.MIC, "语音助手", chevron(), v -> home.showVoiceSettings());
        addDivider();
        row(Icons.INFO, home.getString(R.string.menu_about), chevron(), v -> showAbout());

        setMinimumWidth(Ui.px(380));
        setClickable(true);
        renderDemo();
        renderPullPanel();
        renderTheme();
        renderWifiAdb();
        renderStats();
        refreshDrivingLock();
    }

    private void renderStats() {
        if (statsTrailing == null) return;
        statsTrailing.setText(LocalStats.enabled(home) ? "开" : "关");
        statsTrailing.setTextColor(LocalStats.enabled(home) ? Theme.accent() : Theme.inkTertiary());
    }

    private TextView chevron() {
        TextView t = new TextView(getContext());
        t.setText("›");
        Design.body(t, 20f, Theme.inkTertiary());
        return t;
    }

    private LinearLayout row(String icon, String label, View trailing, OnClickListener l) {
        LinearLayout row = rowBase(icon, label);
        if (trailing != null) addRowTrailing(row, trailing);
        row.setOnClickListener(l);
        addView(row);
        return row;
    }

    private LinearLayout rowBase(String icon, String label) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.px(10), 0, Ui.px(10), 0);
        row.setMinimumHeight(Ui.px(68));
        row.setBackground(Design.ripple(Design.roundRect(0x00000000, Ui.px(16)),
                Ui.px(16), 0x14FFFFFF));

        FrameLayout chip = new FrameLayout(getContext());
        chip.setBackground(Design.roundRect(0x1AFFFFFF, Ui.px(17)));
        row.addView(chip, new LinearLayout.LayoutParams(Ui.px(36), Ui.px(36)));
        IconView iv = new IconView(getContext());
        iv.icon(icon).stroke(1.7f).color(Theme.accent()).iconScale(0.52f);
        chip.addView(iv, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        TextView t = new TextView(getContext());
        t.setText(label);
        Design.body(t, 17f, Theme.ink());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.px(12);
        row.addView(t, tlp);
        Design.press(row, 0.985f);
        return row;
    }

    private void addRowTrailing(LinearLayout row, View trailing) {
        row.addView(trailing, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    }

    private void addDivider() {
        View d = new View(getContext());
        d.setBackgroundColor(Theme.surfaceBorder());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Math.max(1, Ui.px(1)));
        lp.leftMargin = Ui.px(56);
        lp.rightMargin = Ui.px(10);
        addView(d, lp);
    }

    private void renderDemo() {
        demoTrailing.setText(demo ? "已开启" : "已关闭");
        demoTrailing.setTextColor(demo ? Theme.accent() : Theme.inkTertiary());
        demoTrailing.setBackground(Design.roundRect(
                demo ? Theme.accentSoft(0x2A) : Theme.chipBg(), Ui.px(11)));
    }

    private void renderPullPanel() {
        boolean system = DataHub.get().pullSystemPanel();
        pullTrailing.setText(system ? "系统默认" : "控制中心");
        pullTrailing.setTextColor(system ? Theme.accent() : Theme.inkTertiary());
        pullTrailing.setBackground(Design.roundRect(
                system ? Theme.accentSoft(0x2A) : Theme.chipBg(), Ui.px(11)));
    }

    private void showThemePicker() {
        String[] labels = {"自动（跟随大灯）", "浅色", "深色"};
        final int cur = Theme.override();
        GlassDialog.menu(getContext(), "桌面主题", labels, cur, which -> {
            home.closeOverlayNow();
            home.setThemeMode(which);
            home.toast("桌面主题：" + (which == Theme.MODE_LIGHT ? "浅色"
                    : which == Theme.MODE_DARK ? "深色" : "自动"));
        });
    }

    private void renderTheme() {
        int mode = Theme.override();
        themeTrailing.setText(mode == Theme.MODE_LIGHT ? "浅色"
                : mode == Theme.MODE_DARK ? "深色" : "自动");
        themeTrailing.setTextColor(Theme.accent());
        themeTrailing.setBackground(Design.roundRect(Theme.accentSoft(0x2A), Ui.px(11)));
    }

    private void enableWifiAdb() {
        if (!AdbWifiClient.available()) {
            L.w("wifi adb: aptiv.system unavailable");
            home.toast("当前车机不支持 WiFi ADB 快捷开启");
            renderWifiAdb();
            return;
        }
        if (!AdbWifiClient.enable()) {
            home.toast("WiFi ADB 开启失败，请检查车机服务");
            renderWifiAdb();
            return;
        }
        WifiManager wm = (WifiManager) home.getApplicationContext()
                .getSystemService(Context.WIFI_SERVICE);
        String ip = AdbWifiClient.localIpv4(wm);
        home.toast(ip != null
                ? "WiFi ADB 已开启 · " + ip + ":" + AdbWifiClient.PORT
                : "WiFi ADB 已开启 · 端口 " + AdbWifiClient.PORT);
        renderWifiAdb();
    }

    private void renderWifiAdb() {
        boolean supported = AdbWifiClient.available();
        boolean on = supported && AdbWifiClient.configured();
        adbTrailing.setText(!supported ? "不可用" : on ? "已开启" : "一键开启");
        adbTrailing.setTextColor(supported ? Theme.accent() : Theme.inkTertiary());
        adbTrailing.setBackground(Design.roundRect(
                supported ? Theme.accentSoft(0x2A) : Theme.chipBg(), Ui.px(11)));
    }

    @Override public int[] getAcceptIds() {
        return new int[]{com.janeluo.launcher.data.EventConstant.VEHICLE_CAR_SPEED};
    }

    @Override public void onReceive(com.janeluo.launcher.data.EventCenter.Event e) { refreshDrivingLock(); }

    private void refreshDrivingLock() {
        float alpha = DataHub.get().drivingLocked() ? 0.38f : 1f;
        if (switchHomeItem != null) switchHomeItem.setAlpha(alpha);
        if (resetItem != null) resetItem.setAlpha(alpha);
        if (editItem != null) editItem.setAlpha(alpha);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        com.janeluo.launcher.data.EventCenter.register(this);
        refreshDrivingLock();
    }

    @Override protected void onDetachedFromWindow() {
        com.janeluo.launcher.data.EventCenter.unregister(this);
        super.onDetachedFromWindow();
    }

    private void showAbout() {
        home.closeOverlayNow();
        GlassDialog.info(getContext(), home.getString(R.string.app_name),
                home.getString(R.string.about_version) + "\n" + home.getString(R.string.about_desc));
    }
}
