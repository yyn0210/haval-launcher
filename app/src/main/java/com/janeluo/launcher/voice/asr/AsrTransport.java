package com.janeluo.launcher.voice.asr;

import java.io.IOException;

/**
 * 单次 ASR 请求的传输层。生产实现见 {@link HttpAsrTransport}；单测用假实现。
 *
 * 实现类每次请求新建一个实例，请求结束由调用方 {@link #abort()} 释放连接。
 */
public interface AsrTransport {

    /** 创建一次请求用的传输实例。 */
    interface Factory {
        AsrTransport create();
    }

    /**
     * 发送 multipart 请求。只允许携带 {@code model} 与 {@code file} 两个字段（契约 §2）。
     * 非 2xx 不抛异常，由调用方按状态码分类。
     */
    AsrHttpResponse post(String url, String apiKey, String boundary,
                         String model, byte[] wav,
                         int connectTimeoutMs, int readTimeoutMs) throws IOException;

    /** 中止在途请求（可从其它线程调用），并释放连接；幂等。 */
    void abort();
}
