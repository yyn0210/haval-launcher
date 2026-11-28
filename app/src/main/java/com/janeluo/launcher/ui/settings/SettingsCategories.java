package com.janeluo.launcher.ui.settings;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.widget.LinearLayout;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.adapter.AdbWifiClient;
import com.janeluo.launcher.ui.GlassDialog;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.LocalStats;
import com.janeluo.launcher.util.Theme;

import java.util.ArrayList;
import java.util.List;

/**
 * 设置页六个分类的内容装配（2026-11-21 设置页重构）。
 *
 * 只做「把现有设置项摆进新行组件」，底层语义全部沿用旧设置菜单：
 * 默认 HOME、灵控球还原、编辑态、下拉面板来源、主题、壁纸、重置、本地统计、演示、WiFi ADB、探针。
 * 每次切换分类都新建一个实例，因此行状态只对应本次构建，不会串页。
 */
public class SettingsCategories {
    private final HomeActivity home;
    private final SettingsPage page;
    private final List<SettingsRows.Row> lockRows = new ArrayList<>();
    private SettingsRows.Row adbRow;

    public SettingsCategories(HomeActivity home, SettingsPage page) {
        this.home = home;
        this.page = page;
    }

    public void build(LinearLayout column, int dest) {
        switch (dest) {
            case SettingsPage.DEST_DESKTOP: buildDesktop(column); break;
            case SettingsPage.DEST_APPEAR: buildAppearance(column); break;
            case SettingsPage.DEST_LAYOUT: buildLayout(column); break;
            case SettingsPage.DEST_DIAG: buildDiagnostics(column); break;
            case SettingsPage.DEST_ABOUT: buildAbout(column); break;
            default: break;
        }
        refreshLocks();
    }

    /** 行驶锁：只灰「切换回灵控球 / 编辑桌面 / 重置布局」，其余行保持可用。 */
    public void refreshLocks() {
        boolean locked = DataHub.get().drivingLocked();
        for (SettingsRows.Row row : lockRows) row.setLocked(locked);
    }

    // ---------------- 桌面 ----------------

    private void buildDesktop(LinearLayout col) {
        Context c = col.getContext();
        LinearLayout card = SettingsRows.section(c, col, "桌面行为");
        SettingsRows.action(c, card, "设为默认桌面", "申请成为系统首选桌面", null, v -> {
            home.closeOverlayNow();
            home.setAsDefaultHome();
        });

        SettingsRows.Row switchHome = SettingsRows.action(c, card, "切换回灵控球",
                "把首选桌面交还原车灵控球", null, v -> {
                    if (DataHub.get().drivingLocked()) {
                        home.toast(home.getString(R.string.toast_driving_lock));
                        return;
                    }
                    home.switchBackToLingkongqiu();
                    home.closeOverlay();
                });
        lockRows.add(switchHome);

        SettingsRows.Row edit = SettingsRows.action(c, card, "编辑桌面",
                "添加、移动、删除桌面卡片", null, v -> {
                    if (DataHub.get().drivingLocked()) {
                        home.toast(home.getString(R.string.toast_driving_lock));
                        return;
                    }
                    home.closeOverlayNow();
                    home.tryEnterEdit();
                });
        lockRows.add(edit);

        LinearLayout pullCard = SettingsRows.section(c, col, "通知栏");
        final SettingsRows.Row[] holder = new SettingsRows.Row[1];
        holder[0] = SettingsRows.segments(c, pullCard, "下拉通知栏",
                "从顶部下拉时打开的面板", new String[]{"系统通知栏", "控制中心"},
                new int[]{1, 0}, DataHub.get().pullSystemPanel() ? 1 : 0, value -> {
                    DataHub.get().setPullSystemPanel(value == 1);
                    if (holder[0] != null) holder[0].segments.setSelected(value);
                    home.toast("下拉通知栏：" + (value == 1 ? "系统默认" : "桌面控制中心"));
                });

        // ---- 悬浮球（h6-floating-ball）：总开关 + 灵控球同款四选一显示样式 + 尺寸滑块 ----
        LinearLayout ballCard = SettingsRows.section(c, col, "悬浮球");
        final SettingsRows.Row[] styleRow = new SettingsRows.Row[1];
        final SettingsRows.Row[] sizeRow = new SettingsRows.Row[1];
        final SettingsRows.Row[] widthRow = new SettingsRows.Row[1];
        final boolean[] ballOn = {DataHub.get().floatingBallEnabled()};
        SettingsRows.toggle(c, ballCard, "悬浮球", "离开桌面时显示悬浮球",
                ballOn[0], on -> {
                    ballOn[0] = on;
                    DataHub.get().setFloatingBallEnabled(on);
                    setBallRowsEnabled(styleRow[0], sizeRow[0], widthRow[0], on);
                    home.toast("悬浮球：" + (on ? "已开启" : "已关闭"));
                });
        styleRow[0] = SettingsRows.segments(c, ballCard, "悬浮球显示样式",
                "球内显示的内容", com.janeluo.launcher.ui.ball.BallStyle.labels(),
                com.janeluo.launcher.ui.ball.BallStyle.keys(),
                DataHub.get().floatingBallStyle(), value -> {
                    DataHub.get().setFloatingBallStyle(value);
                    if (styleRow[0] != null) styleRow[0].segments.setSelected(value);
                });
        sizeRow[0] = SettingsRows.slider(c, ballCard, "悬浮球大小", "球体直径，默认 128",
                DataHub.FLOAT_BALL_SIZE_MIN, DataHub.FLOAT_BALL_SIZE_MAX, 8,
                DataHub.get().floatingBallSize(), " px",
                (value, fromUser) -> DataHub.get().setFloatingBallSize(value));
        widthRow[0] = SettingsRows.slider(c, ballCard, "媒体胶囊宽度",
                "媒体展开宽度，导航胶囊保持 720",
                DataHub.FLOAT_BALL_MEDIA_WIDTH_MIN, DataHub.FLOAT_BALL_MEDIA_WIDTH_MAX, 8,
                DataHub.get().floatingBallMediaWidth(), " px",
                (value, fromUser) -> DataHub.get().setFloatingBallMediaWidth(value));
        setBallRowsEnabled(styleRow[0], sizeRow[0], widthRow[0], ballOn[0]);

        // ---- 上滑呼出（h6-dock-pullup）：总开关 + 自动隐藏时长三档 ----
        LinearLayout pullupCard = SettingsRows.section(c, col, "上滑呼出");
        final SettingsRows.Row[] timeoutRow = new SettingsRows.Row[1];
        final boolean[] pullupOn = {DataHub.get().dockPullupEnabled()};
        SettingsRows.toggle(c, pullupCard, "上滑呼出",
                "在应用上方从底部上滑呼出控制栏", pullupOn[0], on -> {
                    pullupOn[0] = on;
                    DataHub.get().setDockPullupEnabled(on);
                    setSegmentsEnabled(timeoutRow[0], on);
                    home.toast("上滑呼出：" + (on ? "已开启" : "已关闭"));
                });
        timeoutRow[0] = SettingsRows.segments(c, pullupCard, "自动隐藏",
                "无操作后自动收回控制栏",
                new String[]{"5 秒", "10 秒", "15 秒"},
                DataHub.DOCK_PULLUP_TIMEOUTS,
                DataHub.get().dockPullupTimeoutSec(), value -> {
                    DataHub.get().setDockPullupTimeoutSec(value);
                    if (timeoutRow[0] != null) timeoutRow[0].segments.setSelected(value);
                });
        setSegmentsEnabled(timeoutRow[0], pullupOn[0]);
    }

    /** 总开关关闭时，样式分段与两个尺寸滑块一起置灰不可点。 */
    private static void setBallRowsEnabled(SettingsRows.Row style, SettingsRows.Row size,
                                           SettingsRows.Row width, boolean enabled) {
        setSegmentsEnabled(style, enabled);
        if (size != null && size.slider != null) size.slider.setEnabledState(enabled);
        if (width != null && width.slider != null) width.slider.setEnabledState(enabled);
    }

    /** 分段行整体置灰并禁止点击（SettingsSegments 自身没有禁用态）。 */
    private static void setSegmentsEnabled(SettingsRows.Row row, boolean enabled) {
        if (row == null || row.segments == null) return;
        row.segments.setAlpha(enabled ? 1f : 0.4f);
        for (int i = 0; i < row.segments.getChildCount(); i++) {
            android.view.View child = row.segments.getChildAt(i);
            child.setEnabled(enabled);
            child.setClickable(enabled);
        }
    }

    // ---------------- 外观 ----------------

    private void buildAppearance(LinearLayout col) {
        Context c = col.getContext();
        LinearLayout card = SettingsRows.section(c, col, "外观");
        final SettingsRows.Row[] holder = new SettingsRows.Row[1];
        holder[0] = SettingsRows.segments(c, card, "桌面主题",
                "深浅色可跟随大灯自动切换", new String[]{"自动", "浅色", "深色"},
                new int[]{Theme.MODE_AUTO, Theme.MODE_LIGHT, Theme.MODE_DARK},
                Theme.override(), value -> {
                    if (holder[0] != null) holder[0].segments.setSelected(value);
                    // 先换肤再提示：主题广播会触发整页重建，选中态由重建后的控件读取 Theme 得到
                    home.setThemeMode(value);
                    home.toast("桌面主题：" + (value == Theme.MODE_LIGHT ? "浅色"
                            : value == Theme.MODE_DARK ? "深色" : "自动"));
                });

        SettingsRows.action(c, card, "更换壁纸", "内置 / 本地 / U 盘", null, v -> {
            home.closeOverlay();
            home.openWallpaperPicker();
        });
    }

    // ---------------- 布局 ----------------

    private void buildLayout(LinearLayout col) {
        Context c = col.getContext();
        LinearLayout card = SettingsRows.section(c, col, "布局");
        SettingsRows.Row reset = SettingsRows.action(c, card, "重置布局",
                "清空自定义卡片并恢复默认桌面", null, v -> home.resetLayout());
        lockRows.add(reset);
    }

    // ---------------- 诊断 ----------------

    private void buildDiagnostics(LinearLayout col) {
        Context c = col.getContext();
        LinearLayout general = SettingsRows.section(c, col, "通用");
        SettingsRows.toggle(c, general, home.getString(R.string.menu_demo_mode),
                "用模拟数据预览桌面", DataHub.get().demoMode(), on -> {
                    DataHub.get().setDemoMode(on);
                    home.toast(home.getString(on ? R.string.toast_demo_on : R.string.toast_demo_off));
                });

        LinearLayout stats = SettingsRows.section(c, col, "本地统计");
        SettingsRows.toggle(c, stats, "本地统计", "记录常用应用与卡片点击",
                LocalStats.enabled(home), on -> {
                    LocalStats.setEnabled(home, on);
                    home.toast("本地统计：" + (on ? "开" : "关"));
                });
        SettingsRows.action(c, stats, "查看统计", "查看本地统计摘要", null,
                v -> GlassDialog.info(home, "本地统计", LocalStats.summary(home)));
        SettingsRows.action(c, stats, "清空统计", "清除本地统计记录", null, v -> {
            LocalStats.clear(home);
            home.toast("本地统计已清空");
        });

        LinearLayout debug = SettingsRows.section(c, col, "调试");
        adbRow = SettingsRows.action(c, debug, "WiFi ADB 调试",
                "让 adbd 监听 5555，便于无线调试", adbTrailing(), v -> enableWifiAdb());
        SettingsRows.action(c, debug, "数据探针", "实车联调快照、事件日志与手机下载", null,
                v -> page.openProbe());
    }

    // ---------------- 关于 ----------------

    private void buildAbout(LinearLayout col) {
        Context c = col.getContext();
        LinearLayout card = SettingsRows.section(c, col, null);
        SettingsRows.info(c, card, "应用名称", home.getString(R.string.app_name));
        SettingsRows.info(c, card, "应用 ID", "com.janeluo.launcher");
        SettingsRows.info(c, card, "版本", home.getString(R.string.about_version));
        SettingsRows.note(c, col, home.getString(R.string.about_desc));
    }

    // ---------------- WiFi ADB ----------------

    private String adbTrailing() {
        boolean supported = AdbWifiClient.available();
        boolean on = supported && AdbWifiClient.configured();
        return !supported ? "不可用" : on ? "已开启" : "一键开启";
    }

    /** 一键开启：走 aptiv.system 的 SettingFactoryUSBMode(2)，与旧设置菜单同一路径。 */
    private void enableWifiAdb() {
        if (!AdbWifiClient.available()) {
            L.w("wifi adb: aptiv.system unavailable");
            home.toast("当前车机不支持 WiFi ADB 快捷开启");
            refreshAdbRow();
            return;
        }
        if (!AdbWifiClient.enable()) {
            home.toast("WiFi ADB 开启失败，请检查车机服务");
            refreshAdbRow();
            return;
        }
        WifiManager wm = (WifiManager) home.getApplicationContext()
                .getSystemService(Context.WIFI_SERVICE);
        String ip = AdbWifiClient.localIpv4(wm);
        home.toast(ip != null
                ? "WiFi ADB 已开启 · " + ip + ":" + AdbWifiClient.PORT
                : "WiFi ADB 已开启 · 端口 " + AdbWifiClient.PORT);
        refreshAdbRow();
    }

    private void refreshAdbRow() {
        if (adbRow != null) adbRow.setValue(adbTrailing());
    }
}
