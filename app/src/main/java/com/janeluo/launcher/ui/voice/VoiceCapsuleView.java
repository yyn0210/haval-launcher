package com.janeluo.launcher.ui.voice;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 顶部聆听胶囊（设计基线 §6.1）：声核 28 + 5 字内状态标签 + 可选倒计时。
 *
 * 高度 44→52，视觉从「5 根柱子」换成声核：形状即状态，跨应用常驻时也能
 * 2 秒内读出「在听 / 在想 / 在说 / 出错」。底部 2px 进度线表示连续对话剩余时间。
 */
public final class VoiceCapsuleView extends FrameLayout {
    private final VoiceCoreView core;
    private final TextView label;
    private final TextView suffix;
    private final ProgressLine progress;

    public VoiceCapsuleView(Context c) {
        super(c);
        setClickable(true);
        Design.press(this, 0.97f);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF50B0F14); // 96%：背后是任意应用，必须近乎不透明
        bg.setCornerRadius(Ui.px(VoiceTokens.CAPSULE_RADIUS));
        bg.setStroke(Math.max(1, Ui.px(1)), 0x26FFFFFF);
        setBackground(bg);
        setElevation(Ui.px(12));
        setMinimumWidth(Ui.px(VoiceTokens.CAPSULE_MIN_W));

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.px(16), 0, Ui.px(20), 0);
        addView(row, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        core = new VoiceCoreView(c, VoiceTokens.CORE_CAPSULE);
        row.addView(core, new LinearLayout.LayoutParams(
                Ui.px(VoiceTokens.CORE_CAPSULE), Ui.px(VoiceTokens.CORE_CAPSULE)));

        label = new TextView(c);
        Design.type(label, VoiceTokens.T_LABEL, Theme.voiceTextPrimary(), Design.medium(), 0.02f);
        label.setText("你可以继续说话");
        label.setSingleLine(true);
        label.setMaxWidth(Ui.px(300));
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.px(12);
        row.addView(label, lp);

        suffix = new TextView(c);
        Design.body(suffix, VoiceTokens.T_META, Theme.voiceTextSecondary());
        suffix.setSingleLine(true);
        suffix.setVisibility(GONE);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.leftMargin = Ui.px(8);
        row.addView(suffix, sp);

        progress = new ProgressLine(c);
        LayoutParams plp = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(2),
                Gravity.BOTTOM);
        addView(progress, plp);

        setAccessibilityPaneTitle("语音助手状态");
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int maxW = Ui.px(VoiceTokens.CAPSULE_MAX_W);
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int mode = MeasureSpec.getMode(widthMeasureSpec);
        if (mode == MeasureSpec.UNSPECIFIED || w > maxW) {
            widthMeasureSpec = MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST);
        }
        super.onMeasure(widthMeasureSpec,
                MeasureSpec.makeMeasureSpec(Ui.px(VoiceTokens.CAPSULE_H), MeasureSpec.EXACTLY));
    }

    public void setState(int stage, String text) {
        core.setStage(stage);
        core.announceStage();
        if (text != null && !text.equals(label.getText().toString())) label.setText(text);
        setContentDescription(text);
    }

    public void setLevel(float level) { core.setLevel(level); }

    public void setMotionTier(int tier) { core.setMotionTier(tier); }

    /**
     * 连续对话倒计时：suffix 显示「· 3s 后退出」，底部进度线从右往左收缩。
     * @param remainingMs 剩余毫秒；<=0 或 total<=0 时隐藏。
     */
    public void setCountdown(long remainingMs, long totalMs) {
        boolean on = remainingMs > 0 && totalMs > 0;
        suffix.setVisibility(on ? VISIBLE : GONE);
        if (on) {
            long sec = Math.max(1L, (remainingMs + 999L) / 1000L);
            suffix.setText("· " + sec + "s 后退出");
        }
        progress.setFraction(on ? Math.max(0f, Math.min(1f, remainingMs / (float) totalMs)) : 0f);
    }

    /** 胶囊文案（与状态机一一对应；IDLE 保留期为可点重开）。 */
    public static String textFor(VoiceState s) {
        switch (s.stage) {
            case VoiceState.WAKING:
                return "在呢";
            case VoiceState.LISTENING:
                return "我在听";
            case VoiceState.THINKING:
                return "正在理解";
            case VoiceState.SPEAKING:
                return "正在回答";
            case VoiceState.ERROR:
                return "没听清";
            default:
                return s.capsuleHold ? "点此继续" : "语音助手";
        }
    }

    private static final class ProgressLine extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float fraction;

        ProgressLine(Context c) {
            super(c);
            paint.setColor(Design.alpha(Theme.accent(), 0x99));
        }

        void setFraction(float f) {
            f = Math.max(0f, Math.min(1f, f));
            if (Math.abs(f - fraction) < 0.001f) return;
            fraction = f;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            if (fraction <= 0f) return;
            float w = getWidth() * fraction;
            c.drawRect(getWidth() - w, 0, getWidth(), getHeight(), paint);
        }
    }
}
