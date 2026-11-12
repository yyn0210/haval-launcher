package com.janeluo.launcher.data;

import android.os.Handler;
import android.os.Looper;

import com.janeluo.launcher.util.L;

import java.util.ArrayList;
import java.util.List;

/**
 * 进程内事件总线（EVT-01/02 同义自建）。
 * 订阅者实现 EventInterface#getAcceptIds/onReceive；sendEvent 按事件码分发给订阅者。
 * 桥接层向 UI 层推送统一走此总线，事件码沿用 EventConstant。
 */
public final class EventCenter {
    /** 订阅者协议（对齐原包 EventInterface） */
    public interface EventInterface {
        int[] getAcceptIds();
        void onReceive(Event event);
    }

    /** 事件对象（id + 载荷） */
    public static final class Event {
        public final int id;
        public final Object data;
        Event(int id, Object data) { this.id = id; this.data = data; }
    }

    private static final List<EventInterface> RECEIVERS = new ArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static synchronized void register(EventInterface r) {
        if (r != null && !RECEIVERS.contains(r)) RECEIVERS.add(r);
    }

    public static synchronized void unregister(EventInterface r) { RECEIVERS.remove(r); }

    /** 在主线程回调（UI 安全） */
    public static void sendEvent(final int id) { sendEvent(id, null); }

    public static void sendEvent(final int id, final Object data) {
        final List<EventInterface> targets;
        synchronized (EventCenter.class) {
            targets = new ArrayList<>(RECEIVERS);
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dispatch(targets, id, data);
        } else {
            MAIN.post(() -> dispatch(targets, id, data));
        }
    }

    private static void dispatch(List<EventInterface> targets, int id, Object data) {
        com.janeluo.launcher.util.ProbeLog.event(id, data);
        for (EventInterface r : targets) {
            int[] ids = r.getAcceptIds();
            if (ids == null) continue;
            for (int accept : ids) {
                if (accept == id) {
                    try {
                        r.onReceive(new Event(id, data));
                    } catch (Throwable t) {
                        L.e("dispatch event " + id, t);
                    }
                    break;
                }
            }
        }
    }

    private EventCenter() {}
}
