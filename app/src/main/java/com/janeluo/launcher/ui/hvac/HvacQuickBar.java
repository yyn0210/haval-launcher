package com.janeluo.launcher.ui.hvac;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.HvacBridge;
import com.janeluo.launcher.data.HvacState;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * Dock 空调快捷控制条（§7.1 ①）：主驾温度 −/24.0°/＋、副驾温度 −/＋、风量 −/阶梯条/＋、
 * 内外循环单键三态（内→外→自动 AQS）；按钮 38×38 圆角 12、点击热区 ≥72；
 * A/C 关闭时整条置灰（opacity .38，仅入口可用）。与 P7 面板共享 HvacState 实时双向同步。
 * 2026-11-05 修订：单行 72 高（不再显示英文键标注行，2026-11-05 二次修订）。
 */
public class HvacQuickBar extends LinearLayout implements EventCenter.EventInterface {
    private final java.util.List<TextView> controls = new java.util.ArrayList<>();
    private final java.util.List<TextView> captions = new java.util.ArrayList<>();
    private TextView driverMinus, driverTemp, driverPlus;
    private TextView passMinus, passTemp, passPlus;
    private TextView fanMinus, fanBar, fanPlus;
    private TextView cycleBtn;
    private TextView loading;

    public HvacQuickBar(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        int pad = Ui.px(8);
        setPadding(pad, 0, pad, 0);

        driverMinus = control(c, "−", v -> DataHub.get().hvac().stepDriverTemp(-0.5f));
        driverTemp = value(c);
        driverPlus = control(c, "＋", v -> DataHub.get().hvac().stepDriverTemp(0.5f));
        addView(caption(c, "主驾"));
        addView(driverMinus); addView(driverTemp); addView(driverPlus);

        passMinus = control(c, "−", v -> DataHub.get().hvac().stepPassTemp(-0.5f));
        passTemp = value(c);
        passPlus = control(c, "＋", v -> DataHub.get().hvac().stepPassTemp(0.5f));
        addView(caption(c, "副驾"));
        addView(passMinus); addView(passTemp); addView(passPlus);

        fanMinus = control(c, "−", v -> DataHub.get().hvac().stepFan(-1));
        fanBar = value(c);
        fanPlus = control(c, "＋", v -> DataHub.get().hvac().stepFan(1));
        addView(caption(c, "风量"));
        addView(fanMinus); addView(fanBar); addView(fanPlus);

        cycleBtn = control(c, "⟳", v -> DataHub.get().hvac().cycleToggle());
        addView(caption(c, "循环"));
        addView(cycleBtn);

        // 写入 loading 提示（300ms 回读等待期可见）
        loading = new TextView(c);
        loading.setText(R.string.hvac_writing);
        loading.setTextColor(Theme.accent());
        loading.setTextSize(Theme.T_SUB * Ui.scale);
        loading.setGravity(Gravity.CENTER);
        loading.setIncludeFontPadding(false);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        llp.setMargins(Ui.px(10), 0, Ui.px(2), 0);
        loading.setVisibility(GONE);
        addView(loading, llp);

        EventCenter.register(this);
        render();
    }

    private TextView caption(Context c, String label) {
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextColor(Theme.textSecondary());
        captions.add(t);
        t.setTextSize(Theme.T_SUB * Ui.scale);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.px(10), 0, Ui.px(2), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView control(Context c, String icon, OnClickListener l) {
        TextView b = new TextView(c);
        b.setText(icon);
        b.setTextSize(20 * Ui.scale);
        b.setTextColor(Theme.textPrimary());
        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        // 视觉 38×38（圆角 12）、点击热区 72×72（InsetDrawable 内缩视觉）
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.cardBgGlass());
        g.setCornerRadius(Ui.px(12));
        b.setBackground(new android.graphics.drawable.InsetDrawable(g, Ui.px(17), Ui.px(17), Ui.px(17), Ui.px(17)));
        controls.add(b);
        b.setOnClickListener(l);
        int hit = Ui.px(72);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(hit, hit);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView value(Context c) {
        TextView t = new TextView(c);
        t.setTextColor(Theme.textPrimary());
        t.setTextSize(Theme.T_MAIN * Ui.scale);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setMinimumWidth(Ui.px(84));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, Ui.px(72));
        t.setLayoutParams(lp);
        return t;
    }

    @Override public int[] getAcceptIds() {
        return new int[]{EventConstant.V3_HVAC_POWER, EventConstant.EVENT_THEME_CHANGE};
    }

    @Override public void onReceive(EventCenter.Event e) { render(); }

    private void render() {
        HvacState s = DataHub.get().hvac;
        for (TextView c : captions) c.setTextColor(Theme.textSecondary());
        // 控件圆底与文字随主题（热切换完整 token）
        for (TextView c : controls) {
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(Theme.cardBgGlass());
            g.setCornerRadius(Ui.px(12));
            c.setBackground(new android.graphics.drawable.InsetDrawable(g, Ui.px(17), Ui.px(17), Ui.px(17), Ui.px(17)));
            c.setTextColor(Theme.textPrimary());
        }
        driverTemp.setTextColor(Theme.textPrimary());
        passTemp.setTextColor(Theme.textPrimary());
        fanBar.setTextColor(Theme.textPrimary());
        cycleBtn.setTextColor(Theme.textPrimary());
        driverTemp.setText(fmt(s.driverTemp) + "°");
        passTemp.setText(fmt(s.passTemp) + "°");
        fanBar.setText(fanBlocks(s.fanSpeed));
        cycleBtn.setText(s.cycle == 0 ? "内" : s.cycle == 1 ? "外" : "A");
        boolean pending = s.pendingKey != null;
        loading.setVisibility(pending ? TextView.VISIBLE : TextView.GONE);
        float alpha = s.acOn ? 1f : 0.38f;
        if (pending) alpha *= 0.6f; // 写入等待期控件区变淡 + 「写入中…」
        // A/C 关闭置灰（opacity .38）
        driverMinus.setAlpha(alpha); driverTemp.setAlpha(alpha); driverPlus.setAlpha(alpha);
        passMinus.setAlpha(alpha); passTemp.setAlpha(alpha); passPlus.setAlpha(alpha);
        fanMinus.setAlpha(alpha); fanBar.setAlpha(alpha); fanPlus.setAlpha(alpha);
        cycleBtn.setAlpha(alpha);
    }

    private static String fmt(float t) { return t == Math.floor(t) ? String.valueOf((int) t) : String.valueOf(t); }

    private static String fanBlocks(int level) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) sb.append(i < level ? "▮" : "▯");
        return sb.toString();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        render();
    }
}
