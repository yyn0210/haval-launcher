package com.janeluo.launcher.voice;

import com.janeluo.launcher.data.VoiceState;

/**
 * 连续对话窗口的判定（E8）。纯 Java，便于单测。
 *
 * 关键：tick 在 window 刚建立、录音还没切到 LISTENING 时（瞬态 THINKING/SPEAKING）
 * 不能把窗口作废；只有真正离开会话（IDLE/ERROR）或到期才结束。
 */
public final class FollowUpTickPolicy {

    public static boolean aborted(int stage) {
        return stage == VoiceState.IDLE || stage == VoiceState.ERROR;
    }

    public static boolean expired(long nowMs, long endMs) {
        return nowMs >= endMs;
    }

    /** 追加窗口内无人声：静默收起，不播「没听清」、不重开聆听。 */
    public static boolean silentCloseOnNoSpeech(boolean followUpWindow) {
        return followUpWindow;
    }

    private FollowUpTickPolicy() {}
}
