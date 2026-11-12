package com.janeluo.launcher.widget.media;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;

/**
 * 应用图标（音源 chip / 音源面板 / 空态快捷入口通用）：
 * - 有图标：圆角裁切、居中裁剪；
 * - 无图标：玻璃底盘 + 音符，占位不空洞。
 */
public final class AppIconView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint plate = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF dst = new RectF();
    private final Matrix matrix = new Matrix();
    private Bitmap bitmap;
    private boolean overlay;

    public AppIconView(Context c) { super(c); }

    public void setOverlay(boolean on) {
        if (overlay == on) return;
        overlay = on;
        invalidate();
    }

    public void setBitmap(Bitmap b) {
        if (bitmap == b) return;
        bitmap = b;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = Math.min(w, h) * 0.24f;
        Bitmap b = bitmap;
        if (b != null && !b.isRecycled() && b.getWidth() > 0 && b.getHeight() > 0) {
            float scale = Math.max(w / b.getWidth(), h / b.getHeight());
            matrix.reset();
            matrix.setScale(scale, scale);
            matrix.postTranslate((w - b.getWidth() * scale) / 2f,
                    (h - b.getHeight() * scale) / 2f);
            clip.reset();
            clip.addRoundRect(new RectF(0, 0, w, h), r, r, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            canvas.drawBitmap(b, matrix, paint);
            canvas.restore();
            return;
        }
        plate.setColor(overlay ? 0x33FFFFFF : Theme.chipBg());
        canvas.drawRoundRect(0, 0, w, h, r, r, plate);
        Icons.draw(canvas, Icons.MUSIC, w / 2f, h / 2f, Math.min(w, h) * 0.58f,
                overlay ? 0xCCFFFFFF : Design.alpha(Theme.inkTertiary(), 210), 1.8f);
    }
}
