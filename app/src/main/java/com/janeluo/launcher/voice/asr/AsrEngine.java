package com.janeluo.launcher.voice.asr;

/** 识别引擎接口：一次会话一次识别，结果整句返回（不做 partial）。 */
public interface AsrEngine {
    interface Callback {
        void onResult(String text);
        void onError(String message);
    }

    /** 引擎名（诊断用）。 */
    String name();

    /** 识别一段 WAV（16k/16bit/mono）。回调在主线程。 */
    void recognize(byte[] wav, Callback cb);

    /** 取消当前识别（网络请求会被放弃，不再回调）。 */
    void cancel();
}
