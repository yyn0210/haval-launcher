package com.janeluo.launcher.widget;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 车辆信息条（WIDE 12×1）：外温/续航（PHEV 电+油双条）/SOC/总里程/小计+能耗/档位，段距 48、图标 32；
 * 键不可订阅或 isSupport 否 → 该项隐藏不留空位；点击跳 gwm://vehicle 深链（CTL-01，缺席 Toast）。
 */
public class VehicleInfoWidget extends WidgetCard {
    private final LinearLayout root;
    private final TextView outside, remain, soc, odo, journey, gear;
    private final java.util.List<TextView> labels = new java.util.ArrayList<>();

    public VehicleInfoWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        root = new LinearLayout(c);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER);
        int pad = Ui.px(48);
        root.setPadding(pad, Ui.px(8), pad, Ui.px(8));
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        outside = item("外温");
        remain = item("续航 km");
        soc = item("电量");
        odo = item("总里程");
        journey = item("小计");
        gear = item("档位");
        showState(ST_LOADING);
        render();
    }

    private TextView item(String label) {
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        TextView v = new TextView(getContext());
        v.setTextColor(Theme.textPrimary());
        v.setTextSize(Theme.T_MAIN * Ui.scale);
        v.setGravity(Gravity.CENTER);
        TextView l = new TextView(getContext());
        l.setText(label);
        l.setTextColor(Theme.textSecondary());
        l.setTextSize(Theme.T_SUB * Ui.scale);
        l.setGravity(Gravity.CENTER);
        labels.add(l);
        box.addView(v); box.addView(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        root.addView(box, lp);
        return v;
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.VEHICLE_CAR_STATE, EventConstant.VEHICLE_CAR_SPEED, EventConstant.VEHICLE_POWER_STATE};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    private void render() {
        VehicleState s = DataHub.get().vehicle;
        for (TextView v : labels) v.setTextColor(Theme.textSecondary());
        boolean any = s.outsideTempValid || s.remainValid || s.evRangeValid || s.fuelRangeValid
                || s.socValid || s.totalOdoValid || s.journeyValid || s.gearValid;
        if (!any) {
            // 清掉旧值，避免失败态的「最近数据灰显」把演示残留当成真实数据
            clearItems();
            // R1：车机服务不可用且无演示数据 → 已上屏组件进入失败态（⚠+重试）
            if (!demoActive() && !DataHub.get().carAvailable()) { showState(ST_FAILED); return; }
            showState(ST_EMPTY);
            return;
        }
        showContent();
        setItem(outside, s.outsideTempValid, s.outside_temp + "°");
        // PHEV 双条：电 + 油；缺项显示「—」，不伪造 0
        if (s.evRangeValid || s.fuelRangeValid) {
            // 紧凑格式：单位在标签「续航 km」，避免四位数 + 双单位撑爆 1/6 宽槽
            String ev = s.evRangeValid ? String.valueOf(s.electric_mode_remain_odometer) : "—";
            String fuel = s.fuelRangeValid ? String.valueOf(s.fuel_mode_remain_odometer) : "—";
            setItem(remain, true, ev + "⚡ + " + fuel + "⛽");
        } else if (s.remainValid) {
            setItem(remain, true, s.remain_odometer + "km");
        } else {
            setItem(remain, false, "");
        }
        setItem(soc, s.socValid, s.cur_battery_power_percentage + "%");
        setItem(odo, s.totalOdoValid, s.total_odometer + "km");
        if (s.journeyValid) {
            String fuel = s.avgFuelValid ? s.avg_fuel_hundred_km_consumption + "L" : "—L";
            setItem(journey, true, s.cur_journey_odometer / 10f + "km · " + fuel);
        } else {
            setItem(journey, false, "");
        }
        setItem(gear, s.gearValid, s.gear_status);
        setDemoBadge(demoActive());
    }

    private void clearItems() {
        TextView[] all = {outside, remain, soc, odo, journey, gear};
        for (TextView v : all) {
            v.setText("—");
            v.setTextColor(Theme.textSecondary());
        }
    }

    /** 有值 → 主色文本；无值 → 次要色「—」 */
    private void setItem(TextView v, boolean valid, String text) {
        if (valid) {
            v.setText(text);
            v.setTextColor(Theme.textPrimary());
        } else {
            v.setText("—");
            v.setTextColor(Theme.textSecondary());
        }
    }

    @Override public void onThemeChanged() {
        for (TextView l : labels) l.setTextColor(Theme.textSecondary());
        render();
    }

    @Override protected void onRetry() { render(); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        content.setOnClickListener(v -> {
            try {
                android.content.Intent it = android.content.Intent.parseUri("gwm://vehicle", 0);
                it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(it);
            } catch (Throwable t) {
                android.widget.Toast.makeText(getContext(), "车辆设置未响应", android.widget.Toast.LENGTH_SHORT).show();
            }
        });
    }
}
