package com.janeluo.launcher.data;

/**
 * 语音助手运行态（供浮层与 Dock 读取）。
 *
 * 只放"展示需要"的最小状态：阶段、识别文本、回答文本、振幅、会话号。
 * 事件码 {@link EventConstant#VOICE_STATE} 携带本对象快照；振幅单独走
 * {@link EventConstant#VOICE_LEVEL}（高频，避免整包刷新）。
 */
public final class VoiceState {
    public static final int IDLE = 0;
    public static final int WAKING = 1;
    public static final int LISTENING = 2;
    public static final int THINKING = 3;
    public static final int SPEAKING = 4;
    public static final int ERROR = 5;

    // ---- 形态（2026-12-05 设计基线 §6 / §8） ----
    /** 胶囊：卡片族收起态，跨应用常驻。 */
    public static final int FORM_CAPSULE = 1;
    /** 卡片：默认工作形态，720×512 右对齐。 */
    public static final int FORM_CARD = 2;
    /** 全屏：沉浸态，仅显式触发。 */
    public static final int FORM_FULL = 3;

    // ---- 错误四分类（§7.5），0 = 无错误 ----
    public static final int ERR_NONE = 0;
    public static final int ERR_ASR = 1;
    public static final int ERR_NET = 2;
    public static final int ERR_PERM = 3;
    public static final int ERR_SERVICE = 4;
    /** 服务未配置/鉴权失败/端点错误：主按钮是「去设置」，不是重试。 */
    public static final int ERR_CONFIG = 5;

    public volatile int stage = IDLE;
    public volatile String userText = "";
    public volatile String answerText = "";
    public volatile float level = 0f;
    public volatile long sessionId = 0L;
    public volatile boolean demo = false;
    /** 最近一次错误/提示（浮层可直接展示）。 */
    public volatile String hint = "";
    /** 最近 3 轮问答快照：成对 [user, assistant, …]，由 VoiceAssistant 填充。 */
    public volatile String[] turns = new String[0];
    /** 是否处于「追加聆听」窗口（连续对话）：胶囊显示"你可以继续说话…"。 */
    public volatile boolean followUp = false;
    /** 追加聆听剩余毫秒（仅 followUp=true 时有效）。 */
    public volatile long followUpMs = 0L;
    /** LLM 是否仍在流式输出（决定"AI 生成中"与尾部光标，不等同于 THINKING）。 */
    public volatile boolean streaming = false;
    /** 实时字幕：聆听中当前累计的识别文本（非最终结果）。 */
    public volatile String partialText = "";
    /** 回答结束后胶囊是否继续保留（可点击重开），默认 8s。 */
    public volatile boolean capsuleHold = false;

    // ---- 2026-12-05 设计基线 §8：全部带默认值，旧调用不 NPE ----
    /** 当前形态：FORM_CAPSULE / FORM_CARD / FORM_FULL。浮层控制器读取后切换窗口。 */
    public volatile int form = FORM_CARD;
    /** 错误类型：ERR_NONE / ERR_ASR / ERR_NET / ERR_PERM / ERR_SERVICE。 */
    public volatile int errorKind = ERR_NONE;
    /** 意图短标签（如「改变空调温度」），结果卡标题上方的可选说明。 */
    public volatile String intentLabel = "";
    /** 结构化结果主标题（如「空调已调至 20°C」）；为空则走纯文本回答。 */
    public volatile String resultTitle = "";
    /** 结构化结果副行（如「主驾 22° → 20°，风量 3 档」）。 */
    public volatile String resultSub = "";
    /** 结果图标语义：hvac / window / nav / music / car。 */
    public volatile String resultIcon = "";
    /** 撤销动作文案（如「恢复 22°」）；为空则不显示撤销。 */
    public volatile String undoLabel = "";

    // ---- TTS 逐句高亮（契约 §9，2026-12-05 第二阶段） ----
    /** 当前正在播报的句子（TtsPlayer 切句后的单句）。 */
    public volatile String speakSentence = "";
    /** 当前句已播到的字符下标（0..length）；<0 表示尚无进度。 */
    public volatile int speakCharIndex = -1;
    /** 是否已拿到真实句内进度（false=按估算推进）。 */
    public volatile boolean speakProgressReal = false;

    public static String stageName(int s) {
        switch (s) {
            case WAKING: return "waking";
            case LISTENING: return "listening";
            case THINKING: return "thinking";
            case SPEAKING: return "speaking";
            case ERROR: return "error";
            default: return "idle";
        }
    }

    public VoiceState copy() {
        VoiceState v = new VoiceState();
        v.stage = stage;
        v.userText = userText;
        v.answerText = answerText;
        v.level = level;
        v.sessionId = sessionId;
        v.demo = demo;
        v.hint = hint;
        v.turns = turns;
        v.followUp = followUp;
        v.followUpMs = followUpMs;
        v.streaming = streaming;
        v.partialText = partialText;
        v.capsuleHold = capsuleHold;
        v.form = form;
        v.errorKind = errorKind;
        v.intentLabel = intentLabel;
        v.resultTitle = resultTitle;
        v.resultSub = resultSub;
        v.resultIcon = resultIcon;
        v.undoLabel = undoLabel;
        v.speakSentence = speakSentence;
        v.speakCharIndex = speakCharIndex;
        v.speakProgressReal = speakProgressReal;
        return v;
    }
}
