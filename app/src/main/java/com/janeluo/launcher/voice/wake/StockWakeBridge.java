package com.janeluo.launcher.voice.wake;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;

import com.janeluo.launcher.voice.VoiceConfig;
import com.janeluo.launcher.voice.VoiceProbe;

import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 复用原车讯飞 IVW 唤醒引擎（A13）：不自研 KWS，只接管唤醒事件。
 *
 * 两条候选通道：
 *  ⑤ 广播 {@code com.iflytek.autofly.WAKEUP_PROPERTY}——SpeechHMI 自己的 WakeupBroadcastReceiver
 *     也监听它；若发送方未指定包名，本接收器可收到。
 *  ⑥ binder {@code com.iflytek.auto.speechclient.sdk.ivw.MvwAdapterService}
 *     （action 同名）→ ICustomMvwAidlService.registerMvwSession。
 *
 * ⑥ 的 AIDL 未随 APK 提供，这里用"描述符 + 单一注册事务"的保守实现：
 *  - 监听端用 Binder.onTransact 接收任意事务号即视为唤醒（只读，不依赖方法表）；
 *  - 注册端在后台线程发一次 transact(1)，失败/超时只记录并禁用该通道，
 *    不会重试、不影响 ⑤ 与按键唤醒。
 * 两条通道都拿不到事件时，诊断日志保留原始广播过滤结果与绑定异常（验收要求）。
 */
public final class StockWakeBridge {
    public static final String ACTION_WAKEUP = "com.iflytek.autofly.WAKEUP_PROPERTY";
    public static final String ACTION_MVW = "com.iflytek.auto.speechclient.sdk.ivw.MvwAdapterService";
    private static final String MVW_PKG = "com.iflytek.cutefly.speechclient.hmi";
    private static final String MVW_SERVICE = "com.iflytek.auto.speechclient.sdk.ivw.MvwAdapterService";
    private static final String MVW_LISTENER_DESC =
            "com.iflytek.adapter.custommvwservice.ICustomMvwAidlListener";
    private static final String MVW_SERVICE_DESC =
            "com.iflytek.adapter.custommvwservice.ICustomMvwAidlService";

    private final Context ctx;
    private final VoiceConfig cfg;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "voice-mvw");
        t.setDaemon(true);
        return t;
    });

    private BroadcastReceiver wakeReceiver;
    private boolean broadcastRegistered;
    private boolean mvwBound;
    private volatile IBinder mvwBinder;
    private final MvwListener mvwListener = new MvwListener();
    private volatile boolean mvwRegistered;
    private String wakeWord = "";
    private volatile Runnable stateListener;

    public StockWakeBridge(Context c, VoiceConfig config) {
        ctx = c.getApplicationContext();
        cfg = config;
    }

    public void setWakeWord(String word) { wakeWord = word == null ? "" : word; }

    public void setStateListener(Runnable r) { stateListener = r; }

    private void notifyState() {
        Runnable r = stateListener;
        if (r != null) r.run();
    }

    public void start() {
        startBroadcast();
        startMvw();
    }

    public void stop() {
        if (broadcastRegistered) {
            try { ctx.unregisterReceiver(wakeReceiver); } catch (Throwable ignored) {}
            broadcastRegistered = false;
        }
        if (mvwBound) {
            try { ctx.unbindService(mvwConn); } catch (Throwable ignored) {}
            mvwBound = false;
        }
    }

    /** 供 HardKeyProbe 汇总真实通道状态（{@code wakeBc=ok mvw=bound}）。 */
    public String channelFlags() {
        return (broadcastRegistered ? "ok" : "no") + "/" + (mvwRegistered ? "ok" : mvwBound ? "bound" : "no");
    }

    public String statusSummary() {
        return "wakeBc=" + (broadcastRegistered ? "ok" : "no")
                + " mvw=" + (mvwRegistered ? "ok" : mvwBound ? "bound" : "no");
    }

    // ---------------- ⑤ 原车唤醒广播 ----------------
    private void startBroadcast() {
        if (!HardKeyChannel.enabled(cfg, HardKeyChannel.STOCK_WAKE_BROADCAST)) return;
        try {
            wakeReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    if (intent == null || !ACTION_WAKEUP.equals(intent.getAction())) return;
                    if (!HardKeyChannel.enabled(cfg, HardKeyChannel.STOCK_WAKE_BROADCAST)) return;
                    String extras = dumpExtras(intent.getExtras());
                    String word = extractWord(intent.getExtras());
                    VoiceProbe.channel("通道⑤ WAKEUP_PROPERTY", extras,
                            word.isEmpty() ? "" : "word=" + word);
                    WakeManager.get().wake(WakeManager.SOURCE_STOCK_WAKE,
                            "广播 word=" + (word.isEmpty() ? wakeWord : word) + " " + extras);
                }
            };
            IntentFilter f = new IntentFilter(ACTION_WAKEUP);
            f.setPriority(1000);
            ctx.registerReceiver(wakeReceiver, f);
            broadcastRegistered = true;
            VoiceProbe.log("通道⑤ 原车唤醒", "已注册 " + ACTION_WAKEUP);
            notifyState();
        } catch (Throwable t) {
            broadcastRegistered = false;
            VoiceProbe.log("通道⑤ 原车唤醒", "注册失败: " + t);
        }
    }

    /** 唤醒词可能在 extras 的多种键下；找不到就退回设置里的当前词。 */
    private static String extractWord(Bundle b) {
        if (b == null) return "";
        for (String key : b.keySet()) {
            String k = key.toLowerCase();
            if (k.contains("word") || k.contains("keyword") || k.contains("content")
                    || k.contains("text") || k.contains("ivw")) {
                Object v = b.get(key);
                if (v instanceof String && !((String) v).isEmpty()) return (String) v;
            }
        }
        return "";
    }

    private static String dumpExtras(Bundle b) {
        if (b == null) return "extras=null";
        Set<String> keys = b.keySet();
        StringBuilder sb = new StringBuilder("extras{");
        int n = 0;
        for (String k : keys) {
            if (n++ > 8) { sb.append("…"); break; }
            Object v = b.get(k);
            String s = v == null ? "null" : String.valueOf(v);
            if (s.length() > 60) s = s.substring(0, 60) + "…";
            sb.append(k).append('=').append(s).append(' ');
        }
        return sb.append('}').toString();
    }

    // ---------------- ⑥ MVW 唤醒适配器 ----------------
    private void startMvw() {
        if (!HardKeyChannel.enabled(cfg, HardKeyChannel.MVW_ADAPTER)) return;
        try {
            Intent i = new Intent(ACTION_MVW);
            i.setComponent(new ComponentName(MVW_PKG, MVW_SERVICE));
            boolean ok = ctx.bindService(i, mvwConn, Context.BIND_AUTO_CREATE);
            mvwBound = ok;
            VoiceProbe.log("通道⑥ MVW", "bindService -> " + ok);
            if (!ok) {
                main.postDelayed(() -> VoiceProbe.log("通道⑥ MVW",
                        "绑定失败（原车语音未安装/被禁用），唤醒仍可由按键通道完成"), 300L);
            }
        } catch (Throwable t) {
            mvwBound = false;
            VoiceProbe.log("通道⑥ MVW", "绑定异常: " + t);
        }
    }

    private final ServiceConnection mvwConn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            mvwBinder = service;
            VoiceProbe.log("通道⑥ MVW", "已连接 " + name.flattenToShortString()
                    + " desc=" + safeDescriptor(service));
            notifyState();
            registerMvw(service);
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            mvwBinder = null;
            mvwRegistered = false;
            VoiceProbe.log("通道⑥ MVW", "断开");
        }
    };

    private static String safeDescriptor(IBinder b) {
        try {
            String d = b.getInterfaceDescriptor();
            return d == null ? "null" : d;
        } catch (Throwable t) {
            return "err:" + t;
        }
    }

    /**
     * 注册监听。AIDL 事务表未知，只发一次事务 1（AIDL 里第一个声明的方法），
     * 并且把监听 Binder 与客户端标识放在最前面，多余数据会被 AIDL 忽略。
     */
    private void registerMvw(final IBinder service) {
        worker.execute(() -> {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(MVW_SERVICE_DESC);
                data.writeStrongBinder(mvwListener);
                data.writeString("com.janeluo.launcher");
                boolean done = service.transact(1, data, reply, 0);
                if (done) {
                    try { reply.readException(); } catch (Throwable ignored) {}
                    mvwRegistered = true;
                    VoiceProbe.log("通道⑥ MVW", "registerMvwSession 已发送（事务 1）");
                    notifyState();
                } else {
                    VoiceProbe.log("通道⑥ MVW", "registerMvwSession 被拒绝");
                }
            } catch (Throwable t) {
                mvwRegistered = false;
                VoiceProbe.log("通道⑥ MVW", "注册失败（接口不匹配即视为不可用）: " + t);
            } finally {
                try { reply.recycle(); } catch (Throwable ignored) {}
                try { data.recycle(); } catch (Throwable ignored) {}
            }
        });
    }

    /** 监听端：任意事务都当作唤醒回调，只读参数用于日志。 */
    private final class MvwListener extends Binder {
        MvwListener() { attachInterface(null, MVW_LISTENER_DESC); }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            // 特殊事务（描述符查询/DUMP/PING）不是唤醒回调，必须放行给 Binder 处理
            if (code == INTERFACE_TRANSACTION || code == DUMP_TRANSACTION || code == PING_TRANSACTION) {
                try {
                    return super.onTransact(code, data, reply, flags);
                } catch (android.os.RemoteException e) {
                    return false;
                }
            }
            if (!HardKeyChannel.enabled(cfg, HardKeyChannel.MVW_ADAPTER)) {
                VoiceProbe.log("通道⑥ MVW", "通道已关闭，忽略回调 code=" + code);
                return true;
            }
            String detail = "code=" + code;
            try {
                if (data != null) data.enforceInterface(MVW_LISTENER_DESC);
            } catch (Throwable ignored) {}
            VoiceProbe.channel("通道⑥ MVW", detail, "回调 → 唤醒");
            WakeManager.get().wake(WakeManager.SOURCE_STOCK_WAKE,
                    "MvwAdapterService 回调 " + detail + " word=" + wakeWord);
            return true;
        }
    }
}
