package com.janeluo.launcher.ui.voice;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.voice.asr.AsrFailure;
import com.janeluo.launcher.voice.audio.RecorderFailure;

/**
 * ASR 失败 → 车机错误分类（设计基线 §7.5 / ASR 契约 §7）。
 *
 * 显式映射 {@link AsrFailure.Kind} 与 {@link RecorderFailure}，不再靠提示文案猜。
 * 纯 Java，便于单测。
 */
public final class VoiceErrorKind {

    public static int of(AsrFailure failure) {
        if (failure == null) return VoiceState.ERR_SERVICE;
        switch (failure.kind()) {
            case NONE:
                return VoiceState.ERR_NONE;
            case EMPTY:
            case TOO_SHORT:
            case BAD_REQUEST:
                return VoiceState.ERR_ASR;
            case NETWORK:
            case TIMEOUT:
                return VoiceState.ERR_NET;
            case UNCONFIGURED:
            case AUTH:
            case NOT_FOUND:
                // 配置/鉴权/端点错误：主按钮是「去设置」，重试只会放大错误
                return VoiceState.ERR_CONFIG;
            case CANCELLED:
                return VoiceState.ERR_NONE;
            case RATE_LIMIT:
            case OVERLOADED:
            case SERVER:
                return VoiceState.ERR_SERVICE;
            default:
                // 新增 Kind 未归类的兜底：明确按服务异常处理，调用方会记日志
                return VoiceState.ERR_SERVICE;
        }
    }

    /** 录音器错误是本地结构化原因，不做字符串匹配。 */
    public static int recorder(RecorderFailure failure) {
        if (failure == null) return VoiceState.ERR_SERVICE;
        return failure == RecorderFailure.NO_PERMISSION
                ? VoiceState.ERR_PERM : VoiceState.ERR_SERVICE;
    }

    private VoiceErrorKind() {}
}
