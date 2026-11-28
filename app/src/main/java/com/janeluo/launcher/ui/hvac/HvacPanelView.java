package com.janeluo.launcher.ui.hvac;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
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
 * P7 完整空调面板（2026-11-15 重构：新增风向 + 座椅档位回显）。
 *
 * 结构：标题（自动 / A/C / 双区同步）/ 双区大温度 / 风量 / 风向分段 / 循环+除霜 / 座椅加热通风 / 设置入口。
 * 「自动」是 AUTO 模式（Aptiv 功能 3，press/release 按钮）：开启后风量/风向由 ECU 接管，
 * 与原车 AUTO 键同语义，再点一次退出。
 * 与 Dock 快捷簇共享 HvacState；「是否开启」以系统总开关（功能 7）为准，且只影响温度/风量，
 * A/C、循环、除霜、风向、座椅都不参与置灰（与原车组件一致）。
 *
 * 风向是值型功能 19，**只有 4 段可写**（0=吹面 1=面+脚 2=吹脚 3=脚+霜）。SDK 对
 * 4=除霜 / 7=自动 直接丢弃（反编译 setHvacFunctionValue：只有 0..3 映射到 vendor
 * 1..4，default 打 "value not valid"），原车 UI 也只有这 4 个选择态。除霜走功能 10
 * 的「前除霜」chip；4/7 只作为回读态显示在副标题。座椅档位走 AptivCarSettingFunction
 * 64-67，同样实时回显。
 */
public class HvacPanelView extends FrameLayout implements EventCenter.EventInterface {
    private final HomeActivity home;
    private TextView acSwitch, acSub, syncBtn, autoSwitch;
    private TextView driverTemp, passTemp;
    private HvacQuickBar.FanBars fanBars;
    private TextView fanValue;
    private TextView frontDefrost, rearDefrost;
    private SeatChip heatD, heatP, ventD, ventP;
    private TextView cycleInner, cycleOuter, cycleAuto;
    private LinearLayout tempBox, fanBox, windBox, chips1, chips2;
    /** 风向分段：吹面 / 面+脚 / 吹脚 / 脚+霜（功能 19 可写域） */
    private final TextView[] airSegs = new TextView[4];
    private static final int[] AIR_SEG_MODES = {
            HvacState.AIR_FACE, HvacState.AIR_FACE_FOOT,
            HvacState.AIR_FOOT, HvacState.AIR_FOOT_DEFROST,
    };
    private static final String[] AIR_SEG_LABELS = {
            "吹面", "面+脚", "吹脚", "脚+霜",
    };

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
        panel.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(56)));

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

        // 自动模式（功能 3）：与 A/C 同级，点亮后风量/风向由 ECU 接管
        autoSwitch = new TextView(home);
        autoSwitch.setGravity(Gravity.CENTER);
        autoSwitch.setPadding(Ui.px(16), 0, Ui.px(16), 0);
        Design.label(autoSwitch, 15f, Theme.inkTertiary());
        autoSwitch.setOnClickListener(v -> DataHub.get().hvac().toggleAuto());
        LinearLayout.LayoutParams autolp = new LinearLayout.LayoutParams(
                Ui.px(104), Ui.px(48));
        autolp.rightMargin = Ui.px(10);
        head.addView(autoSwitch, autolp);
        Design.press(autoSwitch, 0.94f);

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
                LayoutParams.MATCH_PARENT, Ui.px(150));
        tblp.topMargin = Ui.px(4);
        panel.addView(tempBox, tblp);
        tempZone(tempBox, "主驾", true);
        View vd = new View(home);
        vd.setBackgroundColor(Theme.surfaceBorder());
        LinearLayout.LayoutParams vdlp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.px(1)), Ui.px(88));
        tempBox.addView(vd, vdlp);
        tempZone(tempBox, "副驾", false);

        // ---------- 风量 ----------
        fanBox = new LinearLayout(home);
        fanBox.setOrientation(LinearLayout.HORIZONTAL);
        fanBox.setGravity(Gravity.CENTER_VERTICAL);
        fanBox.setPadding(Ui.px(12), 0, Ui.px(12), 0);
        panel.addView(fanBox, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(64)));
        fanBox.addView(caption("风量"), captionLp(Ui.px(46)));

        fanBox.addView(mini(home, Icons.MINUS, v -> DataHub.get().hvac().stepFan(-1)));
        fanBars = new HvacQuickBar.FanBars(home);
        LinearLayout.LayoutParams fblp = new LinearLayout.LayoutParams(0, Ui.px(28), 1f);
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

        // ---------- 风向（功能 19） ----------
        windBox = new LinearLayout(home);
        windBox.setOrientation(LinearLayout.HORIZONTAL);
        windBox.setGravity(Gravity.CENTER_VERTICAL);
        windBox.setPadding(Ui.px(12), 0, Ui.px(12), 0);
        LinearLayout.LayoutParams wblp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(72));
        wblp.topMargin = Ui.px(6);
        panel.addView(windBox, wblp);
        windBox.addView(caption("风向"), captionLp(Ui.px(46)));

        LinearLayout track = new LinearLayout(home);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setGravity(Gravity.CENTER_VERTICAL);
        track.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(18)));
        track.setPadding(Ui.px(3), Ui.px(3), Ui.px(3), Ui.px(3));
        windBox.addView(track, new LinearLayout.LayoutParams(0, Ui.px(52), 1f));
        for (int i = 0; i < AIR_SEG_MODES.length; i++) {
            final int mode = AIR_SEG_MODES[i];
            TextView seg = new TextView(home);
            seg.setText(AIR_SEG_LABELS[i]);
            seg.setGravity(Gravity.CENTER);
            Design.label(seg, 13f, Theme.inkSecondary());
            seg.setOnClickListener(v -> DataHub.get().hvac().setAirMode(mode));
            Design.press(seg, 0.96f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
            slp.leftMargin = Ui.px(1);
            slp.rightMargin = Ui.px(1);
            track.addView(seg, slp);
            airSegs[i] = seg;
        }

        // ---------- 循环 + 除霜 ----------
        chips1 = new LinearLayout(home);
        chips1.setOrientation(LinearLayout.HORIZONTAL);
        chips1.setGravity(Gravity.CENTER_VERTICAL);
        chips1.setPadding(Ui.px(12), 0, Ui.px(12), 0);
        LinearLayout.LayoutParams c1lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(54));
        c1lp.topMargin = Ui.px(6);
        panel.addView(chips1, c1lp);
        chips1.addView(caption("循环"), captionLp(Ui.px(32)));
        cycleInner = chip(home, "内循环", v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "0", null));
        cycleOuter = chip(home, "外循环", v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "1", null));
        cycleAuto = chip(home, "自动 AQS", v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "2", null));
        addChip(chips1, cycleInner);
        addChip(chips1, cycleOuter);
        addChip(chips1, cycleAuto);
        View gap = new View(home);
        gap.setBackgroundColor(Theme.surfaceBorder());
        LinearLayout.LayoutParams gapLp = new LinearLayout.LayoutParams(Ui.px(1), Ui.px(22));
        gapLp.leftMargin = Ui.px(10);
        gapLp.rightMargin = Ui.px(10);
        chips1.addView(gap, gapLp);
        frontDefrost = chip(home, "前除霜", v -> DataHub.get().hvac().toggleFrontDefrost());
        rearDefrost = chip(home, "后除霜", v -> DataHub.get().hvac().toggleRearDefrost());
        addChip(chips1, frontDefrost);
        addChip(chips1, rearDefrost);

        // ---------- 座椅加热 / 通风 ----------
        chips2 = new LinearLayout(home);
        chips2.setOrientation(LinearLayout.HORIZONTAL);
        chips2.setGravity(Gravity.CENTER_VERTICAL);
        chips2.setPadding(Ui.px(12), 0, Ui.px(12), 0);
        LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(54));
        c2lp.topMargin = Ui.px(6);
        panel.addView(chips2, c2lp);
        chips2.addView(caption("座椅"), captionLp(Ui.px(32)));
        heatD = seatChip(home, "主驾加热", v -> DataHub.get().hvac().setSeatHeat(0, (DataHub.get().hvac.seatHeatDriver + 1) % 4));
        heatP = seatChip(home, "副驾加热", v -> DataHub.get().hvac().setSeatHeat(1, (DataHub.get().hvac.seatHeatPass + 1) % 4));
        ventD = seatChip(home, "主驾通风", v -> DataHub.get().hvac().setSeatVent(0, (DataHub.get().hvac.seatVentDriver + 1) % 4));
        ventP = seatChip(home, "副驾通风", v -> DataHub.get().hvac().setSeatVent(1, (DataHub.get().hvac.seatVentPass + 1) % 4));
        addChip(chips2, heatD);
        addChip(chips2, heatP);
        addChip(chips2, ventD);
        addChip(chips2, ventP);

        // ---------- 底部 ----------
        LinearLayout footer = new LinearLayout(home);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(44));
        flp.topMargin = Ui.px(6);
        panel.addView(footer, flp);
        TextView note = new TextView(home);
        note.setText("语音 / 原车面板的改动会实时同步");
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
                LayoutParams.WRAP_CONTENT, Ui.px(44)));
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
        row.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.px(2);
        zone.addView(row, rlp);

        row.addView(roundStep(getContext(), Icons.MINUS, v -> {
            if (driver) DataHub.get().hvac().stepDriverTemp(-0.5f);
            else DataHub.get().hvac().stepPassTemp(-0.5f);
        }));
        TextView val = new TextView(getContext());
        Design.number(val, 52f, Theme.ink());
        val.setGravity(Gravity.CENTER);
        if (driver) driverTemp = val; else passTemp = val;
        row.addView(val, new LinearLayout.LayoutParams(Ui.px(168), LayoutParams.WRAP_CONTENT));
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
        outer.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(68), Ui.px(68)));
        return outer;
    }

    private View mini(Context c, String icon, OnClickListener l) {
        FrameLayout outer = new FrameLayout(c);
        FrameLayout circle = new FrameLayout(c);
        circle.setBackground(Design.ripple(Design.roundRect(Theme.chipBg(), Ui.px(22)),
                Ui.px(22), 0x22FFFFFF));
        IconView iv = new IconView(c);
        iv.icon(icon).stroke(2.2f).color(Theme.inkSecondary()).iconScale(0.36f);
        circle.addView(iv, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        outer.addView(circle, new FrameLayout.LayoutParams(
                Ui.px(44), Ui.px(44), Gravity.CENTER));
        outer.setOnClickListener(l);
        Design.repeatPress(outer, 0.9f);
        outer.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(56), Ui.px(60)));
        return outer;
    }

    /** 控件组左侧的微型标题（风量 / 风向 / 循环 / 除霜 / 座椅共用）。 */
    private TextView caption(String text) {
        TextView t = new TextView(getContext());
        t.setText(text);
        Design.label(t, 12f, Theme.inkTertiary());
        return t;
    }

    private LinearLayout.LayoutParams captionLp(float widthPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) widthPx, LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.px(6);
        return lp;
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

    private SeatChip seatChip(Context c, String label, OnClickListener l) {
        SeatChip chip = new SeatChip(c, label);
        chip.setOnClickListener(l);
        Design.press(chip, 0.94f);
        return chip;
    }

    private void addChip(LinearLayout row, View chip) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, Ui.px(48), 1f);
        lp.leftMargin = Ui.px(3);
        lp.rightMargin = Ui.px(3);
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
        String air = HvacState.airModeLabel(s.airMode);
        String sub;
        if (!s.supported) {
            sub = "空调服务未连接";
        } else if (!s.hvacOn) {
            sub = "空调已关闭 · " + air;
        } else {
            String mode = s.autoMode ? "自动空调"
                    : (s.cycle == 2 ? "自动 AQS" : "手动空调");
            // AUTO 生效时风向本身就是「自动」，不再重复追加
            boolean skipAir = s.autoMode && s.airMode == HvacState.AIR_AUTO;
            sub = skipAir ? mode : mode + " · " + air;
        }
        acSub.setText(sub);
        acSwitch.setText("A/C " + (s.acOn ? "开" : "关"));
        acSwitch.setTextColor(s.acOn ? Theme.accent() : Theme.inkTertiary());
        acSwitch.setBackground(Design.ripple(Design.roundRect(
                s.acOn ? Theme.accentSoft(0x2E) : Theme.chipBg(), Ui.px(21)),
                Ui.px(21), 0x22FFFFFF));

        boolean autoPending = HvacBridge.K_AUTO.equals(s.pendingKey);
        autoSwitch.setText(autoPending ? "写入中…" : "自动 " + (s.autoMode ? "开" : "关"));
        autoSwitch.setTextColor(s.autoMode ? Theme.accent() : Theme.inkTertiary());
        autoSwitch.setBackground(Design.ripple(Design.roundRect(
                s.autoMode ? Theme.accentSoft(0x2E) : Theme.chipBg(), Ui.px(21)),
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

        renderAirMode(s);
        setChip(frontDefrost, "前除霜", s.frontDefrost);
        setChip(rearDefrost, "后除霜", s.rearDefrost);
        heatD.render("主驾加热", s.seatHeatDriver);
        heatP.render("副驾加热", s.seatHeatPass);
        ventD.render("主驾通风", s.seatVentDriver);
        ventP.render("副驾通风", s.seatVentPass);
        setChip(cycleInner, "内循环", s.cycle == 0);
        setChip(cycleOuter, "外循环", s.cycle == 1);
        setChip(cycleAuto, "自动 AQS", s.cycle == 2);

        // 服务不可用才整组置灰；空调总开关关闭只影响温度/风量（原车同款遮挡逻辑）。
        // 写入等待只淡化被写入的那一组，避免点一次循环整块面板闪灰。
        float base = s.supported ? 1f : 0.30f;
        float airDim = (s.supported && !s.hvacOn) ? 0.38f : base;
        String pending = s.pendingKey;
        tempBox.setAlpha(airDim * (pendingIn(pending, HvacBridge.K_DRIVER_TEMP, HvacBridge.K_PASS_TEMP) ? 0.6f : 1f));
        fanBox.setAlpha(airDim * (HvacBridge.K_FAN.equals(pending) ? 0.6f : 1f));
        windBox.setAlpha(base * (HvacBridge.K_AIR_MODE.equals(pending) ? 0.6f : 1f));
        // 循环/除霜/座椅独立于空调总开关
        chips1.setAlpha(base * (pendingIn(pending,
                HvacBridge.K_CYCLE, HvacBridge.K_FRONT_DEFROST, HvacBridge.K_REAR_DEFROST) ? 0.6f : 1f));
        chips2.setAlpha(base * (pendingIn(pending,
                HvacBridge.K_SEAT_HEAT_D, HvacBridge.K_SEAT_HEAT_P,
                HvacBridge.K_SEAT_VENT_D, HvacBridge.K_SEAT_VENT_P) ? 0.6f : 1f));
    }

    private void renderAirMode(HvacState s) {
        boolean known = s.supported;
        for (int i = 0; i < airSegs.length; i++) {
            boolean active = known && s.airMode == AIR_SEG_MODES[i];
            TextView seg = airSegs[i];
            seg.setTextColor(active ? Theme.accent() : Theme.inkSecondary());
            seg.setBackground(active
                    ? Design.ripple(Design.roundRect(Theme.accentSoft(0x2E), Ui.px(15)),
                    Ui.px(15), 0x33FFFFFF)
                    : Design.ripple(Design.roundRect(0x00000000, Ui.px(15)),
                    Ui.px(15), 0x22FFFFFF));
        }
    }

    private void setChip(TextView chip, String text, boolean active) {
        chip.setText(text);
        chip.setTextColor(active ? Theme.accent() : Theme.inkSecondary());
        chip.setBackground(Design.ripple(Design.roundRect(
                active ? Theme.accentSoft(0x2A) : Theme.chipBg(), Ui.px(14)),
                Ui.px(14), 0x22FFFFFF));
    }

    private static boolean pendingIn(String pending, String... keys) {
        if (pending == null) return false;
        for (String k : keys) if (k.equals(pending)) return true;
        return false;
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

    /**
     * 座椅 chip：标签 + 三格档位点。语音/原车面板改档位后点阵随 HvacState 一起刷新，
     * 用户不用点桌面就能看到 ECU 的真实状态。
     */
    private static final class SeatChip extends LinearLayout {
        private final TextView label;
        private final LevelBars bars;

        SeatChip(Context c, String text) {
            super(c);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER);
            setPadding(Ui.px(10), 0, Ui.px(10), 0);
            label = new TextView(c);
            label.setText(text);
            Design.label(label, 13f, Theme.inkSecondary());
            addView(label, new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            bars = new LevelBars(c);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    Ui.px(20), Ui.px(13));
            dlp.leftMargin = Ui.px(8);
            addView(bars, dlp);
        }

        void render(String text, int level) {
            label.setText(text);
            boolean active = level > 0;
            label.setTextColor(active ? Theme.accent() : Theme.inkSecondary());
            bars.setLevel(level);
            setBackground(Design.ripple(Design.roundRect(
                    active ? Theme.accentSoft(0x2A) : Theme.chipBg(), Ui.px(14)),
                    Ui.px(14), 0x22FFFFFF));
        }
    }

    /** 3 格竖向档位条（高度递增，点亮数 = 档位，0 档全灭）。 */
    private static final class LevelBars extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private int level;

        LevelBars(Context c) { super(c); }

        void setLevel(int l) {
            level = Math.max(0, Math.min(3, l));
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            int n = 3;
            float gap = getWidth() * 0.18f;
            float w = (getWidth() - gap * (n - 1)) / n;
            float h = getHeight();
            float[] ratio = {0.5f, 0.72f, 1f};
            for (int i = 0; i < n; i++) {
                float bh = h * ratio[i];
                float left = i * (w + gap);
                r.set(left, h - bh, left + w, h);
                p.setColor(i < level ? Theme.accent() : Theme.chipBgStrong());
                canvas.drawRoundRect(r, w / 2f, w / 2f, p);
            }
        }
    }
}
