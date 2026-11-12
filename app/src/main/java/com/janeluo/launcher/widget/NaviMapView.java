package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 降级地图渲染（真实高德 Surface 不可用/首帧前）：夜间城市底图。
 *
 * 与旧版的差别：不再是一块深蓝 + 三条路 + 一个巨大箭头，而是
 * 街区/河湾/高架/发光路线/车标呼吸光环组成的完整「地图感」画面；
 * 路线颜色取自适应强调色，和整套 UI 同源。
 */
public class NaviMapView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private long start = System.currentTimeMillis();

    public NaviMapView(Context c) { super(c); }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        drawBase(canvas, w, h);
        drawRoute(canvas, w, h);
        drawCar(canvas, w, h);
        drawVignette(canvas, w, h);
        postInvalidateDelayed(33);
    }

    private void drawBase(Canvas c, int w, int h) {
        p.setShader(new LinearGradient(0, 0, w, h,
                new int[]{0xFF0A111B, 0xFF0C1622, 0xFF081019}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // 河湾
        path.reset();
        path.moveTo(-w * 0.05f, h * 0.72f);
        path.cubicTo(w * 0.20f, h * 0.58f, w * 0.28f, h * 1.02f, w * 0.52f, h * 0.92f);
        path.cubicTo(w * 0.76f, h * 0.82f, w * 0.82f, h * 1.08f, w * 1.05f, h * 0.94f);
        path.lineTo(w * 1.05f, h * 1.1f);
        path.lineTo(-w * 0.05f, h * 1.1f);
        path.close();
        p.setColor(0xFF0C2630);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Ui.px(1.5f));
        p.setColor(0xFF1B3E49);
        path.reset();
        path.moveTo(-w * 0.05f, h * 0.72f);
        path.cubicTo(w * 0.20f, h * 0.58f, w * 0.28f, h * 1.02f, w * 0.52f, h * 0.92f);
        path.cubicTo(w * 0.76f, h * 0.82f, w * 0.82f, h * 1.08f, w * 1.05f, h * 0.94f);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);

        // 公园
        p.setColor(0xFF0E241F);
        r.set(w * 0.70f, h * 0.05f, w * 0.97f, h * 0.38f);
        c.drawRoundRect(r, Ui.px(18), Ui.px(18), p);

        // 街区
        int cols = 6, rows = 4;
        float cw = w / (float) cols, ch = h / (float) rows;
        for (int j = 0; j < rows; j++) {
            for (int i = 0; i < cols; i++) {
                float jx = (hash(i, j, 1) - 0.5f) * cw * 0.10f;
                float jy = (hash(i, j, 2) - 0.5f) * ch * 0.10f;
                float l = i * cw + cw * 0.18f + jx;
                float t = j * ch + ch * 0.18f + jy;
                float rr = (i + 1) * cw - cw * 0.18f + jx;
                float bb = (j + 1) * ch - ch * 0.18f + jy;
                p.setColor(Design.mix(0xFF0E1621, 0xFF18222F, hash(i, j, 3)));
                c.drawRoundRect(l, t, rr, bb, Ui.px(6), Ui.px(6), p);
            }
        }

        // 路网（细线）
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Ui.px(7));
        p.setColor(0xFF16222F);
        for (int i = 0; i <= cols; i++) {
            float x = i * cw;
            c.drawLine(x, -20, x, h + 20, p);
        }
        for (int j = 0; j <= rows; j++) {
            float y = j * ch;
            c.drawLine(-20, y, w + 20, y, p);
        }
        p.setStrokeWidth(Ui.px(1));
        p.setColor(0xFF22303F);
        for (int i = 0; i <= cols; i++) {
            float x = i * cw;
            c.drawLine(x, -20, x, h + 20, p);
        }

        // 斜向高架，打破网格的死板
        p.setStrokeWidth(Ui.px(16));
        p.setColor(0xFF1A2635);
        c.drawLine(-20, h * 1.02f, w * 0.92f, -30, p);

        p.setStyle(Paint.Style.FILL);
    }

    private void drawRoute(Canvas c, int w, int h) {
        path.reset();
        path.moveTo(w * 0.40f, h * 0.78f);
        path.cubicTo(w * 0.40f, h * 0.66f, w * 0.60f, h * 0.55f, w * 0.54f, h * 0.30f);
        path.cubicTo(w * 0.50f, h * 0.16f, w * 0.58f, h * 0.08f, w * 0.58f, -20);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        // 外发光
        p.setStrokeWidth(Ui.px(30));
        p.setColor(Design.alpha(Theme.accent(), 26));
        c.drawPath(path, p);
        p.setStrokeWidth(Ui.px(16));
        p.setColor(Design.alpha(Theme.accent(), 55));
        c.drawPath(path, p);
        // 主线
        p.setStrokeWidth(Ui.px(7));
        p.setColor(Theme.accent());
        c.drawPath(path, p);
        // 高光芯
        p.setStrokeWidth(Ui.px(2.2f));
        p.setColor(0x99FFFFFF);
        c.drawPath(path, p);

        // 终点
        float ex = w * 0.58f, ey = h * 0.16f;
        glow.setShader(new RadialGradient(ex, ey, Ui.px(30),
                new int[]{Design.alpha(Theme.accent(), 130), Design.alpha(Theme.accent(), 0)},
                null, Shader.TileMode.CLAMP));
        c.drawCircle(ex, ey, Ui.px(30), glow);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Theme.accent());
        c.drawCircle(ex, ey, Ui.px(9), p);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(ex, ey, Ui.px(3.4f), p);
    }

    private void drawCar(Canvas c, int w, int h) {
        float cx = w * 0.415f, cy = h * 0.585f;
        float phase = (System.currentTimeMillis() - start) % 2400 / 2400f;
        float breath = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 2);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Ui.px(2));
        p.setColor(Design.alpha(Theme.accent(), (int) (45 + 65 * breath)));
        c.drawCircle(cx, cy, Ui.px(25) + Ui.px(12) * breath, p);
        p.setColor(Design.alpha(Theme.accent(), 95));
        c.drawCircle(cx, cy, Ui.px(18), p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Theme.accent());
        c.drawCircle(cx, cy, Ui.px(11.5f), p);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(cx, cy, Ui.px(8.2f), p);
        // 朝向三角
        path.reset();
        path.moveTo(cx, cy - Ui.px(5.4f));
        path.lineTo(cx - Ui.px(3.4f), cy + Ui.px(2.2f));
        path.lineTo(cx + Ui.px(3.4f), cy + Ui.px(2.2f));
        path.close();
        p.setColor(Theme.accent());
        c.drawPath(path, p);
    }

    private void drawVignette(Canvas c, int w, int h) {
        p.setShader(new LinearGradient(0, 0, 0, h * 0.34f,
                new int[]{0x99000000, 0x00000000}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h * 0.34f, p);
        p.setShader(new LinearGradient(0, h * 0.55f, 0, h,
                new int[]{0x00000000, 0xB3000000}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.55f, w, h, p);
        p.setShader(null);
    }

    /** 稳定伪随机，保证每次重绘底图不闪。 */
    private static float hash(int a, int b, int c) {
        int h = a * 73856093 ^ b * 19349663 ^ c * 83492791;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h >>> 8) & 0xFFFF) / 65535f;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        start = System.currentTimeMillis();
    }
}
