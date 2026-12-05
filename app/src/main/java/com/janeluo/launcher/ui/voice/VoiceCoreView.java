package com.janeluo.launcher.ui.voice;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 声核（Voice Core）：五态唯一渲染者（设计基线 §4 / §7 / §8）。
 *
 * 性能约束（§10.2）：径向渐变只在尺寸/主题/状态变化时烘焙一次位图，
 * 运行时只做 translate / scale / alpha / rotate；外环与轨道点用 1–2px 描边和
 * 小圆点，避免每帧 new RadialGradient，也避免 BlurMaskFilter / RenderEffect。
 *
 * 五态形状语言：
 *   WAKING    缩小核放大一次（白过曝 80ms）
 *   LISTENING 核按音量呼吸，三弧外环向外扩张并 8s 转一圈
 *   THINKING  核收缩去饱和，两颗光点 2.4s 一圈
 *   SPEAKING  四弧随合成包络伸缩
 *   ERROR     塌成一条 44×2 横线 + 断环（3 段、缺口 66°）
 */
@SuppressLint("ViewConstructor")
public final class VoiceCoreView extends View {

    private static final int T0 = 0, T1 = 1, T2 = 2;

    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    private int sizeDesign;
    private int stage = VoiceState.IDLE;
    private int motionTier = T0;
    private boolean darkSurface;
    private float level;
    private float amp;
    private long stageStart = SystemClock.elapsedRealtime();

    private Bitmap orb;
    private int orbKey = Integer.MIN_VALUE;

    public VoiceCoreView(Context c, int sizeDesign) {
        super(c);
        this.sizeDesign = sizeDesign;
        setLayerType(LAYER_TYPE_HARDWARE, null);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        dotPaint.setStyle(Paint.Style.FILL);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    // ---------------- 对外 API（§8） ----------------

    public void setStage(int s) {
        if (stage == s) return;
        stage = s;
        stageStart = SystemClock.elapsedRealtime();
        amp = 0f;
        invalidate();
    }

    public void setLevel(float v) {
        level = Math.max(0f, Math.min(1f, v));
        if (animating()) invalidate();
    }

    public void setSize(int designPx) {
        if (sizeDesign == designPx) return;
        if (orb != null && !orb.isRecycled()) orb.recycle();
        sizeDesign = designPx;
        orb = null;
        orbKey = Integer.MIN_VALUE;
        requestLayout();
        invalidate();
    }

    /** 0=T0 完整 / 1=T1 精简 / 2=T2 静态（§10.1）。 */
    public void setMotionTier(int tier) {
        if (motionTier == tier) return;
        motionTier = tier;
        invalidate();
    }

    /** 固定深色表面（全屏 scrim / 胶囊）上使用固定亮色，不随主题翻转。 */
    public void setOnDarkSurface(boolean on) {
        if (darkSurface == on) return;
        darkSurface = on;
        if (orb != null && !orb.isRecycled()) orb.recycle();
        orb = null;
        orbKey = Integer.MIN_VALUE;
        invalidate();
    }

    public int stage() { return stage; }

    // ---------------- 尺寸与绘制 ----------------

    private int px() { return Ui.px(sizeDesign); }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int s = px();
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec));
    }

    private boolean animating() {
        if (motionTier >= T2) return false;
        return stage == VoiceState.WAKING || stage == VoiceState.LISTENING
                || stage == VoiceState.THINKING || stage == VoiceState.SPEAKING;
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        final float now = SystemClock.elapsedRealtime();
        final float t = (now - stageStart) / 1000f;
        final float w = getWidth();
        final float h = getHeight();
        final float cx = w / 2f;
        final float cy = h / 2f;
        final float base = Math.min(w, h);
        if (base <= 0f) return;

        // 音量包络（与现有 VoiceWaveView 同一滤波系数）
        float target = stage == VoiceState.LISTENING ? level : 0f;
        amp = amp * 0.78f + target * 0.22f;

        float scale = 1f;
        float alpha = 1f;
        float ringScale = 1f;

        switch (stage) {
            case VoiceState.WAKING: {
                float f = smooth(Math.min(1f, t / 0.18f));
                scale = 0.62f + 0.38f * f;
                alpha = f;
                ringScale = 1.24f - 0.24f * f;
                break;
            }
            case VoiceState.LISTENING:
                scale = 1f + 0.05f * amp;
                break;
            case VoiceState.THINKING:
                scale = 0.88f;
                alpha = 0.6f;
                break;
            case VoiceState.SPEAKING:
                scale = 1f;
                break;
            case VoiceState.ERROR:
                scale = 0f; // 不画核
                break;
            default:
                scale = 1f;
                break;
        }

        // ---- 核（预烘焙位图 + transform-only） ----
        if (stage != VoiceState.ERROR && scale > 0f) {
            Bitmap b = orbBitmap();
            if (b != null && !b.isRecycled()) {
                int save = c.save();
                c.translate(cx, cy);
                c.scale(scale, scale);
                orbPaint.setAlpha((int) (255 * clamp(alpha)));
                c.drawBitmap(b, -b.getWidth() / 2f, -b.getHeight() / 2f, orbPaint);
                c.restoreToCount(save);
            }
            // WAKING 前 80ms 核中心过曝（§7.1）
            if (stage == VoiceState.WAKING && t < 0.08f) {
                float f = 1f - t / 0.08f;
                Paint p = dotPaint;
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.argb((int) (150 * f), 255, 255, 255));
                c.drawCircle(cx, cy, base * 0.16f, p);
            }
        }

        // ---- 外环 ----
        drawRing(c, cx, cy, base, t, ringScale);

        // ---- 思考：两颗轨道光点 ----
        if (stage == VoiceState.THINKING && motionTier < T1) {
            drawOrbitDots(c, cx, cy, base, t);
        }

        // ---- 出错：44×2 横线 ----
        if (stage == VoiceState.ERROR) {
            float lw = Math.min(Ui.px(44f), base * 0.8f);
            float lh = Math.max(Ui.px(2f), 2f);
            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setStrokeWidth(lh);
            linePaint.setColor(Theme.voiceError());
            c.drawLine(cx - lw / 2f, cy, cx + lw / 2f, cy, linePaint);
        }

        if (animating()) postInvalidateOnAnimation();
    }

    private void drawRing(Canvas c, float cx, float cy, float base, float t, float ringScale) {
        if (stage == VoiceState.WAKING && motionTier >= T1) return;
        if (motionTier >= T1) {
            // T1：单环，静止，仅 alpha 随状态
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(Math.max(1f, Ui.px(1.5f)));
            ringPaint.setColor(ringColor(0x66));
            float r = base * 0.43f * ringScale;
            oval.set(cx - r, cy - r, cx + r, cy + r);
            c.drawArc(oval, 0, 360, false, ringPaint);
            return;
        }

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(Math.max(1f, Ui.px(1.5f)));
        float r = base * 0.43f * ringScale;

        switch (stage) {
            case VoiceState.LISTENING: {
                r += amp * Ui.px(6f);
                ringPaint.setColor(ringTint());
                drawSegments(c, cx, cy, r, 3, 28f, t * 360f / 8f);
                break;
            }
            case VoiceState.THINKING: {
                ringPaint.setColor(ringColor(0x2E));
                drawSegments(c, cx, cy, r, 3, 28f, 0f);
                break;
            }
            case VoiceState.SPEAKING: {
                float env = motionTier >= T1 ? 1f
                        : 0.4f + 0.6f * (float) Math.abs(Math.sin(t * 4.4f));
                ringPaint.setColor(darkSurface
                        ? Theme.voiceOnDarkSpeakRing() : Theme.voiceSpeakRing());
                drawSegments(c, cx, cy, r, 4, 18f, 0f, 62f * env);
                break;
            }
            case VoiceState.ERROR: {
                ringPaint.setColor(Theme.voiceError());
                drawSegments(c, cx, cy, r, 3, 66f, 0f);
                break;
            }
            default: { // IDLE / WAKING 收尾
                ringPaint.setColor(ringTint());
                drawSegments(c, cx, cy, r, 3, 28f, 0f);
                break;
            }
        }

        // 全屏主视觉的外轨（§4 构成 4）
        if (sizeDesign >= 96 && stage != VoiceState.ERROR) {
            float tr = base * 0.58f;
            ringPaint.setStrokeWidth(Math.max(1f, Ui.px(1f)));
            ringPaint.setColor(Theme.voiceTrack());
            oval.set(cx - tr, cy - tr, cx + tr, cy + tr);
            c.drawArc(oval, 0, 360, false, ringPaint);
        }
    }

    /** 画 N 段等距弧；gapDeg 为段间缺口；sweepOverride>0 时用固定弧长。 */
    private void drawSegments(Canvas c, float cx, float cy, float r,
                              int count, float gapDeg, float rotateDeg) {
        drawSegments(c, cx, cy, r, count, gapDeg, rotateDeg,
                (360f - gapDeg * count) / count);
    }

    private void drawSegments(Canvas c, float cx, float cy, float r,
                              int count, float gapDeg, float rotateDeg, float sweepDeg) {
        oval.set(cx - r, cy - r, cx + r, cy + r);
        float step = 360f / count;
        for (int i = 0; i < count; i++) {
            c.drawArc(oval, rotateDeg + i * step - sweepDeg / 2f, sweepDeg, false, ringPaint);
        }
    }

    private void drawOrbitDots(Canvas c, float cx, float cy, float base, float t) {
        float r = base * 0.42f;
        float a = (t / 2.4f) * 360f;
        float d = Math.max(Ui.px(6f), 4f);
        dotPaint.setColor(darkSurface
                ? Design.alpha(Theme.voiceOnDarkAccent(), 0x99) : Theme.voiceThinkAccent());
        for (int i = 0; i < 2; i++) {
            double rad = Math.toRadians(a + i * 180f);
            c.drawCircle(cx + (float) Math.cos(rad) * r,
                    cy + (float) Math.sin(rad) * r, d / 2f, dotPaint);
        }
    }

    private int ringTint() {
        return darkSurface
                ? Design.alpha(Theme.voiceOnDarkAccent(), 0x52)
                : Theme.voiceRing();
    }

    private int ringColor(int alpha) {
        switch (stage) {
            case VoiceState.SPEAKING:
                return darkSurface ? Theme.voiceOnDarkSpeakRing() : Theme.voiceSpeakRing();
            case VoiceState.ERROR: return Theme.voiceError();
            default: return Design.alpha(
                    darkSurface ? Theme.voiceOnDarkAccent() : Theme.voiceListen(), alpha);
        }
    }

    // ---------------- 位图烘焙 ----------------

    private Bitmap orbBitmap() {
        int key = (sizeDesign << 8) | (stage == VoiceState.THINKING ? 2
                : stage == VoiceState.SPEAKING ? 3 : 1) | (Theme.isDark() ? 0x80 : 0)
                | (darkSurface ? 0x40 : 0);
        if (orb != null && !orb.isRecycled() && key == orbKey) return orb;
        if (orb != null && !orb.isRecycled()) orb.recycle(); // 换 key 时显式回收旧图

        int s = Math.max(2, px());
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float cx = s / 2f;
        float cy = s / 2f;

        // 晕：只在 ≥48 时出现
        if (sizeDesign >= 48) {
            float hr = s * 0.5f;
            RadialGradient halo = new RadialGradient(cx, cy, Math.max(1f, hr),
                    Design.alpha(darkSurface ? Theme.voiceOnDarkAccent() : Theme.voiceCoreAccent(), 0x30),
                    0x00000000, Shader.TileMode.CLAMP);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(halo);
            c.drawCircle(cx, cy, hr, p);
        }

        // 核：白 92% → accent 42% → 透明
        float cr = s * 0.26f;
        int center = Theme.voiceCoreCenter();
        int edge = stage == VoiceState.THINKING
                ? Design.alpha(Theme.voiceThinkCore(), 0x99)
                : Design.alpha(darkSurface ? Theme.voiceOnDarkAccent() : Theme.voiceCoreAccent(), 0x6B);
        int[] colors = {center, edge, edge & 0x00FFFFFF};
        float[] stops = {0f, 0.58f, 1f};
        RadialGradient core = new RadialGradient(cx, cy, Math.max(1f, cr),
                colors, stops, Shader.TileMode.CLAMP);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(core);
        c.drawCircle(cx, cy, cr, p);

        orb = b;
        orbKey = key;
        return b;
    }

    @Override protected void onDetachedFromWindow() {
        if (orb != null && !orb.isRecycled()) orb.recycle();
        orb = null;
        orbKey = Integer.MIN_VALUE;
        super.onDetachedFromWindow();
    }

    private static float smooth(float f) {
        return f * f * (3f - 2f * f);
    }

    private static float clamp(float f) {
        return Math.max(0f, Math.min(1f, f));
    }

    // ---------------- 无障碍（§11.1） ----------------

    @Override public CharSequence getAccessibilityClassName() {
        return VoiceCoreView.class.getName();
    }

    public void announceStage() {
        String status;
        switch (stage) {
            case VoiceState.WAKING: status = "在呢"; break;
            case VoiceState.LISTENING: status = "正在聆听"; break;
            case VoiceState.THINKING: status = "正在理解"; break;
            case VoiceState.SPEAKING: status = "正在回答"; break;
            case VoiceState.ERROR: status = "出错了"; break;
            default: status = "语音助手待命"; break;
        }
        String levelWord = amp > 0.66f ? "音量高" : amp > 0.33f ? "音量中等" : "音量低";
        setContentDescription(stage == VoiceState.LISTENING
                ? status + "，" + levelWord : status);
    }
}
