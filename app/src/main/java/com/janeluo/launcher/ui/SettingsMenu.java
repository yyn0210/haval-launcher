package com.janeluo.launcher.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 桌面设置菜单（P6，Dock ⋯ 弹出 360px 宽卡片）：
 * 「切换回灵控球」（CHANGE_HOME_COMPONENT，无响应 800ms 引导系统默认桌面）、「演示模式」开关（默认关）、
 * 「布局重置」（行驶中禁用）、「关于」。
 */
public class SettingsMenu extends LinearLayout
        implements com.janeluo.launcher.data.EventCenter.EventInterface {
    private final HomeActivity home;
    private TextView switchHomeItem, resetItem;

    public SettingsMenu(HomeActivity home) {
        super(home);
        this.home = home;
        setOrientation(VERTICAL);
        int pad = Ui.px(16);
        setPadding(pad, pad, pad, pad);
        setBackgroundResource(R.drawable.bg_panel);
        setElevation(Ui.px(24));

        switchHomeItem = menu(R.string.menu_switch_home, v -> {
            if (DataHub.get().drivingLocked()) {
                home.toast(home.getString(R.string.toast_driving_lock));
                return;
            }
            home.switchBackToLingkongqiu();
            home.closeOverlay();
        });

        // 演示模式开关
        LinearLayout demoRow = new LinearLayout(getContext());
        demoRow.setOrientation(HORIZONTAL);
        demoRow.setGravity(Gravity.CENTER_VERTICAL);
        demoRow.setPadding(0, Ui.px(20), 0, Ui.px(20));
        TextView demoLabel = new TextView(getContext());
        demoLabel.setText(R.string.menu_demo_mode);
        demoLabel.setTextColor(Theme.onDarkPrimary());
        demoLabel.setTextSize(Theme.T_MAIN * Ui.scale);
        demoLabel.setLayoutParams(new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        Switch demoSwitch = new Switch(getContext());
        demoSwitch.setMinWidth(Ui.px(72));
        demoSwitch.setMinHeight(Ui.px(72));
        demoSwitch.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Ui.px(72)));
        demoSwitch.setChecked(DataHub.get().demoMode());
        demoSwitch.setOnCheckedChangeListener((b, checked) -> {
            DataHub.get().setDemoMode(checked);
            home.toast(home.getString(checked ? R.string.toast_demo_on : R.string.toast_demo_off));
        });
        demoRow.addView(demoLabel);
        demoRow.addView(demoSwitch);
        addView(demoRow);

        resetItem = menu(R.string.menu_reset_layout, v -> {
            home.resetLayout();
        });

        menu(R.string.menu_about, v -> showAbout());

        // 壁纸设置入口（P4）
        menuLabel("更换壁纸", v -> {
            home.closeOverlay();
            home.openWallpaperPicker();
        });

        setMinimumWidth(Ui.px(360));
        setClickable(true);
        refreshDrivingLock();
    }

    @Override public int[] getAcceptIds() {
        return new int[]{com.janeluo.launcher.data.EventConstant.VEHICLE_CAR_SPEED};
    }

    @Override public void onReceive(com.janeluo.launcher.data.EventCenter.Event e) { refreshDrivingLock(); }

    /** 行驶锁：布局重置 / 切换回灵控球 置灰（点击仍 Toast 提示） */
    private void refreshDrivingLock() {
        float alpha = DataHub.get().drivingLocked() ? 0.38f : 1f;
        if (switchHomeItem != null) switchHomeItem.setAlpha(alpha);
        if (resetItem != null) resetItem.setAlpha(alpha);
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

    private TextView menu(int res, OnClickListener l) {
        TextView t = new TextView(getContext());
        t.setText(res);
        t.setTextColor(Theme.onDarkPrimary());
        t.setTextSize(Theme.T_MAIN * Ui.scale);
        t.setPadding(0, Ui.px(20), 0, Ui.px(20));
        t.setMinimumHeight(Ui.px(72));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setOnClickListener(l);
        addView(t);
        return t;
    }

    private void menuLabel(String label, OnClickListener l) {
        TextView t = new TextView(getContext());
        t.setText(label);
        t.setTextColor(Theme.onDarkPrimary());
        t.setTextSize(Theme.T_MAIN * Ui.scale);
        t.setPadding(0, Ui.px(20), 0, Ui.px(20));
        t.setMinimumHeight(Ui.px(72));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setOnClickListener(l);
        addView(t);
    }

    private void showAbout() {
        home.closeOverlay();
        android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(getContext(),
                android.R.style.Theme_Material_Light_Dialog_Alert);
        b.setTitle(R.string.app_name)
                .setMessage(home.getString(R.string.about_version) + "\n" + home.getString(R.string.about_desc))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }
}
