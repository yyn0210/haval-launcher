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
     * 首帧看门狗：addSurface 后 8s 仍没有任何纹理帧，才做一次 remove → 300ms → add。
     * 高德侧 removedSurface 有 <1000ms 反抖保护、addSurface 对同一 Surface 去重，
     * 定时反复 remove+add 会把渲染层留在“既未解绑也未重新附着”的僵死态（实车地图冻住）。
     * 库存桌面只在生命周期事件上做一次 remove → 250ms → add，这里同样只做一次。
     */
    private static final long FRAME_TIMEOUT_MS = 8000;
    private static final long REMOVE_TO_ADD_MS = 300;

    public interface Listener {
        /** 地图服务连接态变化（主线程回调） */
        void onMapServiceChanged(boolean connected);
        /** 地图首帧已渲染（主线程回调）；调用方据此撤掉降级示意图 */
        void onMapFirstFrame();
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
    /** 本次绑定是否已经出过帧（纹理更新或首帧回调任一到即算） */
    private volatile boolean firstFrame;
    private long surfaceSince;
    private Runnable frameWatchdog;
    private int recoveries;
    /** 本次绑定累计收到的纹理帧数（诊断：0 = 高德从未出帧） */
    private int frameCount;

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

    /** 请求把该 Surface 显示到导航卡；服务未连接时自动绑定并在连接后补发 */
    public void requestSurface(Surface s, int type) {
        if (s == null || !s.isValid()) return;
        boolean newSurface = s != surface;
        boolean typeChanged = type != surfaceType;
        surface = s;
        surfaceType = type;
        if (newSurface) {
            firstFrame = false;
            recoveries = 0;
            frameCount = 0;
            surfaceSince = SystemClock.elapsedRealtime();
            cancelWatchdog();
        }
        IAutoSimilarWidgetViewService svc = service;
        if (svc != null) {
            if (newSurface || typeChanged) {
                // 类型变化时先撤掉旧类型的渲染，再按新类型挂载
                if (addedSurface != null && (addedType != type || addedSurface != s)) {
                    removeSurface(svc, addedSurface, addedType);
                }
            }
            addSurface(svc, s, type);
        } else {
            ensureBound();
        }
    }

    /**
     * 纹理出帧（TextureView.onSurfaceTextureUpdated 调用）。
     * 高德 7.1.7 的 onWidgetFirstFrameDrawn 并不可靠，纹理有没有帧才是真信号；
     * 收到帧后立刻取消首帧看门狗，避免对正在渲染的 Surface 做任何重挂。
     */
    public void noteFrame() {
        frameCount++;
        if (firstFrame) return;
        firstFrame = true;
        cancelWatchdog();
        long dt = SystemClock.elapsedRealtime() - surfaceSince;
        L.i("amap frame started (" + dt + "ms)");
        main.post(this::notifyFirstFrame);
    }

    public void releaseSurface(Surface s, int type) {
        if (s == null) return;
        if (s == surface) {
            surface = null;
            cancelWatchdog();
        }
        IAutoSimilarWidgetViewService svc = service;
        if (svc == null) return;
        removeSurface(svc, s, type);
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
        // 同一服务 + 同一 Surface + 同一类型只下发一次；重复 addSurface 会让地图侧叠层
        if (svc == addedService && s == addedSurface && type == addedType) return;
        try {
            svc.addSurface(s, type);
            addedService = svc;
            addedSurface = s;
            addedType = type;
            L.i("amap addSurface type=" + type + " size=" + s);
            bindFailures = 0;
            armWatchdog(s, type);
        } catch (Throwable t) {
            L.e("amap addSurface", t);
        }
    }

    /** 首帧看门狗：8s 没有任何帧才做一次 remove → add（最多一次，绝不定时反复重挂） */
    private void armWatchdog(Surface s, int type) {
        cancelWatchdog();
        frameWatchdog = () -> {
            frameWatchdog = null;
            L.i("amap frames in " + FRAME_TIMEOUT_MS + "ms: " + frameCount);
            if (firstFrame || surface != s || service == null || !s.isValid()) return;
            // 地图引擎还没起来时不要动 Surface：高德会在引擎就绪后自己往这条通道出帧，
            // 此时 remove+add 反而会把刚建好的渲染层打断。
            if (!isMapRunning()) {
                L.i("amap map engine not running yet — keep surface, wait for frames");
                return;
            }
            if (recoveries >= 1) {
                L.w("amap still no frame after reload — wait for service/lifecycle event");
                return;
            }
            recoveries++;
            L.w("amap no frame in " + FRAME_TIMEOUT_MS + "ms — reload surface once");
            removeSurface(service, s, type);
            main.postDelayed(() -> {
                IAutoSimilarWidgetViewService svc = service;
                if (firstFrame || surface != s || svc == null || !s.isValid()) return;
                addedSurface = null;
                addedType = -1;
                addedService = null;
                addSurface(svc, s, type);
            }, REMOVE_TO_ADD_MS);
        };
        main.postDelayed(frameWatchdog, FRAME_TIMEOUT_MS);
    }

    private void cancelWatchdog() {
        if (frameWatchdog != null) {
            main.removeCallbacks(frameWatchdog);
            frameWatchdog = null;
        }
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
            if (s != null) {
                if (!s.isValid()) {
                    L.w("amap surface invalid on connect — wait for TextureView callback");
                    surface = null;
                } else {
                    firstFrame = false;
                    recoveries = 0;
                    frameCount = 0;
                    addSurface(service, s, surfaceType);
                }
            }
            main.post(() -> notifyServiceChanged(true));
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            binding = false;
            main.removeCallbacks(bindTimeout);
            service = null;
            cancelWatchdog();
            L.w("amap service disconnected: " + name.flattenToShortString());
            main.post(() -> notifyServiceChanged(false));
            if (surface != null) main.postDelayed(AmapMapClient.this::ensureBound, RETRY_BIND_MS);
        }
    };

    private final IAutoWidgetStateProvider.Stub stateProvider = new IAutoWidgetStateProvider.Stub() {
        @Override public void onWidgetFirstFrameDrawn() {
            // 仅作为参考信号；真正的“出帧”以 TextureView.onSurfaceTextureUpdated 为准
            if (firstFrame) return;
            firstFrame = true;
            cancelWatchdog();
            L.i("amap first frame drawn ("
                    + (SystemClock.elapsedRealtime() - surfaceSince) + "ms)");
            main.post(AmapMapClient.this::notifyFirstFrame);
        }
    };
}
