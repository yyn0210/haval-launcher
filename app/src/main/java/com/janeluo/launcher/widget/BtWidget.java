package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/** 蓝牙组件（SMALL）：连接态 + 设备名（事件 310）；点击跳系统蓝牙电话页。 */
public class BtWidget extends WidgetCard {
    private final TextView icon, name, state;

    public BtWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        icon = new TextView(c);
        icon.setText("✆");
        icon.setTextSize(Theme.T_MAIN * Ui.scale);
        icon.setGravity(Gravity.CENTER);
        name = new TextView(c);
        name.setTextSize(Theme.T_SUB * Ui.scale);
        name.setGravity(Gravity.CENTER);
        state = new TextView(c);
        state.setTextSize(Theme.T_SUB * Ui.scale);
        state.setGravity(Gravity.CENTER);
        root.addView(icon); root.addView(name); root.addView(state);
        content.setOnClickListener(v -> DataHub.get().sys().openBtPhonePage((android.app.Activity) getContext()));
        showState(ST_LOADING);
        render();
    }

    @Override protected int[] acceptIds() { return new int[]{EventConstant.SETTING_BT_STATE, EventConstant.VEHICLE_CAR_STATE}; }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    private void render() {
        boolean on = DataHub.get().vehicle.bt_connected;
        showContent();
        icon.setTextColor(on ? Theme.accent() : Theme.textDisabled());
        name.setTextColor(Theme.textPrimary());
        name.setText(on ? DataHub.get().vehicle.bt_device_name : "蓝牙未连接");
        state.setText(on ? "已连接" : "点击设置");
        state.setTextColor(Theme.textSecondary());
    }

    @Override public void onThemeChanged() { render(); }
}
