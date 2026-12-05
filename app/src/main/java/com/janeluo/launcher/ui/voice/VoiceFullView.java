package com.janeluo.launcher.ui.voice;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.List;

/**
 * 全屏沉浸形态（设计基线 §6.3）。
 *
 * 屏幕上同时只有 4 个信息块：状态标签、声核、主字幕、动作芯片（+ 底部提示）。
 * 全屏不是「信息更多」，是「注意力更集中」；12s 无操作自动回落卡片，不锁死界面。
 */
public final class VoiceFullView extends FrameLayout {
    public interface Listener {
        void onCollapse();
    }

    /** 动作芯片数据。 */
    public static final class Chip {
        public final String label;
        public final Runnable action;

        public Chip(String label, Runnable action) {
            this.label = label;
            this.action = action;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final TextView status;
    private final VoiceCoreView core;
    private final TextView caption;
    private final LinearLayout chips;
    private final TextView hint;
    private final VoiceIconButton close;
    private final GlowView glow;

    private Listener listener;
    private boolean caretOn = true;

    private final Runnable idle = () -> {
        if (listener != null) listener.onCollapse();
    };

    private final Runnable caretTick = new Runnable() {
        @Override public void run() {
            caretOn = !caretOn;
            applyCaption();
            if (caretRunning) main.postDelayed(this, 500L);
        }
    };
    private boolean caretRunning;

    public VoiceFullView(Context c) {
        super(c);
        setClickable(true);
        setOnClickListener(v -> { /* 吃掉点击，避免穿透到桌面 */ });

        GradientDrawable scrim = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Theme.voiceFullScrimTop(), Theme.voiceFullScrimBottom()});
        setBackground(scrim);

        glow = new GlowView(c);
        addView(glow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        status = new TextView(c);
        Design.type(status, VoiceTokens.T_LABEL, Theme.voiceOnDarkSecondary(), Design.medium(), 0.12f);
        status.setGravity(Gravity.CENTER);
        status.setText("正在聆听");
        LayoutParams slp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        slp.topMargin = Ui.px(VoiceTokens.FULL_STATUS_TOP);
        addView(status, slp);

        core = new VoiceCoreView(c, VoiceTokens.CORE_FULL);
        core.setOnDarkSurface(true);
        LayoutParams clp = new LayoutParams(Ui.px(VoiceTokens.CORE_FULL),
                Ui.px(VoiceTokens.CORE_FULL), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        clp.topMargin = Ui.px(VoiceTokens.CORE_FULL_TOP);
        addView(core, clp);

        caption = new TextView(c);
        Design.type(caption, VoiceTokens.T_DISPLAY, Theme.voiceOnDarkPrimary(), Design.medium(), 0f);
        caption.setGravity(Gravity.CENTER);
        caption.setMaxLines(2);
        caption.setLineSpacing(0f, 1.35f);
        LayoutParams tlp = new LayoutParams(Ui.px(VoiceTokens.FULL_CAPTION_MAX_W),
                LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tlp.topMargin = Ui.px(VoiceTokens.FULL_CAPTION_TOP);
        addView(caption, tlp);

        chips = new LinearLayout(c);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER);
        LayoutParams chp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.px(VoiceTokens.CHIP_H),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        chp.topMargin = Ui.px(VoiceTokens.FULL_CHIPS_TOP);
        addView(chips, chp);

        hint = new TextView(c);
        Design.body(hint, VoiceTokens.T_META, Theme.voiceOnDarkTertiary());
        hint.setGravity(Gravity.CENTER);
        hint.setText("按 BACK 或点右上角收起 · 12s 无操作自动收起");
        LayoutParams hlp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hlp.topMargin = Ui.px(VoiceTokens.FULL_HINT_TOP);
        addView(hint, hlp);

        close = new VoiceIconButton(c, VoiceIconButton.CLOSE, Ui.px(VoiceTokens.FULL_CLOSE_SIZE));
        close.setOnDarkSurface(true);
        LayoutParams xlp = new LayoutParams(
                Ui.touch(VoiceTokens.FULL_CLOSE_SIZE, VoiceTokens.TOUCH_MIN),
                Ui.touch(VoiceTokens.FULL_CLOSE_SIZE, VoiceTokens.TOUCH_MIN),
                Gravity.TOP | Gravity.START);
        xlp.leftMargin = Ui.px(VoiceTokens.FULL_CLOSE_X);
        xlp.topMargin = Ui.px(VoiceTokens.FULL_CLOSE_Y);
        addView(close, xlp);
        close.setOnClickListener(v -> {
            Design.tick(v);
            if (listener != null) listener.onCollapse();
        });
        close.setContentDescription("收起全屏");
    }

    public void setListener(Listener l) { listener = l; }

    public VoiceCoreView coreView() { return core; }

    public void setMotionTier(int tier) {
        core.setMotionTier(tier);
    }

    public void setStage(int stage) {
        if (getVisibility() != VISIBLE) {
            core.setStage(stage);
            stopCaret();
            return;
        }
        core.setStage(stage);
        core.announceStage();
        status.setText(labelFor(stage));
        if (stage == VoiceState.IDLE || stage == VoiceState.ERROR) {
            resetIdle(); // 只有真正空闲/错误态才计时，录音中不因 12s 被误收
        } else {
            main.removeCallbacks(idle);
        }
        if (stage == VoiceState.LISTENING) startCaret();
        else stopCaret();
    }

    public void setLevel(float level) { core.setLevel(level); }

    public void setCaption(String text) {
        setCaption(text, -1);
    }

    /** @param progress 当前句已播字符下标；-1 表示无逐字进度（整句同色）。 */
    public void setCaption(String text, int progress) {
        captionText = text == null ? "" : text;
        captionProgress = progress;
        applyCaption();
    }

    public void setChips(List<Chip> items) {
        chips.removeAllViews();
        if (items == null) return;
        int n = Math.min(3, items.size());
        for (int i = 0; i < n; i++) {
            Chip item = items.get(i);
            VoiceActionChip chip = new VoiceActionChip(getContext(), item.label,
                    i == 0 ? VoiceActionChip.STYLE_PRIMARY : VoiceActionChip.STYLE_SECONDARY,
                    true);
            chip.setOnClickListener(v -> {
                Design.tick(v);
                resetIdle();
                if (item.action != null) item.action.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, Ui.px(VoiceTokens.CHIP_H));
            if (i > 0) lp.leftMargin = Ui.px(VoiceTokens.CHIP_GAP);
            chips.addView(chip, lp);
        }
    }

    private String captionText = "";
    private int captionProgress = -1;

    private void applyCaption() {
        if (captionText.isEmpty()) {
            caption.setText("");
            return;
        }
        if (caretRunning) {
            // 聆听中：实时识别文本 + 闪烁光标
            String shown = captionText + (caretOn ? "▍" : " ");
            if (!shown.equals(caption.getText().toString())) caption.setText(shown);
            return;
        }
        // 播报中：已播 100% / 未播 52%（§7.4）
        if (captionProgress >= 0 && captionProgress <= captionText.length()) {
            android.text.SpannableString sp = new android.text.SpannableString(captionText);
            sp.setSpan(new android.text.style.ForegroundColorSpan(Theme.voiceOnDarkPrimary()),
                    0, captionProgress, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sp.setSpan(new android.text.style.ForegroundColorSpan(
                            Design.alpha(Theme.voiceOnDarkSecondary(), 0x85)),
                    captionProgress, captionText.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            caption.setText(sp);
            return;
        }
        if (!captionText.equals(caption.getText().toString())) caption.setText(captionText);
    }

    private void startCaret() {
        if (caretRunning) return;
        caretRunning = true;
        caretOn = true;
        main.removeCallbacks(caretTick);
        main.postDelayed(caretTick, 500L);
    }

    private void stopCaret() {
        if (!caretRunning) {
            applyCaption();
            return;
        }
        caretRunning = false;
        main.removeCallbacks(caretTick);
        applyCaption();
    }

    private void resetIdle() {
        main.removeCallbacks(idle);
        main.postDelayed(idle, VoiceTokens.FULL_IDLE_MS);
    }

    // ---------------- 动效（§6.3 / §9.1） ----------------

    public void playEnter() {
        setAlpha(0f);
        animate().alpha(1f).setDuration(180)
                .setInterpolator(Design.easeStandard()).start();
        core.setAlpha(0f);
        core.setScaleX(0.82f);
        core.setScaleY(0.82f);
        core.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(260).setStartDelay(60)
                .setInterpolator(Design.easeEnter()).start();
        caption.setAlpha(0f);
        caption.setTranslationY(Ui.px(16));
        caption.animate().alpha(1f).translationY(0f)
                .setDuration(220).setStartDelay(120)
                .setInterpolator(Design.easeEnter()).start();
        resetIdle();
    }

    public void animateOut(Runnable done) {
        main.removeCallbacks(idle);
        stopCaret();
        animate().cancel();
        core.animate().cancel();
        caption.animate().cancel();
        caption.animate().alpha(0f).setDuration(120).start();
        core.animate().scaleX(0.94f).scaleY(0.94f).setStartDelay(40)
                .setDuration(160).start();
        animate().alpha(0f).setDuration(220).setStartDelay(100)
                .setInterpolator(Design.easeExit())
                .withEndAction(done).start();
    }

    public void stop() {
        main.removeCallbacks(idle);
        stopCaret();
        animate().cancel();
        core.animate().cancel();
        caption.animate().cancel();
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private static String labelFor(int stage) {
        switch (stage) {
            case VoiceState.WAKING: return "在呢";
            case VoiceState.LISTENING: return "正在聆听";
            case VoiceState.THINKING: return "正在理解…";
            case VoiceState.SPEAKING: return "正在回答";
            case VoiceState.ERROR: return "出错了";
            default: return "语音助手";
        }
    }

    // ---------------- 背景光晕（静态烘焙，不随帧重绘） ----------------

    @SuppressLint("ViewConstructor")
    private static final class GlowView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private RadialGradient shader;

        GlowView(Context c) { super(c); }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            float r = Math.max(1f, Ui.px(320f));
            shader = new RadialGradient(w / 2f, h * 0.40f, r,
                    Design.alpha(Theme.voiceOnDarkAccent(), 0x1A), 0x00000000, Shader.TileMode.CLAMP);
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            if (shader == null) return;
            paint.setShader(shader);
            c.drawRect(0, 0, getWidth(), getHeight(), paint);
        }
    }
}
