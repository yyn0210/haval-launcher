package com.janeluo.launcher.widget;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/** 蓝牙组件（SMALL）：连接态 + 设备名；点击跳系统蓝牙电话页。 */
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
        Design.type(name, 17f, Theme.ink(), Design.medium(), 0f);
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
        Design.body(state, 12f, Theme.inkTertiary());
        stateRow.addView(state);

        IconView chev = new IconView(c);
        chev.icon(Icons.CHEVRON).stroke(2f).color(Theme.inkTertiary()).iconScale(0.5f);
        root.addView(chev, new LinearLayout.LayoutParams(Ui.px(16), Ui.px(16)));

        content.setOnClickListener(v -> DataHub.get().sys()
                .openBtPhonePage((android.app.Activity) getContext()));
        showContent();
        render();
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.SETTING_BT_STATE, EventConstant.VEHICLE_CAR_STATE};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    @Override public void onThemeChanged() { render(); }

    private void render() {
        boolean on = DataHub.get().vehicle.bt_connected;
        showContent();
        iconChip.setBackground(Design.roundRect(
                on ? Theme.accentSoft(0x2A) : Theme.chipBg(), Ui.px(24)));
        icon.color(on ? Theme.accent() : Theme.inkTertiary());
        name.setTextColor(Theme.ink());
        String dev = DataHub.get().vehicle.bt_device_name;
        name.setText(on && dev != null && !dev.isEmpty() ? dev : (on ? "蓝牙设备" : "蓝牙"));
        state.setText(on ? "已连接" : "未连接 · 点击设置");
        state.setTextColor(on ? Theme.inkSecondary() : Theme.inkTertiary());
        badge.setVisibility(on ? VISIBLE : GONE);
    }
}
