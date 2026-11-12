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
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * Dock 空调控制簇（2026-11-06 重构）。
 *
 * 旧版是十几个漂浮的小 chip；新版把「主驾 / 副驾 / 风量 / 循环 / 空调」做成
 * 同一基线上的五组读数 + 步进器，标签内联、数值用轻字重，视觉上像一条车控仪表带。
 * 「空调是否开启」以系统总开关（功能 7）为准：关闭时只把温度/风量降透明（点按会先开
 * 空调再执行，与原车组件一致）；A/C、内外循环不参与置灰。写入等待只淡化被写入的那一组，
 * 避免点一次循环就让整条栏闪灰。
 */
public class HvacQuickBar extends LinearLayout implements EventCenter.EventInterface {
    private final LinearLayout driverBox, passBox, fanBox, cycleBox;
    private final TextView driverTemp, passTemp, cycleText, acLabel;
    private final FanBars fanBars;
    private final FrameLayout acBtn;
    private final IconView acIcon;

    public HvacQuickBar(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Ui.px(6), 0, Ui.px(6), 0);

        // 主驾
        driverBox = section(c, "主驾");
        driverBox.addView(step(c, Icons.MINUS, v -> DataHub.get().hvac().stepDriverTemp(-0.5f)));
        driverTemp = value(c);
        driverBox.addView(driverTemp, new LinearLayout.LayoutParams(Ui.px(64), Ui.px(72)));
        driverBox.addView(step(c, Icons.PLUS, v -> DataHub.get().hvac().stepDriverTemp(0.5f)));
        addView(driverBox);
        driverTemp.setOnClickListener(v -> openPanel());

        addView(divider(c));

        // 副驾
        passBox = section(c, "副驾");
        passBox.addView(step(c, Icons.MINUS, v -> DataHub.get().hvac().stepPassTemp(-0.5f)));
        passTemp = value(c);
        passBox.addView(passTemp, new LinearLayout.LayoutParams(Ui.px(64), Ui.px(72)));
        passBox.addView(step(c, Icons.PLUS, v -> DataHub.get().hvac().stepPassTemp(0.5f)));
        addView(passBox);
        passTemp.setOnClickListener(v -> openPanel());

        addView(divider(c));

        // 风量
        fanBox = section(c, "风量");
        fanBox.addView(step(c, Icons.MINUS, v -> DataHub.get().hvac().stepFan(-1)));
        fanBars = new FanBars(c);
        LinearLayout.LayoutParams fblp = new LinearLayout.LayoutParams(Ui.px(70), Ui.px(30));
        fblp.leftMargin = Ui.px(2);
        fblp.rightMargin = Ui.px(2);
        fanBox.addView(fanBars, fblp);
        fanBox.addView(step(c, Icons.PLUS, v -> DataHub.get().hvac().stepFan(1)));
        addView(fanBox);

        addView(divider(c));

        // 循环
        cycleBox = section(c, "循环");
        cycleText = new TextView(c);
        Design.type(cycleText, 16f, Theme.ink(), Design.medium(), 0f);
        cycleText.setGravity(Gravity.CENTER);
        FrameLayout cycleOuter = new FrameLayout(c);
        FrameLayout cycleHit = new FrameLayout(c);
        cycleHit.setBackground(Design.ripple(Design.roundRect(Theme.chipBg(), Ui.px(25)),
                Ui.px(25), 0x22FFFFFF));
        cycleHit.addView(cycleText, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        cycleOuter.addView(cycleHit, new FrameLayout.LayoutParams(
                Ui.px(50), Ui.px(50), Gravity.CENTER));
        cycleOuter.setOnClickListener(v -> DataHub.get().hvac().cycleToggle());
        cycleBox.addView(cycleOuter, new LinearLayout.LayoutParams(Ui.px(64), Ui.px(72)));
        addView(cycleBox);
        Design.press(cycleOuter, 0.9f);

        addView(divider(c));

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
        Design.label(acLabel, 14f, Theme.accent());
        LinearLayout.LayoutParams allp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        allp.leftMargin = Ui.px(6);
        acInner.addView(acLabel, allp);
        acBtn.setOnClickListener(v -> openPanel());
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(Ui.px(92), Ui.px(72));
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
        Design.label(l, 13f, Theme.inkTertiary());
        box.addView(l, new LinearLayout.LayoutParams(Ui.px(30), LayoutParams.WRAP_CONTENT));
        return box;
    }

    private TextView value(Context c) {
        TextView t = new TextView(c);
        Design.number(t, 24f, Theme.ink());
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** 圆形步进按钮：可点 44 圆、热区 72×72、长按连续步进。 */
    private FrameLayout step(Context c, String icon, OnClickListener l) {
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
        outer.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(72), Ui.px(72)));
        return outer;
    }

    private View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(Theme.surfaceBorder());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(1), Ui.px(30));
        lp.leftMargin = Ui.px(8);
        lp.rightMargin = Ui.px(8);
        v.setLayoutParams(lp);
        return v;
    }

    private void openPanel() {
        if (getContext() instanceof HomeActivity) ((HomeActivity) getContext()).showHvacPanel();
    }

    @Override public int[] getAcceptIds() {
        return new int[]{EventConstant.V3_HVAC_POWER, EventConstant.EVENT_THEME_CHANGE};
    }

    @Override public void onReceive(EventCenter.Event e) { render(); }

    private void render() {
        HvacState s = DataHub.get().hvac;
        if (!s.supported) {
            driverTemp.setText("--");
            passTemp.setText("--");
            cycleText.setText("--");
            fanBars.setLevel(0);
        } else {
            driverTemp.setText(fmt(s.driverTemp) + "°");
            passTemp.setText(fmt(s.passTemp) + "°");
            fanBars.setLevel(s.fanSpeed);
            cycleText.setText(s.cycle == 0 ? "内" : s.cycle == 1 ? "外" : "A");
        }

        driverTemp.setTextColor(Theme.ink());
        passTemp.setTextColor(Theme.ink());
        cycleText.setTextColor(Theme.ink());
        acLabel.setTextColor(Theme.accent());
        acIcon.color(Theme.accent());
        acBtn.setBackground(Design.ripple(Design.roundRect(Theme.accentSoft(0x2A), Ui.px(26)),
                Ui.px(26), 0x33FFFFFF));

        // 服务不可用才整组置灰；空调总开关关闭只影响温度/风量（原车同款遮挡逻辑）
        float base = s.supported ? 1f : 0.30f;
        float air = (s.supported && !s.hvacOn) ? 0.38f : base;
        String pending = s.pendingKey;
        driverBox.setAlpha(air * pendingFactor(pending, HvacBridge.K_DRIVER_TEMP));
        passBox.setAlpha(air * pendingFactor(pending, HvacBridge.K_PASS_TEMP));
        fanBox.setAlpha(air * pendingFactor(pending, HvacBridge.K_FAN));
        cycleBox.setAlpha(base); // 内外循环独立于空调总开关，点按也不整组变灰
        acBtn.setAlpha(s.supported ? 1f : 0.45f);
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
