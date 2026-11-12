package com.janeluo.launcher.util;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * 线性矢量图标库（24×24 网格，圆角端点，默认 1.7 单位描边）。
 *
 * 全部用 Canvas 绘制而非 Unicode 字符/位图：
 * 同一套视觉语法、同一描边粗细、任意颜色与尺寸都清晰。
 */
public final class Icons {
    public static final String APPS = "apps", MIC = "mic", EDIT = "edit", SETTINGS = "settings",
            SNOW = "snow", PLAY = "play", PAUSE = "pause", PREV = "prev", NEXT = "next",
            HEART = "heart", MUSIC = "music", NAV = "nav", HOME = "home", WORK = "work",
            SEARCH = "search", BT = "bt", CAR = "car", TIRE = "tire", TEMP = "temp",
            BATTERY = "battery", BOLT = "bolt", FUEL = "fuel", WIND = "wind", SEAT = "seat",
            DEFROST = "defrost", OFFROAD = "offroad", CLOCK = "clock", PLUS = "plus",
            MINUS = "minus", CLOSE = "close", CHEVRON = "chevron", MORE = "more",
            VOLUME = "volume", PROFILE = "profile", SIGNAL = "signal", WIFI = "wifi",
            GAUGE = "gauge", ARROW_UP = "arrow_up", LOCK = "lock", CHECK = "check",
            DROP = "drop", FAN = "fan", IMAGE = "image", INFO = "info", REFRESH = "refresh",
            TRASH = "trash", RESIZE = "resize", SUN = "sun", BELL = "bell", LOCATE = "locate",
            PROBE = "probe";

    private static final Path PATH = new Path();
    private static final RectF RECT = new RectF();

    public static void draw(Canvas c, String name, float cx, float cy, float size, int color, float stroke) {
        if (name == null) return;
        float s = size / 24f;
        c.save();
        c.translate(cx - size / 2f, cy - size / 2f);
        c.scale(s, s);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStrokeWidth(stroke);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStyle(Paint.Style.STROKE);
        switch (name) {
            case APPS: drawApps(c, p); break;
            case MIC: drawMic(c, p); break;
            case EDIT: drawEdit(c, p); break;
            case SETTINGS: drawSettings(c, p); break;
            case SNOW: drawSnow(c, p); break;
            case PLAY: drawPlay(c, p); break;
            case PAUSE: drawPause(c, p); break;
            case PREV: drawPrev(c, p); break;
            case NEXT: drawNext(c, p); break;
            case HEART: drawHeart(c, p); break;
            case MUSIC: drawMusic(c, p); break;
            case NAV: drawNav(c, p); break;
            case HOME: drawHome(c, p); break;
            case WORK: drawWork(c, p); break;
            case SEARCH: drawSearch(c, p); break;
            case BT: drawBt(c, p); break;
            case CAR: drawCar(c, p); break;
            case TIRE: drawTire(c, p); break;
            case TEMP: drawTemp(c, p); break;
            case BATTERY: drawBattery(c, p); break;
            case BOLT: drawBolt(c, p); break;
            case FUEL: drawFuel(c, p); break;
            case WIND: drawWind(c, p); break;
            case SEAT: drawSeat(c, p); break;
            case DEFROST: drawDefrost(c, p); break;
            case OFFROAD: drawOffroad(c, p); break;
            case CLOCK: drawClock(c, p); break;
            case PLUS: line(c, p, 12, 5, 12, 19); line(c, p, 5, 12, 19, 12); break;
            case MINUS: line(c, p, 5, 12, 19, 12); break;
            case CLOSE: line(c, p, 6, 6, 18, 18); line(c, p, 18, 6, 6, 18); break;
            case CHEVRON: PATH.reset(); PATH.moveTo(9.5f, 5.5f); PATH.lineTo(16, 12); PATH.lineTo(9.5f, 18.5f); c.drawPath(PATH, p); break;
            case MORE: p.setStyle(Paint.Style.FILL); dot(c, p, 5, 12, 1.7f); dot(c, p, 12, 12, 1.7f); dot(c, p, 19, 12, 1.7f); break;
            case VOLUME: drawVolume(c, p); break;
            case PROFILE: drawProfile(c, p); break;
            case SIGNAL: drawSignal(c, p); break;
            case WIFI: drawWifi(c, p); break;
            case GAUGE: drawGauge(c, p); break;
            case ARROW_UP: line(c, p, 12, 20, 12, 5); line(c, p, 6.5f, 10.5f, 12, 5); line(c, p, 17.5f, 10.5f, 12, 5); break;
            case LOCK: drawLock(c, p); break;
            case CHECK: PATH.reset(); PATH.moveTo(5, 12.5f); PATH.lineTo(10, 17.5f); PATH.lineTo(19, 6.5f); c.drawPath(PATH, p); break;
            case DROP: PATH.reset(); PATH.moveTo(12, 3); PATH.cubicTo(12, 3, 5, 11, 5, 15); PATH.cubicTo(5, 19, 8, 21, 12, 21); PATH.cubicTo(16, 21, 19, 19, 19, 15); PATH.cubicTo(19, 11, 12, 3, 12, 3); c.drawPath(PATH, p); break;
            case FAN: drawFan(c, p); break;
            case IMAGE: drawImage(c, p); break;
            case INFO: drawInfo(c, p); break;
            case REFRESH: drawRefresh(c, p); break;
            case TRASH: drawTrash(c, p); break;
            case RESIZE: drawResize(c, p); break;
            case SUN: drawSun(c, p); break;
            case BELL: drawBell(c, p); break;
            case LOCATE: drawLocate(c, p); break;
            case PROBE: drawProbe(c, p); break;
            default: break;
        }
        c.restore();
    }

    // ---------------- 基础图元 ----------------

    private static void line(Canvas c, Paint p, float x1, float y1, float x2, float y2) {
        c.drawLine(x1, y1, x2, y2, p);
    }

    private static void rrect(Canvas c, Paint p, float l, float t, float r, float b, float radius) {
        RECT.set(l, t, r, b);
        c.drawRoundRect(RECT, radius, radius, p);
    }

    private static void dot(Canvas c, Paint p, float x, float y, float radius) {
        c.drawCircle(x, y, radius, p);
    }

    private static void fill(Canvas c, Paint p, Path path) {
        Paint.Style old = p.getStyle();
        p.setStyle(Paint.Style.FILL);
        c.drawPath(path, p);
        p.setStyle(old);
    }

    // ---------------- 图标 ----------------

    private static void drawApps(Canvas c, Paint p) {
        p.setStyle(Paint.Style.FILL);
        rrect(c, p, 3.2f, 3.2f, 10.2f, 10.2f, 2.1f);
        rrect(c, p, 13.8f, 3.2f, 20.8f, 10.2f, 2.1f);
        rrect(c, p, 3.2f, 13.8f, 10.2f, 20.8f, 2.1f);
        rrect(c, p, 13.8f, 13.8f, 20.8f, 20.8f, 2.1f);
    }

    private static void drawMic(Canvas c, Paint p) {
        rrect(c, p, 9f, 2.8f, 15f, 13.2f, 3f);
        RECT.set(5.5f, 8.2f, 18.5f, 18.2f);
        c.drawArc(RECT, 0, 180, false, p);
        line(c, p, 12, 17.4f, 12, 20.6f);
        line(c, p, 8.6f, 21.2f, 15.4f, 21.2f);
    }

    private static void drawEdit(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(4f, 20f);
        PATH.lineTo(4.9f, 15.6f);
        PATH.lineTo(15.6f, 4.9f);
        PATH.lineTo(19.1f, 8.4f);
        PATH.lineTo(8.4f, 19.1f);
        PATH.close();
        c.drawPath(PATH, p);
        line(c, p, 13.6f, 6.9f, 17.1f, 10.4f);
    }

    private static void drawSettings(Canvas c, Paint p) {
        line(c, p, 3.2f, 6.5f, 20.8f, 6.5f);
        line(c, p, 3.2f, 12f, 20.8f, 12f);
        line(c, p, 3.2f, 17.5f, 20.8f, 17.5f);
        p.setStyle(Paint.Style.FILL);
        dot(c, p, 9f, 6.5f, 2.5f);
        dot(c, p, 15.5f, 12f, 2.5f);
        dot(c, p, 7f, 17.5f, 2.5f);
    }

    private static void drawSnow(Canvas c, Paint p) {
        for (int i = 0; i < 3; i++) {
            double a = Math.toRadians(i * 60);
            float dx = (float) Math.cos(a) * 8.2f, dy = (float) Math.sin(a) * 8.2f;
            line(c, p, 12 - dx, 12 - dy, 12 + dx, 12 + dy);
            for (int end = -1; end <= 1; end += 2) {
                float bx = 12 + dx * end * 0.62f, by = 12 + dy * end * 0.62f;
                for (int br = -1; br <= 1; br += 2) {
                    double ba = a + Math.toRadians(br * 38);
                    line(c, p, bx, by,
                            bx - (float) Math.cos(ba) * 3.1f,
                            by - (float) Math.sin(ba) * 3.1f);
                }
            }
        }
    }

    private static void drawPlay(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(7.8f, 4.8f);
        PATH.lineTo(19.2f, 12f);
        PATH.lineTo(7.8f, 19.2f);
        PATH.close();
        fill(c, p, PATH);
    }

    private static void drawPause(Canvas c, Paint p) {
        p.setStyle(Paint.Style.FILL);
        rrect(c, p, 6.8f, 4.8f, 10.4f, 19.2f, 1.4f);
        rrect(c, p, 13.6f, 4.8f, 17.2f, 19.2f, 1.4f);
    }

    private static void drawPrev(Canvas c, Paint p) {
        p.setStyle(Paint.Style.FILL);
        rrect(c, p, 5.2f, 5f, 7.6f, 19f, 1.1f);
        PATH.reset();
        PATH.moveTo(18.8f, 5f);
        PATH.lineTo(8.2f, 12f);
        PATH.lineTo(18.8f, 19f);
        PATH.close();
        fill(c, p, PATH);
    }

    private static void drawNext(Canvas c, Paint p) {
        p.setStyle(Paint.Style.FILL);
        rrect(c, p, 16.4f, 5f, 18.8f, 19f, 1.1f);
        PATH.reset();
        PATH.moveTo(5.2f, 5f);
        PATH.lineTo(15.8f, 12f);
        PATH.lineTo(5.2f, 19f);
        PATH.close();
        fill(c, p, PATH);
    }

    private static void drawHeart(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(12f, 20.4f);
        PATH.cubicTo(12f, 20.4f, 3.4f, 15.1f, 3.4f, 9.1f);
        PATH.cubicTo(3.4f, 6.3f, 5.6f, 4.1f, 8.4f, 4.1f);
        PATH.cubicTo(10.1f, 4.1f, 11.4f, 5f, 12f, 6.1f);
        PATH.cubicTo(12.6f, 5f, 13.9f, 4.1f, 15.6f, 4.1f);
        PATH.cubicTo(18.4f, 4.1f, 20.6f, 6.3f, 20.6f, 9.1f);
        PATH.cubicTo(20.6f, 15.1f, 12f, 20.4f, 12f, 20.4f);
        PATH.close();
        c.drawPath(PATH, p);
    }

    private static void drawMusic(Canvas c, Paint p) {
        line(c, p, 14.6f, 5.2f, 14.6f, 16.2f);
        PATH.reset();
        PATH.moveTo(14.6f, 5.2f);
        PATH.cubicTo(16.4f, 5.8f, 18.8f, 7.2f, 18.8f, 9.6f);
        c.drawPath(PATH, p);
        p.setStyle(Paint.Style.FILL);
        dot(c, p, 11.5f, 17.3f, 3.1f);
    }

    private static void drawNav(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(12f, 2.6f);
        PATH.lineTo(20.6f, 21f);
        PATH.lineTo(12f, 17.1f);
        PATH.lineTo(3.4f, 21f);
        PATH.close();
        fill(c, p, PATH);
    }

    private static void drawHome(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(3.4f, 10.8f);
        PATH.lineTo(12f, 3.2f);
        PATH.lineTo(20.6f, 10.8f);
        c.drawPath(PATH, p);
        PATH.reset();
        PATH.moveTo(5.9f, 9.4f);
        PATH.lineTo(5.9f, 20.6f);
        PATH.lineTo(18.1f, 20.6f);
        PATH.lineTo(18.1f, 9.4f);
        c.drawPath(PATH, p);
        PATH.reset();
        PATH.moveTo(9.8f, 20.6f);
        PATH.lineTo(9.8f, 14.2f);
        PATH.lineTo(14.2f, 14.2f);
        PATH.lineTo(14.2f, 20.6f);
        c.drawPath(PATH, p);
    }

    private static void drawWork(Canvas c, Paint p) {
        rrect(c, p, 3.2f, 7.2f, 20.8f, 20.4f, 2.2f);
        PATH.reset();
        PATH.moveTo(9f, 7.2f);
        PATH.lineTo(9f, 5f);
        PATH.lineTo(15f, 5f);
        PATH.lineTo(15f, 7.2f);
        c.drawPath(PATH, p);
        line(c, p, 3.2f, 12.4f, 20.8f, 12.4f);
    }

    private static void drawSearch(Canvas c, Paint p) {
        dot(c, p, 10.7f, 10.7f, 6.2f);
        line(c, p, 15.4f, 15.4f, 20.4f, 20.4f);
    }

    private static void drawBt(Canvas c, Paint p) {
        // 与 Material bluetooth 同构：竖线 + 右侧两个三角形
        p.setStyle(Paint.Style.STROKE);
        PATH.reset();
        PATH.moveTo(12f, 3f);
        PATH.lineTo(12f, 21f);
        PATH.lineTo(18f, 16.2f);
        PATH.lineTo(6f, 7.8f);
        PATH.lineTo(12f, 3f);
        PATH.close();
        c.drawPath(PATH, p);
        PATH.reset();
        PATH.moveTo(12f, 12f);
        PATH.lineTo(6f, 16.2f);
        c.drawPath(PATH, p);
        PATH.reset();
        PATH.moveTo(12f, 12f);
        PATH.lineTo(18f, 7.8f);
        PATH.lineTo(12f, 3f);
        c.drawPath(PATH, p);
    }

    private static void drawCar(Canvas c, Paint p) {
        rrect(c, p, 6.2f, 2.6f, 17.8f, 21.4f, 4.4f);
        // 前后风挡
        line(c, p, 7.4f, 7.6f, 16.6f, 7.6f);
        line(c, p, 7.4f, 16.4f, 16.6f, 16.4f);
        // 四轮
        p.setStyle(Paint.Style.FILL);
        rrect(c, p, 3.6f, 5.4f, 5.6f, 10.2f, 1.1f);
        rrect(c, p, 18.4f, 5.4f, 20.4f, 10.2f, 1.1f);
        rrect(c, p, 3.6f, 13.8f, 5.6f, 18.6f, 1.1f);
        rrect(c, p, 18.4f, 13.8f, 20.4f, 18.6f, 1.1f);
    }

    private static void drawTire(Canvas c, Paint p) {
        dot(c, p, 12, 12, 7.6f);
        dot(c, p, 12, 12, 3.2f);
        for (int i = 0; i < 12; i++) {
            double a = Math.toRadians(i * 30);
            float x1 = 12 + (float) Math.cos(a) * 7.6f;
            float y1 = 12 + (float) Math.sin(a) * 7.6f;
            float x2 = 12 + (float) Math.cos(a) * 9.4f;
            float y2 = 12 + (float) Math.sin(a) * 9.4f;
            line(c, p, x1, y1, x2, y2);
        }
    }

    private static void drawTemp(Canvas c, Paint p) {
        rrect(c, p, 10.6f, 2.8f, 13.4f, 14.6f, 1.4f);
        p.setStyle(Paint.Style.FILL);
        dot(c, p, 12, 17.4f, 3.7f);
        p.setStyle(Paint.Style.STROKE);
        line(c, p, 15.2f, 6.2f, 17f, 6.2f);
        line(c, p, 15.2f, 9.4f, 17f, 9.4f);
        line(c, p, 15.2f, 12.6f, 17f, 12.6f);
    }

    private static void drawBattery(Canvas c, Paint p) {
        rrect(c, p, 2.8f, 7.6f, 18.2f, 16.4f, 2.2f);
        p.setStyle(Paint.Style.FILL);
        rrect(c, p, 19f, 10.3f, 21.2f, 13.7f, 1f);
    }

    private static void drawBolt(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(13.2f, 2.2f);
        PATH.lineTo(4.8f, 13.6f);
        PATH.lineTo(11f, 13.6f);
        PATH.lineTo(10f, 21.8f);
        PATH.lineTo(19.2f, 10.2f);
        PATH.lineTo(13f, 10.2f);
        PATH.close();
        fill(c, p, PATH);
    }

    private static void drawFuel(Canvas c, Paint p) {
        rrect(c, p, 4f, 3.8f, 13.2f, 20.4f, 1.8f);
        rrect(c, p, 6.2f, 6.2f, 11f, 10.2f, 0.8f);
        PATH.reset();
        PATH.moveTo(13.2f, 9.2f);
        PATH.lineTo(16.2f, 9.2f);
        PATH.lineTo(16.2f, 16.2f);
        PATH.cubicTo(16.2f, 18.2f, 14.8f, 19.6f, 13.2f, 19.6f);
        c.drawPath(PATH, p);
        line(c, p, 16.2f, 6.8f, 18.2f, 6.8f);
        line(c, p, 18.2f, 6.8f, 18.2f, 12.4f);
    }

    private static void drawWind(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(3f, 8f);
        PATH.lineTo(14f, 8f);
        PATH.cubicTo(17f, 8f, 17f, 4f, 14f, 4f);
        PATH.cubicTo(12.6f, 4f, 11.6f, 4.8f, 11.6f, 5.9f);
        c.drawPath(PATH, p);
        PATH.reset();
        PATH.moveTo(3f, 12.2f);
        PATH.lineTo(18f, 12.2f);
        PATH.cubicTo(21f, 12.2f, 21f, 8.2f, 18f, 8.2f);
        c.drawPath(PATH, p);
        PATH.reset();
        PATH.moveTo(3f, 16.4f);
        PATH.lineTo(12f, 16.4f);
        PATH.cubicTo(14.2f, 16.4f, 14.2f, 19.6f, 12f, 19.6f);
        PATH.cubicTo(10.8f, 19.6f, 10f, 18.8f, 10f, 17.8f);
        c.drawPath(PATH, p);
    }

    private static void drawSeat(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(7f, 4.4f);
        PATH.cubicTo(7f, 3.6f, 7.7f, 3f, 8.5f, 3f);
        PATH.lineTo(9.8f, 3f);
        PATH.cubicTo(10.6f, 3f, 11.3f, 3.6f, 11.3f, 4.4f);
        PATH.lineTo(11.3f, 11f);
        PATH.lineTo(16.4f, 11f);
        PATH.cubicTo(17.5f, 11f, 18.4f, 11.9f, 18.4f, 13f);
        PATH.lineTo(18.4f, 14.2f);
        PATH.lineTo(9.2f, 14.2f);
        PATH.cubicTo(8f, 14.2f, 7f, 13.2f, 7f, 12f);
        PATH.close();
        c.drawPath(PATH, p);
        line(c, p, 9.2f, 14.2f, 9.2f, 20.4f);
        line(c, p, 9.2f, 20.4f, 18.6f, 20.4f);
    }

    private static void drawDefrost(Canvas c, Paint p) {
        for (int i = 0; i < 3; i++) {
            float x = 6 + i * 6;
            PATH.reset();
            PATH.moveTo(x, 4.6f);
            PATH.cubicTo(x - 1.8f, 7.2f, x + 1.8f, 9f, x, 11.6f);
            PATH.cubicTo(x - 1.5f, 13.8f, x + 1.5f, 15.4f, x, 17.6f);
            c.drawPath(PATH, p);
            line(c, p, x - 1.6f, 5.8f, x, 3.6f);
            line(c, p, x + 1.6f, 5.8f, x, 3.6f);
        }
    }

    private static void drawOffroad(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(2.8f, 19.6f);
        PATH.lineTo(9f, 8.2f);
        PATH.lineTo(12.6f, 14.2f);
        PATH.lineTo(15.6f, 9.4f);
        PATH.lineTo(21.2f, 19.6f);
        PATH.close();
        c.drawPath(PATH, p);
        dot(c, p, 18f, 5.4f, 2f);
    }

    private static void drawClock(Canvas c, Paint p) {
        dot(c, p, 12, 12, 8.4f);
        line(c, p, 12, 12, 12, 6.8f);
        line(c, p, 12, 12, 15.8f, 14.2f);
    }

    private static void drawVolume(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(3.6f, 9.2f);
        PATH.lineTo(7.6f, 9.2f);
        PATH.lineTo(12.6f, 5.2f);
        PATH.lineTo(12.6f, 18.8f);
        PATH.lineTo(7.6f, 14.8f);
        PATH.lineTo(3.6f, 14.8f);
        PATH.close();
        c.drawPath(PATH, p);
        PATH.reset();
        PATH.moveTo(15.6f, 9f);
        PATH.cubicTo(17.2f, 10.6f, 17.2f, 13.4f, 15.6f, 15f);
        c.drawPath(PATH, p);
        PATH.reset();
        PATH.moveTo(18.2f, 6.4f);
        PATH.cubicTo(21.2f, 9.6f, 21.2f, 14.4f, 18.2f, 17.6f);
        c.drawPath(PATH, p);
    }

    private static void drawProfile(Canvas c, Paint p) {
        dot(c, p, 12, 8.4f, 3.7f);
        PATH.reset();
        PATH.moveTo(4.8f, 20.4f);
        PATH.cubicTo(5.6f, 16.5f, 8.6f, 14.4f, 12f, 14.4f);
        PATH.cubicTo(15.4f, 14.4f, 18.4f, 16.5f, 19.2f, 20.4f);
        c.drawPath(PATH, p);
    }

    private static void drawSignal(Canvas c, Paint p) {
        p.setStyle(Paint.Style.FILL);
        rrect(c, p, 3.6f, 15.4f, 6.2f, 20.4f, 1f);
        rrect(c, p, 8.2f, 12f, 10.8f, 20.4f, 1f);
        rrect(c, p, 12.8f, 8.4f, 15.4f, 20.4f, 1f);
        rrect(c, p, 17.4f, 4.4f, 20f, 20.4f, 1f);
    }

    private static void drawWifi(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(3f, 9.2f);
        PATH.cubicTo(8f, 4.4f, 16f, 4.4f, 21f, 9.2f);
        c.drawPath(PATH, p);
        PATH.reset();
        PATH.moveTo(6f, 12.8f);
        PATH.cubicTo(9.6f, 9.4f, 14.4f, 9.4f, 18f, 12.8f);
        c.drawPath(PATH, p);
        PATH.reset();
        PATH.moveTo(9.2f, 16.2f);
        PATH.cubicTo(10.9f, 14.6f, 13.1f, 14.6f, 14.8f, 16.2f);
        c.drawPath(PATH, p);
        p.setStyle(Paint.Style.FILL);
        dot(c, p, 12, 19.4f, 1.3f);
    }

    private static void drawGauge(Canvas c, Paint p) {
        RECT.set(3.2f, 3.2f, 20.8f, 20.8f);
        c.drawArc(RECT, 150, 240, false, p);
        line(c, p, 12, 12, 16.4f, 7.8f);
        p.setStyle(Paint.Style.FILL);
        dot(c, p, 12, 12, 1.8f);
    }

    private static void drawLock(Canvas c, Paint p) {
        rrect(c, p, 5.2f, 10.4f, 18.8f, 20.4f, 2.2f);
        PATH.reset();
        PATH.moveTo(8.2f, 10.4f);
        PATH.lineTo(8.2f, 7.6f);
        PATH.cubicTo(8.2f, 5.5f, 9.9f, 3.8f, 12f, 3.8f);
        PATH.cubicTo(14.1f, 3.8f, 15.8f, 5.5f, 15.8f, 7.6f);
        PATH.lineTo(15.8f, 10.4f);
        c.drawPath(PATH, p);
        p.setStyle(Paint.Style.FILL);
        dot(c, p, 12, 15f, 1.5f);
    }

    private static void drawTrash(Canvas c, Paint p) {
        line(c, p, 4.5f, 7f, 19.5f, 7f);
        PATH.reset();
        PATH.moveTo(9f, 7f);
        PATH.lineTo(9f, 4.6f);
        PATH.lineTo(15f, 4.6f);
        PATH.lineTo(15f, 7f);
        c.drawPath(PATH, p);
        PATH.reset();
        PATH.moveTo(6.5f, 7f);
        PATH.lineTo(7.5f, 20.2f);
        PATH.lineTo(16.5f, 20.2f);
        PATH.lineTo(17.5f, 7f);
        c.drawPath(PATH, p);
        line(c, p, 10.2f, 10.6f, 10.5f, 17f);
        line(c, p, 13.8f, 10.6f, 13.5f, 17f);
    }

    private static void drawResize(Canvas c, Paint p) {
        line(c, p, 5f, 19f, 19f, 5f);
        PATH.reset();
        PATH.moveTo(13.5f, 5f);
        PATH.lineTo(19f, 5f);
        PATH.lineTo(19f, 10.5f);
        c.drawPath(PATH, p);
        PATH.reset();
        PATH.moveTo(10.5f, 19f);
        PATH.lineTo(5f, 19f);
        PATH.lineTo(5f, 13.5f);
        c.drawPath(PATH, p);
    }

    private static void drawImage(Canvas c, Paint p) {
        rrect(c, p, 3f, 4.5f, 21f, 19.5f, 2.2f);
        dot(c, p, 8.4f, 9.4f, 1.8f);
        PATH.reset();
        PATH.moveTo(4.4f, 17.4f);
        PATH.lineTo(9.6f, 12.2f);
        PATH.lineTo(13.3f, 15.9f);
        PATH.lineTo(16.2f, 13f);
        PATH.lineTo(20f, 17.4f);
        c.drawPath(PATH, p);
    }

    private static void drawInfo(Canvas c, Paint p) {
        dot(c, p, 12, 12, 8.4f);
        p.setStyle(Paint.Style.FILL);
        dot(c, p, 12, 7.6f, 1.2f);
        p.setStyle(Paint.Style.STROKE);
        line(c, p, 12, 11f, 12, 16.6f);
    }

    private static void drawRefresh(Canvas c, Paint p) {
        RECT.set(3.4f, 3.4f, 20.6f, 20.6f);
        c.drawArc(RECT, -60, 290, false, p);
        PATH.reset();
        PATH.moveTo(16.2f, 2.2f);
        PATH.lineTo(20.4f, 3.8f);
        PATH.lineTo(17.6f, 7.2f);
        c.drawPath(PATH, p);
    }

    /** 数据探针：屏幕 + 生命体征波形。 */
    private static void drawProbe(Canvas c, Paint p) {
        rrect(c, p, 3.2f, 4.4f, 20.8f, 19.6f, 3.4f);
        PATH.reset();
        PATH.moveTo(6.2f, 13.2f);
        PATH.lineTo(8.9f, 13.2f);
        PATH.lineTo(10.6f, 9.2f);
        PATH.lineTo(13.2f, 17.2f);
        PATH.lineTo(14.9f, 12.2f);
        PATH.lineTo(17.8f, 12.2f);
        c.drawPath(PATH, p);
        p.setStyle(Paint.Style.FILL);
        dot(c, p, 16.8f, 7.8f, 1.1f);
    }

    private static void drawSun(Canvas c, Paint p) {
        dot(c, p, 12, 12, 4.2f);
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(i * 45);
            float x1 = 12 + (float) Math.cos(a) * 7.2f;
            float y1 = 12 + (float) Math.sin(a) * 7.2f;
            float x2 = 12 + (float) Math.cos(a) * 9.6f;
            float y2 = 12 + (float) Math.sin(a) * 9.6f;
            line(c, p, x1, y1, x2, y2);
        }
    }

    private static void drawLocate(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(12, 21.4f);
        PATH.cubicTo(12, 21.4f, 5.2f, 14.6f, 5.2f, 9.6f);
        PATH.cubicTo(5.2f, 6.0f, 8.2f, 3.0f, 12f, 3.0f);
        PATH.cubicTo(15.8f, 3.0f, 18.8f, 6.0f, 18.8f, 9.6f);
        PATH.cubicTo(18.8f, 14.6f, 12f, 21.4f, 12f, 21.4f);
        PATH.close();
        c.drawPath(PATH, p);
        p.setStyle(Paint.Style.FILL);
        dot(c, p, 12, 9.6f, 2.1f);
        p.setStyle(Paint.Style.STROKE);
    }

    private static void drawFan(Canvas c, Paint p) {        dot(c, p, 12, 12, 8.2f);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians(45 + i * 90);
            float x = 12 + (float) Math.cos(a) * 4.4f;
            float y = 12 + (float) Math.sin(a) * 4.4f;
            dot(c, p, x, y, 2.1f);
        }
        p.setStyle(Paint.Style.STROKE);
        dot(c, p, 12, 12, 1.2f);
    }

    private static void drawBell(Canvas c, Paint p) {
        PATH.reset();
        PATH.moveTo(6.4f, 16.6f);
        PATH.lineTo(6.4f, 10.8f);
        PATH.cubicTo(6.4f, 7.7f, 8.9f, 5.2f, 12f, 5.2f);
        PATH.cubicTo(15.1f, 5.2f, 17.6f, 7.7f, 17.6f, 10.8f);
        PATH.lineTo(17.6f, 16.6f);
        PATH.lineTo(19.2f, 18.4f);
        PATH.lineTo(4.8f, 18.4f);
        PATH.close();
        c.drawPath(PATH, p);
        line(c, p, 10.2f, 21f, 13.8f, 21f);
    }

    private Icons() {}
}
