package com.janeluo.launcher.ui.hvac;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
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
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * P7 完整空调面板（2026-11-06 重构）：760×520 玻璃面板，自 Dock 上方右侧展开。
 *
 * 结构：标题 + A/C 胶囊 + 双区同步 + 关闭 / 双区大温度 / 风量阶梯 / 舒适功能 chips / 设置入口。
 * 与 Dock 快捷簇共享 HvacState；「是否开启」以系统总开关（功能 7）为准，且只影响温度/风量，
 * A/C 压缩机开关只更新 A/C 胶囊自身，不再让整组控件变灰。
 */
public class HvacPanelView extends FrameLayout implements EventCenter.EventInterface {
    private final HomeActivity home;
    private TextView acSwitch, acSub, syncBtn;
    private TextView driverTemp, passTemp;
    private HvacQuickBar.FanBars fanBars;
    private TextView fanValue;
    private TextView frontDefrost, rearDefrost, heatD, heatP, ventD, ventP;
    private TextView cycleInner, cycleOuter, cycleAuto;
    private LinearLayout tempBox, fanBox, chips1, chips2;

    public HvacPanelView(HomeActivity home) {
        super(home);
        this.home = home;
        setBackgroundColor(0x80000000);
        setClickable(true);
        setOnClickListener(v -> home.closeOverlay());

        LinearLayout panel = new LinearLayout(home);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(new SurfaceDrawable(Theme.LEVEL_PANEL, Ui.px(28)));
        panel.setElevation(Ui.px(24));
        panel.setPadding(Ui.px(24), Ui.px(18), Ui.px(24), Ui.px(16));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                Ui.px(760), Ui.px(560), Gravity.BOTTOM | Gravity.END);
        plp.rightMargin = Ui.px(48);
        plp.bottomMargin = Ui.px(16);
        addView(panel, plp);
        panel.setAlpha(0f);
        panel.setTranslationY(Ui.px(44));
        panel.animate().alpha(1f).translationY(0).setDuration(280)
                .setInterpolator(Design.easeOut()).start();
        panel.setClickable(true);
        panel.setOnClickListener(null);

        // ---------- 头部 ----------
        LinearLayout head = new LinearLayout(home);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(58)));

        LinearLayout titleBox = new LinearLayout(home);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(titleBox, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        TextView title = new TextView(home);
        title.setText("空调");
        Design.type(title, 24f, Theme.ink(), Design.medium(), 0f);
        titleBox.addView(title);
        acSub = new TextView(home);
        Design.body(acSub, 12f, Theme.inkTertiary());
        titleBox.addView(acSub);

        acSwitch = new TextView(home);
        acSwitch.setGravity(Gravity.CENTER);
        acSwitch.setPadding(Ui.px(16), 0, Ui.px(16), 0);
        Design.label(acSwitch, 15f, Theme.accent());
        acSwitch.setOnClickListener(v -> DataHub.get().hvac().setAcOn(!DataHub.get().hvac.acOn));
        LinearLayout.LayoutParams aslp = new LinearLayout.LayoutParams(
                Ui.px(120), Ui.px(48));
        aslp.rightMargin = Ui.px(10);
        head.addView(acSwitch, aslp);
        Design.press(acSwitch, 0.94f);

        syncBtn = new TextView(home);
        syncBtn.setGravity(Gravity.CENTER);
        syncBtn.setPadding(Ui.px(16), 0, Ui.px(16), 0);
        Design.label(syncBtn, 15f, Theme.inkSecondary());
        syncBtn.setOnClickListener(v -> DataHub.get().hvac().setSync(!DataHub.get().hvac.dualSync));
        head.addView(syncBtn, new LinearLayout.LayoutParams(
                Ui.px(132), Ui.px(48)));
        Design.press(syncBtn, 0.94f);

        FrameLayout close = new FrameLayout(home);
        close.setBackground(Design.ripple(Design.roundRect(0x14FFFFFF, Ui.px(24)),
                Ui.px(24), 0x22FFFFFF));
        IconView x = new IconView(home);
        x.icon(Icons.CLOSE).stroke(2f).color(Theme.inkSecondary()).iconScale(0.38f);
        close.addView(x, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        close.setOnClickListener(v -> home.closeOverlay());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.px(56), Ui.px(56));
        clp.leftMargin = Ui.px(10);
        head.addView(close, clp);
        Design.press(close, 0.9f);

        // ---------- 双区温度 ----------
        tempBox = new LinearLayout(home);
        tempBox.setOrientation(LinearLayout.HORIZONTAL);
        tempBox.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(170));
        tblp.topMargin = Ui.px(6);
        panel.addView(tempBox, tblp);
        tempZone(tempBox, "主驾", true);
        View vd = new View(home);
        vd.setBackgroundColor(Theme.surfaceBorder());
        LinearLayout.LayoutParams vdlp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.px(1)), Ui.px(92));
        tempBox.addView(vd, vdlp);
        tempZone(tempBox, "副驾", false);

        // ---------- 风量 ----------
        fanBox = new LinearLayout(home);
        fanBox.setOrientation(LinearLayout.HORIZONTAL);
        fanBox.setGravity(Gravity.CENTER_VERTICAL);
        fanBox.setPadding(Ui.px(12), 0, Ui.px(12), 0);
        panel.addView(fanBox, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(76)));
        TextView fl = new TextView(home);
        fl.setText("风量");
        Design.label(fl, 12f, Theme.inkTertiary());
        fanBox.addView(fl, new LinearLayout.LayoutParams(Ui.px(46), LayoutParams.WRAP_CONTENT));

        fanBox.addView(mini(home, Icons.MINUS, v -> DataHub.get().hvac().stepFan(-1)));
        fanBars = new HvacQuickBar.FanBars(home);
        LinearLayout.LayoutParams fblp = new LinearLayout.LayoutParams(0, Ui.px(30), 1f);
        fblp.leftMargin = Ui.px(10);
        fblp.rightMargin = Ui.px(10);
        fanBox.addView(fanBars, fblp);
        fanBox.addView(mini(home, Icons.PLUS, v -> DataHub.get().hvac().stepFan(1)));
        fanValue = new TextView(home);
        Design.label(fanValue, 13f, Theme.inkSecondary());
        fanValue.setGravity(Gravity.END);
        LinearLayout.LayoutParams fvlp = new LinearLayout.LayoutParams(
                Ui.px(44), LayoutParams.WRAP_CONTENT);
        fvlp.leftMargin = Ui.px(6);
        fanBox.addView(fanValue, fvlp);

        // ---------- 舒适功能 ----------
        chips1 = new LinearLayout(home);
        chips1.setOrientation(LinearLayout.HORIZONTAL);
        chips1.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams c1lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(64));
        c1lp.topMargin = Ui.px(4);
        panel.addView(chips1, c1lp);
        frontDefrost = chip(home, "前除霜", v -> DataHub.get().hvac().toggleFrontDefrost());
        rearDefrost = chip(home, "后除霜", v -> DataHub.get().hvac().toggleRearDefrost());
        heatD = chip(home, "主驾加热", v -> DataHub.get().hvac().setSeatHeat(0, (DataHub.get().hvac.seatHeatDriver + 1) % 4));
        heatP = chip(home, "副驾加热", v -> DataHub.get().hvac().setSeatHeat(1, (DataHub.get().hvac.seatHeatPass + 1) % 4));
        addChip(chips1, frontDefrost);
        addChip(chips1, rearDefrost);
        addChip(chips1, heatD);
        addChip(chips1, heatP);

        chips2 = new LinearLayout(home);
        chips2.setOrientation(LinearLayout.HORIZONTAL);
        chips2.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(64));
        c2lp.topMargin = Ui.px(8);
        panel.addView(chips2, c2lp);
        ventD = chip(home, "主驾通风", v -> DataHub.get().hvac().setSeatVent(0, (DataHub.get().hvac.seatVentDriver + 1) % 4));
        ventP = chip(home, "副驾通风", v -> DataHub.get().hvac().setSeatVent(1, (DataHub.get().hvac.seatVentPass + 1) % 4));
        cycleInner = chip(home, "内循环", v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "0", null));
        cycleOuter = chip(home, "外循环", v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "1", null));
        cycleAuto = chip(home, "自动 AQS", v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "2", null));
        addChip(chips2, ventD);
        addChip(chips2, ventP);
        addChip(chips2, cycleInner);
        addChip(chips2, cycleOuter);
        addChip(chips2, cycleAuto);

        // ---------- 底部 ----------
        LinearLayout footer = new LinearLayout(home);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(56));
        flp.topMargin = Ui.px(6);
        panel.addView(footer, flp);
        TextView note = new TextView(home);
        note.setText("A/C 关闭时风量与除霜独立可用");
        Design.body(note, 11f, Theme.inkTertiary());
        footer.addView(note, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout settings = new LinearLayout(home);
        settings.setOrientation(LinearLayout.HORIZONTAL);
        settings.setGravity(Gravity.CENTER_VERTICAL);
        TextView st = new TextView(home);
        st.setText(home.getString(R.string.hvac_settings));
        Design.label(st, 13f, Theme.accent());
        settings.addView(st);
        IconView chev = new IconView(home);
        chev.icon(Icons.CHEVRON).stroke(2f).color(Theme.accent()).iconScale(0.5f);
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(Ui.px(16), Ui.px(16));
        chlp.leftMargin = Ui.px(4);
        settings.addView(chev, chlp);
        settings.setOnClickListener(v -> openHvacSettings());
        footer.addView(settings, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(56)));
        Design.press(settings, 0.94f);

        EventCenter.register(this);
        render();
    }

    private void tempZone(LinearLayout parent, String label, boolean driver) {
        LinearLayout zone = new LinearLayout(getContext());
        zone.setOrientation(LinearLayout.VERTICAL);
        zone.setGravity(Gravity.CENTER);
        parent.addView(zone, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        TextView cap = new TextView(getContext());
        cap.setText(label);
        cap.setGravity(Gravity.CENTER);
        Design.label(cap, 12f, Theme.inkTertiary());
        zone.addView(cap, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.px(4);
        row.setGravity(Gravity.CENTER);
        zone.addView(row, rlp);

        row.addView(roundStep(getContext(), Icons.MINUS, v -> {
            if (driver) DataHub.get().hvac().stepDriverTemp(-0.5f);
            else DataHub.get().hvac().stepPassTemp(-0.5f);
        }));
        TextView val = new TextView(getContext());
        Design.number(val, 56f, Theme.ink());
        val.setGravity(Gravity.CENTER);
        if (driver) driverTemp = val; else passTemp = val;
        row.addView(val, new LinearLayout.LayoutParams(Ui.px(172), LayoutParams.WRAP_CONTENT));
        row.addView(roundStep(getContext(), Icons.PLUS, v -> {
            if (driver) DataHub.get().hvac().stepDriverTemp(0.5f);
            else DataHub.get().hvac().stepPassTemp(0.5f);
        }));
    }

    private View roundStep(Context c, String icon, OnClickListener l) {
        FrameLayout outer = new FrameLayout(c);
        FrameLayout circle = new FrameLayout(c);
        circle.setBackground(Design.ripple(Design.roundRect(Theme.chipBg(), Ui.px(28)),
                Ui.px(28), 0x22FFFFFF));
        IconView iv = new IconView(c);
        iv.icon(icon).stroke(2.2f).color(Theme.inkSecondary()).iconScale(0.36f);
        circle.addView(iv, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        outer.addView(circle, new FrameLayout.LayoutParams(
                Ui.px(56), Ui.px(56), Gravity.CENTER));
        outer.setOnClickListener(l);
        Design.repeatPress(outer, 0.9f);
        outer.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(72), Ui.px(72)));
        return outer;
    }

    private View mini(Context c, String icon, OnClickListener l) {
        FrameLayout outer = new FrameLayout(c);
        FrameLayout circle = new FrameLayout(c);
        circle.setBackground(Design.ripple(Design.roundRect(Theme.chipBg(), Ui.px(26)),
                Ui.px(26), 0x22FFFFFF));
        IconView iv = new IconView(c);
        iv.icon(icon).stroke(2.2f).color(Theme.inkSecondary()).iconScale(0.36f);
        circle.addView(iv, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        outer.addView(circle, new FrameLayout.LayoutParams(
                Ui.px(52), Ui.px(52), Gravity.CENTER));
        outer.setOnClickListener(l);
        Design.repeatPress(outer, 0.9f);
        outer.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(72), Ui.px(72)));
        return outer;
    }

    private TextView chip(Context c, String label, OnClickListener l) {
        TextView t = new TextView(c);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        Design.label(t, 14f, Theme.inkSecondary());
        t.setOnClickListener(l);
        Design.press(t, 0.94f);
        return t;
    }

    private void addChip(LinearLayout row, TextView chip) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, Ui.px(56), 1f);
        lp.leftMargin = Ui.px(4);
        lp.rightMargin = Ui.px(4);
        row.addView(chip, lp);
    }

    private void openHvacSettings() {
        try {
            android.content.Intent launch = home.getPackageManager()
                    .getLaunchIntentForPackage("com.gwm.app.hvac");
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
        acSub.setText(!s.supported ? "空调服务未连接"
                : (!s.hvacOn ? "空调已关闭" : (s.cycle == 2 ? "自动 AQS" : "手动空调")));
        acSwitch.setText("A/C " + (s.acOn ? "开" : "关"));
        acSwitch.setTextColor(s.acOn ? Theme.accent() : Theme.inkTertiary());
        acSwitch.setBackground(Design.ripple(Design.roundRect(
                s.acOn ? Theme.accentSoft(0x2E) : Theme.chipBg(), Ui.px(21)),
                Ui.px(21), 0x22FFFFFF));
        boolean dualPending = HvacBridge.K_DUAL.equals(s.pendingKey);
        syncBtn.setText(dualPending ? "写入中…" : (s.dualSync ? "双区同步" : "分区控制"));
        syncBtn.setTextColor(dualPending || s.dualSync ? Theme.accent() : Theme.inkSecondary());
        syncBtn.setBackground(Design.roundRect(s.dualSync ? Theme.accentSoft(0x24) : 0x00000000,
                Ui.px(21)));

        if (s.supported) {
            driverTemp.setText(fmt(s.driverTemp) + "°");
            passTemp.setText(fmt(s.passTemp) + "°");
            fanBars.setLevel(s.fanSpeed);
            fanValue.setText(s.fanSpeed + "/7");
        } else {
            driverTemp.setText("--");
            passTemp.setText("--");
            fanBars.setLevel(0);
            fanValue.setText("--");
        }
        driverTemp.setTextColor(Theme.ink());
        passTemp.setTextColor(Theme.ink());

        setChip(frontDefrost, "前除霜", s.frontDefrost);
        setChip(rearDefrost, "后除霜", s.rearDefrost);
        setChip(heatD, "主驾加热" + (s.seatHeatDriver > 0 ? " " + s.seatHeatDriver : ""), s.seatHeatDriver > 0);
        setChip(heatP, "副驾加热" + (s.seatHeatPass > 0 ? " " + s.seatHeatPass : ""), s.seatHeatPass > 0);
        setChip(ventD, "主驾通风" + (s.seatVentDriver > 0 ? " " + s.seatVentDriver : ""), s.seatVentDriver > 0);
        setChip(ventP, "副驾通风" + (s.seatVentPass > 0 ? " " + s.seatVentPass : ""), s.seatVentPass > 0);
        setChip(cycleInner, "内循环", s.cycle == 0);
        setChip(cycleOuter, "外循环", s.cycle == 1);
        setChip(cycleAuto, "自动 AQS", s.cycle == 2);

        // 服务不可用才整组置灰；空调总开关关闭只影响温度/风量（原车同款遮挡逻辑）。
        // 写入等待只淡化被写入的那一组，避免点一次循环整块面板闪灰。
        float base = s.supported ? 1f : 0.30f;
        float air = (s.supported && !s.hvacOn) ? 0.38f : base;
        String pending = s.pendingKey;
        tempBox.setAlpha(air * ((HvacBridge.K_DRIVER_TEMP.equals(pending)
                || HvacBridge.K_PASS_TEMP.equals(pending)) ? 0.6f : 1f));
        fanBox.setAlpha(air * (HvacBridge.K_FAN.equals(pending) ? 0.6f : 1f));
        chips1.setAlpha(base); // 除霜/座椅不随空调总开关置灰
        chips2.setAlpha(base); // 座椅通风/内外循环同样独立
    }

    private void setChip(TextView chip, String text, boolean active) {
        chip.setText(text);
        chip.setTextColor(active ? Theme.accent() : Theme.inkSecondary());
        chip.setBackground(Design.ripple(Design.roundRect(
                active ? Theme.accentSoft(0x2A) : Theme.chipBg(), Ui.px(14)),
                Ui.px(14), 0x22FFFFFF));
    }

    private static String fmt(float t) {
        return t == Math.floor(t) ? String.valueOf((int) t) : String.valueOf(t);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        render();
    }

    @Override protected void onDetachedFromWindow() {
        EventCenter.unregister(this);
        super.onDetachedFromWindow();
    }
}
