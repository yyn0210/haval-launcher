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
        remain = item("续航");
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
        outside.setTextColor(Theme.textPrimary()); remain.setTextColor(Theme.textPrimary());
        soc.setTextColor(Theme.textPrimary()); odo.setTextColor(Theme.textPrimary());
        journey.setTextColor(Theme.textPrimary()); gear.setTextColor(Theme.textPrimary());
        if (!s.hasData) {
            // R1：车机服务不可用且无演示数据 → 已上屏组件进入失败态（⚠+重试）
            if (!demoActive() && !DataHub.get().carAvailable()) { showState(ST_FAILED); return; }
            showState(ST_EMPTY);
            return;
        }
        showContent();
        outside.setText(s.outside_temp + "°");
        // PHEV 双条：电 + 油
        if (s.cur_battery_power_percentage > 0 || s.fuel_mode_remain_odometer > 0) {
            remain.setText(s.electric_mode_remain_odometer + "km ⚡ + " + s.fuel_mode_remain_odometer + "km ⛽");
        } else {
            remain.setText(s.remain_odometer + "km");
        }
        soc.setText(s.cur_battery_power_percentage + "%");
        odo.setText(s.total_odometer + "km");
        journey.setText(s.cur_journey_odometer / 10f + "km · " + s.avg_fuel_hundred_km_consumption + "L");
        gear.setText(s.gear_status);
        setDemoBadge(demoActive());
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
