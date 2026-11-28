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
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.HvacBridge;
import com.janeluo.launcher.data.HvacState;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.LocalStats;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * Dock 空调控制簇（2026-11-06 重构）。
 *
 * 旧版是十几个漂浮的小 chip；新版把「主驾 / 副驾 / 风量 / 循环 / 风向 / 自动 / 空调」做成
 * 同一基线上的读数 + 步进器，标签内联、数值用轻字重，视觉上像一条车控仪表带。
 * 「自动」是独立的模式按钮（Aptiv 功能 3，press/release）：点亮表示 ECU 接管风量/风向，
 * 再点一次退出自动，与原车 AUTO 键同语义。
 * 「空调是否开启」以系统总开关（功能 7）为准：关闭时只把温度/风量降透明（点按会先开
 * 空调再执行，与原车组件一致）；A/C、内外循环不参与置灰。写入等待只淡化被写入的那一组，
 * 避免点一次循环就让整条栏闪灰。
 */
public class HvacQuickBar extends LinearLayout implements EventCenter.EventInterface {
    private final LinearLayout driverBox, passBox, fanBox, cycleBox, airBox;
    private final TextView driverTemp, passTemp, cycleText, airText, acLabel;
    private final FanBars fanBars;
    private final FrameLayout acBtn;
    private final IconView acIcon;
    private final FrameLayout autoHit;
    private final TextView autoText;
    private FrameLayout airBtn;
    private Runnable panelOpener;

    /**
     * 功能 19 可写域只有 4 段：吹面 → 面+脚 → 吹脚 → 脚+霜。
     * 除霜/自动不是功能 19 的写入值（SDK 会丢弃），除霜走长按功能 10。
     */
    private static final int[] AIR_ORDER = {
            HvacState.AIR_FACE, HvacState.AIR_FACE_FOOT,
            HvacState.AIR_FOOT, HvacState.AIR_FOOT_DEFROST,
    };

    public HvacQuickBar(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Ui.px(6), 0, Ui.px(6), 0);

        // 主驾
        driverBox = section(c, "主驾");
        driverBox.addView(step(c, Icons.MINUS, "hvac_temp", v -> DataHub.get().hvac().stepDriverTemp(-0.5f)));
        driverTemp = value(c);
        driverBox.addView(driverTemp, new LinearLayout.LayoutParams(Ui.px(60), Ui.px(72)));
        driverBox.addView(step(c, Icons.PLUS, "hvac_temp", v -> DataHub.get().hvac().stepDriverTemp(0.5f)));
        addView(driverBox);
        driverTemp.setOnClickListener(v -> openPanel());

        addView(divider(c));

        // 副驾
        passBox = section(c, "副驾");
        passBox.addView(step(c, Icons.MINUS, "hvac_temp", v -> DataHub.get().hvac().stepPassTemp(-0.5f)));
        passTemp = value(c);
        passBox.addView(passTemp, new LinearLayout.LayoutParams(Ui.px(60), Ui.px(72)));
        passBox.addView(step(c, Icons.PLUS, "hvac_temp", v -> DataHub.get().hvac().stepPassTemp(0.5f)));
        addView(passBox);
        passTemp.setOnClickListener(v -> openPanel());

        addView(divider(c));

        // 风量
        fanBox = section(c, "风量");
        fanBox.addView(step(c, Icons.MINUS, "hvac_fan", v -> DataHub.get().hvac().stepFan(-1)));
        fanBars = new FanBars(c);
        LinearLayout.LayoutParams fblp = new LinearLayout.LayoutParams(Ui.px(58), Ui.px(48));
        fblp.leftMargin = Ui.px(2);
        fblp.rightMargin = Ui.px(2);
        fanBox.addView(fanBars, fblp);
        fanBars.setOnClickListener(v -> openPanel());
        fanBars.setMinimumHeight(Ui.dp(48));
        fanBox.addView(step(c, Icons.PLUS, "hvac_fan", v -> DataHub.get().hvac().stepFan(1)));
        addView(fanBox);

        addView(divider(c));

        // 循环
        cycleBox = section(c, "循环");
        cycleText = new TextView(c);
        Design.type(cycleText, Design.T_LABEL, Theme.ink(), Design.medium(), 0f);
        cycleText.setGravity(Gravity.CENTER);
        FrameLayout cycleOuter = new FrameLayout(c);
        FrameLayout cycleHit = new FrameLayout(c);
        cycleHit.setBackground(Design.ripple(Design.roundRect(Theme.chipBgStrong(), Ui.px(25)),
                Ui.px(25), 0x22FFFFFF));
        cycleHit.addView(cycleText, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        cycleOuter.addView(cycleHit, new FrameLayout.LayoutParams(
                Ui.px(50), Ui.px(50), Gravity.CENTER));
        cycleOuter.setOnClickListener(v -> {
            Design.tick(v);
            LocalStats.bump(getContext(), "hvac_cycle");
            DataHub.get().hvac().cycleToggle();
        });
        cycleBox.addView(cycleOuter, new LinearLayout.LayoutParams(Ui.px(60), Ui.px(72)));
        addView(cycleBox);
        Design.press(cycleOuter, 0.9f);

        addView(divider(c));

        // 风向：点击在 4 个可写模式间循环；长按 500ms 直接开前除霜（功能 10）
        airBox = section(c, "风向");
        airText = new TextView(c);
        Design.type(airText, Design.T_MICRO, Theme.ink(), Design.medium(), 0f);
        airText.setGravity(Gravity.CENTER);
        FrameLayout airOuter = new FrameLayout(c);
        FrameLayout airHit = new FrameLayout(c);
        airHit.setBackground(Design.ripple(Design.roundRect(Theme.chipBgStrong(), Ui.px(28)),
                Ui.px(28), 0x22FFFFFF));
        LinearLayout airInner = new LinearLayout(c);
        airInner.setOrientation(LinearLayout.VERTICAL);
        airInner.setGravity(Gravity.CENTER);
        IconView airIcon = new IconView(c);
        airIcon.icon(Icons.WIND).stroke(1.8f).color(Theme.inkSecondary()).iconScale(0.40f);
        airInner.addView(airIcon, new LinearLayout.LayoutParams(Ui.px(20), Ui.px(20)));
        LinearLayout.LayoutParams atlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        atlp.topMargin = Ui.px(2);
        airInner.addView(airText, atlp);
        airHit.addView(airInner, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        airOuter.addView(airHit, new FrameLayout.LayoutParams(
                Ui.px(56), Ui.px(56), Gravity.CENTER));
        airBtn = airOuter;
        airOuter.setOnClickListener(v -> {
            Design.tick(v);
            LocalStats.bump(getContext(), "hvac_air");
            cycleAir();
        });
        airOuter.setOnLongClickListener(v -> {
            Design.tick(v);
            LocalStats.bump(getContext(), "hvac_defrost");
            DataHub.get().hvac().setFrontDefrost(true);
            return true;
        });
        airBox.addView(airOuter, new LinearLayout.LayoutParams(Ui.px(68), Ui.px(72)));
        airOuter.setMinimumWidth(Ui.dp(48));
        airOuter.setMinimumHeight(Ui.dp(48));
        addView(airBox);
        Design.press(airOuter, 0.92f);

        addView(divider(c));

        // 自动模式（AUTO，功能 3）：与空调入口同一组系统控件，点按切换 AUTO。
        FrameLayout autoOuter = new FrameLayout(c);
        autoHit = new FrameLayout(c);
        autoHit.setBackground(Design.ripple(Design.roundRect(Theme.chipBgStrong(), Ui.px(25)),
                Ui.px(25), 0x22FFFFFF));
        autoText = new TextView(c);
        autoText.setText("自动");
        Design.label(autoText, Design.T_MICRO, Theme.inkSecondary());
        autoText.setGravity(Gravity.CENTER);
        autoHit.addView(autoText, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        autoOuter.addView(autoHit, new FrameLayout.LayoutParams(
                Ui.px(56), Ui.px(50), Gravity.CENTER));
        autoOuter.setOnClickListener(v -> {
            Design.tick(v);
            LocalStats.bump(getContext(), "hvac_auto");
            DataHub.get().hvac().toggleAuto();
        });
        LinearLayout.LayoutParams aolp = new LinearLayout.LayoutParams(Ui.px(60), Ui.px(72));
        aolp.leftMargin = Ui.px(2);
        addView(autoOuter, aolp);
        Design.press(autoOuter, 0.92f);

        // 空调入口：唯一的实心强调色控件
        acBtn = new FrameLayout(c);
        acBtn.setBackground(Design.ripple(Design.roundRect(Theme.accentSoft(0x2A), Ui.px(26)),
                Ui.px(26), 0x33FFFFFF));
        LinearLayout acInner = new LinearLayout(c);
        acInner.setOrientation(LinearLayout.HORIZONTAL);
        acInner.setGravity(Gravity.CENTER);
        acBtn.addView(acInner, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        acIcon = new IconView(c);
        acIcon.icon(Icons.SNOW).stroke(1.6f).color(Theme.accent()).iconScale(0.42f);
        acInner.addView(acIcon, new LinearLayout.LayoutParams(Ui.px(20), Ui.px(20)));
        acLabel = new TextView(c);
        acLabel.setText("空调");
        Design.label(acLabel, Design.T_MICRO, Theme.accent());
        LinearLayout.LayoutParams allp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        allp.leftMargin = Ui.px(6);
        acInner.addView(acLabel, allp);
        acBtn.setOnClickListener(v -> {
            Design.tick(v);
            LocalStats.bump(getContext(), "hvac_panel");
            openPanel();
        });
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(Ui.px(88), Ui.px(72));
        ablp.leftMargin = Ui.px(2);
        addView(acBtn, ablp);
        Design.press(acBtn, 0.9f);

        EventCenter.register(this);
        render();
    }

    private LinearLayout section(Context c, String label) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = new TextView(c);
        l.setText(label);
        l.setSingleLine(true);
        l.setMaxLines(1);
        Design.label(l, Design.T_MICRO, Theme.inkTertiary());
        box.addView(l, new LinearLayout.LayoutParams(Ui.px(36), LayoutParams.WRAP_CONTENT));
        return box;
    }

    private TextView value(Context c) {
        TextView t = new TextView(c);
        Design.number(t, Design.T_TITLE, Theme.ink());
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** 圆形步进按钮：可点 48 圆、热区 72×72、长按连续步进。 */
    private FrameLayout step(Context c, String icon, String statsKey, OnClickListener l) {
        FrameLayout outer = new FrameLayout(c);
        FrameLayout circle = new FrameLayout(c);
        circle.setBackground(Design.ripple(Design.roundRect(Theme.chipBgStrong(), Ui.px(22)),
                Ui.px(22), 0x22FFFFFF));
        IconView iv = new IconView(c);
        iv.icon(icon).stroke(2.2f).color(Theme.inkSecondary()).iconScale(0.36f);
        circle.addView(iv, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        outer.addView(circle, new FrameLayout.LayoutParams(
                Ui.px(48), Ui.px(48), Gravity.CENTER));
        outer.setOnClickListener(v -> {
            Design.tick(v);
            LocalStats.bump(getContext(), statsKey);
            l.onClick(v);
        });
        Design.repeatPress(outer, 0.92f);
        outer.setMinimumWidth(Ui.dp(48));
        outer.setMinimumHeight(Ui.dp(48));
        outer.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(72), Ui.px(72)));
        return outer;
    }

    private View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(Theme.surfaceBorder());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(1), Ui.px(30));
        lp.leftMargin = Ui.px(6);
        lp.rightMargin = Ui.px(6);
        v.setLayoutParams(lp);
        return v;
    }

    private void openPanel() {
        if (panelOpener != null) {
            panelOpener.run(); // 浮出态：在系统浮层内展开完整面板
            return;
        }
        if (getContext() instanceof HomeActivity) ((HomeActivity) getContext()).showHvacPanel();
    }

    /** 浮出 Dock 注入「展开完整空调面板」的实现；桌内不注入时沿用 HomeActivity。 */
    public void setPanelOpener(Runnable opener) { panelOpener = opener; }

    /** 点击风向：在 4 个可写模式间循环；空调关闭/不支持时不写车控。 */
    private void cycleAir() {
        HvacState s = DataHub.get().hvac;
        if (!s.supported) return;
        if (!s.hvacOn) {
            toast("空调已关闭");
            return;
        }
        // 回读态 4/7（除霜/自动）不在循环表里，下一次从吹面开始
        int next = AIR_ORDER[0];
        for (int i = 0; i < AIR_ORDER.length; i++) {
            if (AIR_ORDER[i] == s.airMode) {
                next = AIR_ORDER[(i + 1) % AIR_ORDER.length];
                break;
            }
        }
        DataHub.get().hvac().setAirMode(next);
    }

    private void toast(String text) {
        android.widget.Toast.makeText(getContext(), text, android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override public int[] getAcceptIds() {
        return new int[]{EventConstant.V3_HVAC_POWER, EventConstant.EVENT_THEME_CHANGE};
    }

    @Override public void onReceive(EventCenter.Event e) { render(); }

    private void render() {
        HvacState s = DataHub.get().hvac;
        if (!s.supported) {
            setValueText(driverTemp, "--");
            setValueText(passTemp, "--");
            setValueText(cycleText, "--");
            setValueText(airText, "--");
            fanBars.setLevel(0);
        } else {
            setValueText(driverTemp, fmt(s.driverTemp) + "°");
            setValueText(passTemp, fmt(s.passTemp) + "°");
            fitHalfDegree(driverTemp, driverTemp.getText().toString());
            fitHalfDegree(passTemp, passTemp.getText().toString());
            fanBars.setLevel(s.fanSpeed);
            setValueText(cycleText, s.cycle == 0 ? "内" : s.cycle == 1 ? "外" : "A");
            setValueText(airText, HvacState.airModeLabel(s.airMode));
        }

        if (airBtn != null) {
            airBtn.setContentDescription("风向 " + airText.getText() + "，点击循环，长按前除霜");
        }
        driverTemp.setTextColor(Theme.ink());
        passTemp.setTextColor(Theme.ink());
        cycleText.setTextColor(Theme.ink());
        airText.setTextColor(Theme.ink());
        acLabel.setTextColor(Theme.accent());
        acIcon.color(Theme.accent());
        acBtn.setBackground(Design.ripple(Design.roundRect(Theme.accentSoft(0x2A), Ui.px(26)),
                Ui.px(26), 0x33FFFFFF));

        // 自动模式：点亮 = AUTO 生效（ECU 接管风量/风向）
        boolean auto = s.supported && s.autoMode;
        autoText.setTextColor(auto ? Theme.accent() : Theme.inkSecondary());
        autoHit.setBackground(Design.ripple(Design.roundRect(
                auto ? Theme.accentSoft(0x2E) : Theme.chipBgStrong(), Ui.px(25)),
                Ui.px(25), 0x22FFFFFF));

        // 服务不可用才整组置灰；空调总开关关闭只影响温度/风量（原车同款遮挡逻辑）
        float base = s.supported ? 1f : 0.30f;
        float air = (s.supported && !s.hvacOn) ? 0.38f : base;
        String pending = s.pendingKey;
        driverBox.setAlpha(air * pendingFactor(pending, HvacBridge.K_DRIVER_TEMP));
        passBox.setAlpha(air * pendingFactor(pending, HvacBridge.K_PASS_TEMP));
        fanBox.setAlpha(air * pendingFactor(pending, HvacBridge.K_FAN));
        cycleBox.setAlpha(base); // 内外循环独立于空调总开关，点按也不整组变灰
        airBox.setAlpha(air * pendingFactor(pending, HvacBridge.K_AIR_MODE));
        // 自动与风量/温度同属「整机运行」控件：系统关闭时一起变淡（点按仍会先上电）
        autoHit.setAlpha(air * pendingFactor(pending, HvacBridge.K_AUTO));
        autoHit.setContentDescription(auto ? "自动模式已开启，点击关闭" : "自动模式已关闭，点击开启");
        acBtn.setAlpha(s.supported ? 1f : 0.45f);
        setContentDescription(!s.supported ? "空调不可用"
                : !s.hvacOn ? "空调已关闭" : "空调控制");
    }

    /** 值变化时做 160ms 的轻微回弹；不改变布局、不做连续动画。 */
    private void setValueText(TextView tv, String text) {
        CharSequence old = tv.getText();
        if (old != null && text.contentEquals(old)) return;
        tv.setText(text);
        tv.animate().cancel();
        tv.setScaleX(0.96f);
        tv.setScaleY(0.96f);
        tv.setAlpha(0.55f);
        tv.animate().scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(Design.DUR_BASE)
                .setInterpolator(Design.easeOut())
                .start();
    }

    /**
     * 温度槽固定 60 设计像素宽：半度值（如「25.5°」）比整数宽，按可用宽度收缩字号，
     * 避免换行或把两个岛挤到重叠。整数温度保持 T_TITLE 原字号。
     */
    private void fitHalfDegree(TextView tv, String text) {
        float max = Ui.px(56); // 留 4px 余量，避免 letterSpacing/字偶距导致再换行
        float size = Design.T_TITLE * Ui.scale;
        float min = 18f * Ui.scale;
        tv.setTextSize(size);
        try {
            android.text.TextPaint paint = tv.getPaint();
            while (size > min && paint.measureText(text) > max) {
                size -= Ui.scale;
                tv.setTextSize(size);
            }
        } catch (Throwable ignored) {}
    }

    private static String fmt(float t) {
        return t == Math.floor(t) ? String.valueOf((int) t) : String.valueOf(t);
    }

    /** 只有正在写入的那一组淡化；其余保持原样 */
    private static float pendingFactor(String pending, String key) {
        return key.equals(pending) ? 0.6f : 1f;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        render();
    }

    /** 5 段风量条（替代 ▮▯ 字符），填充段用强调色。 */
    static final class FanBars extends View {
        private int level = 3;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        FanBars(Context c) { super(c); }

        void setLevel(int l) {
            level = Math.max(0, Math.min(7, l));
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            int n = 5;
            float gap = Ui.px(5);
            float bw = Math.min(Ui.px(38), (getWidth() - gap * (n - 1)) / n);
            float total = bw * n + gap * (n - 1);
            float startX = (getWidth() - total) / 2f;
            int lit = Math.max(0, Math.min(n, Math.round(level / 7f * n)));
            for (int i = 0; i < n; i++) {
                float h = getHeight() * (0.45f + i * 0.1375f);
                float top = (getHeight() - h) / 2f;
                float left = startX + i * (bw + gap);
                r.set(left, top, left + bw, top + h);
                p.setColor(i < lit ? Theme.accent() : Theme.chipBgStrong());
                canvas.drawRoundRect(r, bw / 2f, bw / 2f, p);
            }
        }
    }
}
