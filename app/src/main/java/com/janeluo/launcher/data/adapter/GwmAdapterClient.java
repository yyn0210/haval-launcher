package com.janeluo.launcher.data.adapter;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;

import com.janeluo.launcher.util.L;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 车机 adapter 键值总线客户端 — 自 com.gwm.dynamiclauncher 包内 GwmAdapterClient v1.0.6
 * 整类移植（自包含、无 UI 依赖）。线路协议逐字节对齐原实现（extraction-vehicle.md §5）：
 *
 * 服务端 AIDL 描述符 com.gwm.android.adapter.IGwmAdapterService，事务码：
 *   1 String[]  c(RequestData)                       — 取多值
 *   2 boolean   b(RequestData)                       — 写多值
 *   3 boolean   a(String key,String[] vals,listener) — 带初值订阅
 *   4 boolean   a(String key,IDataChangedListener)   — 单键订阅
 *   5 String    a(RequestData)                       — 取单值
 *   6 Bundle    e(RequestData)                       — Bundle 取值
 *   7 Bundle    d(RequestData)                       — Bundle 取值（强刷）
 * RequestData Parcel 写序：writeString(pkg)→writeStringArray(ids)→writeStringArray(values)
 *                          →writeInt(sync)→writeBundle(bundle)。
 * 回调 AIDL 描述符 com.gwm.android.adapter.IDataChangedListener，TRANSACTION_onChanged=1。
 *
 * 服务端点链：gwm_adapter（bind action com.gwm.intent.action.ADAPTER_SERVICE_START）
 *            → gwm_adapter_sys（ServiceManager 反射）；
 * startService 拉活 action：gwm.android.intent.action.START_ADAPTER_SERVICE。
 */
public final class GwmAdapterClient {

    public interface ServiceStateListener {
        void onServiceConnected();
        void onServiceDisconnected();
    }

    public interface DataChangeListener {
        /** 键值变更（无附加 Bundle 的便捷回调） */
        void onChanged(String key, String value);
        /** 带附加 Bundle 的回调，默认空实现 */
        void onChanged(String key, String value, Bundle extra);
    }

    // ---- 协议常量（不得改动） ----
    private static final String DESC_SERVICE = "com.gwm.android.adapter.IGwmAdapterService";
    private static final String DESC_LISTENER = "com.gwm.android.adapter.IDataChangedListener";
    private static final int CODE_GET_MULTI = 1;     // String[] c(RequestData)
    private static final int CODE_SET = 2;           // boolean b(RequestData)
    private static final int CODE_SUBSCRIBE_VALUES = 3;
    private static final int CODE_SUBSCRIBE = 4;
    private static final int CODE_GET_ONE = 5;
    private static final int CODE_GET_BUNDLE = 6;
    private static final int CODE_GET_BUNDLE_FORCE = 7;
    private static final int TRANSACTION_ON_CHANGED = 1;

    public static final String ACTION_ADAPTER_START = "com.gwm.intent.action.ADAPTER_SERVICE_START";
    public static final String ACTION_START_ADAPTER_SERVICE = "gwm.android.intent.action.START_ADAPTER_SERVICE";
    private static final String ADAPTER_PACKAGE = "com.gwm.android.adapter";
    private static final String[] DEFAULT_SERVERS = {"gwm_adapter", "gwm_adapter_sys"};

    private static final GwmAdapterClient sInstance = new GwmAdapterClient();

    public static GwmAdapterClient getInstance() { return sInstance; }

    // ---- 状态 ----
    private Context mContext;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final ConcurrentHashMap<String, ListenerSet> mListeners = new ConcurrentHashMap<>();
    private final Map<String, ServiceStateListener> mStateListeners = new ConcurrentHashMap<>();
    private final ListenerStub mBinderStub = new ListenerStub();
    private volatile IBinder mRemote;
    private volatile boolean mConnected;
    private boolean mInited;
    private int mActiveServer = -1;

    /** 数据探针：所有经 adapter 取到/回读的键值最近值（只读快照，便于实车比对）。 */
    private static final ConcurrentHashMap<String, String> sRawTap = new ConcurrentHashMap<>();

    public static Map<String, String> rawKeyValues() { return new TreeMap<>(sRawTap); }

    private static void tapRaw(String key, String value) {
        if (key == null) return;
        if (value == null) sRawTap.remove(key);
        else sRawTap.put(key, value);
    }

    private static final class ListenerSet {
        final String[] keys;
        final DataChangeListener listener;
        ListenerSet(String[] keys, DataChangeListener l) { this.keys = keys; this.listener = l; }
    }

    private GwmAdapterClient() {}

    /** 初始化（幂等） */
    public synchronized void init(Context context) {
        if (mInited) return;
        mInited = true;
        mContext = context.getApplicationContext();
        L.i("GwmAdapterClient Init version: 1.0.6-port");
    }

    /**
     * 连接 adapter 服务（按 serverId 链依次尝试；null 用默认链）。
     * 绑定失败不抛出 — 由 isServiceConnected/getData null 驱动上层降级。
     */
    public void connectServer(String[] serverIds, ServiceStateListener listener) {
        init(null == mContext ? null : mContext);
        if (listener != null) mStateListeners.put("caller", listener);
        String[] chain = (serverIds == null || serverIds.length == 0) ? DEFAULT_SERVERS : serverIds;
        for (int i = 0; i < chain.length; i++) {
            if (tryConnect(chain[i])) { mActiveServer = i; return; }
        }
        L.w("connectServer error, all servers failed: " + java.util.Arrays.toString(chain));
        // 兜底：startService 拉活后延迟重试一次
        tryStartService();
        mMain.postDelayed(() -> {
            for (String s : DEFAULT_SERVERS) if (tryConnect(s)) return;
        }, 3000);
    }

    private boolean tryConnect(String serverId) {
        if ("gwm_adapter_sys".equals(serverId)) return trySystemService();
        return tryBindService();
    }

    private boolean tryBindService() {
        if (mContext == null) return false;
        Intent it = new Intent(ACTION_ADAPTER_START).setPackage(ADAPTER_PACKAGE);
        try {
            mConnected = mContext.bindService(it, mConnection, Context.BIND_AUTO_CREATE);
        } catch (Throwable t) {
            L.e("bind " + ACTION_ADAPTER_START, t);
            mConnected = false;
        }
        if (!mConnected) {
            // 无包名约束的次选
            try {
                mConnected = mContext.bindService(new Intent(ACTION_ADAPTER_START), mConnection, Context.BIND_AUTO_CREATE);
            } catch (Throwable t) {
                L.e("bind(action-only)", t);
                mConnected = false;
            }
        }
        if (mConnected) {
            L.i("connected: gwm_adapter");
            notifyConnected();
        }
        return mConnected;
    }

    private boolean trySystemService() {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Method get = sm.getMethod("getService", String.class);
            String[] names = {"gwm_adapter", "com.gwm.android.adapter"};
            for (String n : names) {
                IBinder b = (IBinder) get.invoke(null, n);
                if (b != null) {
                    mRemote = b;
                    mConnected = true;
                    L.i("connected: gwm_adapter_sys via " + n);
                    notifyConnected();
                    return true;
                }
            }
        } catch (Throwable t) {
            L.e("ServiceManager probe", t);
        }
        return false;
    }

    private void tryStartService() {
        if (mContext == null) return;
        try {
            mContext.startService(new Intent(ACTION_START_ADAPTER_SERVICE).setPackage(ADAPTER_PACKAGE));
        } catch (Throwable t) {
            L.w("startService wake: " + t.getMessage());
        }
    }

    private final ServiceConnection mConnection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            mRemote = service;
            mConnected = true;
            L.i("adapter service connected: " + name);
            reRegisterAll();
            notifyConnected();
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            mConnected = false;
            mRemote = null;
            L.w("adapter service disconnected: " + name);
            notifyDisconnected();
            mMain.postDelayed(() -> { if (!mConnected) tryConnect(DEFAULT_SERVERS[0]); }, 5000);
        }
    };

    private void notifyConnected() { for (ServiceStateListener l : mStateListeners.values()) safe(() -> l.onServiceConnected()); }
    private void notifyDisconnected() { for (ServiceStateListener l : mStateListeners.values()) safe(() -> l.onServiceDisconnected()); }

    private static void safe(Runnable r) { try { r.run(); } catch (Throwable t) { L.e("listener", t); } }

    public boolean isServiceConnected() { return mConnected && mRemote != null; }

    /** 数据探针：当前连上的服务端（gwm_adapter / gwm_adapter_sys / none）。 */
    public String activeServer() {
        int i = mActiveServer;
        return i >= 0 && i < DEFAULT_SERVERS.length ? DEFAULT_SERVERS[i] : "none";
    }

    public void disconnectServer(String serverId) {
        if (mContext != null && "gwm_adapter".equals(serverId)) {
            try { mContext.unbindService(mConnection); } catch (Throwable ignored) {}
        }
        mConnected = false;
        mRemote = null;
    }

    public void registerServiceStateListener(ServiceStateListener l) { if (l != null) mStateListeners.put(String.valueOf(l.hashCode()), l); }
    public void unregisterServiceStateListener(ServiceStateListener l) { if (l != null) mStateListeners.values().remove(l); }

    // ================= 数据面 =================

    /** 同步取单值；服务不可用返回 null（驱动 R1 降级） */
    public String getData(String key) {
        if (!checkReady("getData")) return null;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            writeRequestData(data, mContext != null ? mContext.getPackageName() : "unknown",
                    new String[]{key}, null, 1, null);
            mRemote.transact(CODE_GET_ONE, data, reply, 0);
            reply.readException();
            String v = reply.readString();
            tapRaw(key, v);
            return v;
        } catch (Throwable t) {
            L.e("getData " + key, t);
            return null;
        } finally { data.recycle(); reply.recycle(); }
    }

    /** 同步取多值；返回与 keys 等长数组（失败项 null） */
    public String[] getData(String[] keys) {
        if (!checkReady("getData[]")) return new String[keys == null ? 0 : keys.length];
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            writeRequestData(data, mContext != null ? mContext.getPackageName() : "unknown", keys, null, 1, null);
            mRemote.transact(CODE_GET_MULTI, data, reply, 0);
            reply.readException();
            String[] values = reply.createStringArray();
            if (keys != null && values != null) {
                for (int i = 0; i < keys.length && i < values.length; i++) tapRaw(keys[i], values[i]);
            }
            return values;
        } catch (Throwable t) {
            L.e("getData[]", t);
            return new String[keys == null ? 0 : keys.length];
        } finally { data.recycle(); reply.recycle(); }
    }

    /** 强刷取值（Bundle 形态） */
    public Bundle getDataForcely(String key) {
        if (!checkReady("getDataForcely")) return null;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            writeRequestData(data, mContext != null ? mContext.getPackageName() : "unknown",
                    new String[]{key}, null, 1, null);
            mRemote.transact(CODE_GET_BUNDLE_FORCE, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0 ? Bundle.CREATOR.createFromParcel(reply) : null;
        } catch (Throwable t) {
            L.e("getDataForcely " + key, t);
            return null;
        } finally { data.recycle(); reply.recycle(); }
    }

    /** 异步取值（一次性回调走 IDataChangedListener 通道） */
    public void getData(String key, Bundle bundle, IBinder oneShotListener) {
        if (!checkReady("getData(cb)")) return;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            writeRequestData(data, mContext != null ? mContext.getPackageName() : "unknown",
                    new String[]{key}, null, 0, bundle);
            if (oneShotListener != null) data.writeStrongBinder(oneShotListener);
            mRemote.transact(CODE_GET_ONE, data, reply, 0);
            reply.readException();
        } catch (Throwable t) {
            L.e("getData(cb) " + key, t);
        } finally { data.recycle(); reply.recycle(); }
    }

    /** 写键值（fire-and-forget） */
    public boolean setData(String key, String value) { return setData(key, value, null); }

    public boolean setData(String key, String value, Bundle extra) {
        if (!checkReady("setData")) return false;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            writeRequestData(data, mContext != null ? mContext.getPackageName() : "unknown",
                    new String[]{key}, new String[]{value}, 0, extra);
            mRemote.transact(CODE_SET, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0;
        } catch (Throwable t) {
            L.e("setData " + key, t);
            return false;
        } finally { data.recycle(); reply.recycle(); }
    }

    /** 同步写键值（带回读语义） */
    public Bundle setDataSync(String key, String value) {
        if (!checkReady("setDataSync")) return null;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            writeRequestData(data, mContext != null ? mContext.getPackageName() : "unknown",
                    new String[]{key}, new String[]{value}, 1, null);
            mRemote.transact(CODE_SET, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0 ? Bundle.CREATOR.createFromParcel(reply) : null;
        } catch (Throwable t) {
            L.e("setDataSync " + key, t);
            return null;
        } finally { data.recycle(); reply.recycle(); }
    }

    /** 注册键值变更监听；对每个 key 发起 code 4 订阅 */
    public boolean registerDataChangeListener(String[] keys, DataChangeListener listener) {
        if (keys == null || keys.length == 0 || listener == null) {
            L.w("registerDataChangeListener para error, return");
            return false;
        }
        ListenerSet set = new ListenerSet(keys, listener);
        for (String k : keys) mListeners.put(k, set);
        return subscribe(keys);
    }

    private boolean subscribe(String[] keys) {
        if (!checkReady("subscribe")) return false;
        boolean all = true;
        for (String key : keys) {
            Parcel data = Parcel.obtain(), reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESC_SERVICE);
                data.writeString(key);
                data.writeStrongBinder(mBinderStub);
                mRemote.transact(CODE_SUBSCRIBE, data, reply, 0);
                reply.readException();
                if (reply.readInt() == 0) all = false;
            } catch (Throwable t) {
                L.e("subscribe " + key, t);
                all = false;
            } finally { data.recycle(); reply.recycle(); }
        }
        return all;
    }

    private void reRegisterAll() {
        if (mListeners.isEmpty()) return;
        String[] keys = mListeners.keySet().toArray(new String[0]);
        subscribe(keys);
        L.i("re-registered " + keys.length + " keys");
    }

    public boolean unregisterDataChangeListener(DataChangeListener listener) {
        if (listener == null) return false;
        boolean removed = mListeners.values().removeIf(s -> s.listener == listener);
        // 协议未提供退订事务码 — 仅本地摘除（与原实现行为一致）
        return removed;
    }

    // ================= Binder 传输细节 =================

    /** RequestData parcel：writeString(pkg)→writeStringArray(ids)→writeStringArray(values)→writeInt(sync)→writeBundle(bundle) */
    private static void writeRequestData(Parcel data, String pkg, String[] ids, String[] values, int sync, Bundle bundle) {
        data.writeInterfaceToken(DESC_SERVICE);
        data.writeString(pkg);
        data.writeStringArray(ids);
        data.writeStringArray(values);
        data.writeInt(sync);
        if (bundle != null) data.writeBundle(bundle);
        else data.writeInt(-1); // writeBundle(null) 会写空 bundle；保持与原实现一致的占位
    }

    /**
     * IDataChangedListener 服务端 Stub（描述符/事务码/Parcel 布局逐字节对齐原 AIDL）。
     * onTransact code=1：enforceInterface→readString key→readString value→readInt(0=null 否则 readBundle)
     * →onChanged→reply.writeString(DESCRIPTOR)→true。
     */
    private final class ListenerStub extends android.os.Binder {
        ListenerStub() { attachInterface(null, DESC_LISTENER); }
        @Override public boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            switch (code) {
                case INTERFACE_TRANSACTION: {
                    reply.writeString(DESC_LISTENER);
                    return true;
                }
                case TRANSACTION_ON_CHANGED: {
                    data.enforceInterface(DESC_LISTENER);
                    String key = data.readString();
                    String value = data.readString();
                    Bundle extra;
                    if (0 != data.readInt()) extra = data.readBundle();
                    else extra = null;
                    dispatch(key, value, extra);
                    reply.writeString(DESC_LISTENER);
                    return true;
                }
                default: return super.onTransact(code, data, reply, flags);
            }
        }
    }

    private void dispatch(final String key, final String value, final Bundle extra) {
        if (key == null) return;
        tapRaw(key, value);
        Runnable r = () -> {
            ListenerSet set = mListeners.get(key);
            if (set == null) return;
            try { set.listener.onChanged(key, value); } catch (Throwable ignored) {}
            try { set.listener.onChanged(key, value, extra); } catch (Throwable ignored) {}
        };
        if (Looper.myLooper() == Looper.getMainLooper()) r.run(); else mMain.post(r);
    }

    private boolean checkReady(String op) {
        if (!mConnected || mRemote == null) {
            L.w(op + ": adapter not connected");
            return false;
        }
        return true;
    }

    /** 读取车型静态配置兜底（SYS-11 persist.vendor.gwm.cfg.*，SystemProperties 为隐藏 API 走反射） */
    public static String sysProp(String name, String def) {
        try {
            Class<?> cls = Class.forName("android.os.SystemProperties");
            return (String) cls.getMethod("get", String.class, String.class).invoke(null, name, def);
        } catch (Throwable t) {
            return def;
        }
    }
}
