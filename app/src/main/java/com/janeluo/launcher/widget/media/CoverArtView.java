package com.janeluo.launcher.widget.media;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 封面视图（2026-11-10 媒体卡重构；2026-11-18 无封面兜底重做）：
 * - 有专辑图：圆角满铺、顶部受光 + 底部压暗 + 内发丝边，像一张印刷品而不是色块；
 * - 无专辑图（应用图标兜底）：不再把 App 图标放大成封面，改画一张「唱片占位」——
 *   深色盘体 + 细纹 + 主色中心标签 + 音符，主流播放器的通用做法；音源身份交给 chip；
 * - 完全无图：同一张唱片占位，用封面签名（coverKey）散列的色相着色；
 * - 换图 300ms 交叉淡入；播放时有一层非常克制的呼吸光。
 */
public final class CoverArtView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint overlay = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        invalidate();
    }

    /** 满铺模式：铺满整张卡片（2×2 tile），不画投影/内边距/内发丝边。 */
    public void setBleed(boolean on) {
        if (bleed == on) return;
        bleed = on;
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
            drawFallback(canvas, left, top, right, bottom, 255);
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
            // 无专辑图：不把应用图标放大成封面（实车反馈「一整块蓝色蓝牙图标」），
            // 改用唱片占位；音源已由 chip 表达。
            drawFallback(canvas, left, top, right, bottom, alpha);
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

    /**
     * 唱片占位（2026-11-18）：主流播放器在没有专辑图时的通用表达。
     *
     * 深色盘体 + 细纹 + 主色中心标签 + 音符，播放时外圈呼吸；
     * 2×2 满铺档把盘面缩到右上，给左下角标题/进度让位。
     */
    private void drawFallback(Canvas canvas, float left, float top, float right, float bottom,
                              int alpha) {
        if (alpha <= 0) return;
        float w = right - left, h = bottom - top;
        float size = Math.min(w, h) * (bleed ? 0.66f : 1f);
        float cx = bleed ? left + w * 0.62f : (left + right) / 2f;
        float cy = bleed ? top + h * 0.38f : (top + bottom) / 2f;
        int color = palette != 0 ? palette : Theme.accent();
        boolean dark = Theme.isDark();

        float discR = size * 0.33f;

        // 盘体投影：让占位也有「实体」的厚度
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(dark ? Design.alpha(0x000000, a(0x66, alpha)) : Design.alpha(0x0C1626, a(0x1A, alpha)));
        canvas.drawCircle(cx, cy + Ui.px(2), discR, paint);

        // 盘体
        int disc = dark ? 0x10151E : 0xE7EDF6;
        paint.setColor(Design.alpha(disc, a(0xF2, alpha)));
        canvas.drawCircle(cx, cy, discR, paint);

        // 外圈发丝边
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1f, Ui.px(1f)));
        stroke.setColor(dark ? Design.alpha(0xFFFFFF, a(0x22, alpha))
                : Design.alpha(0x0C1626, a(0x14, alpha)));
        canvas.drawCircle(cx, cy, discR, stroke);

        // 细纹：越靠外越淡
        for (int i = 1; i <= 3; i++) {
            float rr = discR * (0.52f + i * 0.14f);
            stroke.setColor(dark ? Design.alpha(0xFFFFFF, a((int) (26 - i * 4), alpha))
                    : Design.alpha(0x0C1626, a((int) (26 - i * 4), alpha)));
            canvas.drawCircle(cx, cy, rr, stroke);
        }

        // 中心标签：用歌曲主色，像唱片贴纸
        paint.setColor(Design.alpha(color, a(dark ? 102 : 86, alpha)));
        canvas.drawCircle(cx, cy, discR * 0.46f, paint);

        // 音符
        int glyphColor = dark
                ? Design.alpha(0xFFFFFF, a(0xB8, alpha))
                : Design.alpha(0x121A28, a(0x8C, alpha));
        Icons.draw(canvas, Icons.MUSIC, cx, cy, size * 0.18f, glyphColor, 1.4f);

        // 播放呼吸：一圈很淡的主色光环
        if (playing) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Ui.px(2f));
            stroke.setColor(Design.alpha(color, a(40 + breath * 50 / 100, alpha)));
            canvas.drawCircle(cx, cy, discR * 1.22f, stroke);
        }
    }

    /** baseAlpha（0–255）按整体淡入 alpha 等比缩放。 */
    private static int a(int baseAlpha, int alpha) {
        return Math.max(0, Math.min(255, baseAlpha * alpha / 255));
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
        int key = (int) w * 131 + (Theme.isDark() ? 1 : 2) + palette + artKey.hashCode()
                + (artIsIcon ? 7 : 0);
        if (background != null && backgroundKey == key) return;
        backgroundKey = key;
        int base;
        int deep;
        if (palette != 0) {
            // 只有应用图标时把主色压得更深：避免整块高饱和蓝/绿占满封面（实车蓝蓝牙图标反馈）
            float toDeep = artIsIcon
                    ? (Theme.isDark() ? 0.72f : 0.82f)
                    : (Theme.isDark() ? 0.42f : 0.62f);
            base = Theme.isDark() ? Design.mix(palette, 0xFF0B1220, toDeep)
                    : Design.mix(palette, 0xFFFFFFFF, toDeep);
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
