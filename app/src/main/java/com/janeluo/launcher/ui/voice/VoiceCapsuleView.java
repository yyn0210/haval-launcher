package com.janeluo.launcher.ui.voice;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 顶部聆听胶囊（设计基线 §6.1）：声核 28 + 5 字内状态标签。
 * 胶囊只做状态指示；连续对话倒计时已移到卡片头部（§6.2）。
 */
public final class VoiceCapsuleView extends FrameLayout {
    private final VoiceCoreView core;
    private final TextView label;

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
        core.setOnDarkSurface(true);
        row.addView(core, new LinearLayout.LayoutParams(
                Ui.px(VoiceTokens.CORE_CAPSULE), Ui.px(VoiceTokens.CORE_CAPSULE)));

        label = new TextView(c);
        Design.type(label, VoiceTokens.T_LABEL, Theme.voiceOnDarkPrimary(), Design.medium(), 0.02f);
        label.setText("你可以继续说话");
        label.setSingleLine(true);
        label.setMaxWidth(Ui.px(300));
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.px(12);
        row.addView(label, lp);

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
}
