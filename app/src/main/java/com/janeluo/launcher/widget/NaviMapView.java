package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.NaviState;
import com.janeluo.launcher.util.Ui;

/**
 * 降级地图渲染（Q6 LARGE 整卡地图）：深色夜景底图 + 简化路网/楼块示意 +
 * 发光转向箭头（11px 描边 #6aa2ff + 呼吸光环 2.2s）；导航态随 TBTHmiData.img 左/右转，
 * 未导航态 = 直行箭头。真机存在地图纹理通道时由 NaviWidget 以纹理承接，此视图仅降级使用。
 */
public class NaviMapView extends View {
    private final Paint road = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint roadMinor = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint block = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private long startTime = System.currentTimeMillis();

    public NaviMapView(Context c) { super(c); }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        // 夜景底
        canvas.drawColor(Color.parseColor("#0a1220"));
        // 楼块
        block.setColor(Color.parseColor("#101c30"));
        canvas.drawRect(w * .08f, h * .10f, w * .28f, h * .38f, block);
        canvas.drawRect(w * .72f, h * .52f, w * .92f, h * .88f, block);
        canvas.drawRect(w * .40f, h * .62f, w * .58f, h * .80f, block);
        // 主路（纵向弯曲）
        road.setColor(Color.parseColor("#24354f"));
        road.setStrokeWidth(Ui.px(34));
        road.setStyle(Paint.Style.STROKE);
        Path main = new Path();
        main.moveTo(w * .5f, h);
        main.quadTo(w * .42f, h * .6f, w * .5f, h * .34f);
        main.quadTo(w * .56f, h * .2f, w * .5f, 0);
        canvas.drawPath(main, road);
        // 支路
        roadMinor.setColor(Color.parseColor("#18263c"));
        roadMinor.setStrokeWidth(Ui.px(14));
        roadMinor.setStyle(Paint.Style.STROKE);
        canvas.drawLine(w * .2f, h * .5f, w * .5f, h * .5f, roadMinor);
        canvas.drawLine(w * .5f, h * .5f, w * .82f, h * .46f, roadMinor);
        canvas.drawLine(w * .35f, h * .28f, w * .72f, h * .28f, roadMinor);

        // 呼吸光环 + 转向箭头
        NaviState n = DataHub.get().navi;
        float phase = (System.currentTimeMillis() - startTime) % 2200 / 2200f;
        float breath = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 2);
        float cx = w / 2f, cy = h * .3f;
        halo.setColor(Color.argb((int) (70 * (0.4f + 0.6f * breath)), 0x6a, 0xa2, 0xff));
        canvas.drawCircle(cx, cy, Ui.px(96) + Ui.px(10) * breath, halo);
        arrow.setStyle(Paint.Style.STROKE);
        arrow.setStrokeWidth(Ui.px(11));
        arrow.setStrokeCap(Paint.Cap.ROUND);
        arrow.setColor(Color.parseColor("#6aa2ff"));
        Path a = new Path();
        int turn = n.turnBitmap != null ? n.turnType : n.turnType;
        switch (turn) {
            case 1: // 左转
                a.moveTo(cx + Ui.px(40), cy + Ui.px(60));
                a.lineTo(cx, cy);
                a.lineTo(cx - Ui.px(56), cy + Ui.px(30));
                break;
            case 2: // 右转
                a.moveTo(cx - Ui.px(40), cy + Ui.px(60));
                a.lineTo(cx, cy);
                a.lineTo(cx + Ui.px(56), cy + Ui.px(30));
                break;
            default: // 直行
                a.moveTo(cx, cy + Ui.px(70));
                a.lineTo(cx, cy - Ui.px(70));
                a.moveTo(cx - Ui.px(30), cy - Ui.px(34));
                a.lineTo(cx, cy - Ui.px(70));
                a.lineTo(cx + Ui.px(30), cy - Ui.px(34));
                break;
        }
        canvas.drawPath(a, arrow);
        postInvalidateDelayed(33);
    }
}
