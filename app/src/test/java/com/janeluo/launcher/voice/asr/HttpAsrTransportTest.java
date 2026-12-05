package com.janeluo.launcher.voice.asr;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 真实 multipart 字段集合：只允许 model + file（契约 §2）。
 *
 * 用裸 ServerSocket 抓原始请求体（Android 单测类路径没有 com.sun.net.httpserver），
 * 避免"只断言 model 取值"的假覆盖。
 */
public class HttpAsrTransportTest {

    private static String readHeaders(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int prev3 = -1, prev2 = -1, prev1 = -1, c;
        while ((c = in.read()) >= 0) {
            out.write(c);
            if (prev3 == '\r' && prev2 == '\n' && prev1 == '\r' && c == '\n') break;
            prev3 = prev2;
            prev2 = prev1;
            prev1 = c;
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static byte[] readBody(InputStream in, int length) throws Exception {
        byte[] buf = new byte[length];
        int off = 0;
        while (off < length) {
            int n = in.read(buf, off, length - off);
            if (n < 0) break;
            off += n;
        }
        return buf;
    }

    private static String header(String headers, String name) {
        for (String line : headers.split("\r\n")) {
            int i = line.indexOf(':');
            if (i > 0 && line.substring(0, i).trim().equalsIgnoreCase(name)) {
                return line.substring(i + 1).trim();
            }
        }
        return "";
    }

    @Test public void sendsOnlyModelAndFileFields() throws Exception {
        final AtomicReference<String> bodyRef = new AtomicReference<>();
        final AtomicReference<String> authRef = new AtomicReference<>();

        final ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread serverThread = new Thread(() -> {
            try (Socket socket = server.accept()) {
                InputStream in = socket.getInputStream();
                String headers = readHeaders(in);
                authRef.set(header(headers, "Authorization"));
                int len = Integer.parseInt(header(headers, "Content-Length"));
                bodyRef.set(new String(readBody(in, len), StandardCharsets.UTF_8));

                byte[] resp = "{\"text\":\"ok\"}".getBytes(StandardCharsets.UTF_8);
                String head = "HTTP/1.1 200 OK\r\n"
                        + "Content-Type: application/json\r\n"
                        + "x-siliconcloud-trace-id: trace-1\r\n"
                        + "Content-Length: " + resp.length + "\r\n"
                        + "Connection: close\r\n\r\n";
                OutputStream out = socket.getOutputStream();
                out.write(head.getBytes(StandardCharsets.US_ASCII));
                out.write(resp);
                out.flush();
            } catch (Throwable ignored) {
                // 断言在下面统一失败
            }
        }, "asr-multipart-test-server");
        serverThread.setDaemon(true);
        serverThread.start();

        try {
            String url = "http://127.0.0.1:" + server.getLocalPort() + "/v1/audio/transcriptions";
            AsrHttpResponse r = new HttpAsrTransport()
                    .post(url, "sk-test-123456", "----b", "XingChenAGI/XingChenASR-V3.2-Ultra",
                            new byte[4096], 3000, 3000);

            assertEquals(200, r.code);
            assertEquals("ok", AsrPipeline.extractText(r.body));
            assertEquals("trace-1", r.traceId);
            assertEquals("Bearer sk-test-123456", authRef.get());

            String body = bodyRef.get();
            assertNotNull(body);
            assertEquals("只允许 model + file 两个表单字段", 2,
                    count(body, "Content-Disposition: form-data; name=\""));
            assertTrue(body.contains("name=\"model\""));
            assertTrue(body.contains("name=\"file\""));
            assertTrue(body.contains("XingChenAGI/XingChenASR-V3.2-Ultra"));
            assertFalse("契约 v1.1 不再发送 language", body.contains("name=\"language\""));
            assertTrue(body.contains("filename=\"speech.wav\""));
            assertTrue(body.contains("Content-Type: audio/wav"));
        } finally {
            server.close();
        }
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        int i = 0;
        while ((i = haystack.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }
}
