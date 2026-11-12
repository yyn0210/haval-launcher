package com.janeluo.launcher.widget.media;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 媒体控制键（自绘）：
 * - PRIMARY：强调色实心播放键，顶部受光 + 外圈柔光，视线自然落到播放上；
 * - GHOST：玻璃圆底上一枚线性图标，用于上一曲/下一曲；
 * - buffering 时图标换成旋转弧，disabled 时整体降透明，按压有白色柔光。
 */
public final class MediaTransportButton extends View {
    private final boolean primary;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private String icon = Icons.PLAY;
    private int accentOverride;
    private boolean enabledState = true;
    private boolean buffering;
    private boolean overlay;

    private Shader fillShader;
    private int fillShaderKey;

    public MediaTransportButton(Context c, boolean primary) {
        super(c);
        this.primary = primary;
        setClickable(true);
        setFocusable(true);
        updateDescription();
    }

    /** 媒体卡用封面主色驱动主按钮，让「这首歌」的色温从氛围光一路延续到控制键。 */
    public void setAccent(int color) {
        if (accentOverride == color) return;
        accentOverride = color;
        fillShader = null;
        invalidate();
    }

    public void setIcon(String name) {
        String n = name == null ? Icons.PLAY : name;
        if (n.equals(icon)) return;
        icon = n;
        updateDescription();
        invalidate();
    }

    public String icon() { return icon; }

    public void setEnabledState(boolean on) {
        if (enabledState == on) return;
        enabledState = on;
        setEnabled(on);
        invalidate();
    }

    public boolean enabledState() { return enabledState; }

    /** 满铺封面上的玻璃键：白 20% 圆底 + 白图标，不跟随主题。 */
    public void setOverlay(boolean on) {
        if (overlay == on) return;
        overlay = on;
        invalidate();
    }

    public void setBuffering(boolean b) {
        if (buffering == b) return;
        buffering = b;
        if (b) postInvalidateOnAnimation(); else invalidate();
    }

    private void updateDescription() {
        String d = "播放";
        if (Icons.PAUSE.equals(icon)) d = "暂停";
        else if (Icons.NEXT.equals(icon)) d = "下一曲";
        else if (Icons.PREV.equals(icon)) d = "上一曲";
        else if (Icons.REFRESH.equals(icon)) d = "重试播放";
        setContentDescription(d);
    }

    @Override public boolean performClick() {
        performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        return super.performClick();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float size = Math.min(w, h);
        float cx = w / 2f, cy = h / 2f;
        float pad = primary ? Ui.px(4) : Ui.px(8);
        float r = size / 2f - pad;
        int accent = accentOverride != 0 ? accentOverride : Theme.accent();
        int alpha = enabledState ? 255 : 84;

        if (primary) {
            // 外圈柔光：让播放键从卡片表面上「浮」起来
            arc.setStyle(Paint.Style.FILL);
            arc.setColor(Design.alpha(accent, enabledState ? 34 : 12));
            canvas.drawCircle(cx, cy, r + Ui.px(5), arc);

            int key = (int) size * 31 + accent;
            if (fillShader == null || fillShaderKey != key) {
                fillShaderKey = key;
                fillShader = new LinearGradient(cx, cy - r, cx, cy + r,
                        new int[]{
                                Design.mix(accent, 0xFFFFFFFF, 0.20f),
                                accent,
                                Design.mix(accent, 0xFF000000, 0.16f)},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
            }
            fill.setShader(fillShader);
            fill.setAlpha(alpha);
            canvas.drawCircle(cx, cy, r, fill);
            // 高光弧（只在顶部，避免像塑料按钮）
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeWidth(Math.max(1f, Ui.px(1f)));
            arc.setShader(null);
            arc.setColor(0x30FFFFFF);
            oval.set(cx - r + 1, cy - r + 1, cx + r - 1, cy + r - 1);
            canvas.drawArc(oval, 200, 140, false, arc);
        } else {
            fill.setShader(null);
            // 注意：不要对带 alpha 的 chipBg 再 setAlpha(255)，那会把玻璃底变成实心白
            int ghostColor = overlay ? 0x33FFFFFF : Theme.chipBg();
            int ghostAlpha = ghostColor >>> 24;
            fill.setColor(enabledState ? ghostColor
                    : Design.alpha(ghostColor, Math.max(8, ghostAlpha * 45 / 100)));
            canvas.drawCircle(cx, cy, r, fill);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(1f, Ui.px(1f)));
            stroke.setColor(overlay ? 0x26FFFFFF : Theme.surfaceBorder());
            canvas.drawCircle(cx, cy, r, stroke);
        }

        if (isPressed()) {
            arc.setStyle(Paint.Style.FILL);
            arc.setColor(primary || overlay ? 0x1FFFFFFF : 0x14FFFFFF);
            canvas.drawCircle(cx, cy, r, arc);
        }

        float iconSize = size * (primary ? 0.52f : 0.46f);
        int iconColor = primary ? Design.onColor(accent) : (overlay ? 0xFFFFFFFF : Theme.ink());
        iconColor = Design.alpha(iconColor, alpha);

        if (buffering) {
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeWidth(Math.max(2f, Ui.px(2.4f)));
            arc.setStrokeCap(Paint.Cap.ROUND);
            arc.setShader(null);
            arc.setColor(Design.alpha(iconColor, 60));
            float rr = iconSize * 0.5f;
            oval.set(cx - rr, cy - rr, cx + rr, cy + rr);
            canvas.drawCircle(cx, cy, rr, arc);
            arc.setColor(iconColor);
            float start = (System.currentTimeMillis() % 1100L) / 1100f * 360f;
            canvas.drawArc(oval, start, 270, false, arc);
            if (enabledState) postInvalidateOnAnimation();
        } else {
            Icons.draw(canvas, icon, cx, cy, iconSize, iconColor, 1.8f);
        }
    }
}
