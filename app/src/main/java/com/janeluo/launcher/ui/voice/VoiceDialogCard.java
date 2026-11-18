package com.janeluo.launcher.ui.voice;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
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
import com.janeluo.launcher.voice.VoiceAssistant;
import com.janeluo.launcher.voice.VoiceConfig;
import com.janeluo.launcher.voice.VoiceProbe;

/**
 * 居中对话卡（Spec §9 / A14）：640×440、圆角 28 的玻璃卡。
 *
 * 结构对齐新版鸿蒙座舱小艺：
 *  左上圆形关闭钮 / 会话流 / 卡底中央「AI 生成中」/ 左下复制·有用·没用 /
 *  右下「内容由AI生成」，空态时在底部放建议词。
 */
public final class VoiceDialogCard extends FrameLayout {
    private static final int W = 640, H = 440;

    private final VoiceChatView chat;
    private final VoiceIconButton close;
    private final TextView demoBadge;
    private final LinearLayout generating;
    private final VoiceChips chips;
    private final LinearLayout feedback;
    private final TextView notice;
    private final TextView copyBtn, likeBtn, dislikeBtn;
    private TextView note;
    private final TextView retry;

    private final VoiceConfig cfg;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String lastAnswer = "";
    private boolean liked, disliked;

    public VoiceDialogCard(Context c) {
        super(c);
        cfg = new VoiceConfig(c);
        setClickable(true);
        setOnClickListener(v -> { /* 吃掉点击，避免穿透到桌面 */ });

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(VoicePalette.cardBg());
        bg.setCornerRadius(Ui.px(28));
        bg.setStroke(VoicePalette.stroke(), VoicePalette.hairline());
        setBackground(bg);
        setElevation(Ui.px(24));

        close = new VoiceIconButton(c, VoiceIconButton.CLOSE, Ui.px(44));
        LayoutParams clp = new LayoutParams(Ui.px(44), Ui.px(44),
                Gravity.TOP | Gravity.START);
        clp.leftMargin = Ui.px(14);
        clp.topMargin = Ui.px(14);
        addView(close, clp);
        close.setOnClickListener(v -> VoiceAssistant.get().dismiss());

        demoBadge = new TextView(c);
        demoBadge.setText("演示");
        Design.label(demoBadge, 12f, Theme.accent());
        demoBadge.setPadding(Ui.px(10), Ui.px(4), Ui.px(10), Ui.px(4));
        GradientDrawable dbg = new GradientDrawable();
        dbg.setColor(Theme.accentSoft(0x26));
        dbg.setCornerRadius(Ui.px(10));
        demoBadge.setBackground(dbg);
        demoBadge.setVisibility(GONE);
        LayoutParams dlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        dlp.rightMargin = Ui.px(22);
        dlp.topMargin = Ui.px(22);
        addView(demoBadge, dlp);

        chat = new VoiceChatView(c, Ui.px(W - 56));
        LayoutParams chp = new LayoutParams(Ui.px(W - 56), Ui.px(236), Gravity.TOP);
        chp.leftMargin = Ui.px(28);
        chp.topMargin = Ui.px(74);
        addView(chat, chp);

        chips = new VoiceChips(c, text -> VoiceAssistant.get().submitText(text));
        LayoutParams cplp = new LayoutParams(Ui.px(W - 56), Ui.px(40), Gravity.TOP);
        cplp.leftMargin = Ui.px(28);
        cplp.topMargin = Ui.px(320);
        addView(chips, cplp);

        retry = new TextView(c);
        retry.setText("再说一次");
        Design.body(retry, 18f, VoicePalette.text());
        retry.setGravity(Gravity.CENTER);
        retry.setPadding(Ui.px(18), 0, Ui.px(18), 0);
        GradientDrawable rbg = new GradientDrawable();
        rbg.setColor(VoicePalette.chipBg());
        rbg.setCornerRadius(Ui.px(20));
        rbg.setStroke(VoicePalette.stroke(), Theme.accentSoft(0x66));
        retry.setBackground(rbg);
        retry.setVisibility(GONE);
        retry.setOnClickListener(v -> {
            Design.tick(v);
            VoiceAssistant.get().retryListening();
        });
        LayoutParams rlp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.px(40), Gravity.TOP);
        rlp.leftMargin = Ui.px(28);
        rlp.topMargin = Ui.px(320);
        addView(retry, rlp);

        generating = buildGenerating(c);
        LayoutParams glp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.px(32),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        glp.topMargin = Ui.px(324);
        addView(generating, glp);
        generating.setVisibility(GONE);

        notice = new TextView(c);
        Design.body(notice, 15f, VoicePalette.textSecondary());
        notice.setGravity(Gravity.CENTER);
        notice.setVisibility(GONE);
        LayoutParams ntlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        ntlp.topMargin = Ui.px(318);
        addView(notice, ntlp);

        feedback = new LinearLayout(c);
        feedback.setOrientation(LinearLayout.HORIZONTAL);
        feedback.setGravity(Gravity.CENTER_VERTICAL);
        copyBtn = actionText("复制");
        likeBtn = actionText("有用");
        dislikeBtn = actionText("没用");
        feedback.addView(copyBtn);
        feedback.addView(likeBtn);
        feedback.addView(dislikeBtn);
        LayoutParams flp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.px(44), Gravity.BOTTOM | Gravity.START);
        flp.leftMargin = Ui.px(22);
        flp.bottomMargin = Ui.px(12);
        addView(feedback, flp);

        note = new TextView(c);
        note.setText("内容由AI生成");
        Design.body(note, 12f, VoicePalette.textTertiary());
        LayoutParams nlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        nlp.rightMargin = Ui.px(24);
        nlp.bottomMargin = Ui.px(24);
        addView(note, nlp);

        copyBtn.setOnClickListener(v -> copyLast(v));
        likeBtn.setOnClickListener(v -> toggleFeedback(true));
        dislikeBtn.setOnClickListener(v -> toggleFeedback(false));
    }

    private LinearLayout buildGenerating(Context c) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.px(12), 0, Ui.px(14), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(VoicePalette.generatingBg());
        bg.setCornerRadius(Ui.px(16));
        row.setBackground(bg);
        row.addView(new VoiceIconButton(c, VoiceIconButton.SPINNER, Ui.px(14)),
                new LinearLayout.LayoutParams(Ui.px(14), Ui.px(14)));
        TextView label = new TextView(c);
        label.setText("AI 生成中");
        Design.body(label, 14f, VoicePalette.generatingText());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.px(7);
        row.addView(label, lp);
        return row;
    }

    private TextView actionText(String text) {
        TextView tv = new TextView(getContext());
        tv.setText(text);
        Design.body(tv, 15f, VoicePalette.actionText());
        tv.setPadding(Ui.px(8), 0, Ui.px(8), 0);
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setClickable(true);
        Design.press(tv);
        return tv;
    }

    public void render(VoiceState s) {
        chat.render(s);
        demoBadge.setVisibility(s.demo ? VISIBLE : GONE);

        boolean empty = (s.turns == null || s.turns.length == 0)
                && isEmpty(s.userText) && isEmpty(s.answerText);
        boolean listening = s.stage == VoiceState.WAKING || s.stage == VoiceState.LISTENING;
        chips.setVisibility(empty && listening && cfg.suggestions() ? VISIBLE : GONE);
        retry.setVisibility(s.stage == VoiceState.ERROR ? VISIBLE : GONE);
        // "AI 生成中"跟随真实流式状态，而不是只看 THINKING：首个分片到达时仍在生成
        generating.setVisibility(s.stage == VoiceState.THINKING || s.streaming ? VISIBLE : GONE);
        boolean showNotice = s.stage != VoiceState.ERROR && !isEmpty(s.hint);
        notice.setText(showNotice ? s.hint : "");
        notice.setVisibility(showNotice ? VISIBLE : GONE);

        String answer = lastAnswerOf(s);
        boolean has = !answer.isEmpty();
        copyBtn.setAlpha(has ? 1f : 0.35f);
        likeBtn.setAlpha(has ? 1f : 0.35f);
        dislikeBtn.setAlpha(has ? 1f : 0.35f);
        copyBtn.setEnabled(has);
        likeBtn.setEnabled(has);
        dislikeBtn.setEnabled(has);
        if (!answer.equals(lastAnswer) && has) {
            lastAnswer = answer;
            liked = false;
            disliked = false;
            renderFeedback();
        }
        if (empty && !listening) chips.setVisibility(GONE);
    }

    private void renderFeedback() {
        likeBtn.setTextColor(liked ? Theme.accent() : VoicePalette.actionText());
        dislikeBtn.setTextColor(disliked ? Theme.accent() : VoicePalette.actionText());
    }

    private void copyLast(View v) {
        if (lastAnswer.isEmpty()) return;
        try {
            ClipboardManager cm = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("小艺回答", lastAnswer));
            Design.tick(v);
            VoiceProbe.log("会话", "已复制回答 " + lastAnswer.length() + " 字");
            note.setText("已复制");
            main.removeCallbacks(restoreNote);
            main.postDelayed(restoreNote, 1500L);
        } catch (Throwable t) {
            VoiceProbe.log("会话", "复制失败: " + t);
        }
    }

    private void toggleFeedback(boolean like) {
        if (lastAnswer.isEmpty()) return;
        if (like) {
            liked = !liked;
            if (liked) disliked = false;
        } else {
            disliked = !disliked;
            if (disliked) liked = false;
        }
        Design.tick(like ? likeBtn : dislikeBtn);
        renderFeedback();
        VoiceProbe.log("会话", "反馈: " + (liked ? "有用" : disliked ? "没用" : "取消"));
        note.setText(like ? (liked ? "已反馈：有用" : "内容由AI生成")
                : (disliked ? "已反馈：没用" : "内容由AI生成"));
        main.removeCallbacks(restoreNote);
        main.postDelayed(restoreNote, 1800L);
    }

    private final Runnable restoreNote = () -> note.setText("内容由AI生成");

    private static String lastAnswerOf(VoiceState s) {
        if (s.answerText != null && !s.answerText.trim().isEmpty()) return s.answerText.trim();
        if (s.turns != null && s.turns.length >= 2) {
            String a = s.turns[s.turns.length - 1];
            return a == null ? "" : a.trim();
        }
        return "";
    }

    private static boolean isEmpty(String s) {
        return s == null || s.trim().isEmpty();
    }
}
