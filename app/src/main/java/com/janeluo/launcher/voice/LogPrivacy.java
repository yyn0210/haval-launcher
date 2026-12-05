package com.janeluo.launcher.voice;

import com.janeluo.launcher.voice.asr.AsrFailure;

/**
 * 语音链路日志脱敏（契约 v1.1 §7）。
 *
 * 识别文本、用户原话、助手回答、工具参数/结果、导航目的地、歌名一律只记长度；
 * {@link VoiceProbe} 会把这内容写进 logcat、环形缓冲和 /voice.txt，属于可导出数据。
 */
public final class LogPrivacy {

    private LogPrivacy() { }

    /** {@code label len=N}：不包含原文。 */
    public static String textHint(String label, String text) {
        int len = text == null ? 0 : text.length();
        return (label == null ? "text" : label) + " len=" + len;
    }

    /** 失败摘要：kind/http/vendor code；detail 只在 debug 构建出现。 */
    public static String failure(AsrFailure failure) {
        if (failure == null) return "AsrFailure{null}";
        StringBuilder sb = new StringBuilder("AsrFailure{")
                .append(failure.kind())
                .append(", http=").append(failure.httpCode());
        if (!failure.providerCode().isEmpty()) sb.append(", code=").append(failure.providerCode());
        String detail = failure.detailForLog();
        if (!detail.isEmpty()) sb.append(", detail=").append(detail);
        return sb.append('}').toString();
    }
}
