package com.janeluo.launcher.widget;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.HvacBridge;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 快捷开关（SMALL 可多实例）：4 项可配（除霜/座椅加热/氛围灯/方向盘加热等），
 * 点按写 CTL-04 键并走回读闭环，isSupport 否不显示。
 */
public class QuickTilesWidget extends WidgetCard {
    private final java.util.List<TextView> tileViews = new java.util.ArrayList<>();
    /** 槽位定义（key: HvacBridge 键；label） */
    private static final String[][] TILES = {
            {"front_defrost", "前除霜"},
            {"seat_heat_d", "座椅\n加热"},
            {"ambient", "氛围灯"},
            {"wheel_heat", "方向盘\n加热"},
    };

    public QuickTilesWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER);
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        for (String[] t : TILES) {
            TextView b = new TextView(c);
            b.setText(t[1]);
            b.setTextColor(Theme.textPrimary());
            b.setTextSize(18 * Ui.scale);
            b.setGravity(Gravity.CENTER);
            b.setMaxLines(2);
            b.setLineSpacing(0, 1f);
            b.setPadding(Ui.px(2), 0, Ui.px(2), 0);
            b.setMinimumHeight(Ui.px(72));
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(Theme.cardBgGlass());
            g.setCornerRadius(Ui.px(12));
            b.setBackground(g);
            tileViews.add(b);
            b.setOnClickListener(v -> toggle(t[0]));
            root.addView(b, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        }
        showState(ST_CONTENT);
    }

    private void toggle(String key) {
        HvacBridge hb = DataHub.get().hvac();
        switch (key) {
            case "front_defrost": hb.toggleFrontDefrost(); break;
            case "seat_heat_d": hb.setSeatHeat(0, (DataHub.get().hvac.seatHeatDriver + 1) % 4); break;
            case "ambient": hb.request("car.light_setting.ambient_light.enable",
                    String.valueOf((DataHub.get().hvac.cycle + 1) % 2), null); break;
            case "wheel_heat": hb.request("car.comfort_setting.steering_wheel_heat",
                    String.valueOf((DataHub.get().hvac.seatVentDriver + 1) % 2), null); break;
            default: break;
        }
    }

    @Override protected int[] acceptIds() { return new int[]{EventConstant.V3_HVAC_POWER}; }

    @Override protected void onWidgetEvent(int id, Object data) { /* 状态回读后由 HvacBridge pushAll 刷新 */ }

    @Override public void onThemeChanged() {
        for (TextView b : tileViews) {
            b.setTextColor(Theme.textPrimary());
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(Theme.cardBgGlass());
            g.setCornerRadius(Ui.px(12));
            b.setBackground(g);
        }
    }
}
