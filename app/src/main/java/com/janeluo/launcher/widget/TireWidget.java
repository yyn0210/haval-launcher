package com.janeluo.launcher.widget;

import android.content.Context;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Icons;

/**
 * 胎压卡（3×1，2026-11-10 重构）。
 *
 * 卡片本体只负责四态与事件分发，绘制全部交给 {@link TireView}：
 * 顶部一句话结论 + 俯视车模 + 四轮胎压/胎温/量程条，异常轮单独染色并带方向箭头。
 * 点按进入 {@link TireDetailPanel} 详情（大车模 + 诊断面板 + 单位切换）。
 */
public class TireWidget extends WidgetCard {
    private final TireView view;

    public TireWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        view = new TireView(c);
        view.setMode(TireView.MODE_COMPACT);
        content.addView(view, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        content.setOnClickListener(v -> TireDetailPanel.show(getContext()));
        showContent();
        render();
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.VEHICLE_CAR_STATE, EventConstant.EVENT_TIRE_UNIT};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    @Override public void onThemeChanged() {
        view.refreshTheme();
        render();
    }

    @Override protected void onRetry() { render(); }

    private void render() {
        VehicleState s = DataHub.get().vehicle;
        view.setUnit(TireUnit.load(getContext()));
        if (!s.hasTireData) {
            // 先清空快照，避免空态/失败态后面透出上一次的读数
            view.setReading(null);
            if (!demoActive() && !DataHub.get().carAvailable()) { showState(ST_FAILED); return; }
            showState(ST_EMPTY);
            return;
        }
        showContent();
        view.setReading(TireReading.from(s));
    }

    @Override protected String emptyIcon() { return Icons.TIRE; }

    @Override protected String emptyText() {
        return DataHub.get().vehicle.hasTire ? "胎压数据未就绪" : "本车未提供胎压监测";
    }

    @Override protected String emptyActionText() {
        return DataHub.get().vehicle.hasTire ? "打开车辆设置" : null;
    }

    @Override protected void onEmptyAction() {
        if (!DataHub.get().vehicle.hasTire) return;
        try {
            android.content.Intent it = android.content.Intent.parseUri("gwm://vehicle", 0);
            it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(it);
        } catch (Throwable t) {
            android.widget.Toast.makeText(getContext(), "车辆设置未响应",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        render();
    }
}
