package com.janeluo.launcher.voice.net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 极简 HTTP 工具：只用 HttpURLConnection（零三方依赖），覆盖两种调用形态。
 *
 *  - {@link #postMultipart}：ASR 上传 WAV（OpenAI 兼容 /audio/transcriptions）
 *  - {@link #postJsonStream}：LLM 流式 SSE（逐行回调，支持中断）
 *
 * 所有方法都是阻塞的，必须在后台线程调用；超时显式设置，避免车机弱网卡死。
 */
public final class HttpLite {
    public interface LineSink {
        /** 返回 false 表示调用方要求中断读取（例如用户取消）。 */
        boolean onLine(String line);
    }

    /** 不抛 4xx/5xx 的原始响应：状态码、正文与响应头，供上层做错误码分类。 */
    public static final class Result {
        public final int code;
        public final String body;
        private final Map<String, String> headers;

        Result(int code, String body, Map<String, String> headers) {
            this.code = code;
            this.body = body == null ? "" : body;
            this.headers = headers;
        }

        /** 头名不区分大小写；不存在返回空串。 */
        public String header(String name) {
            if (name == null) return "";
            String v = headers.get(name.toLowerCase(Locale.US));
            return v == null ? "" : v;
        }
    }

    /**
     * multipart 上传原始响应：4xx/5xx 不抛异常（由调用方分类），
     * 通过 {@code live} 暴露在途连接，便于其它线程 {@code disconnect()} 取消（单飞）。
     */
    public static Result postMultipartRaw(String url, Map<String, String> headers,
                                          String boundary, String[] fieldNames, String[] fieldValues,
                                          String fileField, String fileName, String fileContentType,
                                          byte[] fileData, int connectTimeoutMs, int readTimeoutMs,
                                          AtomicReference<HttpURLConnection> live,
                                          AtomicReference<InputStream> liveInput)
            throws IOException {
        HttpURLConnection conn = open(url, "POST", headers, connectTimeoutMs, readTimeoutMs);
        if (live != null) live.set(conn);
        try {
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            conn.setDoOutput(true);
            ByteArrayOutputStream body = new ByteArrayOutputStream(fileData.length + 4096);
            for (int i = 0; i < fieldNames.length; i++) {
                write(body, "--" + boundary + "\r\n");
                write(body, "Content-Disposition: form-data; name=\"" + fieldNames[i] + "\"\r\n\r\n");
                write(body, fieldValues[i] + "\r\n");
            }
            write(body, "--" + boundary + "\r\n");
            write(body, "Content-Disposition: form-data; name=\"" + fileField
                    + "\"; filename=\"" + fileName + "\"\r\n");
            write(body, "Content-Type: " + fileContentType + "\r\n\r\n");
            body.write(fileData);
            write(body, "\r\n--" + boundary + "--\r\n");

            byte[] payload = body.toByteArray();
            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
                os.flush();
            }
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (liveInput != null && in != null) liveInput.set(in);
            String text;
            try {
                text = readAll(in);
            } finally {
                if (liveInput != null) liveInput.compareAndSet(in, null);
                if (in != null) {
                    try { in.close(); } catch (Throwable ignored) { }
                }
            }
            Map<String, String> respHeaders = collectHeaders(conn);
            return new Result(code, text, respHeaders);
        } finally {
            if (live != null) live.compareAndSet(conn, null);
            conn.disconnect();
        }
    }

    public static String postMultipart(String url, Map<String, String> headers,
                                       String boundary, String[] fieldNames, String[] fieldValues,
                                       String fileField, String fileName, String fileContentType,
                                       byte[] fileData, int connectTimeoutMs, int readTimeoutMs)
            throws IOException {
        Result r = postMultipartRaw(url, headers, boundary, fieldNames, fieldValues,
                fileField, fileName, fileContentType, fileData,
                connectTimeoutMs, readTimeoutMs, null, null);
        if (r.code >= 400) throw new IOException("HTTP " + r.code + ": " + trim(r.body));
        return r.body;
    }

    public static String postJson(String url, Map<String, String> headers, String json,
                                  int connectTimeoutMs, int readTimeoutMs) throws IOException {
        HttpURLConnection conn = open(url, "POST", headers, connectTimeoutMs, readTimeoutMs);
        try {
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setDoOutput(true);
            byte[] payload = json.getBytes("UTF-8");
            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
                os.flush();
            }
            int code = conn.getResponseCode();
            String text = readAll(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
            if (code >= 400) throw new IOException("HTTP " + code + ": " + trim(text));
            return text;
        } finally {
            conn.disconnect();
        }
    }

    /** SSE：逐行读并回调，sink 返回 false 立即断开。返回已读取的行数。 */
    public static int postJsonStream(String url, Map<String, String> headers, String json,
                                     int connectTimeoutMs, int readTimeoutMs, LineSink sink)
            throws IOException {
        HttpURLConnection conn = open(url, "POST", headers, connectTimeoutMs, readTimeoutMs);
        try {
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "text/event-stream");
            conn.setDoOutput(true);
            byte[] payload = json.getBytes("UTF-8");
            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
                os.flush();
            }
            int code = conn.getResponseCode();
            if (code >= 400) {
                throw new IOException("HTTP " + code + ": " + trim(readAll(conn.getErrorStream())));
            }
            int lines = 0;
            try (InputStream is = conn.getInputStream();
                 java.io.BufferedReader reader = new java.io.BufferedReader(
                         new java.io.InputStreamReader(is, "UTF-8"))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    lines++;
                    if (!sink.onLine(line)) break;
                }
            }
            return lines;
        } finally {
            conn.disconnect();
        }
    }

    private static HttpURLConnection open(String url, String method, Map<String, String> headers,
                                          int connectTimeoutMs, int readTimeoutMs) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(connectTimeoutMs);
        conn.setReadTimeout(readTimeoutMs);
        conn.setUseCaches(false);
        conn.setRequestProperty("Accept-Encoding", "identity");
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                conn.setRequestProperty(e.getKey(), e.getValue());
            }
        }
        return conn;
    }

    private static void write(ByteArrayOutputStream os, String s) throws IOException {
        os.write(s.getBytes("UTF-8"));
    }

    private static String readAll(InputStream is) throws IOException {
        if (is == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        return new String(bos.toByteArray(), "UTF-8");
    }

    /** 响应头 → 小写名 → 首个值（只保留诊断需要的 header）。 */
    private static Map<String, String> collectHeaders(HttpURLConnection conn) {
        Map<String, String> out = new TreeMap<>();
        try {
            for (Map.Entry<String, List<String>> e : conn.getHeaderFields().entrySet()) {
                if (e.getKey() == null || e.getValue() == null || e.getValue().isEmpty()) continue;
                out.put(e.getKey().toLowerCase(Locale.US), e.getValue().get(0));
            }
        } catch (Throwable ignored) { }
        return out;
    }

    private static String trim(String s) {
        if (s == null) return "";
        String t = s.replace('\n', ' ');
        return t.length() > 300 ? t.substring(0, 300) + "…" : t;
    }

    private HttpLite() {}
}
