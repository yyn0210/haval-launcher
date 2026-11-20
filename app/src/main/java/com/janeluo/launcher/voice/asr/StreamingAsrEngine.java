package com.janeluo.launcher.voice.asr;

/**
 * 流式识别引擎：录音过程中持续推送 PCM，服务端回流 partial，结束时给最终文本。
 *
 * 与 {@link AsrEngine}（整句上传）互补：实时字幕用它，最终识别失败时仍回退整句识别。
 * 回调统一在主线程。
 */
public interface StreamingAsrEngine {
    interface Callback {
        /** 当前累计识别文本（不是增量），用于实时气泡。 */
        void onPartial(String textSoFar);

        /** 最终文本；为 null/空表示没有可用结果。 */
        void onCompleted(String text);

        /** 不可恢复失败（连接、鉴权、超时等），调用方回退整句识别。 */
        void onError(String message);
    }

    String name();

    /** 端点已配置且可用；false 时调用方直接走整句识别。 */
    boolean isAvailable();

    void start(Callback cb);

    /** 推送 16kHz/16bit/单声道 PCM 小端分片（录音线程调用）。 */
    void push(byte[] pcm16le, int length);

    /** 录音结束：发送剩余音频与 commit，等待最终文本。 */
    void finish();

    /** 用户取消/会话结束：发送取消语义并关闭连接。 */
    void cancel();
}
