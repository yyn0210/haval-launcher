package com.janeluo.launcher.voice.asr;

/** 识别引擎接口：一次会话一次识别，结果整句返回（不做 partial）。 */
public interface AsrEngine {
    interface Callback {
        void onResult(String text);

        /**
         * 兜底回调：旧实现只关心字符串时仍然可用。
         * 新实现（{@link CloudAsrEngine}）优先走 {@link #onFailure(AsrFailure)}。
         */
        void onError(String message);

        /** 结构化失败：错误码 → 车机提示的映射由调用方按 kind 决定。 */
        default void onFailure(AsrFailure failure) {
            onError(failure == null ? "识别失败" : failure.userMessage());
        }
    }

    /** 引擎名（诊断用）。 */
    String name();

    /** 识别一段 WAV（16k/16bit/mono）。回调在主线程。 */
    void recognize(byte[] wav, Callback cb);

    /** 取消当前识别（网络请求会被放弃，不再回调）。 */
    void cancel();
}
