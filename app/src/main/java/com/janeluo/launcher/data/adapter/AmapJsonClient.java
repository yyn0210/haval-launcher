package com.janeluo.launcher.data.adapter;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;

import com.janeluo.launcher.util.L;

/**
 * 高德车机版 JSON 协议通道（库存 AutoNaviSendBroadcast 同源）。
 *
 * 灵控球 smali 实证：
 *  - 服务：com.autonavi.amapauto/com.autonavi.amapauto.protocol.service.JsonProtocolService
 *  - action：com.autonavi.amapauto.aidl.json_protocol_service
 *  - AIDL：com.autonavi.amapauto.aidl.IJsonProtocolInterface，事务 1 = a(author, json)
 *  - 回家/公司：{"needResponse":true,"protocolId":0,"requestAuthor":"ball",
 *      "messageType":"request","data":{"destType":0/1,"directNavi":0}}
 * 这是库存桌面真实使用的指令通道；旧 protocolId 6001/6002 广播仅作兜底。
 *
 * 服务不可用（模拟器/未装高德）时回调 false，由调用方走旧广播。
 */
public final class AmapJsonClient {
    private static final String PKG = "com.autonavi.amapauto";
    private static final String SERVICE = "com.autonavi.amapauto.protocol.service.JsonProtocolService";
    private static final String ACTION = "com.autonavi.amapauto.aidl.json_protocol_service";
    private static final String DESCRIPTOR = "com.autonavi.amapauto.aidl.IJsonProtocolInterface";
    private static final String AUTHOR = "com.autonavi.amapauto";

    public interface Callback { void onResult(boolean sent); }

    private static final AmapJsonClient INSTANCE = new AmapJsonClient();
    public static AmapJsonClient get() { return INSTANCE; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private Context app;
    private volatile IBinder binder;
    private boolean binding;
    private long bindStarted;
    private String pendingJson;
    private Callback pendingCb;

    private AmapJsonClient() {}

    public void attach(Context c) {
        if (app == null && c != null) app = c.getApplicationContext();
    }

    /** 发送一条 JSON 协议；服务未连接时先 bind，连接后补发 */
    public void request(String json, Callback cb) {
        if (json == null) {
            if (cb != null) cb.onResult(false);
            return;
        }
        IBinder b = binder;
        if (b != null && b.isBinderAlive() && send(b, json)) {
            if (cb != null) cb.onResult(true);
            return;
        }
        pendingJson = json;
        pendingCb = cb;
        ensureBound();
    }

    private void ensureBound() {
        if (app == null) { failPending(); return; }
        if (binding) {
            // bind 卡住（服务不存在/权限拒绝）时 4s 后放弃，交给调用方兜底
            if (SystemClock.elapsedRealtime() - bindStarted > 4000) {
                binding = false;
                failPending();
            }
            return;
        }
        binding = true;
        bindStarted = SystemClock.elapsedRealtime();
        Intent i = new Intent(ACTION);
        i.setComponent(new ComponentName(PKG, SERVICE));
        try {
            boolean ok = app.bindService(i, conn, Context.BIND_AUTO_CREATE);
            L.i("amap json bindService -> " + ok);
            if (!ok) {
                binding = false;
                failPending();
            }
        } catch (Throwable t) {
            binding = false;
            L.w("amap json bindService failed: " + t);
            failPending();
        }
    }

    /** AIDL 事务 1：a(String author, String json) */
    private boolean send(IBinder b, String json) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeString(AUTHOR);
            data.writeString(json);
            b.transact(1, data, reply, 0);
            reply.readException();
            L.i("amap json request: " + json);
            return true;
        } catch (Throwable t) {
            L.w("amap json transact failed: " + t);
            return false;
        } finally {
            try { reply.recycle(); } catch (Throwable ignored) {}
            try { data.recycle(); } catch (Throwable ignored) {}
        }
    }

    private void failPending() {
        final Callback cb = pendingCb;
        pendingCb = null;
        pendingJson = null;
        if (cb != null) main.post(() -> cb.onResult(false));
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            binding = false;
            binder = service;
            L.i("amap json service connected: " + name.flattenToShortString());
            final String json = pendingJson;
            final Callback cb = pendingCb;
            pendingJson = null;
            pendingCb = null;
            if (json != null) {
                boolean ok = send(service, json);
                if (cb != null) main.post(() -> cb.onResult(ok));
            }
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            binding = false;
            binder = null;
            L.w("amap json service disconnected: " + name.flattenToShortString());
        }
    };
}
