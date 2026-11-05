package com.janeluo.launcher.ui.hvac;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.HvacBridge;
import com.janeluo.launcher.data.HvacState;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * P7 完整空调面板（720×500，Dock 上方右侧弹出、圆角 24 毛玻璃、240ms 上滑渐显、点外部关闭）：
 * A/C 总开关、双区温度大数字 48px ±64×64、风量 7 方块 48×32、前/后除霜（互斥提示）、
 * 座椅加热/通风三档循环、内外循环三段选择器、「⚙ 空调设置 ›」深链（缺席 Toast）。
 * 与快捷条共享 HvacState；A/C 关闭两层一并置灰（仅 A/C 开关与设置入口可用）；行驶态可用。
 */
public class HvacPanelView extends FrameLayout implements EventCenter.EventInterface {
    private final HomeActivity home;
    private TextView acSwitch;
    private TextView driverTemp, passTemp;
    private LinearLayout fanBlocks;
    private TextView frontDefrost, rearDefrost;
    private TextView heatD, heatP, ventD, ventP;
    private TextView cycleInner, cycleOuter, cycleAuto;
    private TextView syncBtn;

    public HvacPanelView(HomeActivity home) {
        super(home);
        this.home = home;
        setBackgroundColor(Color.argb(120, 0, 0, 0)); // 点外部关闭层
        setClickable(true);
        setOnClickListener(v -> { home.closeOverlay(); });

        LinearLayout panel = new LinearLayout(home);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.bg_panel);
        panel.setElevation(Ui.px(24));
        int pad = Ui.px(24);
        panel.setPadding(pad, pad, pad, pad);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(Ui.px(720), Ui.px(496), Gravity.BOTTOM | Gravity.END);
        plp.rightMargin = Ui.px(48);
        plp.bottomMargin = Ui.px(16);   // 面板 y112..608，距底部 Dock 上缘 16
        addView(panel, plp);
        panel.setAlpha(0f);
        panel.setTranslationY(Ui.px(60));
        panel.animate().alpha(1f).translationY(0).setDuration(240).start();
        // 面板内部点击不穿透关闭
        panel.setOnClickListener(null);
        panel.setClickable(true);

        LinearLayout head = new LinearLayout(home);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(72)));

        acSwitch = new TextView(home);
        acSwitch.setTextSize(Theme.T_MAIN * Ui.scale);
        acSwitch.setTextColor(Theme.onDarkPrimary());
        acSwitch.setMinHeight(Ui.px(72));
        acSwitch.setPadding(Ui.px(12), 0, Ui.px(24), 0);
        head.addView(acSwitch);
        acSwitch.setOnClickListener(v -> DataHub.get().hvac().setAcOn(!DataHub.get().hvac.acOn));

        syncBtn = new TextView(home);
        syncBtn.setTextSize(Theme.T_SUB * Ui.scale);
        syncBtn.setMinHeight(Ui.px(72));
        head.addView(syncBtn, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        syncBtn.setOnClickListener(v -> DataHub.get().hvac().setSync(!DataHub.get().hvac.dualSync));

        TextView close = new TextView(home);
        close.setText("✕");
        close.setTextColor(Theme.onDarkPrimary());
        close.setTextSize(Theme.T_MAIN * Ui.scale);
        close.setGravity(Gravity.CENTER);
        close.setMinWidth(Ui.px(72));
        close.setMinHeight(Ui.px(72));
        close.setPadding(0, 0, 0, 0);
        close.setOnClickListener(v -> home.closeOverlay());
        head.addView(close);

        // 双区温度
        LinearLayout temps = new LinearLayout(home);
        temps.setOrientation(LinearLayout.HORIZONTAL);
        temps.setGravity(Gravity.CENTER);
        panel.addView(temps, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(80)));
        tempZone(temps, "主驾", true);
        tempZone(temps, "副驾", false);

        // 风量 7 方块
        LinearLayout fanRow = new LinearLayout(home);
        fanRow.setOrientation(LinearLayout.HORIZONTAL);
        fanRow.setGravity(Gravity.CENTER);
        fanBlocks = new LinearLayout(home);
        fanBlocks.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 7; i++) {
            final int level = i + 1;
            TextView b = new TextView(home);
            b.setTextSize(18 * Ui.scale);
            b.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(72), Ui.px(72));
            lp.setMargins(Ui.px(0), 0, Ui.px(0), 0);
            fanBlocks.addView(b, lp);
        }
        fanRow.addView(fanMinusBtn(home));
        fanRow.addView(fanBlocks);
        fanRow.addView(fanPlusBtn(home));
        panel.addView(fanRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 除霜 + 循环 同排（压缩行数，保证设置入口可见）
        LinearLayout actions = new LinearLayout(home);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        panel.addView(actions, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(72)));
        frontDefrost = pill(home, "前除霜");
        frontDefrost.setOnClickListener(v -> DataHub.get().hvac().toggleFrontDefrost());
        rearDefrost = pill(home, "后除霜");
        rearDefrost.setOnClickListener(v -> DataHub.get().hvac().toggleRearDefrost());
        cycleInner = pill(home, "内循环");
        cycleInner.setOnClickListener(v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "0", null));
        cycleOuter = pill(home, "外循环");
        cycleOuter.setOnClickListener(v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "1", null));
        cycleAuto = pill(home, "自动 AQS");
        cycleAuto.setOnClickListener(v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "2", null));
        actions.addView(frontDefrost);
        actions.addView(rearDefrost);
        actions.addView(cycleInner); actions.addView(cycleOuter); actions.addView(cycleAuto);

        LinearLayout seats = new LinearLayout(home);
        seats.setOrientation(LinearLayout.HORIZONTAL);
        seats.setGravity(Gravity.CENTER);
        panel.addView(seats, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(72)));
        heatD = pill(home, "主驾加热");
        heatD.setOnClickListener(v -> DataHub.get().hvac().setSeatHeat(0, (DataHub.get().hvac.seatHeatDriver + 1) % 4));
        heatP = pill(home, "副驾加热");
        heatP.setOnClickListener(v -> DataHub.get().hvac().setSeatHeat(1, (DataHub.get().hvac.seatHeatPass + 1) % 4));
        ventD = pill(home, "主驾通风");
        ventD.setOnClickListener(v -> DataHub.get().hvac().setSeatVent(0, (DataHub.get().hvac.seatVentDriver + 1) % 4));
        ventP = pill(home, "副驾通风");
        ventP.setOnClickListener(v -> DataHub.get().hvac().setSeatVent(1, (DataHub.get().hvac.seatVentPass + 1) % 4));
        seats.addView(heatD); seats.addView(heatP); seats.addView(ventD); seats.addView(ventP);

        // 设置入口深链（固定在面板底部，不参与上方内容挤压）
        TextView settings = new TextView(home);
        settings.setText("⚙ " + home.getString(R.string.hvac_settings) + " ›");
        settings.setTextColor(Theme.accent());
        settings.setTextSize(Theme.T_MAIN * Ui.scale);
        settings.setPadding(0, 0, 0, 0);
        settings.setGravity(Gravity.CENTER);
        settings.setOnClickListener(v -> openHvacSettings());
        settings.setMinHeight(Ui.px(72));
        panel.addView(settings, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(72)));
        // 行高预算：72+80+72+72+72+72+48(padding) = 488 ≤ 496

        EventCenter.register(this);
        render();
    }

    private TextView fanMinusBtn(Context c) {
        return mini(c, "−", v -> DataHub.get().hvac().stepFan(-1));
    }

    private TextView fanPlusBtn(Context c) {
        return mini(c, "＋", v -> DataHub.get().hvac().stepFan(1));
    }

    private TextView mini(Context c, String icon, OnClickListener l) {
        TextView b = new TextView(c);
        b.setText(icon);
        b.setTextSize(Theme.T_MAIN * Ui.scale);
        b.setTextColor(Theme.onDarkPrimary());
        b.setGravity(Gravity.CENTER);
        int s = Ui.px(72); // 热区 ≥72，视觉圆钮 48（内缩）
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.panelChip());
        g.setCornerRadius(Ui.px(24));
        b.setBackground(new android.graphics.drawable.InsetDrawable(g, Ui.px(12), Ui.px(12), Ui.px(12), Ui.px(12)));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        lp.setMargins(Ui.px(4), 0, Ui.px(4), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private void tempZone(LinearLayout parent, String label, boolean driver) {
        LinearLayout zone = new LinearLayout(getContext());
        zone.setOrientation(LinearLayout.VERTICAL);
        zone.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
        parent.addView(zone, lp);
        TextView cap = new TextView(getContext());
        cap.setText(label);
        cap.setTextColor(Theme.textSecondary());
        cap.setTextSize(Theme.T_SUB * Ui.scale);
        cap.setGravity(Gravity.CENTER);
        zone.addView(cap);
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        zone.addView(row);
        TextView minus = mini(getContext(), "−", v -> {
            if (driver) DataHub.get().hvac().stepDriverTemp(-0.5f); else DataHub.get().hvac().stepPassTemp(-0.5f);
        });
        TextView val = new TextView(getContext());
        val.setTextSize(40 * Ui.scale);
        val.setTextColor(Theme.onDarkPrimary());
        val.setTextColor(Theme.textPrimary());
        val.setTypeface(Typeface.DEFAULT_BOLD);
        val.setGravity(Gravity.CENTER);
        if (driver) driverTemp = val; else passTemp = val;
        TextView plus = mini(getContext(), "＋", v -> {
            if (driver) DataHub.get().hvac().stepDriverTemp(0.5f); else DataHub.get().hvac().stepPassTemp(0.5f);
        });
        row.addView(minus);
        row.addView(val, new LinearLayout.LayoutParams(Ui.px(150), Ui.px(84)));
        row.addView(plus);
    }

    private TextView pill(Context c, String label) {
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextColor(Theme.textPrimary());
        t.setTextSize(Theme.T_SUB * Ui.scale);
        t.setGravity(Gravity.CENTER);
        int pad = Ui.px(12);
        t.setPadding(pad, Ui.px(10), pad, Ui.px(10));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.panelChip());
        g.setCornerRadius(Ui.px(12));
        // 视觉 56 高（上下内缩），热区 72 高
        t.setBackground(new android.graphics.drawable.InsetDrawable(g, 0, Ui.px(8), 0, Ui.px(8)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, Ui.px(72));
        lp.setMargins(Ui.px(6), 0, Ui.px(6), 0);
        t.setMinWidth(Ui.px(72));
        t.setLayoutParams(lp);
        return t;
    }

    private void openHvacSettings() {
        try {
            android.content.Intent it = android.content.Intent.parseUri("com.gwm.app.hvac", 0);
            android.content.Intent launch = home.getPackageManager().getLaunchIntentForPackage("com.gwm.app.hvac");
            if (launch != null) {
                launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                home.startActivity(launch);
                home.closeOverlay();
            } else {
                home.toast("空调设置未安装");
            }
        } catch (Throwable t) {
            home.toast("空调设置未响应");
        }
    }

    @Override public int[] getAcceptIds() { return new int[]{EventConstant.V3_HVAC_POWER}; }

    @Override public void onReceive(EventCenter.Event e) { render(); }

    private void render() {
        HvacState s = DataHub.get().hvac;
        HvacBridge hb = DataHub.get().hvac();
        // 深色玻璃面板：文字固定浅色，保证两模式下对比度
        syncBtn.setTextColor(s.dualSync ? Theme.accent() : Theme.onDarkSecondary());
        frontDefrost.setTextColor(s.frontDefrost ? Theme.accent() : Theme.onDarkPrimary());
        rearDefrost.setTextColor(s.rearDefrost ? Theme.accent() : Theme.onDarkPrimary());
        acSwitch.setText("A/C " + (s.acOn ? "开" : "关"));
        acSwitch.setTextColor(s.acOn ? Theme.accent() : Theme.textDisabled());
        boolean pending = s.pendingKey != null;
        if (pending) {
            // 读取-回读-确认 loading：等待期在头部显示「写入中…」
            syncBtn.setText(R.string.hvac_writing);
            syncBtn.setTextColor(Theme.accent());
        } else {
            syncBtn.setText(s.dualSync ? "双区同步：开" : "双区同步：关");
            syncBtn.setTextColor(s.dualSync ? Theme.accent() : Theme.textSecondary());
        }
        driverTemp.setTextColor(Theme.onDarkPrimary());
        passTemp.setTextColor(Theme.onDarkPrimary());
        driverTemp.setText(fmt(s.driverTemp) + "°");
        passTemp.setText(fmt(s.passTemp) + "°");
        for (int i = 0; i < 7; i++) {
            TextView b = (TextView) fanBlocks.getChildAt(i);
            b.setText(String.valueOf(i + 1));
            b.setTextColor(i < s.fanSpeed ? Color.WHITE : Theme.onDarkSecondary());
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(i < s.fanSpeed ? Theme.accent() : Theme.panelChip());
            g.setCornerRadius(Ui.px(6));
            b.setBackground(g);
        }
        heatD.setTextColor(s.seatHeatDriver > 0 ? Theme.accent() : Theme.onDarkPrimary());
        heatP.setTextColor(s.seatHeatPass > 0 ? Theme.accent() : Theme.onDarkPrimary());
        ventD.setTextColor(s.seatVentDriver > 0 ? Theme.accent() : Theme.onDarkPrimary());
        ventP.setTextColor(s.seatVentPass > 0 ? Theme.accent() : Theme.onDarkPrimary());
        heatD.setText("主驾加热" + (s.seatHeatDriver > 0 ? " " + s.seatHeatDriver : ""));
        heatP.setText("副驾加热" + (s.seatHeatPass > 0 ? " " + s.seatHeatPass : ""));
        ventD.setText("主驾通风" + (s.seatVentDriver > 0 ? " " + s.seatVentDriver : ""));
        ventP.setText("副驾通风" + (s.seatVentPass > 0 ? " " + s.seatVentPass : ""));
        cycleInner.setTextColor(s.cycle == 0 ? Theme.accent() : Theme.onDarkPrimary());
        cycleOuter.setTextColor(s.cycle == 1 ? Theme.accent() : Theme.onDarkPrimary());
        cycleAuto.setTextColor(s.cycle == 2 ? Theme.accent() : Theme.onDarkPrimary());
        // A/C 关闭置灰：仅 A/C 开关与设置入口可用
        float alpha = s.acOn ? 1f : 0.38f;
        if (pending) alpha *= 0.6f; // 写入等待期控件区变淡 + 头部「写入中…」
        driverTemp.setAlpha(alpha); passTemp.setAlpha(alpha);
        fanBlocks.setAlpha(alpha);
        frontDefrost.setAlpha(alpha); rearDefrost.setAlpha(alpha);
        heatD.setAlpha(alpha); heatP.setAlpha(alpha); ventD.setAlpha(alpha); ventP.setAlpha(alpha);
        cycleInner.setAlpha(alpha); cycleOuter.setAlpha(alpha); cycleAuto.setAlpha(alpha);
        syncBtn.setAlpha(alpha);
    }

    private static String fmt(float t) { return t == Math.floor(t) ? String.valueOf((int) t) : String.valueOf(t); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        render();
    }

    @Override protected void onDetachedFromWindow() {
        EventCenter.unregister(this);
        super.onDetachedFromWindow();
    }
}
