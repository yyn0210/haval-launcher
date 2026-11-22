package com.janeluo.launcher.widget;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.ui.GlassDialog;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 胎压详情浮层（2026-11-10 重构）。
 *
 * 结构：标题/数据源 → {@link TireView} 详情仪表（大车模 + 四轮卡片 + 诊断面板）
 * → 图例 + kPa/bar/psi 单位切换。
 * 详情视图自行订阅车辆事件并每秒刷新数据新鲜度，浮层打开期间读数保持实时。
 */
public final class TireDetailPanel {
    private static final int W = 1060, H = 560;

    public static void show(Context c) {
        VehicleState s = DataHub.get().vehicle;
        int unit = TireUnit.load(c);

        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.px(30), Ui.px(22), Ui.px(30), Ui.px(14));

        // ---------- 标题行 ----------
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titles = new LinearLayout(c);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(c);
        title.setText("胎压监测");
        Design.type(title, 24f, Theme.ink(), Design.medium(), 0f);
        titles.addView(title);
        TextView sub = new TextView(c);
        sub.setText("TPMS · 四轮独立监测");
        Design.label(sub, 16f, Theme.inkTertiary());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.px(3);
        titles.addView(sub, slp);
        head.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView source = new TextView(c);
        boolean demo = DataHub.get().demoActive();
        boolean online = s.hasTireData || DataHub.get().carAvailable();
        source.setText(demo ? "演示数据" : s.hasTireData ? "整车实时" : online ? "等待信号" : "未连接");
        Design.label(source, 16f,
                demo ? Theme.warn() : s.hasTireData ? Theme.good() : Theme.inkTertiary());
        source.setPadding(Ui.px(14), Ui.px(6), Ui.px(14), Ui.px(6));
        source.setBackground(Design.roundRect(
                demo ? Design.alpha(Theme.warn(), 26) : Theme.chipBg(), Ui.px(14)));
        LinearLayout.LayoutParams srclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srclp.rightMargin = Ui.px(58); // 避开 GlassDialog 右上角关闭键
        head.addView(source, srclp);
        root.addView(head);

        // ---------- 详情仪表 ----------
        TireView view = new TireView(c);
        view.setMode(TireView.MODE_DETAIL);
        view.setUnit(unit);
        view.setReading(TireReading.from(s));
        // 字号抬到 16 后标题行变高：仪表让 12px，总高仍收在 560 内
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(388));
        vlp.topMargin = Ui.px(10);
        root.addView(view, vlp);

        // ---------- 图例 + 单位 ----------
        LinearLayout foot = new LinearLayout(c);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(60));
        flp.topMargin = Ui.px(4);
        root.addView(foot, flp);

        addLegend(foot, "正常", Theme.good());
        addLegend(foot, "偏离", Theme.warn());
        addLegend(foot, "告警", Theme.bad());
        addLegend(foot, "无信号", Theme.inkTertiary());

        View spacer = new View(c);
        foot.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView unitLabel = new TextView(c);
        unitLabel.setText("单位");
        Design.label(unitLabel, 16f, Theme.inkTertiary());
        LinearLayout.LayoutParams ullp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ullp.rightMargin = Ui.px(10);
        foot.addView(unitLabel, ullp);

        TextView[] pills = new TextView[3];
        for (int u = 0; u < 3; u++) {
            final int unitValue = u;
            TextView pill = new TextView(c);
            pill.setText(TireUnit.label(u));
            // 单位切换是主触控目标之一：旧版走 TextView 默认 14px，达不到 16px 字阶
            Design.label(pill, 16f, Theme.inkSecondary());
            pill.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(Ui.px(76), Ui.px(52));
            if (u > 0) plp.leftMargin = Ui.px(6);
            foot.addView(pill, plp);
            pills[u] = pill;
            pill.setOnClickListener(v -> {
                TireUnit.save(c, unitValue);
                view.setUnit(unitValue);
                syncPills(pills, unitValue);
                EventCenter.sendEvent(EventConstant.EVENT_TIRE_UNIT);
            });
            Design.press(pill, 0.94f);
        }
        syncPills(pills, unit);

        GlassDialog.content(c, root, W, H);
    }

    private static void syncPills(TextView[] pills, int unit) {
        for (int i = 0; i < pills.length; i++) {
            boolean on = i == unit;
            pills[i].setTextColor(on ? Theme.accent() : Theme.inkSecondary());
            pills[i].setBackground(Design.ripple(Design.roundRect(
                    on ? Design.alpha(Theme.accent(), 30) : Theme.chipBg(), Ui.px(16)),
                    Ui.px(16), 0x22FFFFFF));
        }
    }

    private static void addLegend(LinearLayout row, String text, int color) {
        Context c = row.getContext();
        View dot = new View(c);
        dot.setBackground(Design.roundRect(color, Ui.px(3.5f)));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.px(7), Ui.px(7));
        dlp.rightMargin = Ui.px(6);
        row.addView(dot, dlp);

        TextView label = new TextView(c);
        label.setText(text);
        Design.label(label, 16f, Theme.inkTertiary());
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.rightMargin = Ui.px(18);
        row.addView(label, llp);
    }

    private TireDetailPanel() {}
}
