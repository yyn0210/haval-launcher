package com.janeluo.launcher.ui.voice;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Ui;

/**
 * 顶部聆听胶囊（Spec §9 / A14）：5 根动态条 + 状态文案。
 *
 * 对齐鸿蒙座舱小艺的新版形态——会话期间常驻在状态行中央，
 * 是"还在听"的全局信号；播报与追加聆听时文案随之变化。
 */
public final class VoiceCapsuleView extends LinearLayout {
    private final VoiceWaveView wave;
    private final TextView label;

    public VoiceCapsuleView(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Ui.px(16), Ui.px(6), Ui.px(18), Ui.px(6));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF0E1216);
        bg.setCornerRadius(Ui.px(22));
        bg.setStroke(Math.max(1, Ui.px(1)), 0x26FFFFFF);
        setBackground(bg);
        setElevation(Ui.px(10));

        wave = new VoiceWaveView(c);
        addView(wave, new LinearLayout.LayoutParams(Ui.px(34), Ui.px(22)));

        label = new TextView(c);
        label.setText("你可以继续说话…");
        Design.body(label, 18f, 0xF2FFFFFF);
        label.setMaxLines(1);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.px(10);
        addView(label, lp);

        setClickable(true);
        Design.press(this, 0.97f);
    }

    public void setState(int stage, String text) {
        wave.setStage(stage);
        if (text != null && !text.equals(label.getText().toString())) label.setText(text);
    }

    public void setLevel(float level) {
        wave.setLevel(level);
    }

    /** 胶囊文案（与状态机一一对应，A14；IDLE 保留期为可点重开）。 */
    public static String textFor(VoiceState s) {
        switch (s.stage) {
            case VoiceState.WAKING:
                return "在呢";
            case VoiceState.LISTENING:
                if (s.followUp) {
                    long sec = Math.max(0L, (s.followUpMs + 999L) / 1000L);
                    return sec <= 3L ? sec + "s 后退出" : "你可以继续说话…";
                }
                return "我在听，请说";
            case VoiceState.THINKING:
                return "正在理解…";
            case VoiceState.SPEAKING:
                return "正在回答";
            case VoiceState.ERROR:
                return "没听清";
            default:
                return s.capsuleHold ? "点此继续对话" : "你可以继续说话…";
        }
    }
}
