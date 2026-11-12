package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * 天气图形：用光与渐变现画的太阳 / 月亮 / 云 / 雨 / 雪 / 雾 / 雷，而不是彩色 emoji。
 *
 * 2026-11-11 重构：
 * - 统一在 100×100 视图坐标里造型，任意尺寸都保持同一比例与描边观感；
 * - 新增夜间月亮 / 星空、双层云、霾与风的独立语义；
 * - 提供 static {@link #drawIcon}，逐小时条与详情页可以直接复用同一套图形，
 *   避免为每个小时创建 View。
 */
public class WeatherIconView extends View {
    private String text = "";
    private int code = -1;
    private boolean night;
    private boolean forcedNight;

    public WeatherIconView(Context c) { super(c); }

    /** 自动按本地时间判断昼夜。 */
    public void set(String weatherText, int weatherCode) {
        text = weatherText == null ? "" : weatherText;
        code = weatherCode;
        forcedNight = false;
        invalidate();
    }

    /** 固定昼夜（详情页/演示态可显式指定）。 */
    public void set(String weatherText, int weatherCode, boolean night) {
        text = weatherText == null ? "" : weatherText;
        code = weatherCode;
        this.night = night;
        forcedNight = true;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (text.isEmpty() && code < 0) return;
        float w = getWidth(), h = getHeight();
        boolean n = forcedNight ? night : WeatherVisuals.isNight();
        drawIcon(canvas, text, code, n, w / 2f, h / 2f, Math.min(w, h));
    }

    /** 无 View 依赖的绘制入口（逐小时条、详情页逐日列表共用）。 */
    public static void drawIcon(Canvas canvas, String text, int code, boolean night,
                                float cx, float cy, float size) {
        if (size <= 0) return;
        PAINTER.draw(canvas, text, code, night, cx, cy, size);
    }

    private static final Painter PAINTER = new Painter();

    /**
     * 造型器：所有坐标都在 100×100 视图里，绘制前按目标尺寸缩放。
     * 只被 UI 线程顺序调用，复用 Paint/Path，避免 onDraw 里分配对象。
     */
    private static final class Painter {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Path cut = new Path();
        private final RectF r = new RectF();

        void draw(Canvas c, String text, int code, boolean night, float cx, float cy, float size) {
            // 半透明色会写进 Paint 的 alpha；每次绘制前复位，否则下一个图标/下一帧的
            // 渐变会被意外压暗（2026-11-11 实机调试发现）。
            fill.setAlpha(255);
            glow.setAlpha(255);
            stroke.setAlpha(255);
            int kind = WeatherVisuals.kind(text, code);
            float s = size / 100f;
            c.save();
            c.translate(cx - size / 2f, cy - size / 2f);
            c.scale(s, s);
            float sw = Math.max(3.4f, 1.3f / Math.max(s, 0.01f));

            switch (kind) {
                case WeatherVisuals.K_CLEAR:
                    if (night) moon(c, 50, 50, 25, sw);
                    else sun(c, 50, 50, 23, true, sw);
                    break;
                case WeatherVisuals.K_PARTLY:
                    if (night) {
                        moon(c, 64, 34, 18, sw);
                        cloud(c, 43, 59, 29, false, night);
                    } else {
                        sun(c, 66, 34, 18, true, sw);
                        cloud(c, 43, 59, 29, false, night);
                    }
                    break;
                case WeatherVisuals.K_CLOUDY:
                    cloud(c, 61, 43, 22, true, night);
                    cloud(c, 42, 58, 27, false, night);
                    break;
                case WeatherVisuals.K_OVERCAST:
                    cloud(c, 62, 38, 24, true, true);
                    cloud(c, 40, 57, 29, false, true);
                    break;
                case WeatherVisuals.K_RAIN:
                    cloud(c, 50, 43, 30, false, night);
                    rain(c, 36, 72, sw, 0xFF79B8FF);
                    rain(c, 52, 76, sw, 0xFF79B8FF);
                    rain(c, 68, 72, sw, 0xFF9CC8FF);
                    break;
                case WeatherVisuals.K_STORM:
                    cloud(c, 50, 39, 30, true, true);
                    bolt(c, 53, 61, 30);
                    rain(c, 38, 82, sw, 0xFF8FC0FF);
                    rain(c, 68, 84, sw, 0xFF8FC0FF);
                    break;
                case WeatherVisuals.K_SNOW:
                    cloud(c, 50, 40, 29, false, night);
                    flake(c, 35, 76, 7, sw);
                    flake(c, 50, 84, 8, sw);
                    flake(c, 66, 75, 6, sw);
                    break;
                case WeatherVisuals.K_FOG:
                    fog(c, 50, 50, 30, sw, 0xBFC9D8EC);
                    break;
                case WeatherVisuals.K_HAZE:
                    haze(c, 50, 38, 16, sw);
                    break;
                case WeatherVisuals.K_WIND:
                    wind(c, 50, 50, 34, sw);
                    break;
                default:
                    cloud(c, 50, 50, 30, false, night);
                    break;
            }
            c.restore();
        }

        // ---------------- 太阳 / 月亮 ----------------

        private void sun(Canvas c, float cx, float cy, float radius, boolean rays, float sw) {
            glow.setShader(new RadialGradient(cx, cy, radius * 2.0f,
                    new int[]{0x66FFC85C, 0x00FFC85C}, null, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, radius * 2.0f, glow);
            glow.setShader(null);

            fill.setAlpha(255);
            fill.setShader(new LinearGradient(cx - radius, cy - radius, cx + radius, cy + radius,
                    new int[]{0xFFFFE7A8, 0xFFFFBE45}, null, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, radius, fill);
            fill.setShader(null);

            // 左上一小块高光，让球体有体积而不是纯色圆
            fill.setColor(0x3AFFFFFF);
            c.drawCircle(cx - radius * 0.3f, cy - radius * 0.34f, radius * 0.46f, fill);

            if (!rays) return;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(sw);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(0xE6FFD479);
            for (int i = 0; i < 8; i++) {
                double a = Math.toRadians(i * 45);
                float x1 = cx + (float) Math.cos(a) * radius * 1.38f;
                float y1 = cy + (float) Math.sin(a) * radius * 1.38f;
                float x2 = cx + (float) Math.cos(a) * radius * 1.74f;
                float y2 = cy + (float) Math.sin(a) * radius * 1.74f;
                c.drawLine(x1, y1, x2, y2, stroke);
            }
            stroke.setStyle(Paint.Style.FILL);
        }

        private void moon(Canvas c, float cx, float cy, float radius, float sw) {
            glow.setShader(new RadialGradient(cx, cy, radius * 1.95f,
                    new int[]{0x66FFD98A, 0x00FFD98A}, null, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, radius * 1.95f, glow);
            glow.setShader(null);

            path.reset();
            path.addCircle(cx, cy, radius, Path.Direction.CW);
            cut.reset();
            cut.addCircle(cx + radius * 0.52f, cy - radius * 0.26f, radius * 0.92f, Path.Direction.CW);
            path.op(cut, Path.Op.DIFFERENCE);
            fill.setAlpha(255);
            fill.setShader(new LinearGradient(cx - radius, cy - radius, cx + radius, cy + radius,
                    new int[]{0xFFFFF6D8, 0xFFE7C36B}, null, Shader.TileMode.CLAMP));
            c.drawPath(path, fill);
            fill.setShader(null);

            // 星点：小圆 + 一枚四角星，避免月亮孤零零
            fill.setColor(0xE6FFE9A8);
            c.drawCircle(cx - radius * 1.35f, cy - radius * 0.95f, Math.max(1.2f, sw * 0.34f), fill);
            c.drawCircle(cx + radius * 1.42f, cy + radius * 0.58f, Math.max(1.0f, sw * 0.28f), fill);
            star(c, cx + radius * 1.18f, cy - radius * 1.28f, Math.max(3.2f, sw * 1.25f),
                    0xE6FFF0B8);
            star(c, cx - radius * 1.55f, cy + radius * 0.72f, Math.max(2.2f, sw * 0.9f),
                    0x99FFE9A8);
        }

        private void star(Canvas c, float cx, float cy, float r, int color) {
            path.reset();
            path.moveTo(cx, cy - r);
            path.lineTo(cx + r * 0.3f, cy - r * 0.3f);
            path.lineTo(cx + r, cy);
            path.lineTo(cx + r * 0.3f, cy + r * 0.3f);
            path.lineTo(cx, cy + r);
            path.lineTo(cx - r * 0.3f, cy + r * 0.3f);
            path.lineTo(cx - r, cy);
            path.lineTo(cx - r * 0.3f, cy - r * 0.3f);
            path.close();
            fill.setColor(color);
            c.drawPath(path, fill);
        }

        // ---------------- 云 ----------------

        private void cloud(Canvas c, float cx, float cy, float radius, boolean back, boolean night) {
            int top, bottom;
            if (night) {
                top = back ? 0xFFC9D5E6 : 0xFFE8EFFA;
                bottom = back ? 0xFF8FA2BC : 0xFFAEBFD6;
            } else {
                top = back ? 0xFFE3ECF9 : 0xFFFDFEFF;
                bottom = back ? 0xFFB6C7DD : 0xFFC6D7EB;
            }
            fill.setAlpha(255);
            fill.setShader(new LinearGradient(cx, cy - radius, cx, cy + radius,
                    new int[]{top, bottom}, null, Shader.TileMode.CLAMP));
            c.drawCircle(cx - radius * 0.54f, cy + radius * 0.16f, radius * 0.56f, fill);
            c.drawCircle(cx + radius * 0.44f, cy + radius * 0.10f, radius * 0.64f, fill);
            c.drawCircle(cx - radius * 0.02f, cy - radius * 0.28f, radius * 0.72f, fill);
            r.set(cx - radius * 1.02f, cy + radius * 0.20f,
                    cx + radius * 1.02f, cy + radius * 0.78f);
            c.drawRoundRect(r, radius * 0.29f, radius * 0.29f, fill);
            fill.setShader(null);

            // 云底一条更深的窄弧，云才有「厚度」
            fill.setColor(night ? 0x338290A8 : 0x2E8195B5);
            r.set(cx - radius * 0.72f, cy + radius * 0.68f,
                    cx + radius * 0.72f, cy + radius * 0.82f);
            c.drawRoundRect(r, radius * 0.07f, radius * 0.07f, fill);
        }

        // ---------------- 降水 / 雾 / 风 ----------------

        private void rain(Canvas c, float x, float y, float sw, int color) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(2.6f, sw * 0.76f));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(color);
            c.drawLine(x + 2.2f, y, x - 2.2f, y + 13, stroke);
            stroke.setStyle(Paint.Style.FILL);
        }

        private void flake(Canvas c, float cx, float cy, float radius, float sw) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(1.4f, sw * 0.42f));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(0xE6DCEEFF);
            for (int i = 0; i < 3; i++) {
                double a = Math.toRadians(i * 60);
                float dx = (float) Math.cos(a) * radius;
                float dy = (float) Math.sin(a) * radius;
                c.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, stroke);
            }
            stroke.setStyle(Paint.Style.FILL);
        }

        private void bolt(Canvas c, float cx, float cy, float size) {
            float h = size / 2f;
            path.reset();
            path.moveTo(cx + h * 0.10f, cy - h);
            path.lineTo(cx - h * 0.52f, cy + h * 0.16f);
            path.lineTo(cx - h * 0.02f, cy + h * 0.16f);
            path.lineTo(cx - h * 0.16f, cy + h);
            path.lineTo(cx + h * 0.54f, cy - h * 0.20f);
            path.lineTo(cx + h * 0.04f, cy - h * 0.20f);
            path.close();
            fill.setAlpha(255);
            fill.setShader(new LinearGradient(cx, cy - h, cx, cy + h,
                    new int[]{0xFFFFE08A, 0xFFFFB53D}, null, Shader.TileMode.CLAMP));
            c.drawPath(path, fill);
            fill.setShader(null);
        }

        private void fog(Canvas c, float cx, float cy, float radius, float sw, int color) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(2.4f, sw * 0.82f));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(color);
            for (int i = -1; i <= 1; i++) {
                float y = cy + i * radius * 0.54f;
                float inset = Math.abs(i) * radius * 0.24f;
                path.reset();
                path.moveTo(cx - radius + inset, y);
                path.cubicTo(cx - radius * 0.4f, y - 5, cx + radius * 0.3f, y + 5,
                        cx + radius - inset, y);
                c.drawPath(path, stroke);
            }
            stroke.setStyle(Paint.Style.FILL);
        }

        private void haze(Canvas c, float cx, float cy, float radius, float sw) {
            glow.setShader(new RadialGradient(cx, cy, radius * 2.4f,
                    new int[]{0x55E3C58A, 0x00E3C58A}, null, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, radius * 2.4f, glow);
            glow.setShader(null);
            fill.setAlpha(255);
            fill.setShader(new LinearGradient(cx - radius, cy - radius, cx + radius, cy + radius,
                    new int[]{0xCCFFE7A8, 0x99E3B96B}, null, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, radius, fill);
            fill.setShader(null);

            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(2.4f, sw * 0.78f));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(0xBFB9A98F);
            for (int i = 0; i < 3; i++) {
                float y = 65 + i * 10;
                path.reset();
                path.moveTo(22, y);
                path.cubicTo(38, y - 4, 60, y + 4, 78, y);
                c.drawPath(path, stroke);
            }
            stroke.setStyle(Paint.Style.FILL);
        }

        private void wind(Canvas c, float cx, float cy, float radius, float sw) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(2.8f, sw * 0.9f));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(0xCF9FC6DD);
            for (int i = -1; i <= 1; i++) {
                float y = cy + i * radius * 0.42f;
                path.reset();
                path.moveTo(cx - radius, y);
                path.cubicTo(cx - radius * 0.35f, y - 7, cx + radius * 0.4f, y + 7,
                        cx + radius * 0.78f, y);
                path.cubicTo(cx + radius * 1.08f, y - 5, cx + radius * 1.02f, y - 14,
                        cx + radius * 0.72f, y - 12);
                c.drawPath(path, stroke);
            }
            stroke.setStyle(Paint.Style.FILL);
        }
    }
}
