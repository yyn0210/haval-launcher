package com.janeluo.launcher.widget.media;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.LinearInterpolator;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.Locale;

/**
 * 媒体进度条（自绘）：
 * - 6px 轨 + 已缓冲段 + 主色渐变；
 * - 1s 进度事件之间用 980ms 线性动画内插，播放中的进度是连续走的，不是一格一格跳；
 * - 拖动时拇指放大、上方浮出目标时间气泡，松手后保持目标位置直到会话确认（不闪回）；
 * - 不可 seek 的音源整体降透明且不响应手势。
 */
public final class MediaSeekView extends View {
    public interface Listener {
        void onScrubStart();
        void onScrub(float fraction);
        void onScrubEnd(float fraction);
    }

    private static final long COMMIT_HOLD_MS = 1500L;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint buffer = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF bubbleRect = new RectF();
    private final Path pointer = new Path();

    private Listener listener;
    private float fraction;
    private float bufferedFraction;
    private float scrubFraction;
    private long durationMs;
    private boolean seekable = true;
    private boolean playing;
    private boolean overlay;
    private boolean scrubbing;
    private int tint;
    private long commitAt;
    private float commitFraction = -1f;
    private boolean initialized;

    private ValueAnimator anim;
    private Shader fillShader;
    private int fillShaderKey;

    public MediaSeekView(Context c) {
        super(c);
        bubbleText.setTypeface(Design.medium());
        bubbleText.setTextAlign(Paint.Align.CENTER);
        setContentDescription("播放进度");
    }

    public void setListener(Listener l) { listener = l; }

    public void setTint(int color) {
        if (tint == color) return;
        tint = color;
        fillShader = null;
        invalidate();
    }

    /** 满铺封面上的白色轨道/缓冲段/气泡：不随主题变深变浅。 */
    public void setOverlay(boolean on) {
        if (overlay == on) return;
        overlay = on;
        fillShader = null;
        invalidate();
    }

    public void setSeekable(boolean on) {
        if (seekable == on) return;
        seekable = on;
        if (!on) {
            scrubbing = false;
            commitFraction = -1f;
        }
        invalidate();
    }

    /** 每次媒体事件调用；position/buffered 单位 ms。 */
    public void setData(long position, long duration, long buffered, boolean isPlaying) {
        durationMs = Math.max(0L, duration);
        playing = isPlaying;
        float target = durationMs > 0 ? clamp(position / (float) durationMs) : 0f;
        bufferedFraction = durationMs > 0 ? clamp(buffered / (float) durationMs) : 0f;
        if (scrubbing) {
            invalidate();
            return;
        }
        if (!initialized) {
            // 首次绑定直接落到真实进度，避免卡片入场时从 0 扫到当前进度
            initialized = true;
            fraction = target;
            invalidate();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (commitFraction >= 0f) {
            if (now - commitAt < COMMIT_HOLD_MS && Math.abs(target - commitFraction) < 0.06f) {
                target = commitFraction;
            } else {
                commitFraction = -1f;
            }
        }
        animateTo(target, isPlaying);
        setContentDescription(durationMs > 0
                ? String.format(Locale.US, "播放进度 %d%%", Math.round(target * 100))
                : "播放进度");
    }

    private void animateTo(float target, boolean isPlaying) {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        float start = fraction;
        float delta = Math.abs(target - start);
        if (!isPlaying || durationMs <= 0 || delta <= 0.0005f || delta > 0.12f) {
            fraction = target;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(start, target);
        anim.setDuration(980L);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> {
            fraction = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
        invalidate();
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float pad = Ui.px(7);
        float trackY = h - Ui.px(16);
        float barH = Ui.px(6);
        float radius = barH / 2f;
        float left = pad, right = w - pad;
        boolean active = seekable && durationMs > 0;
        int alpha = active ? 255 : 105;

        track.setColor(overlay ? (active ? 0x33FFFFFF : 0x1FFFFFFF)
                : (active ? Theme.chipBgStrong() : Design.alpha(Theme.chipBgStrong(), 90)));
        rect.set(left, trackY - radius, right, trackY + radius);
        canvas.drawRoundRect(rect, radius, radius, track);

        float bf = Math.max(fraction, bufferedFraction);
        if (bf > 0f) {
            buffer.setColor(overlay ? 0x66FFFFFF : Design.alpha(Theme.ink(), active ? 84 : 30));
            rect.set(left, trackY - radius, left + (right - left) * bf, trackY + radius);
            canvas.drawRoundRect(rect, radius, radius, buffer);
        }

        float shown = scrubbing ? scrubFraction : fraction;
        int color = tint != 0 ? tint : Theme.accent();
        int key = (int) w * 37 + color + (overlay ? 7 : 0);
        if (fillShader == null || fillShaderKey != key) {
            fillShaderKey = key;
            fillShader = new LinearGradient(left, 0, right, 0,
                    new int[]{Design.mix(color, 0xFFFFFFFF, 0.16f), color,
                            overlay ? Design.mix(color, 0xFFFFFFFF, 0.28f)
                                    : Design.mix(color, Theme.accent(), 0.35f)},
                    new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP);
        }
        if (shown > 0f) {
            fill.setShader(fillShader);
            fill.setAlpha(alpha);
            float fx = left + (right - left) * shown;
            rect.set(left, trackY - radius, Math.max(left + barH, fx), trackY + radius);
            canvas.drawRoundRect(rect, radius, radius, fill);
        }

        if (active) {
            float tx = left + (right - left) * shown;
            float tr = scrubbing ? Ui.px(8.5f) : Ui.px(5.5f);
            thumb.setStyle(Paint.Style.FILL);
            thumb.setShader(null);
            thumb.setColor(Design.alpha(color, scrubbing ? 60 : 38));
            canvas.drawCircle(tx, trackY, tr + Ui.px(5), thumb);
            thumb.setColor(0xFFFFFFFF);
            canvas.drawCircle(tx, trackY, tr, thumb);
            thumb.setStyle(Paint.Style.STROKE);
            thumb.setStrokeWidth(Math.max(1f, Ui.px(1.2f)));
            thumb.setColor(Design.alpha(color, 210));
            canvas.drawCircle(tx, trackY, tr + Ui.px(1.6f), thumb);
        }

        if (scrubbing && durationMs > 0) drawBubble(canvas, w, trackY, left, right);
    }

    private void drawBubble(Canvas canvas, float w, float trackY, float left, float right) {
        long ms = (long) (scrubFraction * durationMs);
        String text = fmt(ms);
        bubbleText.setTextSize(14f * Ui.scale);
        float tw = bubbleText.measureText(text);
        float bw = Math.max(Ui.px(58), tw + Ui.px(26));
        float bh = Ui.px(28);
        float tx = left + (right - left) * scrubFraction;
        float bx = Math.max(0, Math.min(w - bw, tx - bw / 2f));
        float bottom = trackY - Ui.px(12);
        float top = bottom - bh;
        bubbleRect.set(bx, top, bx + bw, bottom);

        bubble.setShader(null);
        bubble.setStyle(Paint.Style.FILL);
        boolean darkBubble = overlay || Theme.isDark();
        bubble.setColor(darkBubble ? 0xF2101722 : 0xF7FFFFFF);
        canvas.drawRoundRect(bubbleRect, Ui.px(10), Ui.px(10), bubble);
        bubbleBorder.setStyle(Paint.Style.STROKE);
        bubbleBorder.setStrokeWidth(Math.max(1f, Ui.px(1f)));
        bubbleBorder.setColor(overlay ? 0x33FFFFFF : Theme.surfaceBorder());
        canvas.drawRoundRect(bubbleRect, Ui.px(10), Ui.px(10), bubbleBorder);

        pointer.reset();
        float px = Math.max(bx + Ui.px(10), Math.min(bx + bw - Ui.px(10), tx));
        pointer.moveTo(px - Ui.px(5), bottom - Ui.px(1));
        pointer.lineTo(px + Ui.px(5), bottom - Ui.px(1));
        pointer.lineTo(px, bottom + Ui.px(5));
        pointer.close();
        bubble.setColor(darkBubble ? 0xF2101722 : 0xF7FFFFFF);
        canvas.drawPath(pointer, bubble);

        bubbleText.setColor(overlay ? 0xFFF3F6FB : Theme.ink());
        Paint.FontMetrics fm = bubbleText.getFontMetrics();
        float baseline = top + bh / 2f - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, bx + bw / 2f, baseline, bubbleText);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!seekable || durationMs <= 0) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                if (anim != null) {
                    anim.cancel();
                    anim = null;
                }
                scrubbing = true;
                commitFraction = -1f;
                scrubFraction = fracAt(e.getX());
                performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                if (listener != null) listener.onScrubStart();
                if (listener != null) listener.onScrub(scrubFraction);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!scrubbing) return false;
                scrubFraction = fracAt(e.getX());
                if (listener != null) listener.onScrub(scrubFraction);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!scrubbing) return false;
                scrubFraction = fracAt(e.getX());
                scrubbing = false;
                commitFraction = scrubFraction;
                commitAt = SystemClock.elapsedRealtime();
                fraction = scrubFraction;
                if (listener != null) listener.onScrubEnd(scrubFraction);
                performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                invalidate();
                performClick();
                return true;
            }
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    private float fracAt(float x) {
        float pad = Ui.px(7);
        float w = Math.max(1f, getWidth() - pad * 2);
        return clamp((x - pad) / w);
    }

    private static String fmt(long ms) {
        long sec = Math.max(0L, ms) / 1000;
        return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60);
    }
}
