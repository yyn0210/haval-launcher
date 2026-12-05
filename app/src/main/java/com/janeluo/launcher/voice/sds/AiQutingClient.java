package com.janeluo.launcher.voice.sds;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.SystemClock;

import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 爱趣听（com.tencent.wecarflow）控制 SDK 客户端 —— 2026-11-20 实车验证可点歌。
 *
 * 协议来自原车桌面内置的 {@code com.tencent.wecarflow.controlsdk}：
 *  - bind {@code com.tencent.wecarflow/.launcherwidget.UpdateWidgetService}
 *    （action {@code com.tencent.wecarflow.service_init}）
 *  - 发 {@code Message.what=0x3f4}（semanticSearch），Bundle:
 *    where=1 / taskId="0" / from / semantic(JSON) / play_foreground / key_enable_tts
 *  - semantic 是 iFlytek 语义信封（爱趣听 vdex 内样例）：
 *    service=music, operation=play,
 *    semantic{domain:"music", intent:"play", query, slots[{name:"singer",
 *    type:"sys.music.singer", values:[{text, original_text}]}]}
 *
 * 实车结果：发送后爱趣听自动前台并播放「刘若英 - 当爱在靠近」。
 * 前置条件：爱趣听已安装且已绑定 QQ 音乐/微信账号。
 */
public final class AiQutingClient {
    private static final String PKG = "com.tencent.wecarflow";
    private static final String SERVICE = "com.tencent.wecarflow.launcherwidget.UpdateWidgetService";
    private static final String ACTION = "com.tencent.wecarflow.service_init";
    private static final int MSG_SEMANTIC_SEARCH = 0x3f4;

    private static final AiQutingClient INSTANCE = new AiQutingClient();

    public static AiQutingClient get() { return INSTANCE; }

    private Context app;
    private volatile boolean binding;
    private volatile IBinder binder;
    private volatile long connectedAt;

    private AiQutingClient() {}

    public void attach(Context c) {
        if (app == null && c != null) app = c.getApplicationContext();
    }

    public boolean available() { return binder != null; }

    /** 绑定爱趣听控制服务；失败返回 false（调用方走兜底）。 */
    public boolean ensureBound() {
        Context c = app;
        if (c == null) return false;
        if (binder != null) return true;
        if (binding) return waitConnected(1500L);
        binding = true;
        try {
            Intent i = new Intent(ACTION);
            i.setComponent(new ComponentName(PKG, SERVICE));
            boolean ok = c.bindService(i, conn, Context.BIND_AUTO_CREATE);
            VoiceProbe.log("媒体", "爱趣听 bindService -> " + ok);
            if (!ok) {
                binding = false;
                return false;
            }
        } catch (Throwable t) {
            binding = false;
            VoiceProbe.log("媒体", "爱趣听 bind 异常: " + t);
            return false;
        }
        return waitConnected(1500L);
    }

    /**
     * 点歌：发送 semanticSearch。返回 true 表示消息已交给爱趣听（不代表已出声，
     * 出声需调用方看 MediaSession 确认）。
     */
    public boolean play(String query, String artist, String song, String album) {
        if (!ensureBound() || binder == null) {
            VoiceProbe.log("媒体", "爱趣听服务不可用，点歌放弃");
            return false;
        }
        // 冷启动的服务需要一点时间初始化语义引擎。
        long age = SystemClock.elapsedRealtime() - connectedAt;
        if (age < 900L) {
            try { Thread.sleep(900L - age); } catch (InterruptedException ignored) {}
        }
        try {
            Bundle data = new Bundle();
            data.putInt("where", 1);
            data.putString("taskId", "0");
            data.putString("from", "com.gwm.dynamiclauncher");
            data.putString("semantic", buildSemantic(query, artist, song, album));
            data.putBoolean("play_foreground", true);
            data.putBoolean("key_enable_tts", false);

            Message msg = Message.obtain(null, MSG_SEMANTIC_SEARCH);
            msg.setData(data);
            msg.replyTo = new Messenger(new Handler(Looper.getMainLooper()) {
                @Override public void handleMessage(Message m) {
                    Bundle b = m.getData();
                    VoiceProbe.log("媒体", "爱趣听回调 what=" + m.what
                            + " " + LogPrivacy.textHint("result", b == null ? null : b.getString("semantic_result"))
                            + " match=" + (b == null ? -1 : b.getInt("semantic_match_code"))
                            + " " + LogPrivacy.textHint("replay", b == null ? null : b.getString("semantic_replay")));
                }
            });
            new Messenger(binder).send(msg);
            VoiceProbe.log("媒体", "爱趣听 semanticSearch: " + LogPrivacy.textHint("query", query));
            return true;
        } catch (Throwable t) {
            VoiceProbe.log("媒体", "爱趣听发送失败: " + t);
            return false;
        }
    }

    /** 构造爱趣听解析器要求的 iFlytek 语义信封。 */
    static String buildSemantic(String query, String artist, String song, String album) {
        try {
            JSONArray slots = new JSONArray();
            addSlot(slots, "singer", "sys.music.singer", artist);
            addSlot(slots, "song", "sys.music.song", song);
            addSlot(slots, "album", "sys.music.album", album);

            JSONObject sem = new JSONObject();
            sem.put("domain", "music");
            sem.put("intent", "play");
            sem.put("query", query == null ? "" : query);
            sem.put("session_complete", true);
            sem.put("slots", slots);

            JSONObject semJson = new JSONObject();
            semJson.put("candidate_semantic", new JSONArray());
            semJson.put("semantic", sem);
            semJson.put("semantic_logs", JSONObject.NULL);
            semJson.put("status", new JSONObject().put("code", 0).put("msg", "offline"));

            JSONObject root = new JSONObject();
            root.put("focus", "music");
            root.put("service", "music");
            root.put("operation", "play");
            root.put("answer", "");
            root.put("bCloudResult", false);
            root.put("bVoice2Semantic", true);
            root.put("common_card", JSONObject.NULL);
            root.put("content_type", 0);
            root.put("data", JSONObject.NULL);
            root.put("noscreen_answer", "");
            root.put("semantic", sem);
            root.put("semantic_json", semJson);
            root.put("speak_tips", "");
            root.put("template", JSONObject.NULL);
            root.put("text", "");
            root.put("tips", "");
            return root.toString();
        } catch (Throwable t) {
            return "{\"focus\":\"music\",\"service\":\"music\",\"operation\":\"play\"}";
        }
    }

    private static void addSlot(JSONArray slots, String name, String type, String text)
            throws Exception {
        if (text == null || text.trim().isEmpty()) return;
        JSONObject val = new JSONObject()
                .put("entity_source", 0)
                .put("original_text", text.trim())
                .put("text", text.trim());
        slots.put(new JSONObject()
                .put("name", name)
                .put("slot_struct", 1)
                .put("type", type)
                .put("values", new JSONArray().put(val)));
    }

    private boolean waitConnected(long ms) {
        long end = SystemClock.elapsedRealtime() + ms;
        while (binder == null && SystemClock.elapsedRealtime() < end) {
            try {
                Thread.sleep(50L);
            } catch (InterruptedException e) {
                return binder != null;
            }
        }
        return binder != null;
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            binding = false;
            binder = b;
            connectedAt = SystemClock.elapsedRealtime();
            VoiceProbe.log("媒体", "爱趣听控制服务已连接");
        }

        @Override public void onServiceDisconnected(ComponentName n) {
            binder = null;
            VoiceProbe.log("媒体", "爱趣听控制服务断开");
        }
    };
}
