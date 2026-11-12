package com.janeluo.launcher.util;

import com.janeluo.launcher.data.EventConstant;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 数据探针的进程内黑匣子：环形保存最近日志与事件，供探针面板/HTTP 导出读取。
 *
 * L 与 EventCenter 都只追加字符串，不反向依赖 data/UI 层，避免初始化环。
 * 容量小（日志 500 / 事件 400），全程加锁复制，HTTP 线程读取安全。
 */
public final class ProbeLog {
    private static final int LOG_CAP = 500;
    private static final int EVENT_CAP = 400;

    private static final ArrayDeque<String> LOGS = new ArrayDeque<>();
    private static final ArrayDeque<String> EVENTS = new ArrayDeque<>();
    private static final SimpleDateFormat TIME =
            new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private static final Map<Integer, String> EVENT_NAMES = buildEventNames();

    public static void log(String level, String msg) {
        if (msg == null) msg = "null";
        String flat = msg.replace('\n', ' ').replace('\r', ' ');
        if (flat.length() > 4000) flat = flat.substring(0, 4000) + "…";
        String line = stamp() + " " + level + " " + flat;
        synchronized (LOGS) { addCapped(LOGS, line, LOG_CAP); }
    }

    public static void log(String level, String msg, Throwable t) {
        String detail = t == null ? "" : " :: " + t.getClass().getSimpleName()
                + (t.getMessage() == null ? "" : ": " + t.getMessage());
        log(level, msg + detail);
    }

    /** 记录一次事件总线分发（包含无订阅者的事件）。 */
    public static void event(int id, Object data) {
        String name = EVENT_NAMES.get(id);
        String line = stamp() + " #" + id + (name == null ? "" : " " + name)
                + (data == null ? "" : " :: " + summarize(data));
        synchronized (EVENTS) { addCapped(EVENTS, line, EVENT_CAP); }
    }

    public static List<String> logs() {
        synchronized (LOGS) { return new ArrayList<>(LOGS); }
    }

    public static List<String> events() {
        synchronized (EVENTS) { return new ArrayList<>(EVENTS); }
    }

    public static String eventName(int id) {
        String n = EVENT_NAMES.get(id);
        return n == null ? "EVENT_" + id : n;
    }

    public static String dumpLogs() {
        StringBuilder sb = new StringBuilder(4096);
        for (String s : logs()) sb.append(s).append('\n');
        return sb.toString();
    }

    public static String dumpEvents() {
        StringBuilder sb = new StringBuilder(4096);
        for (String s : events()) sb.append(s).append('\n');
        return sb.toString();
    }

    public static List<String> tailLogs(int n) {
        List<String> all = logs();
        return all.subList(Math.max(0, all.size() - n), all.size());
    }

    public static List<String> tailEvents(int n) {
        List<String> all = events();
        return all.subList(Math.max(0, all.size() - n), all.size());
    }

    private static void addCapped(ArrayDeque<String> q, String line, int cap) {
        q.addLast(line);
        while (q.size() > cap) q.removeFirst();
    }

    private static String stamp() {
        synchronized (TIME) { return TIME.format(new Date()); }
    }

    /** 载荷摘要：标量直出；状态对象取类名 + hasData（反射，缺失忽略）。 */
    private static String summarize(Object o) {
        String s;
        if (o instanceof CharSequence || o instanceof Number || o instanceof Boolean) {
            s = String.valueOf(o);
        } else {
            Class<?> c = o.getClass();
            s = c.getSimpleName();
            try {
                Field f = c.getField("hasData");
                s += "(hasData=" + f.getBoolean(o) + ")";
            } catch (Throwable ignored) {}
        }
        return truncate(s.replace('\n', ' ').replace('\r', ' '), 180);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private static Map<Integer, String> buildEventNames() {
        Map<Integer, String> map = new HashMap<>();
        try {
            for (Field f : EventConstant.class.getFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                if (f.getType() != int.class) continue;
                map.put(f.getInt(null), f.getName());
            }
        } catch (Throwable ignored) {}
        return map;
    }

    private ProbeLog() {}
}
