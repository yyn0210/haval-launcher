package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

import com.janeluo.launcher.data.WeatherState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * 逐小时预报条（2026-11-11 重构）。
 *
 * 一列只保留三个读数：时间、天气图形、温度；底部用一条平滑温度曲线把 6 个小时连起来。
 * 曲线的作用不是装饰——它让「几点开始降温」在一眼之内成立，比 5 根独立竖条更快读懂。
 *
 * 全部 Canvas 绘制，不创建子 View；最多 8 列，数据变化只 invalidate。
 */
public class WeatherHourlyView extends View {
    private static final int MAX = 8;

    private final List<WeatherState.Hour> hours = new ArrayList<>();
    private boolean night;
    private int kind = WeatherVisuals.K_CLEAR;
    private int chartColor = 0xFF2E86E0;
    private String sunrise, sunset;

    private final Paint timePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tempPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path curve = new Path();
    private final Path area = new Path();
    private final float[] xs = new float[MAX];
    private final float[] ys = new float[MAX];

    public WeatherHourlyView(Context c) {
        super(c);
        timePaint.setTextAlign(Paint.Align.CENTER);
        timePaint.setTypeface(Design.medium());
        tempPaint.setTextAlign(Paint.Align.CENTER);
        tempPaint.setTypeface(Design.light());
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        dotPaint.setStyle(Paint.Style.FILL);
        applyTheme();
    }

    public void setData(List<WeatherState.Hour> src, boolean night) {
        setData(src, night, WeatherVisuals.K_CLEAR, null, null);
    }

    public void setData(List<WeatherState.Hour> src, boolean night, int kind) {
        setData(src, night, kind, null, null);
    }

    public void setData(List<WeatherState.Hour> src, boolean night, int kind,
                        String sunrise, String sunset) {
        hours.clear();
        if (src != null) {
            for (int i = 0; i < src.size() && hours.size() < MAX; i++) {
                WeatherState.Hour h = src.get(i);
                if (h != null) hours.add(h);
            }
        }
        this.night = night;
        this.kind = kind;
        this.sunrise = sunrise;
        this.sunset = sunset;
        invalidate();
    }

    public int count() { return hours.size(); }

    private void applyTheme() {
        timePaint.setColor(Theme.inkTertiary());
        timePaint.setTextSize(11.5f * Ui.scale);
        tempPaint.setColor(Theme.ink());
        tempPaint.setTextSize(15f * Ui.scale);
        chartColor = WeatherVisuals.chartColor(kind, night);
        linePaint.setStrokeWidth(Math.max(1f, Ui.px(1.6f)));
        linePaint.setColor(Design.alpha(chartColor, 0xD0));
        dotPaint.setColor(chartColor);
    }

    @Override protected void onDraw(Canvas canvas) {
        int n = Math.min(hours.size(), MAX);
        if (n <= 0) return;
        applyTheme();

        float w = getWidth(), h = getHeight();
        float colW = w / n;
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            int t = hours.get(i).tmp;
            min = Math.min(min, t);
            max = Math.max(max, t);
        }

        float timeBase = h * 0.17f;
        float iconCy = h * 0.37f;
        float iconSize = Math.min(Ui.px(30), Math.min(colW * 0.36f, h * 0.34f));
        float sparkTop = h * 0.56f;
        float sparkBottom = h * 0.76f;
        float tempBase = h * 0.93f;
        float sparkH = Math.max(Ui.px(8), sparkBottom - sparkTop);

        for (int i = 0; i < n; i++) {
            WeatherState.Hour hour = hours.get(i);
            float cx = colW * (i + 0.5f);
            String label = i == 0 ? "现在" : hour.hour + "时";
            canvas.drawText(label, cx, timeBase, timePaint);
            boolean hourNight = i == 0 ? night
                    : WeatherVisuals.isNight(hour.hour, sunrise, sunset);
            WeatherIconView.drawIcon(canvas, "", hour.weather, hourNight, cx, iconCy, iconSize);
            canvas.drawText(hour.tmp + "°", cx, tempBase, tempPaint);

            xs[i] = cx;
            float f = max == min ? 0.5f : (hour.tmp - min) / (float) (max - min);
            ys[i] = sparkBottom - sparkH * (0.18f + f * 0.74f);
        }

        curve.reset();
        smooth(curve, n);
        area.set(curve);
        area.lineTo(xs[n - 1], sparkBottom);
        area.lineTo(xs[0], sparkBottom);
        area.close();

        fillPaint.setShader(new LinearGradient(0, sparkTop, 0, sparkBottom,
                new int[]{Design.alpha(chartColor, 0x38), Design.alpha(chartColor, 0x00)},
                null, Shader.TileMode.CLAMP));
        canvas.drawPath(area, fillPaint);
        fillPaint.setShader(null);
        canvas.drawPath(curve, linePaint);
        for (int i = 0; i < n; i++) {
            dotPaint.setColor(i == 0 ? chartColor : Design.alpha(chartColor, 0x70));
            canvas.drawCircle(xs[i], ys[i], Math.max(1.2f, Ui.px(i == 0 ? 2.6f : 1.4f)), dotPaint);
        }
    }

    /** Catmull-Rom → 三次贝塞尔，曲线经过每个温度点。 */
    private void smooth(Path p, int n) {
        p.moveTo(xs[0], ys[0]);
        if (n == 1) return;
        for (int i = 0; i < n - 1; i++) {
            float x0 = i > 0 ? xs[i - 1] : xs[i];
            float y0 = i > 0 ? ys[i - 1] : ys[i];
            float x1 = xs[i], y1 = ys[i];
            float x2 = xs[i + 1], y2 = ys[i + 1];
            float x3 = i + 2 < n ? xs[i + 2] : xs[i + 1];
            float y3 = i + 2 < n ? ys[i + 2] : ys[i + 1];
            float c1x = x1 + (x2 - x0) / 6f;
            float c1y = y1 + (y2 - y0) / 6f;
            float c2x = x2 - (x3 - x1) / 6f;
            float c2y = y2 - (y3 - y1) / 6f;
            p.cubicTo(c1x, c1y, c2x, c2y, x2, y2);
        }
    }
}
