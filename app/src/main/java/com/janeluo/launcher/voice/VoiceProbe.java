package com.janeluo.launcher.voice;

import android.os.SystemClock;

import com.janeluo.launcher.util.L;
import com.janeluo.launcher.voice.wake.WakeManager;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 语音链路诊断环形日志（A10）：时间 / 来源通道 / 原始码值或 extras / 阶段 / 耗时。
 *
 * 与 {@link com.janeluo.launcher.util.ProbeLog} 并行写一份：ProbeLog 是全局黑匣子（500 条、
 * 供 /logs 导出），这里是语音专用视图（200 条、供 /voice.txt 与设置页诊断页）。
 * 同时用 {@code VoiceProbe} 作为 logcat tag，实车验收时按该 tag 过滤即可判读通道。
 */
public final class VoiceProbe {
    private static final int CAP = 200;
    private static final String TAG = "VoiceProbe";
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static final SimpleDateFormat TIME =
            new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    /** 会话起点（唤醒时刻），用于耗时字段。 */
    private static volatile long sSessionStartMs = 0L;

    private VoiceProbe() {}

    public static void markSessionStart() { sSessionStartMs = SystemClock.elapsedRealtime(); }

    public static long sessionAgeMs() {
        long s = sSessionStartMs;
        return s == 0 ? 0 : SystemClock.elapsedRealtime() - s;
    }

    /** 一条诊断记录。 */
    public static void log(String channel, String detail) {
        String stage = VoiceAssistant.get().stageName();
        long cost = sessionAgeMs();
        String line = TIME.format(new Date())
                + " [" + channel + "]"
                + " " + stage
                + (cost > 0 ? " +" + cost + "ms" : "")
                + " " + (detail == null ? "" : detail);
        synchronized (LINES) {
            while (LINES.size() >= CAP) LINES.pollFirst();
            LINES.addLast(line);
        }
        L.i(TAG + ": " + line);
    }

    /** 带原始码值/extra 的通道事件。 */
    public static void channel(String channel, String raw, String message) {
        log(channel, (raw == null ? "" : raw) + (message == null ? "" : " " + message));
    }

    public static List<String> lines() {
        synchronized (LINES) { return new ArrayList<>(LINES); }
    }

    public static void clear() {
        synchronized (LINES) { LINES.clear(); }
    }

    /** /voice.txt 正文：头部状态摘要 + 200 条环形日志。 */
    public static String snapshot() {
        StringBuilder sb = new StringBuilder(8192);
        sb.append("H6 语音助手诊断\n");
        sb.append("时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        sb.append("阶段: ").append(VoiceAssistant.get().stageName())
                .append("  会话: ").append(VoiceAssistant.get().sessionId())
                .append("  演示: ").append(VoiceAssistant.get().isDemo() ? "是" : "否")
                .append('\n');
        sb.append("唤醒通道: ").append(WakeManager.get().channelSummary()).append('\n');
        sb.append("SDS: ").append(SdsStatus.summary()).append('\n');
        sb.append("TTS: ").append(TtsStatus.summary()).append('\n');
        sb.append("---- 最近 ").append(CAP).append(" 条 ----\n");
        for (String l : lines()) sb.append(l).append('\n');
        return sb.toString();
    }

    /** SDS 通道状态（实现放在 sds 包，这里用字符串缓存解耦诊断读取）。 */
    public static final class SdsStatus {
        private static volatile String sText = "未绑定";
        public static void set(String s) { sText = s; }
        public static String summary() { return sText; }
    }

    /** TTS 通道状态。 */
    public static final class TtsStatus {
        private static volatile String sText = "未初始化";
        public static void set(String s) { sText = s; }
        public static String summary() { return sText; }
    }
}
