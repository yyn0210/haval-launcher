package com.janeluo.launcher.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 能耗卡（3×1）：SOC 圆环 + 综合续航 + 电耗/油耗。
 *
 * 把「电量、续航、能耗」三个强关联数据放在一张卡里，形成车辆能量状态的单一入口；
 * 圆环用渐变描边，低电量自动转警示色，数字用轻字重。
 */
public class EnergyWidget extends WidgetCard {
    private SocRing ring;
    private TextView range, rangeUnit, rangeLabel;
    private TextView cons1, cons1Label, cons2, cons2Label;
    private TextView socInRing;
    private ViewDivider divider;

    public EnergyWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(Ui.px(22), 0, Ui.px(22), 0);
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        android.widget.FrameLayout ringBox = new android.widget.FrameLayout(c);
        root.addView(ringBox, new LinearLayout.LayoutParams(Ui.px(104), Ui.px(104)));
        ring = new SocRing(c);
        ringBox.addView(ring, new android.widget.FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        LinearLayout ringText = new LinearLayout(c);
        ringText.setOrientation(LinearLayout.VERTICAL);
        ringText.setGravity(Gravity.CENTER);
        ringBox.addView(ringText, new android.widget.FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        socInRing = new TextView(c);
        Design.number(socInRing, 26f, Theme.ink());
        socInRing.setGravity(Gravity.CENTER);
        ringText.addView(socInRing);
        TextView socLabel = new TextView(c);
        socLabel.setText("电量");
        Design.label(socLabel, 12f, Theme.inkTertiary());
        socLabel.setGravity(Gravity.CENTER);
        ringText.addView(socLabel);

        LinearLayout mid = new LinearLayout(c);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        mlp.leftMargin = Ui.px(18);
        root.addView(mid, mlp);

        LinearLayout rangeRow = new LinearLayout(c);
        rangeRow.setOrientation(LinearLayout.HORIZONTAL);
        rangeRow.setGravity(Gravity.BOTTOM);
        mid.addView(rangeRow);
        range = new TextView(c);
        Design.number(range, 42f, Theme.ink());
        rangeRow.addView(range);
        rangeUnit = new TextView(c);
        rangeUnit.setText("km");
        Design.label(rangeUnit, 15f, Theme.inkSecondary());
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = Ui.px(5);
        rlp.bottomMargin = Ui.px(7);
        rangeRow.addView(rangeUnit, rlp);

        rangeLabel = new TextView(c);
        Design.body(rangeLabel, 14f, Theme.inkTertiary());
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.px(1);
        mid.addView(rangeLabel, llp);

        ViewDivider divider = new ViewDivider(c);
        this.divider = divider;
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.px(1), Ui.px(52));
        dlp.leftMargin = Ui.px(12);
        dlp.rightMargin = Ui.px(12);
        root.addView(divider, dlp);

        LinearLayout stats = new LinearLayout(c);
        stats.setOrientation(LinearLayout.VERTICAL);
        stats.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(stats, new LinearLayout.LayoutParams(Ui.px(104), LayoutParams.WRAP_CONTENT));

        LinearLayout row1 = new LinearLayout(c);
        row1.setOrientation(LinearLayout.VERTICAL);
        stats.addView(row1);
        cons1 = new TextView(c);
        Design.number(cons1, 20f, Theme.ink());
        row1.addView(cons1);
        cons1Label = new TextView(c);
        Design.label(cons1Label, 10f, Theme.inkTertiary());
        row1.addView(cons1Label);

        LinearLayout row2 = new LinearLayout(c);
        row2.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        r2lp.topMargin = Ui.px(8);
        stats.addView(row2, r2lp);
        cons2 = new TextView(c);
        Design.number(cons2, 20f, Theme.ink());
        row2.addView(cons2);
        cons2Label = new TextView(c);
        Design.label(cons2Label, 10f, Theme.inkTertiary());
        row2.addView(cons2Label);

        content.setOnClickListener(v -> openVehicle());
        showContent();
        render();
    }

    private static final class ViewDivider extends android.view.View {
        ViewDivider(Context c) {
            super(c);
            setBackgroundColor(Theme.surfaceBorder());
        }
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.VEHICLE_CAR_STATE, EventConstant.VEHICLE_POWER_STATE};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    @Override public void onThemeChanged() {
        if (divider != null) divider.setBackgroundColor(Theme.surfaceBorder());
        render();
    }

    @Override protected String emptyIcon() { return Icons.BOLT; }

    @Override protected String emptyText() { return "车辆能量数据未连接"; }

    @Override protected String emptyActionText() { return "打开车辆设置"; }

    @Override protected void onEmptyAction() { openVehicle(); }

    private void render() {
        VehicleState v = DataHub.get().vehicle;
        boolean any = v.remainValid || v.evRangeValid || v.fuelRangeValid || v.socValid
                || v.avgFuelValid || v.avg_ev_hundred_km_consumption > 0;
        if (!any) {
            if (!demoActive() && !DataHub.get().carAvailable()) { showState(ST_FAILED); return; }
            showState(ST_EMPTY);
            return;
        }
        showContent();

        int rangeKm;
        if (v.remainValid && v.remain_odometer > 0) {
            rangeKm = v.remain_odometer;
        } else {
            rangeKm = (v.evRangeValid ? v.electric_mode_remain_odometer : 0)
                    + (v.fuelRangeValid ? v.fuel_mode_remain_odometer : 0);
        }
        range.setText(rangeKm > 0 ? String.valueOf(rangeKm) : "—");
        rangeUnit.setVisibility(rangeKm > 0 ? android.view.View.VISIBLE : android.view.View.GONE);

        boolean ev = v.evRangeValid || v.socValid;
        int pct = ev ? v.cur_battery_power_percentage : v.remain_fuel_percentage;
        if (ev ? v.socValid : v.remain_fuel_percentage > 0) {
            socInRing.setText(pct + "%");
            ring.setTarget(pct / 100f, pct <= 20);
        } else {
            socInRing.setText("—");
            ring.setTarget(0f, false);
        }
        rangeLabel.setText(ev ? "综合续航" : "剩余续航");

        if (v.avg_ev_hundred_km_consumption > 0) {
            cons1.setText(trim(v.avg_ev_hundred_km_consumption));
            cons1Label.setText("kWh/100km");
        } else if (v.avgFuelValid) {
            cons1.setText(trim(v.avg_fuel_hundred_km_consumption));
            cons1Label.setText("L/100km");
        } else {
            cons1.setText("—");
            cons1Label.setText("能耗");
        }
        if (v.avgFuelValid && v.avg_ev_hundred_km_consumption > 0) {
            cons2.setText(trim(v.avg_fuel_hundred_km_consumption));
            cons2Label.setText("L/100km");
        } else if (v.remain_fuel_percentage > 0) {
            cons2.setText(v.remain_fuel_percentage + "%");
            cons2Label.setText("剩余油量");
        } else {
            cons2.setText("—");
            cons2Label.setText("");
        }

        range.setTextColor(Theme.ink());
        rangeUnit.setTextColor(Theme.inkSecondary());
        rangeLabel.setTextColor(Theme.inkTertiary());
        socInRing.setTextColor(Theme.ink());
        cons1.setTextColor(Theme.ink());
        cons1Label.setTextColor(Theme.inkTertiary());
        cons2.setTextColor(Theme.ink());
        cons2Label.setTextColor(Theme.inkTertiary());
    }

    private static String trim(float f) {
        if (f == Math.floor(f)) return String.valueOf((int) f);
        return String.format(java.util.Locale.US, "%.1f", f);
    }

    private void openVehicle() {
        try {
            android.content.Intent it = android.content.Intent.parseUri("gwm://vehicle", 0);
            it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(it);
        } catch (Throwable ignored) {}
    }

    /** SOC 圆环：轨道 + 渐变进度 + 低电量警示；数值变化 500ms 缓动。 */
    static final class SocRing extends android.view.View {
        private float target = 0f, shown = 0f;
        private boolean low;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private ValueAnimator anim;

        SocRing(Context c) {
            super(c);
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeCap(Paint.Cap.ROUND);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeCap(Paint.Cap.ROUND);
        }

        void setTarget(float f, boolean isLow) {
            low = isLow;
            target = Math.max(0f, Math.min(1f, f));
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(shown, target);
            anim.setDuration(520);
            anim.setInterpolator(Design.easeOut());
            anim.addUpdateListener(a -> {
                shown = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float stroke = Ui.px(7);
            track.setStrokeWidth(stroke);
            arc.setStrokeWidth(stroke);
            float inset = stroke / 2f + Ui.px(2);
            oval.set(inset, inset, w - inset, h - inset);
            track.setColor(Theme.chipBgStrong());
            canvas.drawArc(oval, -90, 360, false, track);
            if (shown <= 0.001f) return;
            int c1 = low ? Theme.bad() : Theme.accent();
            int c2 = low ? 0xFFFFB0A0 : Design.mix(Theme.accent(), Theme.good(), 0.7f);
            arc.setShader(new LinearGradient(0, 0, w, h, c1, c2, Shader.TileMode.CLAMP));
            canvas.drawArc(oval, -90, 360 * shown, false, arc);
        }
    }
}
