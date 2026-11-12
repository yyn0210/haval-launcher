package com.janeluo.launcher.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 天气卡天空底层（2026-11-11 重构）。
 *
 * 参考原桌面/灵控球的「整幅天空底」：不是给卡片再叠一张不透明图片，而是在玻璃表面上
 * 铺一层随现象变化的极淡氛围光——晴天的右上暖阳、雨天的冷蓝、雪天的冰蓝、雾霾的灰金。
 * 云/雨/雪是慢速漂移的抽象形状，只提供「今天是什么天」的一眼感受，不抢温度读数。
 *
 * 动画只在视图可见时运行（24s 一轮），且只 invalidate 自己，成本可忽略。
 */
public class WeatherBackdropView extends View {
    private int kind = WeatherVisuals.K_UNKNOWN;
    private boolean night;
    private boolean decor = true;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    private ValueAnimator anim;
    private float phase;

    public WeatherBackdropView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    /** 详情页大图头只保留天空渐变与光晕，云/雨/雪不压在文字后面。 */
    public void setDecor(boolean decor) {
        this.decor = decor;
        invalidate();
    }

    public void set(int kind, boolean night) {
        if (this.kind == kind && this.night == night) return;
        this.kind = kind;
        this.night = night;
        updateAnimation();
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        // Paint.setColor 会携带 alpha；上一帧画云的半透明色不能污染本帧的天空/光晕
        paint.setAlpha(255);
        glow.setAlpha(255);

        int tint = WeatherVisuals.surfaceTint(kind, night);
        int skyAlpha = WeatherVisuals.skyAlpha();

        // 天空渐变：顶部最浓，72% 高度处完全消失，把下半张卡留给读数
        paint.setShader(new LinearGradient(0, 0, 0, h * 0.72f,
                new int[]{Design.alpha(tint, skyAlpha), Design.alpha(tint, 0)},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h * 0.72f, paint);
        paint.setShader(null);

        // 右上角光源：晴天是暖阳，夜间是冷月光
        int glowColor = WeatherVisuals.glowColor(kind, night);
        float gx = w * 0.80f, gy = h * 0.16f;
        float gr = Math.max(w, h) * 0.46f;
        glow.setShader(new RadialGradient(gx, gy, gr,
                new int[]{Design.alpha(glowColor, WeatherVisuals.glowAlpha()),
                        Design.alpha(glowColor, 0)},
                null, Shader.TileMode.CLAMP));
        canvas.drawCircle(gx, gy, gr, glow);
        glow.setShader(null);

        if (!decor) return;
        switch (kind) {
            case WeatherVisuals.K_CLEAR:
                clouds(canvas, w, h, 0.10f, 2);
                break;
            case WeatherVisuals.K_PARTLY:
                clouds(canvas, w, h, 0.14f, 3);
                break;
            case WeatherVisuals.K_CLOUDY:
            case WeatherVisuals.K_OVERCAST:
                clouds(canvas, w, h, 0.17f, 4);
                break;
            case WeatherVisuals.K_RAIN:
                clouds(canvas, w, h, 0.15f, 3);
                rain(canvas, w, h, 0x1C9CC8FF);
                break;
            case WeatherVisuals.K_STORM:
                clouds(canvas, w, h, 0.20f, 4);
                rain(canvas, w, h, 0x2490B8FF);
                break;
            case WeatherVisuals.K_SNOW:
                clouds(canvas, w, h, 0.15f, 3);
                snow(canvas, w, h);
                break;
            case WeatherVisuals.K_FOG:
            case WeatherVisuals.K_HAZE:
                bands(canvas, w, h, kind == WeatherVisuals.K_HAZE ? 0x18E3C58A : 0x16CFD9E6);
                break;
            case WeatherVisuals.K_WIND:
                gust(canvas, w, h);
                break;
            default:
                clouds(canvas, w, h, 0.10f, 2);
                break;
        }
    }

    private void clouds(Canvas c, int w, int h, float alpha, int count) {
        float a = Theme.isDark() ? alpha * 0.18f : alpha * 0.8f;
        int base = Theme.isDark() ? 0xFFBFD4E8 : 0xFFFFFFFF;
        int color = Design.alpha(base, (int) (a * 255));
        float drift = (phase - 0.5f) * Ui.px(18);
        for (int i = 0; i < count; i++) {
            float cx = w * (0.18f + i * 0.26f) + drift * (i % 2 == 0 ? 1f : -0.7f);
            float cy = h * (0.30f + (i % 3) * 0.14f);
            float s = w * (0.075f + (i % 2) * 0.018f);
            cloud(c, cx, cy, s, color);
        }
    }

    private void cloud(Canvas c, float cx, float cy, float s, int color) {
        paint.setColor(color);
        c.drawCircle(cx - s * 0.52f, cy + s * 0.18f, s * 0.52f, paint);
        c.drawCircle(cx + s * 0.42f, cy + s * 0.12f, s * 0.60f, paint);
        c.drawCircle(cx - s * 0.02f, cy - s * 0.26f, s * 0.66f, paint);
        r.set(cx - s * 0.98f, cy + s * 0.18f, cx + s * 0.98f, cy + s * 0.70f);
        c.drawRoundRect(r, s * 0.26f, s * 0.26f, paint);
    }

    private void rain(Canvas c, int w, int h, int color) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, Ui.px(1.4f)));
        paint.setStrokeCap(Paint.Cap.ROUND);
        float shift = (phase - 0.5f) * Ui.px(40);
        for (int i = 0; i < 24; i++) {
            float x = w * (0.04f + ((i * 37) % 100) / 100f * 0.92f);
            float y = h * (0.12f + ((i * 61) % 100) / 100f * 0.78f) + shift;
            c.drawLine(x + Ui.px(3), y, x - Ui.px(3), y + Ui.px(14), paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void snow(Canvas c, int w, int h) {
        paint.setColor(0x30E6F2FF);
        paint.setStyle(Paint.Style.FILL);
        float shift = (phase - 0.5f) * Ui.px(26);
        for (int i = 0; i < 16; i++) {
            float x = w * (0.05f + ((i * 53) % 100) / 100f * 0.90f)
                    + (float) Math.sin(phase * Math.PI * 2 + i) * Ui.px(5);
            float y = h * (0.10f + ((i * 71) % 100) / 100f * 0.84f) + shift * (i % 2 == 0 ? 1f : -0.6f);
            c.drawCircle(x, y, Math.max(1.2f, Ui.px(1.6f + (i % 3) * 0.5f)), paint);
        }
    }

    private void bands(Canvas c, int w, int h, int color) {
        float shift = (phase - 0.5f) * Ui.px(26);
        for (int i = 0; i < 3; i++) {
            float top = h * (0.24f + i * 0.17f);
            paint.setShader(new LinearGradient(0, top, w, top,
                    new int[]{Design.alpha(color, 0), color, Design.alpha(color, 0)},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            r.set(-w * 0.1f + shift * (i % 2 == 0 ? 1f : -1f), top,
                    w * 1.1f + shift, top + Math.max(Ui.px(10), h * 0.06f));
            c.drawRoundRect(r, r.height() / 2f, r.height() / 2f, paint);
        }
        paint.setShader(null);
    }

    private void gust(Canvas c, int w, int h) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.2f, Ui.px(1.6f)));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(0x249FC6DD);
        float shift = (phase - 0.5f) * Ui.px(30);
        for (int i = 0; i < 3; i++) {
            float y = h * (0.30f + i * 0.17f);
            path.reset();
            path.moveTo(w * 0.05f + shift, y);
            path.cubicTo(w * 0.30f, y - Ui.px(10), w * 0.62f, y + Ui.px(10),
                    w * 0.86f + shift, y);
            c.drawPath(path, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    // ---------------- 动画 ----------------

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateAnimation();
    }

    @Override protected void onDetachedFromWindow() {
        stopAnimation();
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateAnimation();
    }

    private void updateAnimation() {
        if (isAttachedToWindow() && isShown()) startAnimation();
        else stopAnimation();
    }

    private void startAnimation() {
        if (anim != null) return;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(24000);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    private void stopAnimation() {
        if (anim == null) return;
        anim.cancel();
        anim = null;
        phase = 0f;
    }
}
