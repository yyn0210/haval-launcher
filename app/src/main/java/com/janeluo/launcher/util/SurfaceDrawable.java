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
 * 玻璃表面：纵向渐变 + 左上氛围光 + 顶部高光 + 发丝描边 + 底部内阴影。
 *
 * 不用 RenderEffect（API 28 无），通过「光」而不是「模糊」表达玻璃：
 * 人眼在深色壁纸上主要感知的是顶边高光和透出的环境色，而不是真实模糊。
 *
 * 2026-11-17 边框收敛：
 * - 只在这里画一次边（此前 WidgetCard 另有一个满屏 BorderOverlay 再画一条，
 *   两条 1px 线相差 0.5px，卡片缩放/翻页时互相拍频，看起来就是「边框在闪」）；
 * - 描边内缩半像素，让 1px 线完整落在卡片内，不再被 bounds 裁掉一半；
 * - 渐变 shader 按尺寸缓存，避免每次重绘都重新分配。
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
    private final RectF strokeRect = new RectF();
    private final Path clip = new Path();

    // ---- 几何 / shader 缓存（尺寸、主题不变时不重建）----
    private int cacheW = -1, cacheH = -1, cacheKey;
    private float strokeW;

    public SurfaceDrawable(int level, float radiusPx) {
        this(level, radiusPx, Theme.accent());
    }

    public SurfaceDrawable(int level, float radiusPx, int accentColor) {
        this.level = level;
        this.radius = radiusPx;
        this.accent = accentColor;
        this.strokeW = Math.max(1f, Ui.px(1f));
        stroke.setStyle(Paint.Style.STROKE);
        line.setStyle(Paint.Style.STROKE);
    }

    public void setAccent(int c) {
        accent = c;
        cacheKey = 0;
        invalidateSelf();
    }

    public int level() { return level; }
    public float radius() { return radius; }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) return;
        rect.set(b.left, b.top, b.right, b.bottom);

        int key = themeKey();
        if (b.width() != cacheW || b.height() != cacheH || key != cacheKey) {
            cacheW = b.width();
            cacheH = b.height();
            cacheKey = key;
            buildShaders(b);
        }

        clip.reset();
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(clip);

        canvas.drawRect(rect, fill);
        canvas.drawRect(rect, glow);
        canvas.drawRect(rect, shade);
        // 顶部高光：紧贴描边内侧，只出现一次（不再叠第二条亮线）
        canvas.drawLine(b.left + radius * 0.45f, b.top + strokeW * 1.5f,
                b.right - radius * 0.45f, b.top + strokeW * 1.5f, line);

        canvas.restoreToCount(save);

        // 发丝描边：内缩半个线宽，整条线完整可见
        float inset = strokeW / 2f;
        strokeRect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
        canvas.drawRoundRect(strokeRect, Math.max(0f, radius - inset),
                Math.max(0f, radius - inset), stroke);
    }

    private int themeKey() {
        // 主题 / 强调色任一变化都要重建 shader；盘子里的 alpha 变化走 paint.setAlpha，不必重建
        return (Theme.isDark() ? 0x9E3779B9 : 0x7F4A7C15) ^ accent;
    }

    private void buildShaders(Rect b) {
        int top = Theme.surfaceTop(level);
        int bottom = Theme.surfaceBottom(level);

        fill.setShader(new LinearGradient(0, b.top, 0, b.bottom, top, bottom,
                Shader.TileMode.CLAMP));

        // 左上角氛围光：让表面透出强调色，而不是死板灰
        int glowAlpha = Theme.isDark() ? 30 : 18;
        glow.setShader(new RadialGradient(
                b.left + b.width() * 0.18f, b.top - b.height() * 0.05f,
                Math.max(b.width(), b.height()) * 0.82f,
                new int[]{Design.alpha(accent, glowAlpha), Design.alpha(accent, 0)},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));

        // 底部内阴影：建立「面板有厚度」的错觉
        shade.setShader(new LinearGradient(0, b.top + b.height() * 0.62f, 0, b.bottom,
                new int[]{0x00000000, Theme.isDark() ? 0x40000000 : 0x14000000},
                null, Shader.TileMode.CLAMP));

        // 顶部高光（带横向明暗变化，像光扫过玻璃边缘）；峰值比旧版低一档，
        // 避免浅色主题下一条 255 白线在缩放时闪成高光带。
        int h = Theme.surfaceHighlight();
        line.setStrokeWidth(strokeW);
        line.setShader(new LinearGradient(b.left, 0, b.right, 0,
                new int[]{Design.alpha(h, 30), Design.alpha(h, 196), Design.alpha(h, 52)},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));

        stroke.setStrokeWidth(strokeW);
        stroke.setColor(Theme.surfaceBorder());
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
