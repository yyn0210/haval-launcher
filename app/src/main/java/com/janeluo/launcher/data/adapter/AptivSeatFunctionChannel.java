package com.janeluo.launcher.data.adapter;

import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;

import com.janeluo.launcher.util.L;

/**
 * AptivCarSettingFunction 座椅功能通道（加热/通风回显的唯一正确来源）。
 *
 * 反编译依据（库存 VehicleV3ActorSetting）：
 *  - getSeatHeatingDriverValue()    → getSettingFunctionValue(64)
 *  - getSeatHeatingPassengerValue() → getSettingFunctionValue(65)
 *  - getSeatVentilationDriverValue()→ getSettingFunctionValue(66)
 *  - getSeatVentilationPassengerValue() → getSettingFunctionValue(67)
 *  - 写入同样走 setSettingFunctionValue(64..67, level)，level 0..3（0=关）。
 *
 * 原实现用 AptivCarHvac 的原始属性（0x1540050B）读座椅档位，实车上语音/原车面板
 * 改加热后该属性不刷新，面板永远显示 0 —— 这就是「语音调了加热但面板不回显」的根因。
 * 本通道与库存桌面同源，2s 轮询即可拿到 ECU 真实档位。
 *
 * 本类不持有线程；所有方法由 AptivHvacClient 的 worker 线程调用。
 */
final class AptivSeatFunctionChannel {
    static final int F_SEAT_HEAT_DRIVER = 64;
    static final int F_SEAT_HEAT_PASSENGER = 65;
    static final int F_SEAT_VENT_DRIVER = 66;
    static final int F_SEAT_VENT_PASSENGER = 67;

    static final int INVALID = -128;

    private static final int[] FUNCTIONS = {
            F_SEAT_HEAT_DRIVER, F_SEAT_HEAT_PASSENGER,
            F_SEAT_VENT_DRIVER, F_SEAT_VENT_PASSENGER,
    };

    private Object fn;
    private volatile boolean ready;
    private volatile boolean linkageFailed;
    private long lastInitTryMs;
    private int initFailures;

    boolean ready() { return ready; }
    boolean linkageFailed() { return linkageFailed; }

    /** worker 线程调用；manager 未就绪/初始化失败返回 false，稍后可重试 */
    boolean init(Context ctx) {
        if (ready || linkageFailed || ctx == null) return false;
        long now = SystemClock.elapsedRealtime();
        long backoff = initFailures >= 3 ? 10000 : 2000;
        if (now - lastInitTryMs < backoff) return false;
        lastInitTryMs = now;
        try {
            aptiv.support.car.AndroidCarClient.setContext(ctx);
            aptiv.support.car.AptivCarClient.setContext(ctx);
            aptiv.support.car.AndroidCarClient and = aptiv.support.car.AndroidCarClient.getInstance();
            aptiv.support.car.AptivCarClient apt = aptiv.support.car.AptivCarClient.getInstance();
            // 与 AptivCarHvacFunction 同构：manager 未连接时构造会把 null 固化
            if (manager(and, "getCarPropertyManager") == null
                    || manager(and, "getCarHvacManager") == null
                    || manager(apt, "getAptivConfigurationManager") == null) {
                return false;
            }
            if (fn == null) {
                aptiv.support.car.AptivCarSettingFunction f =
                        new aptiv.support.car.AptivCarSettingFunction(and, apt);
                f.initFunction(Looper.getMainLooper());
                for (int id : FUNCTIONS) {
                    try { f.registerFunction(id); } catch (Throwable ignored) {}
                }
                fn = f;
            }
            ready = true;
            initFailures = 0;
            L.i("AptivCarSettingFunction seat channel ready");
            return true;
        } catch (LinkageError e) {
            linkageFailed = true;
            ready = false;
            L.w("aptiv.core setting function absent — seat echo disabled: " + e);
            return false;
        } catch (Throwable t) {
            initFailures++;
            L.w("AptivCarSettingFunction seat channel not ready: " + t);
            return false;
        }
    }

    /** 座椅档位 0..3；不可读返回 {@link #INVALID} */
    int get(int id) {
        Object f = fn;
        if (f == null) return INVALID;
        try {
            int v = ((aptiv.support.car.AptivCarSettingFunction) f).getSettingFunctionValue(id);
            return (v >= 0 && v <= 3) ? v : INVALID;
        } catch (Throwable t) {
            return INVALID;
        }
    }

    /** 写入座椅档位 0..3 */
    boolean set(int id, int level) {
        Object f = fn;
        if (f == null) return false;
        try {
            ((aptiv.support.car.AptivCarSettingFunction) f)
                    .setSettingFunctionValue(id, Math.max(0, Math.min(3, level)));
            L.i("aptiv seat fn " + id + " -> " + level);
            return true;
        } catch (Throwable t) {
            L.w("aptiv seat setValue " + id + " failed: " + t);
            return false;
        }
    }

    private static Object manager(Object client, String method) {
        try { return client.getClass().getMethod(method).invoke(client); }
        catch (Throwable ignored) { return null; }
    }
}
