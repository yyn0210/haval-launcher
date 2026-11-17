package com.janeluo.launcher.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.adapter.AptivFunctionClient;
import com.janeluo.launcher.util.L;

/**
 * 车辆设置桥（2026-11-17）：方向盘力度 / 驾驶模式 / 座椅记忆。
 *
 * 与原车车辆设置同源（库存 VehicleV3ActorSetting）：
 *  - setEPSSteeringMode  → setSettingFunctionValue(58, mode)
 *  - setDrivingModeFuel  → setSettingFunctionValue(57, mode)
 *  - setChairMemoryPosition → setSettingFunctionValue(155, action)
 *
 * 所有写入都是「下发 → 等 2s 轮询回读 → 成功/超时」闭环；
 * 失败只 toast，不用写入值伪造状态。演示模式下才做本地模拟确认。
 */
public class VehicleSettingBridge {
    private static final long PENDING_TIMEOUT_MS = 4500;
    /**
     * 座椅电机动作慢（切换要跑几秒），且部分车不回显 155/156。
     * 超时只提示「指令已下发」，不再误报「未生效」。
     */
    private static final long CHAIR_TIMEOUT_MS = 12000;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AptivFunctionClient aptiv = AptivFunctionClient.get();
    private volatile boolean demo;
    private volatile boolean started;
    /** 当前 pending 用的超时（驾驶模式/方向盘 4.5s，座椅 12s） */
    private volatile long pendingTimeoutMs = PENDING_TIMEOUT_MS;

    private final AptivFunctionClient.Listener listener = this::onFunction;

    private final Runnable timeout = new Runnable() {
        @Override public void run() {
            VehicleSettingState s = DataHub.get().vehicleSetting;
            if (s.pending.isEmpty()) return;
            long elapsed = SystemClock.uptimeMillis() - s.pendingSinceMs;
            if (elapsed < pendingTimeoutMs) {
                main.postDelayed(this, pendingTimeoutMs - elapsed);
                return;
            }
            String key = s.pending;
            int target = s.pendingTarget;
            clearPending(s);
            L.w("vehicle setting timeout key=" + key + " target=" + target);
            toast(timeoutMessage(key, target));
            send();
        }
    };

    public VehicleSettingBridge(Context c) {
        ctx = c.getApplicationContext();
    }

    public void start() {
        if (started) return;
        started = true;
        aptiv.attach(ctx);
        aptiv.register(AptivFunctionClient.F_DRIVING_MODE,
                AptivFunctionClient.F_EPS_STEERING_MODE,
                AptivFunctionClient.F_CHAIR_MEMORY_POSITION,
                AptivFunctionClient.F_CHAIR_MEMORY_RESULT);
        aptiv.addListener(listener);
        // 轮询已有缓存时先回放，避免面板首次打开是空的
        aptiv.replay();
    }

    public void stop() {
        if (!started) return;
        started = false;
        aptiv.removeListener(listener);
        main.removeCallbacks(timeout);
    }

    public void setDemo(boolean d) {
        demo = d;
        VehicleSettingState s = DataHub.get().vehicleSetting;
        if (d) {
            s.reset();
            s.available = true;
            s.epsValid = true;
            s.epsMode = AptivFunctionClient.EPS_COMFORT;
            s.chairSupported = true;
        } else {
            s.reset();
            s.available = aptiv.available();
            aptiv.replay();
        }
        send();
    }

    public boolean realAvailable() { return aptiv.available(); }

    // ---------------- 写入 ----------------

    /** 驾驶模式：0 标准 / 1 运动 / 6 经济。 */
    public void setDrivingMode(int mode) {
        if (demo) {
            beginPending("driving", mode);
            main.postDelayed(() -> {
                OffroadState o = DataHub.get().offroad;
                o.drivingMode = mode;
                o.drivingModeValid = true;
                o.hasData = true;
                clearPending(DataHub.get().vehicleSetting);
                EventCenter.sendEvent(EventConstant.EVENT_OFFROAD_STATE, o);
                toast(ctx.getString(R.string.cc_driving_mode_done,
                        VehicleSettingState.driveModeLabel(mode)));
                send();
            }, 350);
            return;
        }
        if (!prepareWrite("driving", mode)) return;
        aptiv.setFunction(AptivFunctionClient.F_DRIVING_MODE, mode, ok -> {
            if (!ok) { failPending(); return; }
            // 同值写入不会产生变化事件：缓存已经是目标值时直接收口
            OffroadState o = DataHub.get().offroad;
            if (o.drivingModeValid && o.drivingMode == mode) {
                clearPending(DataHub.get().vehicleSetting);
                send();
            }
        });
    }

    /** 方向盘力度：0 舒适 / 1 运动 / 2 轻便。 */
    public void setEpsMode(int mode) {
        if (mode < 0 || mode > 2) return;
        if (demo) {
            beginPending("eps", mode);
            main.postDelayed(() -> {
                VehicleSettingState s = DataHub.get().vehicleSetting;
                s.epsValid = true;
                s.epsMode = mode;
                clearPending(s);
                toast(ctx.getString(R.string.cc_eps_done,
                        VehicleSettingState.epsLabel(mode)));
                send();
            }, 350);
            return;
        }
        if (!prepareWrite("eps", mode)) return;
        aptiv.setFunction(AptivFunctionClient.F_EPS_STEERING_MODE, mode, ok -> {
            if (!ok) { failPending(); return; }
            if (aptiv.lastValueOf(AptivFunctionClient.F_EPS_STEERING_MODE) == mode) {
                clearPending(DataHub.get().vehicleSetting);
                send();
            }
        });
    }

    /** 保存到座椅记忆槽 1..3（function 155 action 1/2/3）。 */
    public void saveChairMemory(int slot) {
        if (slot < 1 || slot > 3) return;
        if (!demo && !DataHub.get().vehicleSetting.chairSupported) {
            toast(ctx.getString(R.string.toast_vehicle_setting_unavailable));
            return;
        }
        if (demo) {
            beginPending("chair", slot);
            main.postDelayed(() -> {
                VehicleSettingState s = DataHub.get().vehicleSetting;
                s.chairActiveSlot = slot;
                s.chairResult = slot * 2 - 1;
                s.chairResultValid = true;
                s.chairResultAt = System.currentTimeMillis();
                clearPending(s);
                toast(ctx.getString(R.string.toast_chair_saved, slot));
                send();
            }, 350);
            return;
        }
        if (!prepareWrite("chair", slot)) return;
        aptiv.setFunction(AptivFunctionClient.F_CHAIR_MEMORY_POSITION, slot, ok -> {
            if (!ok) failPending();
        });
    }

    /** 切换到座椅记忆槽 1..3（function 155 action 4/5/6）。 */
    public void recallChairMemory(int slot) {
        if (slot < 1 || slot > 3) return;
        if (!demo && !DataHub.get().vehicleSetting.chairSupported) {
            toast(ctx.getString(R.string.toast_vehicle_setting_unavailable));
            return;
        }
        int action = AptivFunctionClient.CHAIR_RECALL_1 + (slot - 1);
        if (demo) {
            beginPending("chair", action);
            main.postDelayed(() -> {
                VehicleSettingState s = DataHub.get().vehicleSetting;
                s.chairActiveSlot = slot;
                clearPending(s);
                toast(ctx.getString(R.string.toast_chair_recalled, slot));
                send();
            }, 350);
            return;
        }
        if (!prepareWrite("chair", action)) return;
        aptiv.setFunction(AptivFunctionClient.F_CHAIR_MEMORY_POSITION, action, ok -> {
            if (!ok) { failPending(); return; }
            if (aptiv.lastValueOf(AptivFunctionClient.F_CHAIR_MEMORY_POSITION) == action) {
                VehicleSettingState s = DataHub.get().vehicleSetting;
                s.chairActiveSlot = slot;
                clearPending(s);
                send();
            }
        });
    }

    // ---------------- 回读 ----------------

    private void onFunction(int id, int value, int statePacked) {
        VehicleSettingState s = DataHub.get().vehicleSetting;
        int st = AptivFunctionClient.state(statePacked);
        boolean normal = statePacked < 0 || st == AptivFunctionClient.STATE_NORMAL;
        boolean changed = false;
        // 任一 function 回调到达即说明设置通道已活；不要等某个具体功能先变更
        if (aptiv.available() && !s.available) {
            s.available = true;
            changed = true;
        }
        switch (id) {
            case AptivFunctionClient.F_DRIVING_MODE:
                // 驾驶模式真实状态由 OffroadBridge 维护；这里只负责清 pending。
                if (normal && value >= 0 && value <= 45
                        && s.isPending("driving") && value == s.pendingTarget) {
                    clearPending(s);
                    changed = true;
                }
                break;
            case AptivFunctionClient.F_EPS_STEERING_MODE:
                if (normal && value >= 0 && value <= 2) {
                    if (!s.epsValid || s.epsMode != value) {
                        s.epsValid = true;
                        s.epsMode = value;
                        changed = true;
                    }
                    if (s.isPending("eps") && value == s.pendingTarget) {
                        clearPending(s);
                        changed = true;
                    }
                } else if (statePacked >= 0 && st != AptivFunctionClient.STATE_NORMAL) {
                    if (s.epsValid) { s.epsValid = false; changed = true; }
                } else if (statePacked >= 0 && s.epsValid) {
                    // state NORMAL 但值越界/哨兵：不再沿用旧值，避免假装可用
                    s.epsValid = false;
                    changed = true;
                }
                break;
            case AptivFunctionClient.F_CHAIR_MEMORY_POSITION:
                if (statePacked >= 0) {
                    boolean supported = st == AptivFunctionClient.STATE_NORMAL;
                    if (s.chairSupported != supported) {
                        s.chairSupported = supported;
                        changed = true;
                    }
                }
                // 155 回显动作：4/5/6 可确认切换；1/2/3 只是保存动作，结果等 156。
                // 有些车回显的是「当前位置」1/2/3 而不是动作，也当作切换确认。
                if (normal && value >= 1 && value <= 6 && s.isPending("chair")) {
                    if (value >= 4 && value == s.pendingTarget) {
                        s.chairActiveSlot = value - 3;
                        clearPending(s);
                        changed = true;
                    } else if (value <= 3 && s.pendingTarget >= 4
                            && value == s.pendingTarget - 3) {
                        s.chairActiveSlot = value;
                        clearPending(s);
                        changed = true;
                    }
                }
                break;
            case AptivFunctionClient.F_CHAIR_MEMORY_RESULT:
                if (normal && value >= 0 && value <= 7) {
                    s.chairResult = value;
                    s.chairResultValid = true;
                    s.chairResultAt = System.currentTimeMillis();
                    if (s.isPending("chair") && s.pendingTarget >= 1 && s.pendingTarget <= 3) {
                        int slot = s.pendingTarget;
                        if (value == slot * 2 - 1) {
                            s.chairActiveSlot = slot;
                            clearPending(s);
                            toast(ctx.getString(R.string.toast_chair_saved, slot));
                        } else if (value == slot * 2) {
                            clearPending(s);
                            toast(ctx.getString(R.string.toast_chair_save_failed, slot));
                        }
                    }
                    changed = true;
                }
                break;
            default:
                return;
        }
        if (changed) {
            s.available = demo || aptiv.available();
            send();
        }
    }

    // ---------------- 内部 ----------------

    private boolean prepareWrite(String key, int target) {
        VehicleSettingState s = DataHub.get().vehicleSetting;
        if (!aptiv.available()) {
            toast(ctx.getString(R.string.toast_vehicle_setting_unavailable));
            return false;
        }
        s.available = true;
        beginPending(key, target);
        return true;
    }

    private void beginPending(String key, int target) {
        VehicleSettingState s = DataHub.get().vehicleSetting;
        s.pending = key;
        s.pendingTarget = target;
        s.pendingSinceMs = SystemClock.uptimeMillis();
        pendingTimeoutMs = "chair".equals(key) ? CHAIR_TIMEOUT_MS : PENDING_TIMEOUT_MS;
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, pendingTimeoutMs);
        send();
    }

    private void clearPending(VehicleSettingState s) {
        s.pending = "";
        s.pendingTarget = -1;
        s.pendingSinceMs = 0;
        main.removeCallbacks(timeout);
    }

    private void failPending() {
        VehicleSettingState s = DataHub.get().vehicleSetting;
        clearPending(s);
        toast(ctx.getString(R.string.toast_vehicle_setting_failed));
        send();
    }

    private String timeoutMessage(String key, int target) {
        if ("driving".equals(key)) return ctx.getString(R.string.toast_driving_mode_timeout);
        if ("eps".equals(key)) return ctx.getString(R.string.toast_eps_timeout);
        if ("chair".equals(key)) {
            // 座椅动作本身耗时数秒，且车机不一定回显结果；此时只说明指令已下发
            return target >= 4
                    ? ctx.getString(R.string.toast_chair_recall_sent)
                    : ctx.getString(R.string.toast_chair_save_sent);
        }
        return ctx.getString(R.string.toast_vehicle_setting_failed);
    }

    private void send() {
        EventCenter.sendEvent(EventConstant.EVENT_VEHICLE_SETTING,
                DataHub.get().vehicleSetting);
    }

    private void toast(String text) {
        if (text != null) EventCenter.sendEvent(EventConstant.EVENT_TOAST, text);
    }
}
