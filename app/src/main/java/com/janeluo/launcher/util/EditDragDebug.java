package com.janeluo.launcher.util;

import android.app.Instrumentation;
import android.os.SystemClock;
import android.view.MotionEvent;

/**
 * 编辑态拖拽调试手势注入（仅演示模式可用）：
 * adb 广播 `am broadcast -a com.janeluo.launcher.action.DEBUG_EDIT_DRAG
 * --es start "x,y" --es edge "x,y" --es target "x,y"`。
 *
 * 背景：标准 adb input swipe 无法表达「拖拽中在边缘驻留」（swipe 的 UP 紧跟最后一步），
 * 跨页拖拽在模拟器上无法端到端触发；本工具用 Instrumentation.sendPointerSync
 * （同 SystemPanel，platform 签名持 INJECT_EVENTS）构造完整手势：
 * DOWN 起点 → 匀速拖到边缘 → 边缘驻留 >300ms（触发翻页）→ 拖到目标格 → UP。
 * 实车联调复现/验证跨页拖拽时同样可用。
 */
public final class EditDragDebug {

    public interface PointSource { float x(); float y(); }

    /** 注入一次完整跨页拖拽手势（sendPointerSync 禁止主线程调用，内部转后台线程）。 */
    public static void run(float sx, float sy, float ex, float ey, float tx, float ty) {
        new Thread(() -> run0(sx, sy, ex, ey, tx, ty), "edit-drag-debug").start();
    }

    private static void run0(float sx, float sy, float ex, float ey, float tx, float ty) {
        try {
            Instrumentation inst = new Instrumentation();
            send(inst, MotionEvent.ACTION_DOWN, sx, sy);
            Thread.sleep(60);
            // 起拖：匀速拖向边缘（MOVE 步进 >8px 即起拖）
            int steps = 8;
            for (int i = 1; i <= steps; i++) {
                float x = sx + (ex - sx) * i / steps;
                float y = sy + (ey - sy) * i / steps;
                send(inst, MotionEvent.ACTION_MOVE, x, y);
                Thread.sleep(40);
            }
            // 边缘驻留：保持同点 MOVE 超过 300ms 阈值（含翻页动画时间）
            for (int i = 0; i < 20; i++) {
                send(inst, MotionEvent.ACTION_MOVE, ex, ey);
                Thread.sleep(50);
            }
            Thread.sleep(250);
            // 拖到目标格后松手
            for (int i = 1; i <= 6; i++) {
                float x = ex + (tx - ex) * i / 6;
                float y = ey + (ty - ey) * i / 6;
                send(inst, MotionEvent.ACTION_MOVE, x, y);
                Thread.sleep(40);
            }
            Thread.sleep(80);
            send(inst, MotionEvent.ACTION_UP, tx, ty);
            L.i("debug drag done -> (" + (int) tx + "," + (int) ty + ")");
        } catch (Throwable t) {
            L.e("debug drag", t);
        }
    }

    /** 同一手势必须共享 downTime（DOWN 的 uptime），eventTime 单调递增——否则 InputDispatcher 丢弃 */
    private static long gestureDownTime;

    private static void send(Instrumentation inst, int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) gestureDownTime = now;
        MotionEvent e = MotionEvent.obtain(gestureDownTime, now, action, x, y, 0);
        try {
            inst.sendPointerSync(e);
        } finally {
            e.recycle();
        }
    }

    /** 解析 "x,y" 广播 extra；非法返回 null。 */
    public static float[] parse(String s) {
        if (s == null) return null;
        String[] p = s.split(",");
        if (p.length != 2) return null;
        try {
            return new float[]{Float.parseFloat(p[0]), Float.parseFloat(p[1])};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private EditDragDebug() {}
}
