package com.janeluo.launcher.ui.voice;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 对话流（Spec §9 / A15）：用户右对齐气泡 + 助手左对齐长文。
 *
 * 对照新版鸿蒙座舱小艺：没有头像，用户消息是灰色气泡，助手回答直接是长文本；
 * 流式追加时尾部带一个闪烁光标，回答结束光标消失。
 *
 * 只重建"结构"（轮次/用户文本变化），流式增量只更新最后一行的文字，
 * 避免每个 token 都 removeAllViews 造成车机掉帧。
 */
public final class VoiceChatView extends ScrollView {
    private final LinearLayout column;
    private final int contentWidth;
    private final Handler blink = new Handler(Looper.getMainLooper());

    private String structureKey = "";
    private TextView liveAnswer;
    private TextView liveUser;
    private String liveText = "";
    private String livePartial = "";
    private boolean streaming;
    private boolean partialLive;
    private boolean caretOn = true;

    private final Runnable caretTick = new Runnable() {
        @Override public void run() {
            caretOn = !caretOn;
            applyLiveText();
            if (streaming || partialLive) blink.postDelayed(this, 500L);
        }
    };

    public VoiceChatView(Context c, int widthPx) {
        super(c);
        contentWidth = widthPx;
        setVerticalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setClipToPadding(false);
        setFillViewport(false);
        column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        addView(column, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    public void render(VoiceState s) {
        String key = structureKey(s);
        if (!key.equals(structureKey)) {
            rebuild(s);
            structureKey = key;
        }
        boolean stream = s.streaming && liveAnswer != null;
        boolean partial = !TextUtils.isEmpty(s.partialText) && liveUser != null;
        boolean blinkOn = stream || partial;
        if (blinkOn != (streaming || partialLive)) {
            caretOn = true;
            blink.removeCallbacks(caretTick);
            if (blinkOn) blink.postDelayed(caretTick, 500L);
        }
        streaming = stream;
        partialLive = partial;
        if (liveAnswer != null && s.answerText != null) liveText = s.answerText;
        if (liveUser != null && s.partialText != null) livePartial = s.partialText;
        applyLiveText();
        scrollToBottom();
    }

    public TextView liveAnswer() { return liveAnswer; }

    /** 卡片/全屏切换时暂停光标闪烁，避免不可见时每 500ms 重绘。 */
    public void stopBlink() {
        streaming = false;
        partialLive = false;
        blink.removeCallbacks(caretTick);
    }

    private String structureKey(VoiceState s) {
        StringBuilder sb = new StringBuilder();
        if (s.turns != null) {
            for (String t : s.turns) sb.append(t == null ? "" : t).append('\u0001');
        }
        sb.append('\u0002').append(s.userText == null ? "" : s.userText);
        sb.append('\u0003').append(s.stage == VoiceState.ERROR ? (s.hint == null ? "" : s.hint) : "");
        // 生成中/播报中与"回答从无到有"都会改变结构：必须重建，否则流式首字没有承载的 TextView
        sb.append('\u0004').append(s.stage == VoiceState.THINKING || s.stage == VoiceState.SPEAKING ? "1" : "0");
        sb.append('\u0005').append(s.answerText == null || s.answerText.isEmpty() ? "0" : "1");
        // 实时字幕：只按"有无 partial"重建，增量只更新同一气泡文字
        sb.append('\u0006').append(s.partialText == null || s.partialText.isEmpty() ? "0" : "1");
        return sb.toString();
    }

    private void rebuild(VoiceState s) {
        column.removeAllViews();
        liveAnswer = null;
        liveUser = null;
        liveText = "";
        livePartial = "";

        String[] turns = s.turns == null ? new String[0] : s.turns;
        String lastUser = turns.length >= 2 ? turns[turns.length - 2] : "";
        String lastAnswer = turns.length >= 2 ? turns[turns.length - 1] : "";

        boolean hasPartial = !TextUtils.isEmpty(s.partialText);
        boolean empty = turns.length == 0 && TextUtils.isEmpty(s.userText)
                && TextUtils.isEmpty(s.answerText) && !hasPartial;
        boolean greeting = empty && s.stage != VoiceState.THINKING && s.stage != VoiceState.SPEAKING;
        if (greeting) {
            View pad = new View(getContext());
            column.addView(pad, new LinearLayout.LayoutParams(1, Ui.px(56)));
            TextView hello = new TextView(getContext());
            hello.setText("我在，你可以说");
            Design.body(hello, VoiceTokens.T_TITLE, Theme.voiceTextPrimary());
            column.addView(hello, lp(0, 0, 0, 6));
            TextView sub = new TextView(getContext());
            sub.setText("说「打开空调」「导航回家」或随便问问");
            Design.body(sub, VoiceTokens.T_SUB, Theme.voiceTextSecondary());
            column.addView(sub, lp(0, 0, 0, 0));
        }

        for (int i = 0; i + 1 < turns.length; i += 2) {
            if (!TextUtils.isEmpty(turns[i])) addUserBubble(turns[i]);
            if (!TextUtils.isEmpty(turns[i + 1])) addAnswer(turns[i + 1]);
        }

        String user = s.userText == null ? "" : s.userText;
        if (!TextUtils.isEmpty(user) && !user.equals(lastUser)) addUserBubble(user);

        String answer = s.answerText == null ? "" : s.answerText;
        if (!TextUtils.isEmpty(answer) && !answer.equals(lastAnswer)) {
            addAnswer(answer);
            liveAnswer = (TextView) column.getChildAt(column.getChildCount() - 1);
            liveText = answer;
        }

        if (hasPartial) {
            TextView bubble = addUserBubbleInternal(s.partialText, true);
            liveUser = bubble;
            livePartial = s.partialText;
        }

        if (s.stage == VoiceState.ERROR && !TextUtils.isEmpty(s.hint)) {
            TextView err = new TextView(getContext());
            err.setText(s.hint);
            Design.body(err, VoiceTokens.T_SUB, Theme.voiceError());
            err.setLineSpacing(0, 1.3f);
            column.addView(err, lp(0, 6, 0, 0));
        }
    }

    private void applyLiveText() {
        if (liveAnswer != null) {
            String shown = liveText + (streaming ? (caretOn ? "|" : " ") : "");
            if (!shown.equals(liveAnswer.getText().toString())) liveAnswer.setText(shown);
        }
        if (liveUser != null) {
            // 两行放不下时保留最新文字（近似自动上滚），而不是把新识别内容截掉
            String tail = livePartial;
            if (tail.length() > 34) tail = "…" + tail.substring(tail.length() - 34);
            String shown = tail + (partialLive ? (caretOn ? "▍" : " ") : "");
            if (!shown.equals(liveUser.getText().toString())) liveUser.setText(shown);
        }
    }

    private void addUserBubble(String text) {
        addUserBubbleInternal(text, false);
    }

    /** 用户气泡；live=true 时为实时字幕（半透明 + 尾部光标由 applyLiveText 维护）。 */
    private TextView addUserBubbleInternal(String text, boolean live) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);

        TextView bubble = new TextView(getContext());
        bubble.setText(text);
        Design.body(bubble, VoiceTokens.T_BODY, Theme.voiceTextPrimary());
        bubble.setLineSpacing(0, 1.5f);
        bubble.setPadding(Ui.px(20), Ui.px(14), Ui.px(20), Ui.px(14));
        bubble.setMaxWidth((int) (contentWidth * 0.72f));
        if (live) {
            bubble.setMaxLines(2);
            bubble.setEllipsize(TextUtils.TruncateAt.END);
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.isDark() ? 0x33FFFFFF : 0xFFE3E7EE);
        bg.setCornerRadius(Ui.px(20));
        bubble.setBackground(bg);
        if (live) bubble.setAlpha(0.7f);
        row.addView(bubble, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        column.addView(row, lp(14, 0, 0, 0));
        return bubble;
    }

    private void addAnswer(String text) {
        TextView tv = new TextView(getContext());
        tv.setText(text);
        Design.body(tv, VoiceTokens.T_BODY, Theme.voiceTextPrimary());
        tv.setLineSpacing(0, 1.5f);
        column.addView(tv, lp(8, 0, 0, 0));
    }

    private LinearLayout.LayoutParams lp(int top, int right, int bottom, int left) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = Ui.px(top);
        p.rightMargin = Ui.px(right);
        p.bottomMargin = Ui.px(bottom);
        p.leftMargin = Ui.px(left);
        return p;
    }

    private void scrollToBottom() {
        post(() -> fullScroll(View.FOCUS_DOWN));
    }

    @Override protected void onDetachedFromWindow() {
        blink.removeCallbacks(caretTick);
        super.onDetachedFromWindow();
    }
}
