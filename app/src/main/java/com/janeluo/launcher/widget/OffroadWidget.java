package com.janeluo.launcher.widget;

import android.content.Context;
import android.view.View;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.OffroadState;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.persist.LauncherDb;

/**
 * 越野信息组件（MEDIUM 4×2 / LARGE 6×2）。
 *
 * 2026-11-10 重构：参考大狗越野卡的车+四轮骨架，改为「姿态球 + 罗盘 + 俯视车模 +
 * 四轮胎压/胎温 + 扭矩」的一体化仪表；差速锁实车不可用，已移除。
 * 2026-11-13：4×2 去掉车模与胎压（胎压已有独立胎压卡，4×2 空间优先给姿态球与读数栏），
 * 6×2 / 详情页仍保留车模+四轮的空间叙事。
 * 数据源见 OffroadBridge；valid=false 显示「—」，不伪造 0。
 */
public class OffroadWidget extends WidgetCard {
    private final OffroadDashboardView dashboard;

    public OffroadWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        dashboard = new OffroadDashboardView(c);
        dashboard.setLarge(fav.sizeMode == WidgetSpec.SIZE_LARGE);
        content.addView(dashboard, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        content.setOnClickListener(v -> OffroadDetailPanel.show(getContext()));
        showContent();
        render();
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.EVENT_OFFROAD_STATE, EventConstant.VEHICLE_CAR_STATE};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    private void render() {
        OffroadState s = DataHub.get().offroad;
        VehicleState v = DataHub.get().vehicle;
        if (!s.hasData && !s.available && !demoActive()) {
            // 失败/空态不再把「—」仪表压暗留在提示文字后面：整块收起，错误层只留一行提示
            dashboard.setState(s, v, false);
            dashboard.setVisibility(View.GONE);
            if (DataHub.get().carAvailable()) { showState(ST_EMPTY); return; }
            showState(ST_FAILED);
            return;
        }
        showContent();
        dashboard.setVisibility(View.VISIBLE);
        dashboard.setLarge(fav.sizeMode == WidgetSpec.SIZE_LARGE);
        dashboard.setState(s, v, demoActive());
    }

    @Override public void onThemeChanged() {
        dashboard.refreshTheme();
        render();
    }

    @Override protected void onRetry() { render(); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        render();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        // ⤡ 切换后 fav.sizeMode 已更新，但卡片实例未重建；下一帧按新档位重排
        if ((fav.sizeMode == WidgetSpec.SIZE_LARGE) != dashboard.isLarge()) {
            post(() -> {
                dashboard.setLarge(fav.sizeMode == WidgetSpec.SIZE_LARGE);
                render();
            });
        }
    }

    @Override protected String emptyText() { return "越野数据不可用"; }
}
