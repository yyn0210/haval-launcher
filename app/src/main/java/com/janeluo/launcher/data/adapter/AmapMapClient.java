package com.janeluo.launcher.data.adapter;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.Surface;

import com.autosimilarwidget.view.IAutoSimilarWidgetViewService;
import com.autosimilarwidget.view.IAutoWidgetStateProvider;
import com.janeluo.launcher.util.L;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 高德车机版多屏地图渲染通道（原包 blsdkconnectlib/V3MapLinkManager 的等价实现）：
 * bindService 到 com.autonavi.amapauto/…AutoSimilarWidgetService，把桌面侧 TextureView 的
 * Surface 交给地图进程渲染；onWidgetFirstFrameDrawn 表示地图首帧已出。
 * 通道不可用（未装多屏版高德/服务被禁用/绑定失败）时由调用方保留降级示意图。
 *
 * 生命周期对齐库存 ActualTimeMapV3Controller：
 * - bindSurface（TextureView 可用）→ 挂 Surface；
 * - Activity pause → removedSurface（渲染层撤掉，Surface 对象留着）；
 * - Activity resume → remove → 300ms → add（linkLoad 语义），逼高德重建渲染层。
 * 库存同样只在生命周期事件上做这一轮重挂，不设定时器反复重挂。
 */
public final class AmapMapClient {
    private static final String PKG = "com.autonavi.amapauto";
    private static final String SERVICE = "com.autonavi.amapauto.adapter.internal.widget.AutoSimilarWidgetService";

    /** 旧版多屏协议 NaviType（参考 APK 9.5 使用）；V3 固件请用下面的 *_DYNAMIC */
    public static final int TYPE_1X2 = 0;
    public static final int TYPE_3X2 = 1;

    /**
     * V3 固件（高德 7.1.7）实际使用的 mod type：原桌面
     * ActualTimeMapV3Controller.checkNaviCardType() 返回值 —— 1×2=4、3×2=5
     * （A_MAP_1X2_DYNAMIC_MOD_INFO / A_MAP_3X2_DYNAMIC_MOD_INFO）。
     * 传旧的 1 会被地图当作 1×2 小卡处理，实车表现为地图区域外多出一个持续闪烁的框。
     */
    public static final int TYPE_1X2_DYNAMIC = 4;
    public static final int TYPE_3X2_DYNAMIC = 5;

    /** 绑定失败重试节奏（只重连服务，不动已挂的 Surface） */
    private static final long RETRY_BIND_MS = 2500;
    /**
     * Surface 重挂间隔：库存 linkLoad 为 delay(250) → remove → delay(250) → add，
     * 这里取 300ms。高德侧 removedSurface 有 <1000ms 反抖保护，addSurface 对同一
     * Surface 去重，所以只在生命周期事件/确认停滞时做一轮，绝不定时反复重挂。
     */
    private static final long REMOVE_TO_ADD_MS = 300;
    /** 附着后首帧等待上限：超过仍无帧且引擎在跑，才做一轮重挂 */
    private static final long FIRST_FRAME_TIMEOUT_MS = 8000;
    /** 导航中（画面本应持续更新）连续无帧，判定为渲染停滞。取 30s：停车/GPS 丢失时
     *  地图本身可能长时间不出新帧，宁可晚一点恢复，也不要制造定时重挂。 */
    private static final long STALL_TIMEOUT_MS = 30000;
    /** 帧监控节奏（只在停下时才向高德 isMapRunning 发一次 binder 调用） */
    private static final long WATCH_INTERVAL_MS = 3000;
    /** 每次附着最多重挂次数：超过就等下一个生命周期事件，避免把渲染层推进僵死态 */
    private static final int MAX_STALL_RECOVERIES = 2;

    public interface Listener {
        /** 地图服务连接态变化（主线程回调） */
        void onMapServiceChanged(boolean connected);
        /** 地图首帧已渲染（主线程回调）；调用方据此撤掉降级示意图 */
        void onMapFirstFrame();
    }

    /**
     * 由导航卡注入的「是否该有帧」判断。
     * 实车实测高德 isMapRunning 在服务连接时就是 false、但地图照常出帧，
     * 不能拿它当恢复门；恢复只看这两件事：卡片在屏、画面本应更新。
     */
    public interface FrameExpectation {
        /** 导航中：地图画面本应持续更新（静止地图长时间不出帧是正常的） */
        boolean isNavigating();
        /** 卡片是否真的画在屏幕上（别的页里的 TextureView 不绘制、也不回调出帧） */
        boolean isVisible();
    }

    private static final AmapMapClient INSTANCE = new AmapMapClient();
    public static AmapMapClient get() { return INSTANCE; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    private Context app;
    private volatile IAutoSimilarWidgetViewService service;
    private volatile boolean binding;
    private Boolean servicePresent;
    private long serviceCheckedAt;
    private int bindFailures;

    private Surface surface;
    private int surfaceType = TYPE_3X2_DYNAMIC;
    /** 本次附着是否已经出过帧（纹理更新或首帧回调任一到即算） */
    private volatile boolean firstFrame;
    private long surfaceSince;
    /** 最后一帧时间（诊断/probe 从其它线程读，用 volatile 保证 64 位读一致） */
    private volatile long lastFrameAt;
    /** 本次附着累计收到的纹理帧数（诊断：0 = 高德从未出帧） */
    private volatile int frameCount;
    /** 本次附着回合内的帧数（用于区分「首帧未到」和「出帧后停滞」） */
    private int sessionFrames;
    /** 本次附着已重挂次数，出帧/前后台切换后重置 */
    private int stallRecoveries;
    private boolean stallExhaustedLogged;
    private Runnable watch;
    /** 下一次允许调 isMapRunning 的时间（binder 调用限频，避免卡死时拖住主线程） */
    private long nextEngineCheckAt;
    /** 最近一次 isMapRunning 结果（仅诊断日志用） */
    private boolean lastEngineUp;
    private volatile FrameExpectation frameExpectation;
    /** 首页是否在前台：后台不挂 Surface（库存 linkLoad 的 isInForeground 门） */
    private volatile boolean foreground = true;

    /** 已成功下发 addSurface 的会话，避免重复 add 在地图侧叠出多个渲染层 */
    private Surface addedSurface;
    private int addedType = -1;
    private IAutoSimilarWidgetViewService addedService;

    private AmapMapClient() {}

    public void attach(Context c) {
        if (app == null && c != null) app = c.getApplicationContext();
    }

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** 服务已连接（地图纹理可送达） */
    public boolean available() { return service != null; }

    /** 车机上是否声明了多屏地图服务（不触发绑定；供点击文案/诊断使用） */
    public boolean servicePresent() {
        if (app == null) return false;
        long now = SystemClock.elapsedRealtime();
        // 命中缓存：存在则一直有效；不存在 10s 后重查（兼容开机早期 PackageManager 未就绪/后装地图）
        if (servicePresent != null && (servicePresent || now - serviceCheckedAt < 10000)) {
            return servicePresent;
        }
        serviceCheckedAt = now;
        try {
            Intent i = new Intent().setComponent(new ComponentName(PKG, SERVICE));
            servicePresent = app.getPackageManager().resolveService(i, 0) != null;
            if (servicePresent) {
                try {
                    L.i("amap multi-screen service ok, version="
                            + app.getPackageManager().getPackageInfo(PKG, 0).versionName);
                } catch (Throwable ignored) {}
            } else {
                L.i("amap multi-screen service absent — map texture unavailable");
            }
        } catch (Throwable t) {
            servicePresent = false;
            L.e("amap resolveService", t);
        }
        return servicePresent;
    }

    public boolean isMapRunning() {
        IAutoSimilarWidgetViewService s = service;
        if (s == null) return false;
        try {
            return s.isMapRunning();
        } catch (Throwable t) {
            L.e("amap isMapRunning", t);
            return false;
        }
    }

    public void setFrameExpectation(FrameExpectation e) {
        frameExpectation = e;
    }

    /**
     * 首页前后台。后台：撤掉渲染层（Surface 对象保留）；
     * 前台：remove → 300ms → add 重挂一轮 —— 高德在窗口不可见期间会停止出帧，
     * 不重挂的话回桌面会一直停在最后一帧（实车偶发地图冻住的根因）。
     */
    public void setForeground(boolean fg) {
        if (foreground == fg) return;
        foreground = fg;
        L.i("amap foreground=" + fg);
        IAutoSimilarWidgetViewService svc = service;
        if (!fg) {
            // 诊断：本次在前台期间一共收到多少纹理帧、最后一帧多久之前（0 帧说明
            // onSurfaceTextureUpdated 没在计数，停滞看门狗就是瞎的）；顺带记录
            // 恢复条件（在屏 + 导航中）的实时取值，便于实车核对。
            L.i("amap pause: frames=" + frameCount + " age=" + lastFrameAgeMs() + "ms"
                    + " visible=" + framesVisible() + " nav=" + framesExpected());
            stopWatch();
            if (svc != null && addedSurface != null) {
                removeSurface(svc, addedSurface, addedType >= 0 ? addedType : surfaceType);
            }
            return;
        }
        stallRecoveries = 0;
        stallExhaustedLogged = false;
        Surface s = surface;
        if (svc == null) {
            ensureBound();
            return;
        }
        if (s == null || !s.isValid()) return;
        // 无条件先撤再挂：高德对 removedSurface 有反抖保护，后台撤的那次可能被忽略，
        // 此时直接 add 会被地图侧按「同一 Surface 已挂」去重，纹理仍然是旧的。
        reload(svc, s, "foreground", true);
    }

    /** 请求把该 Surface 显示到导航卡；服务未连接时自动绑定并在连接后补发 */
    public void requestSurface(Surface s, int type) {
        requestSurface(s, type, false);
    }

    /**
     * @param force true = 即使这个 Surface 已经挂过也重挂一轮（视图重新 attach 时用，
     *              对齐库存 onAttached 的 "reload"）
     */
    public void requestSurface(Surface s, int type, boolean force) {
        if (s == null || !s.isValid()) return;
        boolean newSurface = s != surface;
        boolean typeChanged = type != surfaceType;
        surface = s;
        surfaceType = type;
        if (newSurface) {
            firstFrame = false;
            stallRecoveries = 0;
            stallExhaustedLogged = false;
            sessionFrames = 0;
            frameCount = 0;
            surfaceSince = SystemClock.elapsedRealtime();
            lastFrameAt = surfaceSince;
        }
        IAutoSimilarWidgetViewService svc = service;
        if (svc == null) {
            ensureBound();
            return;
        }
        if (!foreground) {
            // 后台不挂（库存：background dont allow sync）；回前台由 setForeground 补发
            L.i("amap requestSurface deferred — launcher background, type=" + type);
            return;
        }
        if (addedSurface != null && (addedSurface != s || addedType != type)) {
            // 换 Surface / 换类型：先撤旧层再挂新层，避免地图侧留两个渲染层
            removeSurface(svc, addedSurface, addedType);
        } else if (force && addedSurface == s) {
            reload(svc, s, "attach", true);
            return;
        }
        addSurface(svc, s, type);
    }

    /**
     * 纹理出帧（TextureView.onSurfaceTextureUpdated 调用）。
     * 高德 7.1.7 的 onWidgetFirstFrameDrawn 并不可靠，纹理有没有帧才是真信号。
     */
    public void noteFrame() {
        long now = SystemClock.elapsedRealtime();
        frameCount++;
        sessionFrames++;
        lastFrameAt = now;
        // 持续出帧才说明渲染真的恢复了：只来一帧又冻住时不重置预算，
        // 否则会变成「每 30s 重挂一次」的定时重挂（实车会把渲染层推进僵死态）。
        if (sessionFrames > 30) {
            stallRecoveries = 0;
            stallExhaustedLogged = false;
        }
        if (firstFrame) return;
        firstFrame = true;
        long dt = now - surfaceSince;
        L.i("amap frame started (" + dt + "ms)");
        main.post(this::notifyFirstFrame);
    }

    public void releaseSurface(Surface s, int type) {
        if (s == null) return;
        boolean wasAdded = addedSurface == s;
        if (s == surface) {
            surface = null;
            stopWatch();
        }
        if (wasAdded) {
            addedSurface = null;
            addedType = -1;
            addedService = null;
        }
        IAutoSimilarWidgetViewService svc = service;
        if (svc == null) return;
        if (!wasAdded) {
            // 旧卡迟到的销毁：新 Surface 已经挂上时再撤旧层，可能把新渲染层一起打断
            L.i("amap skip removedSurface for stale surface");
            return;
        }
        try {
            svc.removedSurface(s, type);
            L.i("amap removedSurface type=" + type);
        } catch (Throwable t) {
            L.e("amap removedSurface", t);
        }
    }

    /** 地图卡点击透传（原包 IAutoSimilarWidgetViewService.dispatchTouchEvent） */
    public void dispatchTouch(MotionEvent ev) {
        IAutoSimilarWidgetViewService svc = service;
        if (svc == null || ev == null) return;
        try {
            svc.dispatchTouchEvent(ev);
        } catch (Throwable t) {
            L.e("amap dispatchTouchEvent", t);
        }
    }

    /** 确保已绑定地图服务；重复调用安全 */
    public void ensureBound() {
        if (app == null || service != null || binding) return;
        if (!servicePresent()) {
            // 开机早期 PackageManager 未就绪/地图后装：有纹理请求时继续探测（有上限）
            if (surface != null && bindFailures < 6) {
                bindFailures++;
                main.postDelayed(this::ensureBound, 5000);
            }
            return;
        }
        binding = true;
        main.postDelayed(bindTimeout, 5000);
        Intent i = new Intent().setComponent(new ComponentName(PKG, SERVICE));
        try {
            boolean ok = app.bindService(i, conn, Context.BIND_AUTO_CREATE);
            L.i("amap bindService -> " + ok);
            if (!ok) {
                binding = false;
                bindFailures++;
                scheduleRebind();
            }
        } catch (Throwable t) {
            binding = false;
            bindFailures++;
            L.e("amap bindService", t);
            scheduleRebind();
        }
    }

    private final Runnable bindTimeout = () -> {
        if (binding && service == null) {
            binding = false;
            bindFailures++;
            L.w("amap bindService timeout");
            scheduleRebind();
        }
    };

    private void scheduleRebind() {
        if (surface == null || bindFailures > 8) return;
        main.postDelayed(() -> ensureBound(), RETRY_BIND_MS * Math.min(bindFailures, 4));
    }

    private void addSurface(IAutoSimilarWidgetViewService svc, Surface s, int type) {
        if (svc == null || s == null || !s.isValid()) return;
        // 同一服务 + 同一 Surface + 同一类型只下发一次；重复 addSurface 会让地图侧叠层
        if (svc == addedService && s == addedSurface && type == addedType) return;
        try {
            svc.addSurface(s, type);
            addedService = svc;
            addedSurface = s;
            addedType = type;
            L.i("amap addSurface type=" + type + " size=" + s);
            bindFailures = 0;
            // 新一轮附着：首帧看门狗与停滞检测都从这里重新起算（恢复预算不重置）
            firstFrame = false;
            sessionFrames = 0;
            frameCount = 0;
            surfaceSince = SystemClock.elapsedRealtime();
            lastFrameAt = surfaceSince;
            nextEngineCheckAt = 0;
            scheduleWatch();
        } catch (Throwable t) {
            L.e("amap addSurface", t);
        }
    }

    /** 撤掉当前渲染层再挂回去（remove → 300ms → add），库存 linkLoad 的等价实现 */
    private void reload(IAutoSimilarWidgetViewService svc, Surface s, String reason, boolean forceRemove) {
        if (svc == null || s == null || !s.isValid() || !foreground) return;
        if (!forceRemove && addedSurface != s) {
            // 本来就没挂着（后台撤过/上轮 add 失败），直接补挂
            L.i("amap reload (" + reason + ") — not attached, add directly");
            addSurface(svc, s, surfaceType);
            return;
        }
        int t = addedType >= 0 ? addedType : surfaceType;
        L.i("amap reload (" + reason + ") — remove → " + REMOVE_TO_ADD_MS + "ms → add");
        removeSurface(svc, s, t);
        main.postDelayed(() -> {
            IAutoSimilarWidgetViewService cur = service;
            Surface cs = surface;
            if (cur == null || cs != s || !cs.isValid() || !foreground) return;
            addSurface(cur, cs, surfaceType);
        }, REMOVE_TO_ADD_MS);
    }

    private void removeSurface(IAutoSimilarWidgetViewService svc, Surface s, int type) {
        if (s == null) return;
        try {
            svc.removedSurface(s, type);
            L.i("amap removedSurface type=" + type);
        } catch (Throwable t) {
            L.e("amap removedSurface", t);
        }
        if (addedSurface == s) {
            addedSurface = null;
            addedType = -1;
            addedService = null;
        }
    }

    // ================= 帧监控 =================

    private final Runnable watchTick = new Runnable() {
        @Override public void run() {
            watch = null;
            if (tick()) scheduleWatch();
        }
    };

    private void scheduleWatch() {
        if (watch != null) return;
        watch = watchTick;
        main.postDelayed(watch, WATCH_INTERVAL_MS);
    }

    private void stopWatch() {
        if (watch != null) {
            main.removeCallbacks(watch);
            watch = null;
        }
    }

    /** @return 是否继续监控 */
    private boolean tick() {
        Surface s = surface;
        IAutoSimilarWidgetViewService svc = service;
        if (s == null || !s.isValid() || svc == null || !foreground || addedSurface != s) {
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        boolean started = sessionFrames > 0;
        long quiet = now - (started ? lastFrameAt : surfaceSince);
        long limit = started ? STALL_TIMEOUT_MS : FIRST_FRAME_TIMEOUT_MS;
        if (quiet < limit) return true;
        // 首帧未到 → 异常；出过帧后 → 只有「本应持续更新」时才当停滞，
        // 静止地图（停车、未导航）长时间不出帧是正常的。
        // 两种情况都要求卡片真的在屏：看不见的卡不绘制、也就不会回调出帧。
        boolean visible = framesVisible();
        boolean shouldUpdate = !started || framesExpected();
        if (visible && shouldUpdate) {
            // isMapRunning 只做诊断（限频 binder），不作为恢复门 —— 实车实测
            // 服务刚连上时它就是 false，但首帧照样在 400ms 内到达。
            if (now >= nextEngineCheckAt) {
                nextEngineCheckAt = now + 10000;
                lastEngineUp = isMapRunning();
            }
            if (stallRecoveries < MAX_STALL_RECOVERIES) {
                stallRecoveries++;
                L.w("amap no frame for " + quiet + "ms — reload #" + stallRecoveries
                        + " (frames=" + frameCount + " engine=" + lastEngineUp + ")");
                reload(svc, s, "stall", false);
            } else if (!stallExhaustedLogged) {
                stallExhaustedLogged = true;
                L.w("amap no frame for " + quiet + "ms — reload budget exhausted,"
                        + " wait for lifecycle/service event");
            }
        }
        return true;
    }

    private boolean framesVisible() {
        FrameExpectation e = frameExpectation;
        if (e == null) return false;
        try {
            return e.isVisible();
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean framesExpected() {
        FrameExpectation e = frameExpectation;
        if (e == null) return false;
        try {
            return e.isNavigating();
        } catch (Throwable t) {
            return false;
        }
    }

    // ================= 诊断 =================

    public boolean isForeground() { return foreground; }
    public boolean surfaceAttached() { return addedSurface != null; }
    public int frameCount() { return frameCount; }
    public int stallRecoveries() { return stallRecoveries; }
    /** 距上一帧的毫秒数；本次附着还没出过帧返回 -1 */
    public long lastFrameAgeMs() {
        return sessionFrames > 0 ? SystemClock.elapsedRealtime() - lastFrameAt : -1;
    }

    private void notifyServiceChanged(boolean connected) {
        for (Listener l : listeners) {
            try {
                l.onMapServiceChanged(connected);
            } catch (Throwable t) {
                L.e("amap listener", t);
            }
        }
    }

    private void notifyFirstFrame() {
        for (Listener l : listeners) {
            try {
                l.onMapFirstFrame();
            } catch (Throwable t) {
                L.e("amap listener", t);
            }
        }
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            binding = false;
            main.removeCallbacks(bindTimeout);
            service = IAutoSimilarWidgetViewService.Stub.asInterface(binder);
            addedService = null;
            addedSurface = null;
            addedType = -1;
            bindFailures = 0;
            L.i("amap service connected: " + name.flattenToShortString());
            try {
                service.setWidgetStateControl(stateProvider);
                L.i("amap isMapRunning=" + service.isMapRunning());
            } catch (Throwable t) {
                L.e("amap setWidgetStateControl", t);
            }
            Surface s = surface;
            if (s != null && !s.isValid()) {
                L.w("amap surface invalid on connect — wait for TextureView callback");
                surface = null;
            } else if (s != null && !foreground) {
                L.i("amap service connected while background — add deferred");
            } else if (s != null) {
                firstFrame = false;
                stallRecoveries = 0;
                stallExhaustedLogged = false;
                sessionFrames = 0;
                frameCount = 0;
                surfaceSince = SystemClock.elapsedRealtime();
                lastFrameAt = surfaceSince;
                addSurface(service, s, surfaceType);
            }
            main.post(() -> notifyServiceChanged(true));
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            binding = false;
            main.removeCallbacks(bindTimeout);
            service = null;
            stopWatch();
            L.w("amap service disconnected: " + name.flattenToShortString());
            main.post(() -> notifyServiceChanged(false));
            if (surface != null) main.postDelayed(AmapMapClient.this::ensureBound, RETRY_BIND_MS);
        }
    };

    private final IAutoWidgetStateProvider.Stub stateProvider = new IAutoWidgetStateProvider.Stub() {
        @Override public void onWidgetFirstFrameDrawn() {
            // 仅作为参考信号；真正的“出帧”以 TextureView.onSurfaceTextureUpdated 为准。
            // binder 线程回调，统一挪到主线程处理状态。
            main.post(() -> {
                if (firstFrame) return;
                firstFrame = true;
                L.i("amap first frame drawn ("
                        + (SystemClock.elapsedRealtime() - surfaceSince) + "ms)");
                notifyFirstFrame();
            });
        }
    };
}
