package com.janeluo.launcher.util;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * 满铺内容卡的「收边」：地图 / 满铺封面 / 天空底把底板盖住之后，
 * 用这层 foreground 画一圈 1px 发丝边，保住卡片轮廓。
 *
 * 为什么不用子 View（2026-11-17）：
 * 旧实现往 WidgetCard 里加了一个满屏 BorderOverlay，它自己是一条独立绘制层，
 * 又和 SurfaceDrawable 的描边相差 0.5px；卡片缩放（点按 0.985、编辑态呼吸）时
 * 两条 1px 线互相采样，视觉上就是「边框在闪」。改成 foreground drawable 后：
 * - 不再新增 View，不参与触摸/测量，也不会抬高层级；
 * - 只画一条边，和底板共用同一套 token；
 * - 由卡片自己的 display list 绘制，缩放时与内容同步。
 */
public final class SurfaceRimDrawable extends Drawable {
    private final float radius;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float strokeW;

    public SurfaceRimDrawable(float radiusPx) {
        radius = radiusPx;
        strokeW = Math.max(1f, Ui.px(1f));
        paint.setStyle(Paint.Style.STROKE);
    }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) return;
        float inset = strokeW / 2f;
        rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
        paint.setStrokeWidth(strokeW);
        paint.setColor(Theme.surfaceBorder());
        float r = Math.max(0f, radius - inset);
        canvas.drawRoundRect(rect, r, r, paint);
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public int getAlpha() { return paint.getAlpha(); }
    @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
