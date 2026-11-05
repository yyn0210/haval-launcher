package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.NaviState;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 导航组件（Q6）：MEDIUM 3×2 简版 ↔ LARGE(6×4 全高) 两档循环；
 * LARGE 任何时候整卡只显示沉浸式地图（降级渲染/真机纹理），不设文字信息列；
 * 导航态底部引导浮层（转向图+路名+剩余距离/ETA+车速海拔）、未导航态地址浮层
 * （家/公司地址 + 回家/去公司/搜索三键）同位置切换；点击地图区走唤醒链。
 */
public class NaviWidget extends WidgetCard {
    private final boolean large;
    private NaviMapView mapView;
    private final LinearLayout overlay;
    private final TextView turnName, dist, eta, speedAlt, addrLine1, addrLine2;
    private final LinearLayout btnRow;
    private final TurnIconView turnIcon;

    public NaviWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        large = fav.sizeMode == WidgetSpec.SIZE_LARGE_TALL;
        content.addView(new NaviMapView(c), new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        mapView = (NaviMapView) content.getChildAt(0);

        // 底部浮层（玻璃拟态深底 rgba(7,13,24,.66) 圆角 18，左右缩进 14 距底 14）
        overlay = new LinearLayout(c);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundResource(R.drawable.bg_float);
        FrameLayout.LayoutParams olp = new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        olp.leftMargin = Ui.px(14); olp.rightMargin = Ui.px(14); olp.bottomMargin = Ui.px(14);
        olp.gravity = Gravity.BOTTOM;
        int pad = Ui.px(18);
        overlay.setPadding(pad, Ui.px(10), pad, Ui.px(10));
        content.addView(overlay, olp);

        LinearLayout guide = new LinearLayout(c);
        guide.setOrientation(LinearLayout.HORIZONTAL);
        guide.setGravity(Gravity.CENTER_VERTICAL);
        // 转向图 64×64（导航态，随 TBTHmiData.img/转向语义切换）
        turnIcon = new TurnIconView(c);
        LinearLayout.LayoutParams tiLp = new LinearLayout.LayoutParams(Ui.px(64), Ui.px(64));
        tiLp.setMargins(0, 0, Ui.px(12), 0);
        guide.addView(turnIcon, tiLp);
        turnName = new TextView(c);
        turnName.setTextColor(Theme.onDarkPrimary());
        turnName.setTextSize((large ? 30f : Theme.T_MAIN) * Ui.scale);
        turnName.setTypeface(Typeface.DEFAULT_BOLD);
        turnName.setMaxLines(1);
        dist = new TextView(c);
        dist.setTextColor(Theme.onDarkPrimary());
        dist.setTextSize(20 * Ui.scale);
        eta = new TextView(c);
        eta.setTextColor(Theme.onDarkSecondary());
        eta.setTextSize(18 * Ui.scale);
        speedAlt = new TextView(c);
        speedAlt.setTextColor(Theme.onDarkSecondary());
        speedAlt.setTextSize(18 * Ui.scale);
        speedAlt.setGravity(Gravity.END);

        LinearLayout mid = new LinearLayout(c);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        midLp.leftMargin = Ui.px(16);
        mid.addView(dist); mid.addView(eta);
        guide.addView(turnName);
        guide.addView(mid, midLp);
        guide.addView(speedAlt);
        overlay.addView(guide);

        LinearLayout addr = new LinearLayout(c);
        addr.setOrientation(LinearLayout.VERTICAL);
        addrLine1 = new TextView(c);
        addrLine1.setTextColor(Theme.onDarkPrimary());
        addrLine1.setTextSize(20 * Ui.scale);
        addrLine2 = new TextView(c);
        addrLine2.setTextColor(Theme.onDarkPrimary());
        addrLine2.setTextSize(20 * Ui.scale);
        addr.addView(addrLine1); addr.addView(addrLine2);
        overlay.addView(addr);

        btnRow = new LinearLayout(c);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);
        overlay.addView(btnRow);
        navBtn(c, "回家", v -> DataHub.get().navi().goHome());
        navBtn(c, "去公司", v -> DataHub.get().navi().goCompany());
        navBtn(c, "搜索", v -> DataHub.get().navi().openSearch());

        content.setOnClickListener(v -> onMapTap());
        showState(ST_LOADING);
        render();
    }

    private void navBtn(Context c, String label, OnClickListener l) {
        TextView b = new TextView(c);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(Theme.T_SUB * Ui.scale);
        b.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.accent());
        g.setCornerRadius(Ui.px(12));
        // 视觉 52 高、点击热区 72 高（InsetDrawable 上下内缩 10）
        b.setBackground(new android.graphics.drawable.InsetDrawable(g, 0, Ui.px(10), 0, Ui.px(10)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.px(72), 1f);
        lp.setMargins(Ui.px(6), 0, Ui.px(6), 0);
        b.setOnClickListener(l);
        btnRow.addView(b, lp);
    }

    private void onMapTap() {
        boolean sent = DataHub.get().navi().wakeMap();
        String msg = DataHub.get().navi().mapTextureAvailable()
                ? getContext().getString(R.string.toast_navi_wake)
                : "地图未连接，已发送唤醒指令（降级）";
        if (!sent) msg = "地图服务不可用，未能唤醒";
        android.widget.Toast.makeText(getContext(), msg, android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.NAVI_CHANGE_INFO, EventConstant.NAVI_CHANGE_STATE,
                EventConstant.NAVI_HOME_ADDRESS, EventConstant.NAVI_COMPANY_ADDRESS,
                EventConstant.NAVI_ALTITUDE, EventConstant.VEHICLE_CAR_SPEED};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    private void render() {
        NaviState n = DataHub.get().navi;
        showContent();
        VehicleSpeedProvider sp = new VehicleSpeedProvider();
        if (n.navigating) {
            guideVisible(true);
            turnIcon.setTurn(n.turnType);
            turnName.setText(n.nextRouteName);
            dist.setText(n.residueDistance);
            eta.setText("到达 " + n.arriveTime);
            speedAlt.setText(sp.speedText() + "  " + n.altitude);
        } else {
            guideVisible(false);
            addrLine1.setText(n.hasHome ? "家  " + n.homeAddress : "未设置家庭地址");
            addrLine2.setText(n.hasCompany ? "公司  " + n.companyAddress : "未设置公司地址");
        }
    }

    private void guideVisible(boolean navigating) {
        // 引导浮层 vs 地址浮层 同位置切换：隐藏非当前行
        turnName.setVisibility(navigating ? VISIBLE : GONE);
        dist.setVisibility(navigating ? VISIBLE : GONE);
        eta.setVisibility(navigating ? VISIBLE : GONE);
        speedAlt.setVisibility(navigating ? VISIBLE : GONE);
        addrLine1.setVisibility(navigating ? GONE : VISIBLE);
        addrLine2.setVisibility(navigating ? GONE : VISIBLE);
        btnRow.setVisibility(navigating ? GONE : VISIBLE);
        overlay.getLayoutParams().height = LayoutParams.WRAP_CONTENT;
    }

    /** 转向图（降级渲染：64×64 发光箭头，随转向语义切换） */
    static final class TurnIconView extends android.view.View {
        private int turn;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        TurnIconView(android.content.Context c) { super(c); }
        void setTurn(int t) { turn = t; invalidate(); }
        @Override protected void onDraw(android.graphics.Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(Ui.px(6));
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setColor(Theme.accent());
            android.graphics.Path a = new android.graphics.Path();
            float r = Ui.px(20);
            switch (turn) {
                case 1:
                    a.moveTo(cx + r, cy + r);
                    a.lineTo(cx, cy);
                    a.lineTo(cx - r * 1.3f, cy + r * 0.6f);
                    break;
                case 2:
                    a.moveTo(cx - r, cy + r);
                    a.lineTo(cx, cy);
                    a.lineTo(cx + r * 1.3f, cy + r * 0.6f);
                    break;
                default:
                    a.moveTo(cx, cy + r);
                    a.lineTo(cx, cy - r);
                    a.moveTo(cx - r * 0.7f, cy - r * 0.3f);
                    a.lineTo(cx, cy - r);
                    a.lineTo(cx + r * 0.7f, cy - r * 0.3f);
                    break;
            }
            canvas.drawPath(a, p);
        }
    }

    /** 车速文本（车速来自车况桥） */
    private static final class VehicleSpeedProvider {
        String speedText() { return DataHub.get().vehicle.vehicle_speed + "km/h"; }
    }

    @Override public void onThemeChanged() { render(); }
}
