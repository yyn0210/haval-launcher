package com.janeluo.launcher.voice.net;

import android.util.Base64;

import com.janeluo.launcher.voice.VoiceProbe;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * 最小 RFC 6455 WebSocket 客户端（零三方依赖）。
 *
 * 只实现流式识别需要的子集：HTTP Upgrade、文本/二进制帧、分片、ping/pong、close。
 * 不处理扩展（permessage-deflate）与子协议。
 *
 * 线程模型：{@link #connect()} 在调用线程完成握手并启动读线程；回调都在读线程，
 * 调用方自己负责切主线程。{@link #sendText}/{@link #sendBinary}/{@link #close()}
 * 可从任意线程调用。
 */
public final class WebSocketLite {
    public interface Listener {
        void onOpen();
        void onText(String text);
        void onBinary(byte[] data);
        void onClosed(String reason);
        void onError(String message);
    }

    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int OP_CONT = 0x0, OP_TEXT = 0x1, OP_BINARY = 0x2;
    private static final int OP_CLOSE = 0x8, OP_PING = 0x9, OP_PONG = 0xA;
    private static final int MAX_FRAME = 1 << 20;

    private final String url;
    private final Map<String, String> headers;
    private final Listener listener;

    private Socket socket;
    private InputStream in;
    private OutputStream out;
    private Thread reader;
    private volatile boolean open;
    private volatile boolean closed;

    public WebSocketLite(String url, Map<String, String> headers, Listener listener) {
        this.url = url;
        this.headers = headers == null ? new LinkedHashMap<>() : headers;
        this.listener = listener;
    }

    public boolean isOpen() { return open; }

    /** 阻塞握手；成功后启动读线程。失败抛 IOException，调用方负责回退。 */
    public void connect() throws IOException {
        URI uri = URI.create(url);
        boolean tls = "wss".equalsIgnoreCase(uri.getScheme());
        String host = uri.getHost();
        if (host == null) throw new IOException("无效 WebSocket 地址");
        int port = uri.getPort() > 0 ? uri.getPort() : (tls ? 443 : 80);
        String path = uri.getRawPath();
        if (path == null || path.isEmpty()) path = "/";
        if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();

        Socket raw = new Socket();
        raw.connect(new InetSocketAddress(host, port), 5000);
        raw.setSoTimeout(0);
        raw.setTcpNoDelay(true);
        if (tls) {
            SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            SSLSocket ssl = (SSLSocket) factory.createSocket(raw, host, port, true);
            ssl.setUseClientMode(true);
            try {
                javax.net.ssl.SSLParameters sp = ssl.getSSLParameters();
                sp.setEndpointIdentificationAlgorithm("HTTPS");
                ssl.setSSLParameters(sp);
            } catch (Throwable ignored) {}
            ssl.startHandshake();
            socket = ssl;
        } else {
            socket = raw;
        }
        in = new BufferedInputStream(socket.getInputStream());
        out = socket.getOutputStream();

        String key = Base64.encodeToString(randomBytes(16), Base64.NO_WRAP);
        StringBuilder req = new StringBuilder();
        req.append("GET ").append(path).append(" HTTP/1.1\r\n");
        req.append("Host: ").append(host);
        if ((tls && port != 443) || (!tls && port != 80)) req.append(':').append(port);
        req.append("\r\n");
        req.append("Upgrade: websocket\r\n");
        req.append("Connection: Upgrade\r\n");
        req.append("Sec-WebSocket-Key: ").append(key).append("\r\n");
        req.append("Sec-WebSocket-Version: 13\r\n");
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() == null || e.getValue() == null) continue;
            req.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
        }
        req.append("\r\n");
        out.write(req.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();

        String resp = readHttpHead(in);
        String status = firstLine(resp);
        if (status == null || !status.contains("101")) {
            throw new IOException("WebSocket 握手失败: " + status);
        }
        String accept = headerValue(resp, "Sec-WebSocket-Accept");
        if (accept == null || !accept.equals(acceptKey(key))) {
            throw new IOException("WebSocket 握手校验失败");
        }
        open = true;
        reader = new Thread(this::readLoop, "voice-ws-read");
        reader.setDaemon(true);
        reader.start();
        if (listener != null) listener.onOpen();
    }

    public synchronized void sendText(String text) {
        if (!open || text == null) return;
        try {
            out.write(encodeFrame(OP_TEXT, text.getBytes(StandardCharsets.UTF_8), true));
            out.flush();
        } catch (Throwable t) {
            fail("发送文本失败: " + t);
        }
    }

    public synchronized void sendBinary(byte[] data) {
        if (!open || data == null || data.length == 0) return;
        try {
            out.write(encodeFrame(OP_BINARY, data, true));
            out.flush();
        } catch (Throwable t) {
            fail("发送音频失败: " + t);
        }
    }

    public synchronized void close() {
        if (closed) return;
        closed = true;
        open = false;
        try {
            if (out != null) {
                out.write(encodeFrame(OP_CLOSE, new byte[]{0x03, (byte) 0xE8}, true));
                out.flush();
            }
        } catch (Throwable ignored) {}
        try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
        socket = null;
        out = null;
        in = null;
        if (listener != null) listener.onClosed("client-close");
    }

    private void readLoop() {
        ByteArrayOutputStream frag = new ByteArrayOutputStream();
        int fragOp = -1;
        try {
            while (open) {
                Frame f = readFrame(in);
                if (f == null) break;
                switch (f.opcode) {
                    case OP_TEXT:
                    case OP_BINARY:
                        if (f.fin) {
                            deliver(f.opcode, f.payload);
                        } else {
                            frag.reset();
                            frag.write(f.payload);
                            fragOp = f.opcode;
                        }
                        break;
                    case OP_CONT:
                        if (fragOp < 0) break;
                        frag.write(f.payload);
                        if (f.fin) {
                            deliver(fragOp, frag.toByteArray());
                            frag.reset();
                            fragOp = -1;
                        }
                        break;
                    case OP_PING:
                        try {
                            synchronized (this) {
                                out.write(encodeFrame(OP_PONG, f.payload, true));
                                out.flush();
                            }
                        } catch (Throwable ignored) {}
                        break;
                    case OP_PONG:
                        break;
                    case OP_CLOSE:
                        open = false;
                        try {
                            synchronized (this) {
                                out.write(encodeFrame(OP_CLOSE, new byte[0], true));
                                out.flush();
                            }
                        } catch (Throwable ignored) {}
                        if (listener != null) listener.onClosed("server-close");
                        return;
                    default:
                        break;
                }
            }
            if (!closed && listener != null) listener.onClosed("eof");
        } catch (Throwable t) {
            if (!closed) fail("读取失败: " + t);
        } finally {
            open = false;
            try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
        }
    }

    private void deliver(int opcode, byte[] payload) {
        if (listener == null) return;
        if (opcode == OP_TEXT) listener.onText(new String(payload, StandardCharsets.UTF_8));
        else listener.onBinary(payload);
    }

    private void fail(String message) {
        if (closed) return;
        closed = true;
        open = false;
        VoiceProbe.log("实时识别", message);
        try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
        if (listener != null) listener.onError(message);
    }

    // ---------------- 编解码（服务端 mock 共用） ----------------

    public static String acceptKey(String clientKey) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            md.update((clientKey + GUID).getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(md.digest(), Base64.NO_WRAP);
        } catch (Throwable t) {
            return "";
        }
    }

    public static byte[] encodeFrame(int opcode, byte[] payload, boolean mask) {
        if (payload == null) payload = new byte[0];
        int len = payload.length;
        ByteArrayOutputStream b = new ByteArrayOutputStream(len + 14);
        b.write(0x80 | (opcode & 0x0F));
        int maskBit = mask ? 0x80 : 0;
        if (len < 126) {
            b.write(maskBit | len);
        } else if (len <= 0xFFFF) {
            b.write(maskBit | 126);
            b.write((len >>> 8) & 0xFF);
            b.write(len & 0xFF);
        } else {
            b.write(maskBit | 127);
            for (int i = 7; i >= 0; i--) b.write((int) (((long) len >>> (8 * i)) & 0xFF));
        }
        byte[] mk = mask ? randomBytes(4) : null;
        if (mask) b.write(mk, 0, 4);
        for (int i = 0; i < len; i++) {
            int v = payload[i] & 0xFF;
            if (mask) v ^= (mk[i & 3] & 0xFF);
            b.write(v);
        }
        return b.toByteArray();
    }

    public static final class Frame {
        public final boolean fin;
        public final int opcode;
        public final byte[] payload;
        Frame(boolean fin, int opcode, byte[] payload) {
            this.fin = fin;
            this.opcode = opcode;
            this.payload = payload;
        }
    }

    public static Frame readFrame(InputStream in) throws IOException {
        int a = in.read();
        int b = in.read();
        if (a < 0 || b < 0) return null;
        boolean fin = (a & 0x80) != 0;
        int opcode = a & 0x0F;
        boolean mask = (b & 0x80) != 0;
        long len = b & 0x7F;
        if (len == 126) {
            len = ((long) in.read() << 8) | in.read();
        } else if (len == 127) {
            len = 0;
            for (int i = 0; i < 8; i++) len = (len << 8) | in.read();
        }
        if (len < 0 || len > MAX_FRAME) throw new IOException("帧过大: " + len);
        byte[] mk = new byte[4];
        if (mask) {
            int off = 0;
            while (off < 4) {
                int n = in.read(mk, off, 4 - off);
                if (n < 0) throw new IOException("连接关闭");
                off += n;
            }
        }
        byte[] p = new byte[(int) len];
        int off = 0;
        while (off < p.length) {
            int n = in.read(p, off, p.length - off);
            if (n < 0) throw new IOException("连接关闭");
            off += n;
        }
        if (mask) for (int i = 0; i < p.length; i++) p[i] ^= mk[i & 3];
        return new Frame(fin, opcode, p);
    }

    // ---------------- HTTP 辅助 ----------------

    static String readHttpHead(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(512);
        int last4 = 0;
        while (true) {
            int c = in.read();
            if (c < 0) throw new IOException("握手响应为空");
            b.write(c);
            last4 = ((last4 << 8) | (c & 0xFF)) & 0xFFFFFFFF;
            if (last4 == 0x0D0A0D0A) break;
            if (b.size() > 8192) throw new IOException("握手响应过大");
        }
        return b.toString("UTF-8");
    }

    static String firstLine(String head) {
        if (head == null) return null;
        int i = head.indexOf('\r');
        return i < 0 ? head : head.substring(0, i);
    }

    static String headerValue(String head, String name) {
        if (head == null) return null;
        for (String line : head.split("\r\n")) {
            int i = line.indexOf(':');
            if (i <= 0) continue;
            if (line.substring(0, i).trim().equalsIgnoreCase(name)) {
                return line.substring(i + 1).trim();
            }
        }
        return null;
    }

    private static byte[] randomBytes(int n) {
        byte[] b = new byte[n];
        new java.security.SecureRandom().nextBytes(b);
        return b;
    }
}
