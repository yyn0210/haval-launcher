package com.janeluo.launcher.voice.asr;

import com.janeluo.launcher.voice.net.HttpLite;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link AsrTransport} 的生产实现：复用 {@link HttpLite#postMultipartRaw}，
 * 只带 {@code model} + {@code file} 两个表单字段（契约 §2）。
 *
 * 连接复用交给 HttpURLConnection 自带的 keep-alive；每个请求实例在 finally 里
 * {@code disconnect()}，可被其它线程 {@link #abort()} 打断。
 */
public final class HttpAsrTransport implements AsrTransport {

    /** 每次请求新建一个可变 holder，供 abort 跨线程打断。 */
    private final AtomicReference<HttpURLConnection> live = new AtomicReference<>();
    /** 响应体流同样要能跨线程关闭：只 disconnect 时，阻塞中的 read 未必立刻返回。 */
    private final AtomicReference<InputStream> liveInput = new AtomicReference<>();

    @Override
    public AsrHttpResponse post(String url, String apiKey, String boundary,
                                String model, byte[] wav,
                                int connectTimeoutMs, int readTimeoutMs) throws IOException {
        Map<String, String> headers = new HashMap<>();
        headers.put("Authorization", "Bearer " + apiKey);
        // 契约 §2：只发 file + model，不发 language 等未文档化字段
        HttpLite.Result raw = HttpLite.postMultipartRaw(
                url, headers, boundary,
                new String[]{"model"}, new String[]{model},
                "file", "speech.wav", "audio/wav", wav,
                connectTimeoutMs, readTimeoutMs, live, liveInput);
        return new AsrHttpResponse(raw.code, raw.body,
                raw.header("x-siliconcloud-trace-id"), parseRetryAfter(raw.header("Retry-After")));
    }

    @Override
    public void abort() {
        InputStream in = liveInput.get();
        if (in != null) {
            try { in.close(); } catch (Throwable ignored) { }
        }
        HttpURLConnection c = live.get();
        if (c != null) {
            try { c.disconnect(); } catch (Throwable ignored) { }
        }
    }

    /** Retry-After 支持秒数与 HTTP-date；无法解析返回 -1。 */
    static long parseRetryAfter(String value) {
        if (value == null) return -1L;
        String v = value.trim();
        if (v.isEmpty()) return -1L;
        try {
            double seconds = Double.parseDouble(v);
            if (seconds < 0) return -1L;
            return (long) (seconds * 1000L);
        } catch (NumberFormatException ignored) { }
        try {
            ZonedDateTime when = ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME);
            long ms = when.toInstant().toEpochMilli() - System.currentTimeMillis();
            return ms > 0 ? ms : 0L;
        } catch (Throwable ignored) {
            return -1L;
        }
    }
}
