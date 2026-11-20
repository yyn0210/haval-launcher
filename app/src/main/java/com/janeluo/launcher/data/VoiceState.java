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
        return v;
    }
}
