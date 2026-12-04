package com.janeluo.launcher.ui.voice;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.TouchDelegate;
import android.view.View;
import android.widget.FrameLayout;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.voice.VoiceAssistant;

import java.util.ArrayList;
import java.util.List;

/**
 * 语音悬浮层内容：胶囊 / 卡片 / 全屏三形态（设计基线 §6）。
 *
 * 与旧版的差异：
 *  - 新增全屏；卡片从「640×440 居中」改为「720×512 右对齐」；
 *  - 形态由 {@link VoiceState#form} 驱动，窗口控制器据此换窗口尺寸；
 *  - 胶囊是收起态，只在 FORM_CAPSULE 时出现，卡片/全屏由声核承担状态表达。
 *
 * 这里只做布局与动效；音频采集 / VAD / ASR 状态机切点仍由 VoiceAssistant 负责。
 */
public final class VoiceOverlay extends FrameLayout {
    private final VoiceCapsuleView capsule;
    private final VoicePanelView panel;
    private final VoiceFullView full;

    private int form = VoiceState.FORM_CARD;
    private boolean capsuleShown;
    private int lastStage = Integer.MIN_VALUE;
    private int lastChipStage = Integer.MIN_VALUE;

    public VoiceOverlay(Context c) {
        super(c);
        setBackgroundColor(Color.TRANSPARENT);
        setFocusableInTouchMode(true);
        setClickable(true);
        setOnClickListener(v -> {
            if (form() != VoiceState.FORM_CAPSULE) VoiceAssistant.get().dismiss("tap-outside");
        });

        capsule = new VoiceCapsuleView(c);
        capsule.setOnClickListener(v -> VoiceAssistant.get().reopenFromCapsule());
        LayoutParams clp = new LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(VoiceTokens.CAPSULE_H),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        clp.topMargin = Ui.px(VoiceTokens.CAPSULE_TOP);
        addView(capsule, clp);
        capsule.setVisibility(INVISIBLE);

        panel = new VoicePanelView(c);
        panel.setOnCloseRequested(() -> VoiceAssistant.get().dismiss("close-button"));
        panel.setOnExpandRequested(() -> VoiceAssistant.get().requestForm(VoiceState.FORM_FULL));
        LayoutParams plp = new LayoutParams(
                Ui.px(VoiceTokens.CARD_W), Ui.px(VoiceTokens.CARD_H),
                Gravity.TOP | Gravity.START);
        plp.leftMargin = Ui.px(VoiceTokens.CARD_X);
        plp.topMargin = Ui.px(VoiceTokens.CARD_Y);
        addView(panel, plp);

        full = new VoiceFullView(c);
        full.setListener(() -> VoiceAssistant.get().requestForm(VoiceState.FORM_CARD));
        addView(full, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        full.setVisibility(GONE);

        setAlpha(0f);
        setVisibility(GONE);
    }

    public VoiceCapsuleView capsuleView() { return capsule; }

    public VoicePanelView panelView() { return panel; }

    public VoiceFullView fullView() { return full; }

    public int form() { return form; }

    public boolean isCardMode() { return form == VoiceState.FORM_CARD; }

    /** 渲染一帧状态；不改变窗口形态（由控制器决定）。 */
    public void render(VoiceState s) {
        panel.render(s);
        capsule.setState(s.stage, VoiceCapsuleView.textFor(s));
        capsule.setCountdown(s.followUp ? s.followUpMs : 0L, 10000L);
        capsule.setLevel(s.level);

        full.setStage(s.stage);
        full.setLevel(s.level);
        String caption;
        if (s.stage == VoiceState.LISTENING) {
            caption = s.partialText == null ? "" : s.partialText;
        } else if (s.stage == VoiceState.ERROR) {
            caption = s.hint == null ? "" : s.hint;
        } else {
            caption = s.answerText == null ? "" : s.answerText;
        }
        full.setCaption(caption);

        if (form == VoiceState.FORM_FULL && s.stage != lastChipStage) {
            lastChipStage = s.stage;
            if (s.stage == VoiceState.ERROR) {
                List<VoiceFullView.Chip> chips = new ArrayList<>();
                chips.add(new VoiceFullView.Chip("再说一次",
                        () -> VoiceAssistant.get().retryListening()));
                chips.add(new VoiceFullView.Chip("收起",
                        () -> VoiceAssistant.get().requestForm(VoiceState.FORM_CARD)));
                full.setChips(chips);
            } else if (s.stage == VoiceState.LISTENING || s.stage == VoiceState.WAKING
                    || s.stage == VoiceState.IDLE) {
                full.setChips(suggestions());
            } else {
                full.setChips(new ArrayList<VoiceFullView.Chip>());
            }
        }

        boolean showCapsule = form == VoiceState.FORM_CAPSULE
                && (s.stage != VoiceState.IDLE || s.capsuleHold);
        setCapsuleVisible(showCapsule);
        announceIfStageChanged(s.stage);
    }

    public void setLevel(float level) {
        capsule.setLevel(level);
        full.setLevel(level);
    }

    // ---------------- 形态切换 ----------------

    /** 切换到卡片态：卡片右对齐滑入；根容器可点（卡外关闭）。 */
    public void enterCardMode() {
        form = VoiceState.FORM_CARD;
        cancelAll();
        full.stop();
        full.setVisibility(GONE);
        capsule.setVisibility(INVISIBLE);
        capsuleShown = false;

        panel.setVisibility(VISIBLE);
        panel.resetTransform();
        setCapsuleTop(VoiceTokens.CAPSULE_TOP);
        setClickable(true);
        setFocusableInTouchMode(true);
        setVisibility(VISIBLE);
        setAlpha(1f);
        requestFocus();

        panel.setAlpha(0f);
        panel.setTranslationX(Ui.px(24));
        panel.animate().alpha(1f).translationX(0f)
                .setDuration(Design.DUR_V_SLOW)
                .setInterpolator(Design.easeEnter()).start();
    }

    /** 切换到全屏：卡片隐藏，全屏沉浸层接管。 */
    public void enterFullMode() {
        form = VoiceState.FORM_FULL;
        cancelAll();
        panel.setVisibility(GONE);
        capsule.setVisibility(INVISIBLE);
        capsuleShown = false;
        setCapsuleTop(VoiceTokens.CAPSULE_TOP);
        setClickable(true);
        setFocusableInTouchMode(true);
        setVisibility(VISIBLE);
        setAlpha(1f);
        requestFocus();
        full.setVisibility(VISIBLE);
        lastChipStage = Integer.MIN_VALUE;
        full.setChips(suggestions());
        full.playEnter();
    }

    /** 卡片退场：180ms 向右滑 16 + 淡出。 */
    public void animateCardOut(Runnable done) {
        panel.animate().cancel();
        panel.animate().alpha(0f).translationX(Ui.px(16))
                .setDuration(Design.DUR_V_BASE)
                .setInterpolator(Design.easeExit())
                .withEndAction(done).start();
    }

    /** 全屏退场：字幕先淡出 → 声核缩到 .94 → scrim 淡出。 */
    public void animateFullOut(Runnable done) {
        full.animateOut(done);
    }

    /** 胶囊退场：120ms 淡出 + 上移。 */
    public void animateCapsuleOut(Runnable done) {
        capsule.animate().cancel();
        capsule.animate().alpha(0f).translationY(-Ui.px(8))
                .setDuration(Design.DUR_V_FAST).withEndAction(done).start();
    }

    /** 切换到胶囊态：只留顶部胶囊；根容器不吃触摸。 */
    public void enterCapsuleMode() {
        form = VoiceState.FORM_CAPSULE;
        cancelAll();
        full.stop();
        full.setVisibility(GONE);
        panel.setVisibility(GONE);
        setClickable(false);
        setFocusableInTouchMode(false);
        setVisibility(VISIBLE);
        setAlpha(1f);
        // 胶囊窗口自身已经定位到屏幕 y≈52，视图内不再叠加顶部偏移
        setCapsuleTop(0);
        capsule.setTranslationY(0f);
        capsule.setAlpha(1f);
        capsule.setVisibility(VISIBLE);
        capsuleShown = true;
    }

    private void cancelAll() {
        panel.animate().cancel();
        capsule.animate().cancel();
        full.stop();
    }

    private void setCapsuleVisible(boolean visible) {
        if (visible == capsuleShown) return;
        capsuleShown = visible;
        if (visible) {
            capsule.setVisibility(VISIBLE);
            capsule.setAlpha(0f);
            capsule.setTranslationY(-Ui.px(12));
            capsule.animate().alpha(1f).translationY(0f)
                    .setDuration(Design.DUR_V_BASE)
                    .setInterpolator(Design.easeEnter()).start();
        } else {
            capsule.animate().alpha(0f).translationY(-Ui.px(8))
                    .setDuration(Design.DUR_V_FAST).withEndAction(() -> {
                        if (!capsuleShown) capsule.setVisibility(INVISIBLE);
                    }).start();
        }
    }

    /** 胶囊在视图内的顶部偏移；胶囊窗口模式下由 WindowManager 定位，传 0。 */
    private void setCapsuleTop(int designPx) {
        LayoutParams lp = (LayoutParams) capsule.getLayoutParams();
        if (lp == null) return;
        lp.topMargin = Ui.px(designPx);
        capsule.setLayoutParams(lp);
    }

    /** 状态变化播报，去抖 500ms（§11.1）。 */
    private void announceIfStageChanged(int stage) {
        if (stage == lastStage) return;
        lastStage = stage;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastAnnounceMs < 500L) return;
        lastAnnounceMs = now;
        String msg;
        switch (stage) {
            case VoiceState.WAKING: msg = "语音助手已唤醒"; break;
            case VoiceState.LISTENING: msg = "正在聆听"; break;
            case VoiceState.THINKING: msg = "正在理解"; break;
            case VoiceState.SPEAKING: msg = "已开始回答"; break;
            case VoiceState.ERROR: msg = "没听清"; break;
            default: return;
        }
        announceForAccessibility(msg);
    }

    private long lastAnnounceMs;

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                if (form == VoiceState.FORM_FULL) {
                    VoiceAssistant.get().requestForm(VoiceState.FORM_CARD);
                } else {
                    VoiceAssistant.get().dismiss("back");
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        // 胶囊视觉高 52，但触控目标按 48dp 扩一圈
        if (capsule.getVisibility() == VISIBLE) {
            Rect hit = new Rect();
            capsule.getHitRect(hit);
            int pad = Math.max(0, (Ui.touch(VoiceTokens.CAPSULE_H, 48) - capsule.getHeight()) / 2);
            hit.inset(-Ui.px(8), -pad);
            setTouchDelegate(new TouchDelegate(hit, capsule));
        }
    }

    /** 全屏底部建议（最多 3 个，§6.3）。 */
    public List<VoiceFullView.Chip> suggestions() {
        List<VoiceFullView.Chip> out = new ArrayList<>();
        String[] items = SuggestionProvider.initial();
        for (int i = 0; i < items.length && out.size() < 3; i++) {
            final String text = items[i];
            out.add(new VoiceFullView.Chip(text, () -> VoiceAssistant.get().submitText(text)));
        }
        return out;
    }

    /** 供调试/截图：当前是否显示卡片。 */
    public boolean isShowing() {
        return form == VoiceState.FORM_CARD && getVisibility() == VISIBLE;
    }
}
