package com.janeluo.launcher.widget;

import android.app.Dialog;
import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.OffroadState;
import com.janeluo.launcher.ui.GlassDialog;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 越野详情浮层（2026-11-10 重构）：
 * 复用 {@link OffroadDashboardView} 的大尺寸版本，底部给出四项数据源状态。
 *
 * 打开期间订阅 EventCenter（越野状态 / 车辆胎压 / 主题），实时刷新仪表与角标；
 * 关闭时注销，避免 EventCenter 强引用泄漏。
 */
public final class OffroadDetailPanel {
    private static final int[] ACCEPT = {
            EventConstant.EVENT_OFFROAD_STATE,
            EventConstant.VEHICLE_CAR_STATE,
            EventConstant.EVENT_THEME_CHANGE,
    };

    public static void show(Context c) {
        OffroadState s = DataHub.get().offroad;

        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.px(32), Ui.px(26), Ui.px(32), Ui.px(22));

        // 标题
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(c);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(c);
        title.setText("越野领航");
        Design.type(title, 24f, Theme.ink(), Design.medium(), 0f);
        titles.addView(title);
        TextView sub = new TextView(c);
        sub.setText("姿态 · 罗盘 · 海拔 · 扭矩");
        Design.label(sub, 16f, Theme.inkTertiary());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.px(4);
        titles.addView(sub, slp);
        head.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView source = new TextView(c);
        source.setPadding(Ui.px(14), Ui.px(6), Ui.px(14), Ui.px(6));
        LinearLayout.LayoutParams srclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srclp.rightMargin = Ui.px(58); // 避开 GlassDialog 右上角关闭键
        head.addView(source, srclp);
        root.addView(head);
        renderSource(source, s, DataHub.get().demoActive());

        // 大尺寸仪表
        final OffroadDashboardView dash = new OffroadDashboardView(c);
        dash.setLarge(true);
        dash.setHeaderVisible(false);
        dash.setDetailMode(true);
        dash.setState(s, DataHub.get().vehicle, DataHub.get().demoActive());
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(464));
        dlp.topMargin = Ui.px(8);
        root.addView(dash, dlp);

        // 数据源状态
        LinearLayout chips = new LinearLayout(c);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(38));
        clp.topMargin = Ui.px(10);
        root.addView(chips, clp);
        final TextView[] chipViews = new TextView[4];
        chipViews[0] = addChip(chips);
        chipViews[1] = addChip(chips);
        chipViews[2] = addChip(chips);
        chipViews[3] = addChip(chips);
        renderChips(chipViews, s);

        // 说明
        TextView note = new TextView(c);
        note.setText("差速锁已从组件移除；轴扭矩在本车不可用，4WD 车型可用时会显示在四轮外圈并优先展示。"
                + "本车扭矩读取发动机净扭矩（EMS），其次为整车估算扭矩。");
        Design.body(note, 16f, Theme.inkTertiary());
        note.setLineSpacing(Ui.px(3), 1f);
        note.setMaxLines(2);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.px(8);
        root.addView(note, nlp);

        // 实时刷新：打开期间订阅，关闭时注销
        final boolean[] alive = {true};
        EventCenter.EventInterface listener = new EventCenter.EventInterface() {
            @Override public int[] getAcceptIds() { return ACCEPT; }

            @Override public void onReceive(EventCenter.Event event) {
                if (!alive[0]) return;
                OffroadState ns = DataHub.get().offroad;
                boolean demo = DataHub.get().demoActive();
                if (event.id == EventConstant.EVENT_THEME_CHANGE) {
                    dash.refreshTheme();
                } else {
                    dash.setState(ns, DataHub.get().vehicle, demo);
                }
                renderSource(source, ns, demo);
                renderChips(chipViews, ns);
            }
        };
        EventCenter.register(listener);
        Dialog d = GlassDialog.content(c, root, 1240, 680);
        d.setOnDismissListener(dialog -> {
            alive[0] = false;
            EventCenter.unregister(listener);
        });
    }

    private static void renderSource(TextView v, OffroadState s, boolean demo) {
        v.setText(demo ? "演示数据" : s.available ? "整车实时" : "未连接");
        Design.label(v, 16f, demo ? Theme.warn() : s.available ? Theme.good() : Theme.inkTertiary());
        v.setBackground(Design.roundRect(
                demo ? Design.alpha(Theme.warn(), 26) : Theme.chipBg(), Ui.px(14)));
    }

    private static void renderChips(TextView[] chips, OffroadState s) {
        boolean attitude = s.slopeValid || s.rollValid;
        styleChip(chips[0], "姿态", attitude, "高德");
        styleChip(chips[1], "海拔", s.altitudeValid, "整车");
        styleChip(chips[2], "扭矩", s.torqueValid, OffroadState.torqueSourceLabel(s));
        styleChip(chips[3], "胎压", DataHub.get().vehicle.hasTireData, "TPMS");
    }

    private static TextView addChip(LinearLayout row) {
        Context c = row.getContext();
        TextView v = new TextView(c);
        v.setGravity(Gravity.CENTER);
        v.setPadding(Ui.px(10), Ui.px(6), Ui.px(10), Ui.px(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        if (row.getChildCount() > 0) lp.leftMargin = Ui.px(8);
        row.addView(v, lp);
        return v;
    }

    private static void styleChip(TextView v, String name, boolean ok, String source) {
        v.setText(name + "  " + (ok ? source : "—"));
        Design.label(v, 16f, ok ? Theme.good() : Theme.inkTertiary());
        v.setBackground(Design.roundRect(
                ok ? Design.alpha(Theme.good(), 24) : Theme.chipBg(), Ui.px(13)));
    }

    private OffroadDetailPanel() {}
}
