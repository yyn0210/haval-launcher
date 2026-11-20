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

/**
 * 语音悬浮层内容：顶部聆听胶囊 + 居中对话卡（系统窗口版）。
 *
 * 2026-11-21 从「HomeActivity.dragLayer 子 View」改为系统窗口内容：
 *  - 不再自己注册 EventCenter，由 {@link VoiceOverlayWindow} 驱动渲染与窗口形态；
 *  - 卡片态全屏透明、可聚焦（BACK 关闭、卡外空白关闭）；
 *  - 胶囊态只保留顶部胶囊，窗口由控制器缩成 WRAP_CONTENT 小窗；
 *  - 无全屏暗化遮罩（用户决定），靠不透明卡底 + 描边 + elevation 保证可读性。
 */
public final class VoiceOverlay extends FrameLayout {
    private final VoiceCapsuleView capsule;
    private final VoiceDialogCard card;
    private boolean cardMode = true;

    public VoiceOverlay(Context c) {
        super(c);
        setBackgroundColor(Color.TRANSPARENT);
        setFocusableInTouchMode(true);
        setClickable(true);
        setOnClickListener(v -> { if (cardMode) VoiceAssistant.get().dismiss("tap-outside"); });

        capsule = new VoiceCapsuleView(c);
        capsule.setOnClickListener(v -> VoiceAssistant.get().reopenFromCapsule());
        LayoutParams clp = new LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(44), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        clp.topMargin = Ui.px(10);
        addView(capsule, clp);
        capsule.setVisibility(INVISIBLE);

        card = new VoiceDialogCard(c);
        card.setOnCloseRequested(() -> VoiceAssistant.get().dismiss("swipe-down"));
        LayoutParams klp = new LayoutParams(
                Ui.px(640), Ui.px(440), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        klp.topMargin = Ui.px(96);
        addView(card, klp);

        setAlpha(0f);
        setVisibility(GONE);
    }

    public VoiceCapsuleView capsuleView() { return capsule; }

    public VoiceDialogCard cardView() { return card; }

    public boolean isCardMode() { return cardMode; }

    /** 渲染一帧状态；不改变窗口形态（由控制器决定卡片/胶囊）。 */
    public void render(VoiceState s) {
        card.render(s);
        boolean showCapsule = s.stage != VoiceState.IDLE || s.capsuleHold;
        // 卡片已经展开时胶囊不再是"点此继续"入口，回到普通提示文案
        String text = (cardMode && s.stage == VoiceState.IDLE)
                ? "你可以继续说话…" : VoiceCapsuleView.textFor(s);
        capsule.setState(s.stage, text);
        capsule.setLevel(s.level);
        setCapsuleVisible(showCapsule);
    }

    public void setLevel(float level) {
        capsule.setLevel(level);
    }

    /** 切换到卡片态：卡片可见、根容器可点（卡外关闭）。 */
    public void enterCardMode() {
        cardMode = true;
        card.animate().cancel();
        capsule.animate().cancel();
        card.setVisibility(VISIBLE);
        card.resetDrag();
        setClickable(true);
        setFocusableInTouchMode(true);
        setVisibility(VISIBLE);
        setAlpha(0f);
        requestFocus();
        animate().alpha(1f).setDuration(140).start();

        card.setAlpha(0f);
        card.setScaleX(0.96f);
        card.setScaleY(0.96f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(240).setStartDelay(50).setInterpolator(Design.easeOut()).start();
        capsule.setVisibility(INVISIBLE);
        capsuleShown = false;
    }

    /** 卡片退场：150ms 淡出 + 轻微缩放，结束后由控制器切胶囊或移除窗口。 */
    public void animateCardOut(Runnable done) {
        card.animate().cancel();
        card.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f)
                .setDuration(150).setInterpolator(Design.easeOut())
                .withEndAction(done).start();
    }

    /** 胶囊退场：140ms 淡出 + 上移。 */
    public void animateCapsuleOut(Runnable done) {
        capsule.animate().cancel();
        capsule.animate().alpha(0f).translationY(-Ui.px(8))
                .setDuration(140).withEndAction(done).start();
    }

    /** 切换到胶囊态：卡片隐藏，只留顶部胶囊；根容器不吃触摸。 */
    public void enterCapsuleMode() {
        cardMode = false;
        card.animate().cancel();
        capsule.animate().cancel();
        card.setVisibility(GONE);
        setClickable(false);
        setFocusableInTouchMode(false);
        setVisibility(VISIBLE);
        setAlpha(1f);
        capsule.setTranslationY(0f);
        capsule.setAlpha(1f);
        capsule.setVisibility(VISIBLE);
        capsuleShown = true;
    }

    private boolean capsuleShown;

    private void setCapsuleVisible(boolean visible) {
        if (visible == capsuleShown) return;
        capsuleShown = visible;
        if (visible) {
            capsule.setVisibility(VISIBLE);
            if (cardMode) {
                capsule.setAlpha(0f);
                capsule.setTranslationY(-Ui.px(16));
                capsule.animate().alpha(1f).translationY(0f)
                        .setDuration(220).setInterpolator(Design.easeOut()).start();
            } else {
                capsule.setAlpha(1f);
                capsule.setTranslationY(0f);
            }
        } else {
            capsule.animate().alpha(0f).translationY(-Ui.px(8))
                    .setDuration(140).withEndAction(() -> {
                        if (!capsuleShown) capsule.setVisibility(INVISIBLE);
                    }).start();
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) VoiceAssistant.get().dismiss("back");
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        // 胶囊视觉高 44，但触控目标按 48dp 扩一圈（A3）
        if (capsule.getVisibility() == VISIBLE) {
            Rect hit = new Rect();
            capsule.getHitRect(hit);
            int pad = Math.max(0, (Ui.touch(44, 48) - capsule.getHeight()) / 2);
            hit.inset(-Ui.px(8), -pad);
            setTouchDelegate(new TouchDelegate(hit, capsule));
        }
    }

    /** 供调试/截图：当前是否显示卡片。 */
    public boolean isShowing() { return cardMode && getVisibility() == VISIBLE; }
}
