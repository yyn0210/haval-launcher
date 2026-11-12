package com.janeluo.launcher.widget.media;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;

/**
 * 卡片氛围光：从封面主色出发，在封面后方铺一层很淡的径向辉光。
 * 换曲时 420ms 颜色过渡，让「这首歌」有自己的色温，同时不改变全局主题色。
 */
public final class MediaGlowView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private RadialGradient shader;
    private int animatedColor;
    private int shaderKey;
    private boolean playing;
    private ValueAnimator colorAnim;

    public MediaGlowView(Context c) {
        super(c);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setPalette(int color, boolean isPlaying) {
        int target = color != 0 ? color : Theme.accent();
        boolean had = playing;
        playing = isPlaying;
        if (target == animatedColor && had == playing) return;
        if (animatedColor == 0) {
            animatedColor = target;
            shader = null;
            invalidate();
            return;
        }
        if (colorAnim != null) colorAnim.cancel();
        colorAnim = ValueAnimator.ofArgb(animatedColor, target);
        colorAnim.setDuration(420L);
        colorAnim.addUpdateListener(a -> {
            animatedColor = (int) a.getAnimatedValue();
            shader = null;
            invalidate();
        });
        colorAnim.start();
        invalidate();
    }

    public void refreshTheme() {
        shader = null;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        shader = null;
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || animatedColor == 0) return;
        int key = (int) w * 17 + (int) h * 31 + animatedColor + (playing ? 1 : 0)
                + (Theme.isDark() ? 7 : 11);
        if (shader == null || shaderKey != key) {
            shaderKey = key;
            float cx = Math.min(h * 0.62f, w * 0.34f);
            float cy = h * 0.52f;
            float r = Math.max(w, h) * 0.72f;
            shader = new RadialGradient(cx, cy, r,
                    new int[]{animatedColor, Design.alpha(animatedColor, 150),
                            Design.alpha(animatedColor, 0)},
                    new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP);
        }
        paint.setShader(shader);
        paint.setAlpha(Theme.isDark() ? (playing ? 34 : 26) : (playing ? 20 : 14));
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
    }
}
