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
import com.janeluo.launcher.voice.VoiceConfig;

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

    // ---- 动效三档（设计基线 §10.1） ----
    private final VoiceConfig cfg;
    private int baseTier;
    private int motionTier;
    private boolean monitorOn;
    private long lastFrameNs, windowStartNs, lastDowngradeMs;
    private int windowFrames, windowDropped, badWindows;

    public VoiceOverlay(Context c) {
        super(c);
        cfg = new VoiceConfig(c);
        baseTier = cfg.motionTier();
        motionTier = baseTier;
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
        plp.leftMargin = VoiceTokens.cardX(
                com.janeluo.launcher.util.Design.screenW(c), Ui.px(VoiceTokens.CARD_W));
        plp.topMargin = Ui.px(VoiceTokens.CARD_Y);
        addView(panel, plp);

        full = new VoiceFullView(c);
        full.setListener(() -> VoiceAssistant.get().requestForm(VoiceState.FORM_CARD));
        addView(full, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        full.setVisibility(GONE);

        applyMotionTier();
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
        capsule.setLevel(s.level);

        full.setStage(s.stage);
        full.setLevel(s.level);
        String caption;
        if (s.stage == VoiceState.LISTENING) {
            caption = s.partialText == null ? "" : s.partialText;
            full.setCaption(caption, -1);
        } else if (s.stage == VoiceState.SPEAKING) {
            String sentence = s.speakSentence == null || s.speakSentence.isEmpty()
                    ? (s.answerText == null ? "" : s.answerText) : s.speakSentence;
            full.setCaption(sentence, s.speakCharIndex);
        } else if (s.stage == VoiceState.ERROR) {
            caption = s.hint == null ? "" : s.hint;
            full.setCaption(caption, -1);
        } else {
            caption = s.answerText == null ? "" : s.answerText;
            full.setCaption(caption, -1);
        }

        if (form == VoiceState.FORM_FULL && s.stage != lastChipStage) {
            lastChipStage = s.stage;
            if (s.stage == VoiceState.ERROR) {
                List<VoiceFullView.Chip> chips = new ArrayList<>();
                int kind = s.errorKind;
                if (kind == VoiceState.ERR_PERM || kind == VoiceState.ERR_CONFIG) {
                    final String label = kind == VoiceState.ERR_PERM ? "去授权" : "去设置";
                    chips.add(new VoiceFullView.Chip(label,
                            () -> VoiceErrorBlock.openAppSettings(getContext())));
                } else if (kind == VoiceState.ERR_NET || kind == VoiceState.ERR_SERVICE) {
                    chips.add(new VoiceFullView.Chip("重试",
                            () -> VoiceAssistant.get().retryListening()));
                } else {
                    chips.add(new VoiceFullView.Chip("再说一次",
                            () -> VoiceAssistant.get().retryListening()));
                }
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
        panel.setTranslationY(Ui.px(12));
        panel.animate().alpha(1f).translationY(0f)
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

    /** 卡片退场：180ms 纵向轻微下移 + 淡出。 */
    public void animateCardOut(Runnable done) {
        panel.animate().cancel();
        panel.animate().alpha(0f).translationY(Ui.px(8))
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

    // ---------------- 动效三档 + 自动迟滞降级（§10.1） ----------------

    public void setMotionTier(int tier) {
        motionTier = Math.max(0, Math.min(2, tier));
        applyMotionTier();
    }

    private void applyMotionTier() {
        capsule.setMotionTier(motionTier);
        panel.setMotionTier(motionTier);
        full.setMotionTier(motionTier);
    }

    private final android.view.Choreographer.FrameCallback frameCallback =
            new android.view.Choreographer.FrameCallback() {
                @Override public void doFrame(long frameNs) {
                    if (!monitorOn) return;
                    if (lastFrameNs > 0L) {
                        // 60Hz 下 >24ms 视为丢了一帧
                        if (frameNs - lastFrameNs > 24_000_000L) windowDropped++;
                        windowFrames++;
                    }
                    lastFrameNs = frameNs;
                    if (windowStartNs == 0L) windowStartNs = frameNs;
                    if (frameNs - windowStartNs >= 2_000_000_000L) {
                        evaluateWindow(frameNs);
                        windowStartNs = frameNs;
                        windowFrames = 0;
                        windowDropped = 0;
                    }
                    if (monitorOn) android.view.Choreographer.getInstance().postFrameCallback(this);
                }
            };

    /** 连续 2 个 2s 窗口掉帧率 >15% 才降一档；稳定 10 分钟回升一档。 */
    private void evaluateWindow(long nowNs) {
        if (windowFrames < 10) return;
        float drop = windowDropped / (float) windowFrames;
        if (drop > 0.15f) {
            badWindows++;
        } else {
            badWindows = 0;
        }
        if (badWindows >= 2 && motionTier < 2) {
            motionTier++;
            badWindows = 0;
            lastDowngradeMs = nowNs;
            applyMotionTier();
            com.janeluo.launcher.voice.VoiceProbe.log("动效",
                    "掉帧率 " + Math.round(drop * 100) + "%，降档到 T" + motionTier);
        } else if (badWindows == 0 && motionTier > baseTier
                && nowNs - lastDowngradeMs > 600_000_000_000L) {
            // 稳定 10min 且无坏窗口回升一档；永远不超过用户手选档（baseTier）
            motionTier--;
            lastDowngradeMs = nowNs;
            applyMotionTier();
            com.janeluo.launcher.voice.VoiceProbe.log("动效", "稳定 10min，升档到 T" + motionTier);
        }
    }

    /** 设置变更/再次唤醒时重读档位与自动降级开关，不依赖进程重启。 */
    public void refreshMotionPrefs() {
        int userTier = cfg.motionTier();
        if (userTier != baseTier) {
            baseTier = userTier;
            motionTier = userTier;
        }
        if (!cfg.autoMotion() && motionTier != baseTier) {
            motionTier = baseTier; // 关闭自动降级：回到用户手选档位
        }
        applyMotionTier();
        if (cfg.autoMotion() && baseTier < 2) startMonitor();
        else stopMonitor();
    }

    private void startMonitor() {
        if (monitorOn || !isAttachedToWindow() || !cfg.autoMotion() || baseTier >= 2) return;
        monitorOn = true;
        lastFrameNs = 0L;
        windowStartNs = 0L;
        windowFrames = 0;
        windowDropped = 0;
        badWindows = 0;
        android.view.Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    private void stopMonitor() {
        monitorOn = false;
        android.view.Choreographer.getInstance().removeFrameCallback(frameCallback);
        // 不重置 motionTier：切形态 removeWindow 后不能让自动降级统计归零
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshMotionPrefs();
    }

    @Override protected void onDetachedFromWindow() {
        stopMonitor();
        super.onDetachedFromWindow();
    }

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
        } else {
            setTouchDelegate(null); // 隐藏时清掉旧 hit rect，避免路由到不可见胶囊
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
