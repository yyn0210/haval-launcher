package com.janeluo.launcher.voice.audio;

/**
 * 录音失败的结构化原因：不再靠提示文案（"权限/授权"）反推错误类型。
 * 由 {@link VoiceRecorder.Listener#onFailure(RecorderFailure)} 上报。
 */
public enum RecorderFailure {
    /** RECORD_AUDIO 未授权。 */
    NO_PERMISSION,
    /** AudioRecord 创建/初始化失败（被占用、设备不可用）。 */
    MIC_UNAVAILABLE,
    /** startRecording 失败。 */
    START_FAILED
}
