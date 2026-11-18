package com.janeluo.launcher.ui.voice;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 聆听胶囊里的 5 根动态条（Spec §9 / A14）。
 *
 *  - 待机：静止的柔和柱形，不逐帧重绘；
 *  - 聆听：随实时振幅起伏（每根条相位错开，看起来像语音波形）；
 *  - 理解：收成矮条 + 单根亮柱从左向右巡游；
 *  - 播报：合成包络，节奏比聆听更慢更稳。
 *
 * 纯 Canvas 自绘：车机 GPU 弱，5 根圆头柱 + 一次 invalidate 足够便宜。
 */
@SuppressLint("ViewConstructor")
public final class VoiceWaveView extends View {
    private static final int BARS = 5;

    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int stage = VoiceState.IDLE;
    private float level;
    private float amp;
    private long startMs = SystemClock.elapsedRealtime();

    public VoiceWaveView(Context c) {
        super(c);
        bar.setStyle(Paint.Style.FILL);
        bar.setStrokeCap(Paint.Cap.ROUND);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    public void setStage(int s) {
        if (stage != s) {
            stage = s;
            startMs = SystemClock.elapsedRealtime();
        }
        invalidate();
    }

    public void setLevel(float v) {
        level = Math.max(0f, Math.min(1f, v));
        if (animating()) invalidate();
    }

    private boolean animating() {
        return stage == VoiceState.LISTENING || stage == VoiceState.THINKING
                || stage == VoiceState.SPEAKING;
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(resolveSize(Ui.px(34), widthMeasureSpec),
                resolveSize(Ui.px(22), heightMeasureSpec));
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        long now = SystemClock.elapsedRealtime();
        float t = (now - startMs) / 1000f;
        float target = stage == VoiceState.LISTENING ? level : 0f;
        amp = amp * 0.78f + target * 0.22f;

        float w = getWidth();
        float h = getHeight();
        float cy = h / 2f;
        float barW = Ui.px(4f);
        float gap = (w - barW * BARS) / (BARS - 1);
        int accent = Theme.accent();

        for (int i = 0; i < BARS; i++) {
            float bh;
            switch (stage) {
                case VoiceState.LISTENING:
                    bh = h * (0.22f + 0.62f * amp * wave(i, t, 4.2f, 1.15f))
                            + h * 0.06f * (float) Math.sin(t * 2.0f + i * 1.3f);
                    break;
                case VoiceState.THINKING: {
                    float travel = (t * 1.15f) % 1f;
                    float d = Math.abs(i / (float) (BARS - 1) - travel);
                    float lit = Math.max(0f, 1f - d * 4.2f);
                    bh = h * (0.16f + 0.52f * lit);
                    break;
                }
                case VoiceState.SPEAKING:
                    bh = h * (0.26f + 0.46f * (float) Math.abs(Math.sin(t * 4.4f + i * 0.85f)));
                    break;
                case VoiceState.ERROR:
                    bh = h * 0.22f;
                    break;
                default: // IDLE / WAKING：静止造型，不重绘
                    bh = h * (0.20f + 0.16f * (float) Math.abs(Math.sin(i * 0.9f + 0.4f)));
                    break;
            }
            bh = Math.max(barW, Math.min(h, bh));
            float x = i * (barW + gap) + barW / 2f;
            int alpha = stage == VoiceState.THINKING ? 0xCC : 0xE6;
            bar.setColor(Design.alpha(accent, alpha));
            c.drawRoundRect(x - barW / 2f, cy - bh / 2f, x + barW / 2f, cy + bh / 2f,
                    barW / 2f, barW / 2f, bar);
        }

        if (animating()) postInvalidateOnAnimation();
    }

    private static float wave(int i, float t, float speed, float phase) {
        float v = (float) Math.sin(t * speed + i * phase) * 0.5f + 0.5f;
        float v2 = (float) Math.sin(t * (speed * 1.7f) - i * 0.7f) * 0.5f + 0.5f;
        return (v * 0.65f + v2 * 0.35f);
    }
}
