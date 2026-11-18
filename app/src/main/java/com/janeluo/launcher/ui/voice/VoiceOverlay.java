package com.janeluo.launcher.ui.voice;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.voice.VoiceAssistant;

/**
 * 语音界面编排层（Spec §9 / A14）：顶部聆听胶囊 + 居中对话卡。
 *
 * 对齐新版鸿蒙座舱小艺：不做全屏暗化、不出现头像球，桌面与 Dock 全程可见；
 * 全屏容器只负责"点外部关闭"，卡片自己吃掉点击。
 */
public final class VoiceOverlay extends FrameLayout implements EventCenter.EventInterface {
    private final VoiceCapsuleView capsule;
    private final VoiceDialogCard card;
    private boolean showing;
    private boolean capsuleShown;
    private VoiceState last = new VoiceState();

    public VoiceOverlay(Context c) {
        super(c);
        setClickable(true);
        setFocusable(false);
        setBackgroundColor(Color.TRANSPARENT);
        setOnClickListener(v -> VoiceAssistant.get().dismiss());

        capsule = new VoiceCapsuleView(c);
        capsule.setOnClickListener(v -> { /* 吃掉点击 */ });
        LayoutParams clp = new LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(44), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        clp.topMargin = Ui.px(10);
        addView(capsule, clp);
        capsule.setVisibility(INVISIBLE);

        card = new VoiceDialogCard(c);
        LayoutParams klp = new LayoutParams(
                Ui.px(640), Ui.px(440), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        klp.topMargin = Ui.px(96);
        addView(card, klp);

        setAlpha(0f);
        setVisibility(GONE);
    }

    @Override public int[] getAcceptIds() {
        return new int[]{EventConstant.VOICE_STATE, EventConstant.VOICE_LEVEL, EventConstant.VOICE_VISIBLE};
    }

    @Override public void onReceive(EventCenter.Event e) {
        if (e.id == EventConstant.VOICE_VISIBLE) {
            boolean visible = Boolean.TRUE.equals(e.data);
            if (visible) {
                render(VoiceAssistant.get().state());
                show();
            } else {
                hide();
            }
            return;
        }
        if (e.id == EventConstant.VOICE_LEVEL) {
            if (e.data instanceof Float) capsule.setLevel((Float) e.data);
            return;
        }
        if (e.id == EventConstant.VOICE_STATE && e.data instanceof VoiceState) {
            render((VoiceState) e.data);
        }
    }

    private void render(VoiceState s) {
        last = s;
        // 技能可能拉起了天气/空调等面板：对话卡始终保持在最上层
        if (showing) bringToFront();
        card.render(s);
        boolean showCapsule = s.stage != VoiceState.IDLE;
        capsule.setState(s.stage, VoiceCapsuleView.textFor(s));
        capsule.setLevel(s.level);
        setCapsuleVisible(showCapsule);
    }

    private void setCapsuleVisible(boolean visible) {
        if (visible == capsuleShown) return;
        capsuleShown = visible;
        if (visible) {
            capsule.setVisibility(VISIBLE);
            capsule.setAlpha(0f);
            capsule.setTranslationY(-Ui.px(16));
            capsule.animate().alpha(1f).translationY(0f)
                    .setDuration(220).setInterpolator(Design.easeOut()).start();
        } else {
            capsule.animate().alpha(0f).translationY(-Ui.px(8))
                    .setDuration(140).withEndAction(() -> {
                        if (!capsuleShown) capsule.setVisibility(INVISIBLE);
                    }).start();
        }
    }

    private void show() {
        bringToFront();
        if (showing) return;
        showing = true;
        setVisibility(VISIBLE);
        animate().alpha(1f).setDuration(140).start();

        card.setAlpha(0f);
        card.setScaleX(0.96f);
        card.setScaleY(0.96f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(240).setStartDelay(50).setInterpolator(Design.easeOut()).start();

        capsuleShown = false;
        setCapsuleVisible(last.stage != VoiceState.IDLE);
    }

    private void hide() {
        if (!showing) {
            setVisibility(GONE);
            return;
        }
        showing = false;
        capsuleShown = false;
        card.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f).setDuration(150)
                .setInterpolator(Design.easeOut()).start();
        capsule.animate().alpha(0f).setDuration(120).start();
        animate().alpha(0f).setDuration(160).withEndAction(() -> {
            if (!showing) setVisibility(GONE);
        }).start();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        EventCenter.register(this);
    }

    @Override protected void onDetachedFromWindow() {
        EventCenter.unregister(this);
        super.onDetachedFromWindow();
    }

    public boolean isShowing() { return showing; }

    /** 供 HomeActivity 的空态判断：当前是否已有对话内容。 */
    public View cardView() { return card; }
}
