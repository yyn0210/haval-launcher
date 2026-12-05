package com.janeluo.launcher.ui.voice;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.voice.asr.AsrFailure;

/**
 * ASR 失败 → 车机错误四分类（设计基线 §7.5 / ASR 契约 §7）。
 *
 * 显式映射 {@link AsrFailure.Kind}，不再靠提示文案猜；纯 Java，便于单测。
 */
public final class VoiceErrorKind {

    public static int of(AsrFailure failure) {
        if (failure == null) return VoiceState.ERR_SERVICE;
        switch (failure.kind()) {
            case EMPTY:
            case TOO_SHORT:
            case BAD_REQUEST:
                return VoiceState.ERR_ASR;
            case NETWORK:
            case TIMEOUT:
                return VoiceState.ERR_NET;
            case CANCELLED:
                return VoiceState.ERR_NONE;
            default:
                return VoiceState.ERR_SERVICE;
        }
    }

    /** 录音器错误是本地的：权限问题 vs 麦克风/设备问题。 */
    public static int recorder(String message) {
        if (message != null && (message.contains("权限") || message.contains("授权"))) {
            return VoiceState.ERR_PERM;
        }
        return VoiceState.ERR_SERVICE;
    }

    private VoiceErrorKind() {}
}
