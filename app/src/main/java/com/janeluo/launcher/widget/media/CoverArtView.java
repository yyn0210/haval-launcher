package com.janeluo.launcher.widget.media;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 封面视图（2026-11-10 媒体卡重构）：
 * - 有专辑图：圆角满铺、顶部受光 + 底部压暗 + 内发丝边，像一张印刷品而不是色块；
 * - 只有应用图标：玻璃圆盘 + 图标，背后带封面主色柔光；
 * - 无图：用封面签名（coverKey）散列出一对同色相渐变色，叠加唱片细纹与音符，不再出现固定蓝块；
 * - 换图 300ms 交叉淡入；播放时有一层非常克制的呼吸光。
 */
public final class CoverArtView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint overlay = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path clip = new Path();
    private final Matrix matrix = new Matrix();

    private Bitmap art;
    private boolean artIsIcon;
    private String artKey = "";
    private Bitmap prev;
    private boolean prevIsIcon;
    private float fade = 1f;
    private int palette;
    private boolean playing;
    private boolean bleed;

    private LinearGradient background;
    private int backgroundKey;
    private RadialGradient glow;
    private Shader topLight;
    private Shader bottomScrim;
    private int overlayKey;
    private int breath = 0;
    private ValueAnimator fadeAnim, breathAnim;

    public CoverArtView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    public void setArtwork(Bitmap b, boolean isIcon, String key) {
        String k = key == null ? "" : key;
        if (b == art && k.equals(artKey) && isIcon == artIsIcon) return;
        stopFade();
        prev = art;
        prevIsIcon = artIsIcon;
        art = b;
        artIsIcon = isIcon;
        artKey = k;
        background = null;
        if (prev != null && prev != art) {
            fade = 0f;
            fadeAnim = ValueAnimator.ofFloat(0f, 1f);
            fadeAnim.setDuration(300L);
            fadeAnim.setInterpolator(new LinearInterpolator());
            fadeAnim.addUpdateListener(a -> {
                fade = (float) a.getAnimatedValue();
                invalidate();
            });
            fadeAnim.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    prev = null;
                    fade = 1f;
                    invalidate();
                }
            });
            fadeAnim.start();
        } else {
            fade = 1f;
        }
        invalidate();
    }

    public void setPalette(int color) {
        if (palette == color) return;
        palette = color;
        background = null;
        glow = null;
        invalidate();
    }

    /** 满铺模式：铺满整张卡片（2×2 tile），不画投影/内边距/内发丝边。 */
    public void setBleed(boolean on) {
        if (bleed == on) return;
        bleed = on;
        glow = null;
        background = null;
        invalidate();
    }

    public void setPlaying(boolean p) {
        if (playing == p) return;
        playing = p;
        if (p && isAttachedToWindow()) startBreath(); else stopBreath();
        invalidate();
    }

    public void refreshTheme() {
        background = null;
        glow = null;
        invalidate();
    }

    private void stopFade() {
        if (fadeAnim != null) {
            fadeAnim.cancel();
            fadeAnim = null;
        }
    }

    private void startBreath() {
        stopBreath();
        breathAnim = ValueAnimator.ofFloat(0f, 1f);
        breathAnim.setDuration(2600L);
        breathAnim.setRepeatCount(ValueAnimator.INFINITE);
        breathAnim.setRepeatMode(ValueAnimator.REVERSE);
        breathAnim.setInterpolator(new LinearInterpolator());
        breathAnim.addUpdateListener(a -> {
            breath = Math.round((float) a.getAnimatedValue() * 100f);
            invalidate();
        });
        breathAnim.start();
    }

    private void stopBreath() {
        if (breathAnim != null) {
            breathAnim.cancel();
            breathAnim = null;
        }
        breath = 0;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (playing) startBreath();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        glow = null;
        background = null;
        topLight = null;
        bottomScrim = null;
        overlayKey = 0;
    }

    @Override protected void onDetachedFromWindow() {
        stopFade();
        stopBreath();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float pad = bleed ? 0f : Ui.px(3);
        float radius = bleed ? 0f : Ui.px(22);
        float left = pad, top = pad, right = w - pad, bottom = h - pad;

        if (!bleed) {
            // 投影：往下一档的圆角矩形，卡片表面因此有了「厚度」
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Theme.isDark() ? 0x3A000000 : 0x160C1626);
            rect.set(left, top + Ui.px(4), right, bottom + Ui.px(3));
            canvas.drawRoundRect(rect, radius + Ui.px(1), radius + Ui.px(1), paint);
        }

        ensureBackground(w, h);
        paint.setShader(background);
        rect.set(left, top, right, bottom);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setShader(null);

        Bitmap cur = art;
        Bitmap old = prev;
        if (old != null) {
            drawArt(canvas, old, prevIsIcon, left, top, right, bottom, radius,
                    fade >= 1f ? 0 : (int) ((1f - fade) * 255f));
        }
        if (cur != null && !cur.isRecycled()) {
            drawArt(canvas, cur, artIsIcon, left, top, right, bottom, radius,
                    fade >= 1f ? 255 : (int) (fade * 255f));
        } else if (old == null) {
            drawFallback(canvas, left, top, right, bottom);
        }

        if (!bleed) {
            // 内发丝边（玻璃卡片上的「实体封面」）
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(1f, Ui.px(1f)));
            stroke.setShader(null);
            stroke.setColor(Theme.isDark() ? 0x1FFFFFFF : 0x160C1626);
            rect.set(left + 0.5f, top + 0.5f, right - 0.5f, bottom - 0.5f);
            canvas.drawRoundRect(rect, radius, radius, stroke);
        }
    }

    private void drawArt(Canvas canvas, Bitmap b, boolean isIcon, float left, float top,
                         float right, float bottom, float radius, int alpha) {
        if (b == null || b.isRecycled() || b.getWidth() <= 0 || b.getHeight() <= 0 || alpha <= 0) return;
        float rw = right - left, rh = bottom - top;
        if (rw <= 0 || rh <= 0) return;
        if (isIcon) {
            // 满铺 tile 里把应用图标圆盘缩小并上移到右侧，给左下角标题/进度让位
            float full = Math.min(rw, rh);
            float size = full * (bleed ? 0.56f : 1f);
            float cx = bleed ? left + rw * 0.64f : (left + right) / 2f;
            float cy = bleed ? top + rh * 0.40f : (top + bottom) / 2f;
            drawIconArt(canvas, b, cx, cy, size, alpha);
            return;
        }
        int save = canvas.save();
        clip.reset();
        rect.set(left, top, right, bottom);
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
        canvas.clipPath(clip);
        float scale = Math.max(rw / b.getWidth(), rh / b.getHeight());
        matrix.reset();
        matrix.setScale(scale, scale);
        matrix.postTranslate(left + (rw - b.getWidth() * scale) / 2f,
                top + (rh - b.getHeight() * scale) / 2f);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(alpha);
        canvas.drawBitmap(b, matrix, paint);
        paint.setAlpha(255);

        if (!bleed) {
            ensureOverlays(top, rh);
            // 顶部受光
            overlay.setStyle(Paint.Style.FILL);
            overlay.setShader(topLight);
            canvas.drawRect(left, top, right, top + rh * 0.46f, overlay);
            // 底部压暗，文案/按钮更稳
            overlay.setShader(bottomScrim);
            canvas.drawRect(left, top + rh * 0.62f, right, bottom, overlay);
            overlay.setShader(null);
        }
        canvas.restoreToCount(save);
    }

    private void drawIconArt(Canvas canvas, Bitmap b, float cx, float cy, float size, int alpha) {
        int color = palette != 0 ? palette : Theme.accent();
        if (glow == null) {
            glow = new RadialGradient(cx, cy, size * 0.56f,
                    new int[]{Design.alpha(color, 90), Design.alpha(color, 24), 0x00000000},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        }
        glowPaint.setShader(glow);
        glowPaint.setAlpha(alpha);
        canvas.drawCircle(cx, cy, size * 0.56f, glowPaint);
        glowPaint.setAlpha(255);
        glowPaint.setShader(null);

        float plateR = size * 0.34f;
        int plateColor = Theme.isDark() ? 0x24FFFFFF : 0x160C1626;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Design.alpha(plateColor, ((plateColor >>> 24) * alpha) / 255));
        canvas.drawCircle(cx, cy, plateR, paint);

        float iconSize = size * 0.5f;
        float scale = Math.min(iconSize / b.getWidth(), iconSize / b.getHeight());
        matrix.reset();
        matrix.setScale(scale, scale);
        matrix.postTranslate(cx - b.getWidth() * scale / 2f, cy - b.getHeight() * scale / 2f);
        paint.setFilterBitmap(true);
        paint.setAlpha(alpha);
        canvas.drawBitmap(b, matrix, paint);
        paint.setAlpha(255);
    }

    private void drawFallback(Canvas canvas, float left, float top, float right, float bottom) {
        float size = Math.min(right - left, bottom - top);
        float cx = (left + right) / 2f, cy = (top + bottom) / 2f;
        int ringColor = Theme.isDark() ? 0x18FFFFFF : 0x0F0C1626;
        overlay.setStyle(Paint.Style.STROKE);
        overlay.setStrokeWidth(Math.max(1f, Ui.px(1f)));
        overlay.setShader(null);
        overlay.setColor(ringColor);
        for (int i = 1; i <= 3; i++) {
            float rr = size * (0.30f + i * 0.12f);
            canvas.drawCircle(cx, cy, rr, overlay);
        }
        int glyphColor = Theme.isDark() ? 0x66FFFFFF : 0x55121A28;
        Icons.draw(canvas, Icons.MUSIC, cx, cy, size * 0.3f, glyphColor, 1.4f);

        if (playing) {
            int color = palette != 0 ? palette : Theme.accent();
            overlay.setStyle(Paint.Style.STROKE);
            overlay.setStrokeWidth(Ui.px(2f));
            overlay.setColor(Design.alpha(color, 40 + breath * 50 / 100));
            canvas.drawCircle(cx, cy, size * 0.42f, overlay);
        }
    }

    private void ensureOverlays(float top, float size) {
        int key = (int) size * 53 + (top > 0 ? 1 : 0);
        if (topLight != null && overlayKey == key) return;
        overlayKey = key;
        topLight = new LinearGradient(0, top, 0, top + size * 0.46f,
                new int[]{0x1AFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP);
        bottomScrim = new LinearGradient(0, top + size * 0.62f, 0, top + size,
                new int[]{0x00000000, 0x38000000}, null, Shader.TileMode.CLAMP);
    }

    private void ensureBackground(float w, float h) {
        int key = (int) w * 131 + (Theme.isDark() ? 1 : 2) + palette + artKey.hashCode();
        if (background != null && backgroundKey == key) return;
        backgroundKey = key;
        int base;
        int deep;
        if (palette != 0) {
            base = Theme.isDark() ? Design.mix(palette, 0xFF0B1220, 0.42f)
                    : Design.mix(palette, 0xFFFFFFFF, 0.62f);
            deep = Theme.isDark() ? 0xFF0A101A : 0xFFE9EEF7;
        } else if (artKey.isEmpty() && art == null) {
            base = Theme.isDark() ? 0xFF1B2A44 : 0xFFDCE5F3;
            deep = Theme.isDark() ? 0xFF0A101A : 0xFFE9EEF7;
        } else {
            base = MediaPalette.fallback(artKey);
            deep = Theme.isDark() ? 0xFF0A101A : 0xFFE9EEF7;
        }
        background = new LinearGradient(0, 0, w, h,
                new int[]{base, Design.mix(base, deep, 0.55f), deep},
                new float[]{0f, 0.58f, 1f}, Shader.TileMode.CLAMP);
    }
}
