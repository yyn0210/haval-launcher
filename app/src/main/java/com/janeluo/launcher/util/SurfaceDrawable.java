package com.janeluo.launcher.util;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * 玻璃表面：纵向渐变 + 左上氛围光 + 顶部 1px 高光 + 发丝描边 + 底部内阴影。
 *
 * 不用 RenderEffect（API 28 无），通过「光」而不是「模糊」表达玻璃：
 * 人眼在深色壁纸上主要感知的是顶边高光和透出的环境色，而不是真实模糊。
 */
public class SurfaceDrawable extends Drawable {
    private final int level;
    private final float radius;
    private int accent;
    private int alpha = 255;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path clip = new Path();

    public SurfaceDrawable(int level, float radiusPx) {
        this(level, radiusPx, Theme.accent());
    }

    public SurfaceDrawable(int level, float radiusPx, int accentColor) {
        this.level = level;
        this.radius = radiusPx;
        this.accent = accentColor;
    }

    public void setAccent(int c) {
        accent = c;
        invalidateSelf();
    }

    public int level() { return level; }
    public float radius() { return radius; }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) return;
        rect.set(b.left, b.top, b.right, b.bottom);
        int top = Theme.surfaceTop(level);
        int bottom = Theme.surfaceBottom(level);

        clip.reset();
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(clip);

        fill.setShader(new LinearGradient(0, b.top, 0, b.bottom, top, bottom, Shader.TileMode.CLAMP));
        canvas.drawRect(rect, fill);

        // 左上角氛围光：让表面透出强调色，而不是死板灰
        int glowAlpha = Theme.isDark() ? 30 : 18;
        glow.setShader(new RadialGradient(
                b.left + b.width() * 0.18f, b.top - b.height() * 0.05f,
                Math.max(b.width(), b.height()) * 0.82f,
                new int[]{Design.alpha(accent, glowAlpha), Design.alpha(accent, 0)},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(rect, glow);

        // 底部内阴影：建立「面板有厚度」的错觉
        shade.setShader(new LinearGradient(0, b.top + b.height() * 0.62f, 0, b.bottom, new int[]{0x00000000, Theme.isDark() ? 0x40000000 : 0x14000000}, null, Shader.TileMode.CLAMP));
        canvas.drawRect(rect, shade);

        // 顶部高光（带横向明暗变化，像光扫过玻璃边缘）
        int h = Theme.surfaceHighlight();
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Math.max(1f, Ui.px(1f)));
        line.setShader(new LinearGradient(b.left, 0, b.right, 0,
                new int[]{Design.alpha(h, 40), Design.alpha(h, 255), Design.alpha(h, 70)},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawLine(b.left + radius * 0.45f, b.top + line.getStrokeWidth() / 2f,
                b.right - radius * 0.45f, b.top + line.getStrokeWidth() / 2f, line);

        canvas.restoreToCount(save);

        // 发丝描边
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1f, Ui.px(1f)));
        stroke.setColor(Theme.surfaceBorder());
        canvas.drawRoundRect(rect, radius, radius, stroke);
    }

    @Override public void setAlpha(int a) {
        alpha = a;
        fill.setAlpha(a);
        glow.setAlpha(a);
        line.setAlpha(a);
        shade.setAlpha(a);
        stroke.setAlpha(a);
        invalidateSelf();
    }

    @Override public int getAlpha() { return alpha; }

    @Override public void setColorFilter(ColorFilter cf) {
        fill.setColorFilter(cf);
        glow.setColorFilter(cf);
        line.setColorFilter(cf);
        shade.setColorFilter(cf);
        stroke.setColorFilter(cf);
    }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
