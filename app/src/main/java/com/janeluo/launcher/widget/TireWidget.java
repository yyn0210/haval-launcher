package com.janeluo.launcher.widget;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/** 胎压组件（SMALL）：四轮胎压+胎温、异常高亮；点击详情浮层；无 TPMS → 画廊置灰。 */
public class TireWidget extends WidgetCard {
    private final TextView[] cells = new TextView[4];
    private final java.util.List<TextView> labelRefs = new java.util.ArrayList<>();

    public TireWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER);
        // 顶部预留「演示」角标高度，避免遮挡右后读数
        root.setPadding(0, Ui.px(26), 0, 0);
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        String[] labels = {"左前", "右前", "左后", "右后"};
        for (int i = 0; i < 4; i++) {
            LinearLayout box = new LinearLayout(c);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            TextView v = new TextView(c);
            v.setTextSize(Theme.T_MAIN * Ui.scale);
            v.setGravity(Gravity.CENTER);
            cells[i] = v;
            TextView l = new TextView(c);
            l.setText(labels[i]);
            l.setTextSize(Theme.T_SUB * Ui.scale);
            l.setGravity(Gravity.CENTER);
            // label 颜色随模式更新
            labelRefs.add(l);
            box.addView(v); box.addView(l);
            root.addView(box, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        }
        showState(ST_LOADING);
        render();
    }

    @Override protected int[] acceptIds() { return new int[]{EventConstant.VEHICLE_CAR_STATE}; }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    private void render() {
        for (TextView l : labelRefs) l.setTextColor(Theme.textSecondary());
        VehicleState s = DataHub.get().vehicle;
        if (!s.hasData || !s.hasTire) {
            if (!demoActive() && !DataHub.get().carAvailable()) { showState(ST_FAILED); return; }
            showState(ST_EMPTY);
            return;
        }
        showContent();
        for (int i = 0; i < 4; i++) {
            float p = s.tire_pressures[i];
            boolean abnormal = s.tirepress_warning || p < 200f || p > 300f;
            cells[i].setText(Math.round(p) + "\nkPa");
            cells[i].setTextColor(abnormal ? Theme.bad() : Theme.textPrimary());
        }
        setDemoBadge(demoActive());
    }

    @Override public void onThemeChanged() {
        for (TextView l : labelRefs) l.setTextColor(Theme.textSecondary());
        render();
    }

    @Override protected void onRetry() { render(); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        content.setOnClickListener(v -> TireDetailPanel.show(getContext(), DataHub.get().vehicle));
    }

    @Override protected String emptyText() { return getContext().getString(R.string.state_empty); }
}
