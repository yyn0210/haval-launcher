package com.janeluo.launcher.widget.media;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 三格 eq 动画：播放时缓慢起伏（相位错开），暂停时保持低位并降透明。
 * 取代「旋转弧」这种与真实音频无关的装饰，让「正在播放」成为一眼可读的状态。
 */
public final class EqBars extends View {
    private static final float[] PHASE = {0f, 1.9f, 3.4f};
    private static final float[] GAIN = {0.78f, 1f, 0.62f};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean playing;
    private int tint = 0;

    public EqBars(Context c) {
        super(c);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setPlaying(boolean p) {
        if (playing == p) return;
        playing = p;
        invalidate();
    }

    public void setTint(int color) {
        if (tint == color) return;
        tint = color;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        int color = tint != 0 ? tint : Theme.accent();
        if (!playing) color = Design.alpha(Theme.inkTertiary(), 150);
        paint.setColor(color);
        float barW = Math.max(Ui.px(2.4f), w * 0.18f);
        float gap = (w - barW * 3f) / 2f;
        float t = (System.currentTimeMillis() % 2400L) / 2400f * (float) Math.PI * 2f;
        for (int i = 0; i < 3; i++) {
            float level;
            if (playing) {
                level = 0.32f + 0.68f * Math.abs((float) Math.sin(t * 1.6f + PHASE[i])) * GAIN[i];
            } else {
                level = 0.26f + i * 0.06f;
            }
            float bh = Math.max(barW, h * level);
            float left = i * (barW + gap);
            float top = (h - bh) / 2f;
            canvas.drawRoundRect(left, top, left + barW, top + bh, barW / 2f, barW / 2f, paint);
        }
        if (playing) postInvalidateOnAnimation();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (playing) postInvalidateOnAnimation();
    }
}
