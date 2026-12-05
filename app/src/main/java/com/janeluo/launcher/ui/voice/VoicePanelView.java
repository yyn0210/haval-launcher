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
 * 卡片形态（设计基线 §6.2）：720×512 固定、右对齐，取代 640×440 居中旧卡。
 *
 * 结构：头部（声核 36 + 标题 + 展开 + 关闭）/ hairline / 内容区（对话流 +
 * 结果卡 + 错误块 + 建议词）/ 底栏（复制·有用·没用 + AI 免责）。
 * 不再做 440/560/600 高度分级，也不做下滑手势：内容超出时对话区滚动。
 */
public final class VoicePanelView extends FrameLayout {
    private final VoiceCoreView core;
    private final TextView title;
    private final TextView countdown;
    private final VoiceIconButton close;
    private final VoiceIconButton expand;
    private final VoiceChatView chat;
    private final VoiceResultCardView resultCard;
    private final VoiceErrorBlock errorBlock;
    private final VoiceChips chips;
    private final LinearLayout generating;
    private final TextView notice;
    private final LinearLayout feedback;
    private final TextView copyBtn, likeBtn, dislikeBtn;
    private final TextView note;

    private final VoiceConfig cfg;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String lastAnswer = "";
    private boolean liked, disliked;
    private int lastErrorKind = VoiceState.ERR_NONE;
    private long lastSessionId = -1;
    private Runnable onClose;
    private Runnable onExpand;

    public VoicePanelView(Context c) {
        super(c);
        cfg = new VoiceConfig(c);
        setClickable(true);
        setOnClickListener(v -> { /* 吃掉点击，避免穿透到桌面 */ });

        setBackground(cardBackground());
        setElevation(Ui.px(24));

        core = new VoiceCoreView(c, VoiceTokens.CORE_HEADER);
        LayoutParams clp = new LayoutParams(Ui.px(VoiceTokens.CORE_HEADER),
                Ui.px(VoiceTokens.CORE_HEADER), Gravity.TOP | Gravity.START);
        clp.leftMargin = Ui.px(VoiceTokens.PAD_X);
        clp.topMargin = Ui.px(20);
        addView(core, clp);

        title = new TextView(c);
        Design.type(title, VoiceTokens.T_LABEL, Theme.voiceTextPrimary(), Design.medium(), 0.02f);
        title.setText("语音助手");
        title.setSingleLine(true);
        LayoutParams tlp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.px(VoiceTokens.CORE_HEADER),
                Gravity.TOP | Gravity.START);
        tlp.leftMargin = Ui.px(VoiceTokens.PAD_X + VoiceTokens.CORE_HEADER + 12);
        tlp.topMargin = Ui.px(20);
        title.setGravity(Gravity.CENTER_VERTICAL);
        addView(title, tlp);

        // 连续对话倒计时从胶囊移到卡片头部（§6.2 / QA 反馈）
        countdown = new TextView(c);
        Design.body(countdown, VoiceTokens.T_META, Theme.voiceTextSecondary());
        countdown.setSingleLine(true);
        countdown.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        countdown.setVisibility(GONE);
        LayoutParams cdlp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.px(VoiceTokens.TOUCH_MIN),
                Gravity.TOP | Gravity.END);
        cdlp.rightMargin = Ui.px(20 + VoiceTokens.TOUCH_MIN + 8 + VoiceTokens.TOUCH_MIN + 8);
        cdlp.topMargin = Ui.px(16);
        addView(countdown, cdlp);

        expand = new VoiceIconButton(c, VoiceIconButton.EXPAND, Ui.px(VoiceTokens.EXPAND_SIZE));
        LayoutParams elp = new LayoutParams(
                Ui.touch(VoiceTokens.EXPAND_SIZE, VoiceTokens.TOUCH_MIN),
                Ui.touch(VoiceTokens.EXPAND_SIZE, VoiceTokens.TOUCH_MIN),
                Gravity.TOP | Gravity.END);
        elp.rightMargin = Ui.px(20 + VoiceTokens.TOUCH_MIN + 8);
        elp.topMargin = Ui.px(16);
        addView(expand, elp);
        expand.setOnClickListener(v -> {
            Design.tick(v);
            if (onExpand != null) onExpand.run();
        });
        expand.setContentDescription("展开全屏");

        close = new VoiceIconButton(c, VoiceIconButton.CLOSE, Ui.px(VoiceTokens.CLOSE_SIZE));
        LayoutParams xlp = new LayoutParams(
                Ui.touch(VoiceTokens.CLOSE_SIZE, VoiceTokens.TOUCH_MIN),
                Ui.touch(VoiceTokens.CLOSE_SIZE, VoiceTokens.TOUCH_MIN),
                Gravity.TOP | Gravity.END);
        xlp.rightMargin = Ui.px(20);
        xlp.topMargin = Ui.px(16);
        addView(close, xlp);
        close.setOnClickListener(v -> {
            if (onClose != null) onClose.run();
            else VoiceAssistant.get().dismiss("close-button");
        });
        close.setContentDescription("关闭语音助手");

        View hairline = new View(c);
        hairline.setBackgroundColor(Theme.voiceHairline());
        LayoutParams hlp = new LayoutParams(LayoutParams.MATCH_PARENT, Math.max(1, Ui.px(1)),
                Gravity.TOP);
        hlp.topMargin = Ui.px(VoiceTokens.HEADER_H);
        addView(hairline, hlp);

        // 内容区：对话流吃剩余空间，结果卡/错误块/建议词依次向下堆叠
        LinearLayout content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        LayoutParams ctlp = new LayoutParams(Ui.px(VoiceTokens.CONTENT_W),
                LayoutParams.MATCH_PARENT, Gravity.TOP | Gravity.START);
        ctlp.leftMargin = Ui.px(VoiceTokens.PAD_X);
        ctlp.topMargin = Ui.px(100);
        ctlp.bottomMargin = Ui.px(80);
        addView(content, ctlp);

        chat = new VoiceChatView(c, Ui.px(VoiceTokens.CONTENT_W));
        content.addView(chat, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        resultCard = new VoiceResultCardView(c);
        resultCard.setOnUndo(() -> VoiceAssistant.get().submitText("撤销刚才的操作"));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.px(12);
        content.addView(resultCard, rlp);

        errorBlock = new VoiceErrorBlock(c);
        errorBlock.setOnRetry(() -> {
            if (lastErrorKind == VoiceState.ERR_PERM) openAppSettings();
            else VoiceAssistant.get().retryListening();
        });
        errorBlock.setOnSecondary(() -> VoiceAssistant.get().submitText("打开空调"));
        content.addView(errorBlock, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        chips = new VoiceChips(c, text -> VoiceAssistant.get().submitText(text));
        LinearLayout.LayoutParams cplp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Ui.px(VoiceTokens.CHIP_H));
        cplp.topMargin = Ui.px(12);
        content.addView(chips, cplp);

        generating = buildGenerating(c);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Ui.px(32));
        glp.topMargin = Ui.px(8);
        content.addView(generating, glp);
        generating.setVisibility(GONE);

        notice = new TextView(c);
        Design.body(notice, VoiceTokens.T_META, Theme.voiceTextSecondary());
        notice.setVisibility(GONE);
        content.addView(notice);

        View bottomLine = new View(c);
        bottomLine.setBackgroundColor(Theme.voiceHairline());
        LayoutParams blp = new LayoutParams(LayoutParams.MATCH_PARENT, Math.max(1, Ui.px(1)),
                Gravity.BOTTOM);
        blp.bottomMargin = Ui.px(56);
        addView(bottomLine, blp);

        feedback = new LinearLayout(c);
        feedback.setOrientation(LinearLayout.HORIZONTAL);
        feedback.setGravity(Gravity.CENTER_VERTICAL);
        copyBtn = actionText("复制");
        likeBtn = actionText("有用");
        dislikeBtn = actionText("没用");
        feedback.addView(copyBtn);
        feedback.addView(likeBtn);
        feedback.addView(dislikeBtn);
        LayoutParams flp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.px(56),
                Gravity.BOTTOM | Gravity.START);
        flp.leftMargin = Ui.px(VoiceTokens.PAD_X);
        addView(feedback, flp);

        note = new TextView(c);
        note.setText("内容由AI生成");
        Design.body(note, VoiceTokens.T_LEGAL, Theme.voiceTextTertiary());
        note.setAlpha(0.6f);
        LayoutParams nlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        nlp.rightMargin = Ui.px(VoiceTokens.PAD_X);
        nlp.bottomMargin = Ui.px(18);
        addView(note, nlp);

        copyBtn.setOnClickListener(v -> copyLast(v));
        likeBtn.setOnClickListener(v -> toggleFeedback(true));
        dislikeBtn.setOnClickListener(v -> toggleFeedback(false));

        restoreNote = () -> note.setText("内容由AI生成");
    }

    private android.graphics.drawable.Drawable cardBackground() {
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Theme.voiceCardTop(), Theme.voiceCardBottom()});
        bg.setCornerRadius(Ui.px(VoiceTokens.CARD_RADIUS));
        bg.setStroke(Math.max(1, Ui.px(1)), Theme.voiceCardBorder());
        // 顶部高光带（§6.2）：叠一层 1px 亮线由面板内 hairline 表达，避免自绘阴影
        return bg;
    }

    private LinearLayout buildGenerating(Context c) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.px(12), 0, Ui.px(14), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.isDark() ? 0x14FFFFFF : 0x0A000000);
        bg.setCornerRadius(Ui.px(16));
        row.setBackground(bg);
        row.addView(new VoiceIconButton(c, VoiceIconButton.SPINNER, Ui.px(14)),
                new LinearLayout.LayoutParams(Ui.px(14), Ui.px(14)));
        TextView label = new TextView(c);
        label.setText("AI 生成中");
        Design.body(label, VoiceTokens.T_META, Theme.voiceTextSecondary());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.px(7);
        row.addView(label, lp);
        return row;
    }

    private TextView actionText(String text) {
        TextView tv = new TextView(getContext());
        tv.setText(text);
        Design.type(tv, VoiceTokens.T_LABEL, Theme.voiceTextSecondary(), Design.regular(), 0f);
        tv.setPadding(Ui.px(12), 0, Ui.px(12), 0);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(Ui.touch(56, 48));
        tv.setClickable(true);
        Design.press(tv);
        return tv;
    }

    public void setOnCloseRequested(Runnable r) { onClose = r; }

    public void setOnExpandRequested(Runnable r) { onExpand = r; }

    public void setMotionTier(int tier) {
        core.setMotionTier(tier);
    }

    public void render(VoiceState s) {
        if (s.sessionId != lastSessionId) {
            lastSessionId = s.sessionId;
            setTranslationX(0f);
        }
        if (getVisibility() != VISIBLE) {
            chat.stopBlink();
            return;
        }
        core.setStage(s.stage);
        core.setLevel(s.level);
        core.announceStage();
        String t = s.intentLabel == null || s.intentLabel.trim().isEmpty()
                ? "语音助手" : s.intentLabel.trim();
        if (!t.equals(title.getText().toString())) title.setText(t);

        boolean showCountdown = s.followUp && s.followUpMs > 0L;
        countdown.setVisibility(showCountdown ? VISIBLE : GONE);
        if (showCountdown) {
            long sec = Math.max(1L, (s.followUpMs + 999L) / 1000L);
            countdown.setText("· " + sec + "s 后退出");
        }

        chat.render(s);

        boolean error = s.stage == VoiceState.ERROR;
        if (error) {
            int kind = s.errorKind != VoiceState.ERR_NONE ? s.errorKind : VoiceState.ERR_SERVICE;
            lastErrorKind = kind;
            errorBlock.setKind(kind, s.hint);
            resultCard.setVisibility(GONE);
            chips.setVisibility(GONE);
            generating.setVisibility(GONE);
        } else {
            errorBlock.hide();
            boolean hasResult = resultCard.render(s);
            if (hasResult) chips.setVisibility(GONE);
            generating.setVisibility(
                    s.stage == VoiceState.THINKING || s.streaming ? VISIBLE : GONE);
        }

        boolean empty = (s.turns == null || s.turns.length == 0)
                && isEmpty(s.userText) && isEmpty(s.answerText) && isEmpty(s.partialText);
        boolean listening = s.stage == VoiceState.WAKING || s.stage == VoiceState.LISTENING;
        if (!error && !resultShown()) {
            chips.setVisibility(empty && listening && cfg.suggestions() && isEmpty(s.hint)
                    ? VISIBLE : GONE);
        }

        boolean showNotice = !error && !isEmpty(s.hint);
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
    }

    /** 权限类错误的恢复路径：直接落到本应用系统设置页（车机没有运行时弹窗授权）。 */
    private void openAppSettings() {
        try {
            android.content.Intent i = new android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + getContext().getPackageName()));
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            VoiceProbe.log("会话", "打开应用权限设置");
        } catch (Throwable t) {
            VoiceProbe.log("会话", "打开设置失败: " + t);
        }
    }

    private boolean resultShown() {
        return resultCard.getVisibility() == VISIBLE;
    }

    /** 外部（窗口控制器）在重新展开时复位进出场位移。 */
    public void resetTransform() {
        setTranslationX(0f);
        setAlpha(1f);
    }

    private void renderFeedback() {
        likeBtn.setTextColor(liked ? Theme.accent() : Theme.voiceTextSecondary());
        dislikeBtn.setTextColor(disliked ? Theme.accent() : Theme.voiceTextSecondary());
    }

    private void copyLast(View v) {
        if (lastAnswer.isEmpty()) return;
        try {
            ClipboardManager cm = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("语音助手回答", lastAnswer));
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

    private final Runnable restoreNote;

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
