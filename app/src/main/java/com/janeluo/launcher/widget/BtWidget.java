package com.janeluo.launcher.widget;

import android.app.Activity;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.janeluo.launcher.data.ConnectivityState;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 蓝牙组件（SMALL）：安波福蓝牙电话（com.gwmv3.bluetooth）的连接态 + 手机名。
 *
 * 2026-11-13 重构：入口与状态都对齐安波福蓝牙电话，不再落到安卓原生蓝牙设置。
 * - 状态以 HFP 电话链路为准（{@link ConnectivityState#btPhoneConnected}），
 *   仅连上蓝牙音箱（A2DP）不会被显示成「手机已连接」；
 * - 设备名优先取 HFP 已连手机名，其次 Car adapter 的 car.basic.bt_device_name；
 * - 点击：已连接进电话主页，未连接/蓝牙关闭直达配对页（BtActivity 的 setting action）。
 */
public class BtWidget extends WidgetCard {
    private final IconView icon;
    private final TextView name, state;
    private final View badge;
    private final FrameLayout iconChip;

    public BtWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(Ui.px(20), 0, Ui.px(18), 0);
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        iconChip = new FrameLayout(c);
        iconChip.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(24)));
        root.addView(iconChip, new LinearLayout.LayoutParams(Ui.px(48), Ui.px(48)));
        icon = new IconView(c);
        icon.icon(Icons.BT).stroke(1.7f).color(Theme.inkSecondary()).iconScale(0.5f);
        iconChip.addView(icon, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout mid = new LinearLayout(c);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        mlp.leftMargin = Ui.px(12);
        root.addView(mid, mlp);
        name = new TextView(c);
        Design.type(name, 18f, Theme.ink(), Design.medium(), 0f);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mid.addView(name);
        LinearLayout stateRow = new LinearLayout(c);
        stateRow.setOrientation(LinearLayout.HORIZONTAL);
        stateRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        srlp.topMargin = Ui.px(3);
        mid.addView(stateRow, srlp);
        badge = new View(c);
        badge.setBackground(Design.roundRect(Theme.good(), Ui.px(3)));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.px(6), Ui.px(6));
        blp.rightMargin = Ui.px(6);
        stateRow.addView(badge, blp);
        state = new TextView(c);
        Design.body(state, 16f, Theme.inkTertiary());
        stateRow.addView(state);

        IconView chev = new IconView(c);
        chev.icon(Icons.CHEVRON).stroke(2f).color(Theme.inkTertiary()).iconScale(0.5f);
        root.addView(chev, new LinearLayout.LayoutParams(Ui.px(16), Ui.px(16)));

        content.setOnClickListener(v -> openBtApp());
        showContent();
        render();
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.SETTING_BT_STATE, EventConstant.VEHICLE_CAR_STATE};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    @Override public void onThemeChanged() { render(); }

    /** 已连接 → 电话主页；未连接/蓝牙关闭 → 配对页。应用缺失时才回退系统设置。 */
    private void openBtApp() {
        Context c = getContext();
        if (!(c instanceof Activity)) return;
        boolean connected = connected();
        boolean ok = DataHub.get().sys() != null
                && DataHub.get().sys().openBtPhonePage((Activity) c, !connected);
        if (!ok) {
            Toast.makeText(c, "蓝牙电话未响应", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean connected() {
        ConnectivityState cn = DataHub.get().connectivity;
        return cn.btPhoneConnected || DataHub.get().vehicle.bt_connected;
    }

    private String deviceName(boolean connected) {
        ConnectivityState cn = DataHub.get().connectivity;
        String n = cn.btDeviceName;
        if (!connected || n == null || n.isEmpty()) {
            // HFP 读不到名字（部分手机隐藏名称）时退回 Car adapter 的键值。
            n = connected ? DataHub.get().vehicle.bt_device_name : "";
        }
        return n == null ? "" : n.trim();
    }

    private void render() {
        ConnectivityState cn = DataHub.get().connectivity;
        VehicleState v = DataHub.get().vehicle;
        boolean connected = cn.btPhoneConnected || v.bt_connected;
        boolean off = !cn.btEnabled && !connected;
        String dev = deviceName(connected);

        showContent();
        iconChip.setBackground(Design.roundRect(
                connected ? Theme.accentSoft(0x2A) : Theme.chipBg(), Ui.px(24)));
        icon.color(connected ? Theme.accent() : off ? Theme.inkTertiary() : Theme.inkSecondary());
        name.setTextColor(Theme.ink());
        name.setText(connected && !dev.isEmpty() ? dev : "蓝牙电话");

        if (off) {
            state.setText("蓝牙关闭 · 点击设置");
        } else if (connected) {
            state.setText("已连接");
        } else {
            state.setText("未连接 · 点击配对");
        }
        state.setTextColor(connected ? Theme.inkSecondary() : Theme.inkTertiary());
        badge.setVisibility(connected ? VISIBLE : GONE);

        String desc = connected
                ? "蓝牙电话已连接" + (dev.isEmpty() ? "" : "，" + dev)
                : off ? "蓝牙电话已关闭" : "蓝牙电话未连接";
        setContentDescription(desc + "，点击打开");
    }
}
