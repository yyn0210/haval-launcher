package com.janeluo.launcher.voice.net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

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

    public static String postMultipart(String url, Map<String, String> headers,
                                       String boundary, String[] fieldNames, String[] fieldValues,
                                       String fileField, String fileName, String fileContentType,
                                       byte[] fileData, int connectTimeoutMs, int readTimeoutMs)
            throws IOException {
        HttpURLConnection conn = open(url, "POST", headers, connectTimeoutMs, readTimeoutMs);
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
            String text = readAll(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
            if (code >= 400) throw new IOException("HTTP " + code + ": " + trim(text));
            return text;
        } finally {
            conn.disconnect();
        }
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

    private static String trim(String s) {
        if (s == null) return "";
        String t = s.replace('\n', ' ');
        return t.length() > 300 ? t.substring(0, 300) + "…" : t;
    }

    private HttpLite() {}
}
