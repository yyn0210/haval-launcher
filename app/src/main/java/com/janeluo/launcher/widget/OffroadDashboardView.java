package com.janeluo.launcher.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import com.janeluo.launcher.data.OffroadState;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 越野仪表视图（2026-11-10 重构；2026-11-13 调整 4×2 信息架构）。
 *
 * 4×2（中卡）：
 *  - 左：姿态球（人工地平仪 + 罗盘环 + 坡度/侧倾/方位数字）；
 *  - 右：2×2 读数网格（海拔/气压/扭矩/转速）+ 全宽扭矩条与量程。
 *  胎压/胎温与车模不再进入 4×2：胎压已有独立 3×1 胎压卡，且 H6 轴扭矩不可用时
 *  车模在该尺寸内不承载数据，反而挤压姿态主视觉。把空间还给姿态球与动力读数。
 *
 * 6×2 / 详情页：
 *  - 左姿态球 + 中俯视车模与四轮（胎压/胎温、4WD 轴扭矩环）+ 右 2×2 读数栏，
 *  保留整车态势的空间叙事。
 *
 * 全部自绘：不使用 OEM 位图，主题热切换时只需 invalidate；姿态变化带 420ms 缓动。
 */
public class OffroadDashboardView extends View {
    private boolean large, headerVisible = true, detailMode, demo;
    private float textScale = 1f;

    // ---- 状态快照 ----
    private boolean hasData, available;
    private boolean slopeValid, rollValid, bearingValid, altitudeValid, baroValid, modeValid;
    private float slope, roll, bearing;
    private int altitude, baro, mode;
    private boolean torqueValid, engineTorqueValid, estimatedTorqueValid, rpmValid;
    private boolean frontAxleValid, rearAxleValid;
    private int torqueSource = OffroadState.TORQUE_NONE;
    private String torqueUnit = "Nm";
    private float torqueValue, torqueFraction;
    private int engineRpm, frontAxle, rearAxle;
    private final float[] tireP = {Float.NaN, Float.NaN, Float.NaN, Float.NaN};
    private final float[] tireT = {Float.NaN, Float.NaN, Float.NaN, Float.NaN};
    private boolean tireWarning;

    // ---- 姿态缓动 ----
    private boolean hasShown;
    private float shownSlope, shownRoll, shownBearing;
    private float fromSlope, fromRoll, fromBearing, toSlope, toRoll, toBearing;
    private ValueAnimator animator;

    // ---- 画笔 ----
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textNumber = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textUnit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textMicro = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textChip = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textTitle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textEyebrow = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Layout layout = new Layout();

    public OffroadDashboardView(Context c) {
        super(c);
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
    }

    public void setLarge(boolean l) {
        if (large == l) return;
        large = l;
        invalidate();
    }

    public boolean isLarge() { return large; }

    /** 详情页隐藏内部标题行，避免与对话框标题重复。 */
    public void setHeaderVisible(boolean v) {
        headerVisible = v;
        invalidate();
    }

    public void setDetailMode(boolean d) {
        detailMode = d;
        textScale = d ? 1.16f : 1f;
        invalidate();
    }

    public void refreshTheme() { invalidate(); }

    public void setState(OffroadState s, VehicleState v, boolean demoActive) {
        demo = demoActive;
        if (s != null) {
            hasData = s.hasData;
            available = s.available;
            slopeValid = s.slopeValid;
            rollValid = s.rollValid;
            bearingValid = s.bearingValid;
            slope = s.slope;
            roll = s.roll;
            bearing = s.bearing;
            altitudeValid = s.altitudeValid;
            altitude = s.altitude;
            baroValid = s.baroValid;
            baro = s.baroHpa;
            modeValid = s.drivingModeValid;
            mode = s.drivingMode;
            torqueValid = s.torqueValid;
            engineTorqueValid = s.engineTorqueValid;
            estimatedTorqueValid = s.estimatedTorqueValid;
            rpmValid = s.engineRpmValid;
            frontAxleValid = s.frontAxleTorqueValid;
            rearAxleValid = s.rearAxleTorqueValid;
            torqueSource = s.torqueSource;
            torqueUnit = s.torqueUnit == null ? "Nm" : s.torqueUnit;
            torqueValue = s.torqueValue;
            torqueFraction = s.torqueFraction;
            engineRpm = s.engineRpm;
            frontAxle = s.frontAxleTorque;
            rearAxle = s.rearAxleTorque;
        }
        if (v != null) {
            for (int i = 0; i < 4; i++) {
                tireP[i] = v.tire_pressures[i];
                tireT[i] = v.tire_temps[i];
            }
            tireWarning = v.tirepress_warning || v.tiretemp_warning;
        }
        animateAttitude();
        invalidate();
    }

    private void animateAttitude() {
        if (!hasShown) {
            shownSlope = slope;
            shownRoll = roll;
            shownBearing = bearing;
            hasShown = true;
            return;
        }
        boolean changed = Math.abs(shownSlope - slope) > 0.05f
                || Math.abs(shownRoll - roll) > 0.05f
                || Math.abs(shortestDelta(shownBearing, bearing)) > 0.05f;
        if (!changed) return;
        if (animator != null) animator.cancel();
        fromSlope = shownSlope;
        fromRoll = shownRoll;
        fromBearing = shownBearing;
        toSlope = slope;
        toRoll = roll;
        toBearing = shownBearing + shortestDelta(shownBearing, bearing);
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(420);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            shownSlope = fromSlope + (toSlope - fromSlope) * t;
            shownRoll = fromRoll + (toRoll - fromRoll) * t;
            shownBearing = fromBearing + (toBearing - fromBearing) * t;
            invalidate();
        });
        animator.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) { animator.cancel(); animator = null; }
        super.onDetachedFromWindow();
    }

    private static float shortestDelta(float from, float to) {
        return (to - from + 540f) % 360f - 180f;
    }

    private static float norm(float deg) {
        return (deg % 360f + 360f) % 360f;
    }

    // =====================================================================
    // 绘制入口
    // =====================================================================

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        applyTheme();
        computeLayout(w, h);
        drawBackdrop(c, w, h);
        if (headerVisible) drawHeader(c);
        drawAttitude(c);
        if (large || detailMode) drawCar(c);
        drawReadouts(c);
    }

    private void applyTheme() {
        int ink = Theme.ink(), sec = Theme.inkSecondary(), ter = Theme.inkTertiary();
        float ts = textScale;
        textNumber.setTypeface(Design.light());
        textNumber.setTextSize(Ui.px(26f * ts));
        textNumber.setLetterSpacing(-0.02f);
        textNumber.setColor(ink);
        textLabel.setTypeface(Design.medium());
        textLabel.setTextSize(Ui.px(14f * ts));
        textLabel.setLetterSpacing(0.06f);
        textLabel.setColor(ter);
        textUnit.setTypeface(Design.medium());
        textUnit.setTextSize(Ui.px(14f * ts));
        textUnit.setLetterSpacing(0.02f);
        textUnit.setColor(ter);
        textMicro.setTypeface(Design.medium());
        textMicro.setTextSize(Ui.px(12f * ts));
        textMicro.setLetterSpacing(0.04f);
        textMicro.setColor(ter);
        textChip.setTypeface(Design.medium());
        textChip.setTextSize(Ui.px(16f * ts));
        textChip.setLetterSpacing(0.02f);
        textChip.setColor(ink);
        textTitle.setTypeface(Design.medium());
        textTitle.setTextSize(Ui.px(16f * ts));
        textTitle.setLetterSpacing(0.02f);
        textTitle.setColor(sec);
        textEyebrow.setTypeface(Design.medium());
        textEyebrow.setTextSize(Ui.px(12f * ts));
        textEyebrow.setLetterSpacing(0.18f);
        textEyebrow.setColor(ter);
        stroke.setStrokeWidth(Ui.px(1f));
        fill.setShader(null);
        fill.setAlpha(255);
    }

    private void computeLayout(int w, int h) {
        float pad = Ui.px(detailMode ? 30 : 18);
        float headerH = headerVisible ? Ui.px(detailMode ? 36 : 26) : 0;
        float top = pad + headerH;
        float bottom = h - pad;
        float bodyH = Math.max(Ui.px(80), bottom - top);
        float gap = Ui.px(detailMode ? 26 : 12);
        boolean expanded = large || detailMode;

        float leftW, rightW, carW = 0;
        if (expanded) {
            leftW = w * 0.27f;
            rightW = w * 0.30f;
            carW = w - pad * 2 - leftW - rightW - gap * 2;
            if (carW < w * 0.16f) {
                // 极窄场景（画廊预览）保底：压缩左右区
                leftW = w * 0.30f;
                rightW = w * 0.26f;
                carW = w - pad * 2 - leftW - rightW - gap * 2;
            }
        } else {
            // 4×2：没有车模区，两栏布局，右侧读数栏直接吃掉原中栏宽度
            leftW = w * 0.35f;
            rightW = w - pad * 2 - leftW - gap;
        }

        layout.pad = pad;
        layout.headerH = headerH;
        layout.top = top;
        layout.bottom = bottom;
        layout.bodyH = bodyH;
        layout.leftX = pad;
        layout.leftW = leftW;
        if (expanded) {
            layout.carX = pad + leftW + gap;
            layout.carW = Math.max(Ui.px(80), carW);
            layout.rightX = layout.carX + layout.carW + gap;
        } else {
            layout.carX = 0;
            layout.carW = 0;
            layout.rightX = pad + leftW + gap;
        }
        layout.rightW = Math.max(Ui.px(80), rightW);
        if (expanded) {
            layout.attR = Math.min(leftW, bodyH) * (detailMode ? 0.40f : 0.37f);
            layout.attR = Math.min(layout.attR, leftW * 0.38f);
        } else {
            // 4×2 把车模区让给姿态球：球径接近 6×2，越野姿态重新成为主视觉
            layout.attR = Math.min(bodyH * 0.40f, leftW * 0.40f);
        }
        layout.attCx = layout.leftX + leftW / 2f;
        // 0.44 比原 0.46 略上移：为罗盘 S 字与下方姿态数字让出安全间距
        layout.attCy = top + bodyH * 0.44f;
        layout.chipW = Math.min(layout.rightW, Ui.px(large || detailMode ? 170 : 126));
        layout.chipH = Ui.px(large || detailMode ? 32 : 26);
        layout.chipX = w - pad - layout.chipW;
        layout.chipY = pad + (headerH - layout.chipH) / 2f;
        layout.readoutTop = headerVisible ? top : top + layout.chipH + Ui.px(12);
    }

    // =====================================================================
    // 背景 / 标题
    // =====================================================================

    private void drawBackdrop(Canvas c, int w, int h) {
        int save = c.save();
        Path clip = new Path();
        clip.addRoundRect(new RectF(0, 0, w, h), Ui.px(24), Ui.px(24), Path.Direction.CW);
        c.clipPath(clip);

        // 姿态球后的氛围光
        fill.setShader(new RadialGradient(layout.attCx, layout.attCy, layout.attR * 1.9f,
                new int[]{Design.alpha(Theme.accent(), Theme.isDark() ? 32 : 20),
                        Design.alpha(Theme.accent(), 0)},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(layout.attCx, layout.attCy, layout.attR * 1.9f, fill);
        fill.setShader(null);

        // 等高线：让卡片有「地形图」的质感，但不抢读数
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1f));
        stroke.setColor(Design.alpha(Theme.accent(), Theme.isDark() ? 13 : 9));
        for (int i = 0; i < 4; i++) {
            float baseY = h * (0.12f + i * 0.24f);
            Path p = new Path();
            p.moveTo(-w * 0.03f, baseY);
            p.cubicTo(w * 0.18f, baseY - h * 0.17f,
                    w * 0.34f, baseY + h * 0.15f,
                    w * 0.52f, baseY + h * 0.02f);
            p.cubicTo(w * 0.68f, baseY - h * 0.12f,
                    w * 0.84f, baseY + h * 0.13f,
                    w * 1.03f, baseY - h * 0.04f);
            c.drawPath(p, stroke);
        }
        c.restoreToCount(save);
    }

    private void drawHeader(Canvas c) {
        float cy = layout.pad + layout.headerH / 2f;
        int dotColor = demo ? Theme.warn() : hasData ? Theme.good() : Theme.inkTertiary();
        fill.setColor(dotColor);
        c.drawCircle(layout.pad + Ui.px(3), cy, Ui.px(3), fill);

        textTitle.setTextAlign(Paint.Align.LEFT);
        textTitle.setColor(Theme.inkSecondary());
        float x = layout.pad + Ui.px(12);
        c.drawText("越野仪表", x, baseline(textTitle, cy), textTitle);
        float tw = textTitle.measureText("越野仪表");
        textEyebrow.setTextAlign(Paint.Align.LEFT);
        textEyebrow.setColor(Theme.inkTertiary());
        c.drawText("OFF-ROAD", x + tw + Ui.px(10), baseline(textEyebrow, cy), textEyebrow);

        drawModeChip(c, layout.chipX, layout.chipY, layout.chipW, layout.chipH);
    }

    private void drawModeChip(Canvas c, float x, float y, float w, float h) {
        boolean ok = modeValid;
        fill.setColor(ok ? Design.alpha(Theme.accent(), Theme.isDark() ? 34 : 24) : Theme.chipBg());
        c.drawRoundRect(x, y, x + w, y + h, h / 2f, h / 2f, fill);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1f));
        stroke.setColor(ok ? Design.alpha(Theme.accent(), 96) : Theme.surfaceBorder());
        c.drawRoundRect(x, y, x + w, y + h, h / 2f, h / 2f, stroke);

        float ix = x + Ui.px(11), iy = y + h / 2f;
        drawTerrainIcon(c, ix, iy, Ui.px(13), ok ? Theme.accent() : Theme.inkTertiary());

        String label = ok ? OffroadState.driveModeLabel(mode) : "模式 —";
        textChip.setTextAlign(Paint.Align.LEFT);
        textChip.setColor(ok ? Theme.ink() : Theme.inkTertiary());
        drawTextFit(c, label, ix + Ui.px(19), baseline(textChip, iy),
                w - Ui.px(30), textChip);
    }

    /** 两座山峰的地形图标。 */
    private void drawTerrainIcon(Canvas c, float x, float cy, float size, int color) {
        float h = size * 0.82f;
        float y = cy + h / 2f;
        Path p = new Path();
        p.moveTo(x, y);
        p.lineTo(x + size * 0.30f, y - h * 0.88f);
        p.lineTo(x + size * 0.50f, y - h * 0.30f);
        p.lineTo(x + size * 0.66f, y - h * 0.64f);
        p.lineTo(x + size, y);
        p.close();
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(color);
        c.drawPath(p, fill);
    }

    // =====================================================================
    // 姿态球
    // =====================================================================

    private void drawAttitude(Canvas c) {
        float cx = layout.attCx, cy = layout.attCy, R = layout.attR;
        int accent = Theme.accent();

        // 外环
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1.2f));
        stroke.setColor(Theme.isDark() ? 0x33FFFFFF : 0x220C1626);
        c.drawCircle(cx, cy, R, stroke);

        // 罗盘刻度
        for (int deg = 0; deg < 360; deg += 5) {
            float a = (float) Math.toRadians(deg - 90);
            boolean major = deg % 45 == 0;
            boolean mid = deg % 15 == 0;
            float len = major ? R * 0.11f : mid ? R * 0.07f : R * 0.035f;
            float r1 = R - len, r2 = R - Ui.px(1.5f);
            stroke.setStrokeWidth(major ? Ui.px(1.6f) : Ui.px(1f));
            stroke.setColor(major
                    ? (Theme.isDark() ? 0xAAFFFFFF : 0x990C1626)
                    : (Theme.isDark() ? 0x3DFFFFFF : 0x220C1626));
            c.drawLine(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1,
                    cx + (float) Math.cos(a) * r2, cy + (float) Math.sin(a) * r2, stroke);
        }

        // 方位字（N/E/S/W）
        textMicro.setTextAlign(Paint.Align.CENTER);
        textMicro.setColor(Theme.inkTertiary());
        float labelR = R + Ui.px(11);
        c.drawText("N", cx, cy - labelR + Ui.px(3), textMicro);
        c.drawText("S", cx, cy + labelR + Ui.px(3), textMicro);
        c.drawText("E", cx + labelR, cy + Ui.px(3), textMicro);
        c.drawText("W", cx - labelR, cy + Ui.px(3), textMicro);

        // 方位角标记（环上的三角）：尖端只探出外环 2px，避免指向正南/正北时压住 S/N 方位字
        float ba = (float) Math.toRadians(norm(shownBearing) - 90);
        Path needle = new Path();
        float tipR = R + Ui.px(2), baseR = R - Ui.px(5), half = Ui.px(5);
        needle.moveTo(cx + (float) Math.cos(ba) * tipR, cy + (float) Math.sin(ba) * tipR);
        needle.lineTo(cx + (float) Math.cos(ba + 0.13f) * baseR, cy + (float) Math.sin(ba + 0.13f) * baseR);
        needle.lineTo(cx + (float) Math.cos(ba - 0.13f) * baseR, cy + (float) Math.sin(ba - 0.13f) * baseR);
        needle.close();
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(accent);
        c.drawPath(needle, fill);

        // 内盘：人工地平仪
        float discR = R - R * 0.17f;
        int save = c.save();
        Path clip = new Path();
        clip.addCircle(cx, cy, discR, Path.Direction.CW);
        c.clipPath(clip);
        c.rotate(-shownRoll, cx, cy);
        float ppd = R * 1.15f / 45f;
        c.translate(0, shownSlope * ppd);

        boolean dark = Theme.isDark();
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(new LinearGradient(0, cy - discR * 1.8f, 0, cy,
                dark ? 0xFF1B4E8A : 0xFFBBD9F5,
                dark ? 0xFF4C86BC : 0xFFE8F4FF, Shader.TileMode.CLAMP));
        c.drawRect(cx - discR * 1.8f, cy - discR * 1.8f, cx + discR * 1.8f, cy, fill);
        fill.setShader(new LinearGradient(0, cy, 0, cy + discR * 1.8f,
                dark ? 0xFF6B4A2E : 0xFFC9A57B,
                dark ? 0xFF2A1C12 : 0xFF8C6742, Shader.TileMode.CLAMP));
        c.drawRect(cx - discR * 1.8f, cy, cx + discR * 1.8f, cy + discR * 1.8f, fill);
        fill.setShader(null);

        // 地平线
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(2f));
        stroke.setColor(dark ? 0xFFE8F1FF : 0xFFFFFFFF);
        c.drawLine(cx - discR * 1.8f, cy, cx + discR * 1.8f, cy, stroke);

        // 俯仰刻度
        stroke.setStrokeWidth(Ui.px(1f));
        for (int deg = -30; deg <= 30; deg += 10) {
            if (deg == 0) continue;
            float y = cy - deg * ppd;
            float halfW = (Math.abs(deg) % 20 == 0) ? discR * 0.40f : discR * 0.27f;
            stroke.setColor(dark ? 0x66D8E8FF : 0x66324A66);
            c.drawLine(cx - halfW, y, cx - halfW * 0.35f, y, stroke);
            c.drawLine(cx + halfW * 0.35f, y, cx + halfW, y, stroke);
            textMicro.setTextAlign(Paint.Align.RIGHT);
            textMicro.setColor(dark ? 0x99D8E8FF : 0x99324A66);
            c.drawText(String.valueOf(Math.abs(deg)),
                    cx - halfW - Ui.px(4), y + Ui.px(3), textMicro);
        }
        c.restoreToCount(save);

        // 内盘描边
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1f));
        stroke.setColor(dark ? 0x44FFFFFF : 0x330C1626);
        c.drawCircle(cx, cy, discR, stroke);

        drawReticle(c, cx, cy, R);

        // 横滚弧
        RectF arc = new RectF(cx - R * 0.90f, cy - R * 0.90f,
                cx + R * 0.90f, cy + R * 0.90f);
        stroke.setStrokeWidth(Ui.px(1f));
        stroke.setColor(dark ? 0x33FFFFFF : 0x220C1626);
        c.drawArc(arc, -150, 120, false, stroke);
        for (int deg = -60; deg <= 60; deg += 10) {
            float a = (float) Math.toRadians(-90 + deg);
            float r1 = R * 0.90f;
            float r2 = r1 - ((deg % 30 == 0) ? Ui.px(6) : Ui.px(3));
            stroke.setColor(deg % 30 == 0
                    ? (dark ? 0x88FFFFFF : 0x770C1626)
                    : (dark ? 0x33FFFFFF : 0x220C1626));
            c.drawLine(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1,
                    cx + (float) Math.cos(a) * r2, cy + (float) Math.sin(a) * r2, stroke);
        }
        float rollClamped = Math.max(-60f, Math.min(60f, shownRoll));
        float ra = (float) Math.toRadians(-90 + rollClamped);
        float mr = R * 0.90f;
        Path marker = new Path();
        marker.moveTo(cx + (float) Math.cos(ra) * (mr - Ui.px(2)),
                cy + (float) Math.sin(ra) * (mr - Ui.px(2)));
        marker.lineTo(cx + (float) Math.cos(ra + 0.10f) * (mr - Ui.px(9)),
                cy + (float) Math.sin(ra + 0.10f) * (mr - Ui.px(9)));
        marker.lineTo(cx + (float) Math.cos(ra - 0.10f) * (mr - Ui.px(9)),
                cy + (float) Math.sin(ra - 0.10f) * (mr - Ui.px(9)));
        marker.close();
        fill.setColor(accent);
        c.drawPath(marker, fill);

        drawAttitudeNumbers(c);
    }

    /** 姿态球中心的固定车标（俯视小车）。 */
    private void drawReticle(Canvas c, float cx, float cy, float R) {
        int ink = Theme.ink();
        float w = R * 0.15f, h = R * 0.28f;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1.3f));
        stroke.setColor(Design.alpha(ink, 220));
        RectF body = new RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
        c.drawRoundRect(body, w * 0.34f, w * 0.34f, stroke);
        c.drawLine(cx - w * 0.30f, cy - h * 0.10f, cx + w * 0.30f, cy - h * 0.10f, stroke);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(Design.alpha(ink, 200));
        float tw = w * 0.16f, th = h * 0.15f;
        c.drawRoundRect(cx - w * 0.66f, cy - h * 0.24f, cx - w * 0.66f + tw, cy - h * 0.24f + th,
                tw * 0.4f, tw * 0.4f, fill);
        c.drawRoundRect(cx + w * 0.66f - tw, cy - h * 0.24f, cx + w * 0.66f, cy - h * 0.24f + th,
                tw * 0.4f, tw * 0.4f, fill);
        c.drawRoundRect(cx - w * 0.66f, cy + h * 0.08f, cx - w * 0.66f + tw, cy + h * 0.08f + th,
                tw * 0.4f, tw * 0.4f, fill);
        c.drawRoundRect(cx + w * 0.66f - tw, cy + h * 0.08f, cx + w * 0.66f, cy + h * 0.08f + th,
                tw * 0.4f, tw * 0.4f, fill);
    }

    private void drawAttitudeNumbers(Canvas c) {
        // 与罗盘 S 字留出 7px 以上净空，避免 S 看起来像数字的上标
        float y = layout.attCy + layout.attR + Ui.px(38);
        float colW = layout.leftW / 3f;
        drawAttitudeValue(c, layout.leftX + colW * 0.5f, y,
                slopeValid ? Math.round(shownSlope) + "°" : "—", "坡度",
                slopeValid, slopeValid && Math.abs(shownSlope) > 30f);
        drawAttitudeValue(c, layout.leftX + colW * 1.5f, y,
                rollValid ? Math.round(shownRoll) + "°" : "—", "侧倾",
                rollValid, rollValid && Math.abs(shownRoll) > 30f);
        drawAttitudeValue(c, layout.leftX + colW * 2.5f, y,
                bearingValid ? Math.round(norm(shownBearing)) + "°" : "—", "方位",
                bearingValid, false);
    }

    private void drawAttitudeValue(Canvas c, float cx, float y, String value,
                                   String label, boolean valid, boolean warn) {
        textNumber.setTextAlign(Paint.Align.CENTER);
        textNumber.setColor(!valid ? Theme.inkTertiary() : warn ? Theme.warn() : Theme.ink());
        // 4×2 车模让位后左栏更宽，姿态角数字顺势放大一档
        textNumber.setTextSize(Ui.px((large || detailMode ? 22f : 24f) * textScale));
        c.drawText(value, cx, y, textNumber);
        textMicro.setTextAlign(Paint.Align.CENTER);
        textMicro.setColor(warn ? Theme.warn() : Theme.inkTertiary());
        c.drawText(label, cx, y + Ui.px(15f * textScale), textMicro);
    }

    // =====================================================================
    // 车模 + 四轮 + 扭矩
    // =====================================================================

    private void drawCar(Canvas c) {
        float zoneCx = layout.carX + layout.carW / 2f;
        float zoneCy = layout.top + layout.bodyH / 2f;
        float bodyScale = detailMode ? 0.86f : large ? 0.94f : 0.82f;
        float bodyH = Math.min(layout.bodyH * bodyScale, layout.carW * 1.55f);
        float bodyW = bodyH * 0.48f;
        float top = zoneCy - bodyH / 2f;
        float bottom = zoneCy + bodyH / 2f;
        float cx = zoneCx;
        boolean dark = Theme.isDark();

        // 地面阴影
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(dark ? 0x33000000 : 0x1A16203A);
        c.drawOval(cx - bodyW * 0.86f, bottom - bodyH * 0.02f,
                cx + bodyW * 0.86f, bottom + bodyH * 0.10f, fill);

        // 轮位连线（先画，压在车体下）
        float axleFrontY = top + bodyH * 0.235f;
        float axleRearY = top + bodyH * 0.765f;
        float wheelW = bodyW * 0.17f, wheelH = bodyH * 0.15f;
        float leftWheelX = cx - bodyW * 0.54f;
        float rightWheelX = cx + bodyW * 0.54f - wheelW;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1f));
        stroke.setColor(Design.alpha(Theme.accent(), Theme.isDark() ? 54 : 38));
        c.drawLine(leftWheelX + wheelW / 2f, axleFrontY + wheelH / 2f, cx - bodyW * 0.16f, axleFrontY + wheelH / 2f, stroke);
        c.drawLine(rightWheelX + wheelW / 2f, axleFrontY + wheelH / 2f, cx + bodyW * 0.16f, axleFrontY + wheelH / 2f, stroke);
        c.drawLine(leftWheelX + wheelW / 2f, axleRearY + wheelH / 2f, cx - bodyW * 0.16f, axleRearY + wheelH / 2f, stroke);
        c.drawLine(rightWheelX + wheelW / 2f, axleRearY + wheelH / 2f, cx + bodyW * 0.16f, axleRearY + wheelH / 2f, stroke);

        // 车身
        Path body = new Path();
        body.moveTo(cx - bodyW * 0.24f, top);
        body.quadTo(cx, top - bodyW * 0.06f, cx + bodyW * 0.24f, top);
        body.lineTo(cx + bodyW * 0.46f, top + bodyH * 0.10f);
        body.lineTo(cx + bodyW * 0.50f, zoneCy + bodyH * 0.10f);
        body.lineTo(cx + bodyW * 0.46f, bottom - bodyH * 0.08f);
        body.quadTo(cx + bodyW * 0.20f, bottom, cx, bottom);
        body.quadTo(cx - bodyW * 0.20f, bottom, cx - bodyW * 0.46f, bottom - bodyH * 0.08f);
        body.lineTo(cx - bodyW * 0.50f, zoneCy + bodyH * 0.10f);
        body.lineTo(cx - bodyW * 0.46f, top + bodyH * 0.10f);
        body.close();
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(new LinearGradient(0, top, 0, bottom,
                Design.alpha(Theme.accent(), dark ? 46 : 28),
                Design.alpha(Theme.ink(), dark ? 18 : 10), Shader.TileMode.CLAMP));
        c.drawPath(body, fill);
        fill.setShader(null);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1.8f));
        stroke.setColor(dark ? 0xCCFFFFFF : 0x99101820);
        c.drawPath(body, stroke);

        // 后视镜
        fill.setColor(dark ? 0xAAFFFFFF : 0x88101820);
        float mirrorW = bodyW * 0.13f, mirrorH = bodyH * 0.035f;
        c.drawRoundRect(cx - bodyW * 0.61f, top + bodyH * 0.175f,
                cx - bodyW * 0.61f + mirrorW, top + bodyH * 0.175f + mirrorH,
                mirrorH, mirrorH, fill);
        c.drawRoundRect(cx + bodyW * 0.61f - mirrorW, top + bodyH * 0.175f,
                cx + bodyW * 0.61f, top + bodyH * 0.175f + mirrorH,
                mirrorH, mirrorH, fill);

        // 前大灯 / 尾灯
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(2.2f));
        stroke.setColor(dark ? 0xE6DCEBFF : 0xAA9FB4CC);
        c.drawLine(cx - bodyW * 0.32f, top + bodyH * 0.055f,
                cx - bodyW * 0.14f, top + bodyH * 0.055f, stroke);
        c.drawLine(cx + bodyW * 0.14f, top + bodyH * 0.055f,
                cx + bodyW * 0.32f, top + bodyH * 0.055f, stroke);
        stroke.setColor(dark ? 0xCCFF7C7C : 0xAA9E3030);
        c.drawLine(cx - bodyW * 0.32f, bottom - bodyH * 0.055f,
                cx - bodyW * 0.16f, bottom - bodyH * 0.055f, stroke);
        c.drawLine(cx + bodyW * 0.16f, bottom - bodyH * 0.055f,
                cx + bodyW * 0.32f, bottom - bodyH * 0.055f, stroke);

        // 前格栅 + 机盖折线
        stroke.setStrokeWidth(Ui.px(1f));
        stroke.setColor(dark ? 0x55FFFFFF : 0x33101820);
        c.drawLine(cx - bodyW * 0.20f, top + bodyH * 0.095f,
                cx + bodyW * 0.20f, top + bodyH * 0.095f, stroke);
        for (int i = -1; i <= 1; i++) {
            float gx = cx + i * bodyW * 0.09f;
            c.drawLine(gx, top + bodyH * 0.075f, gx, top + bodyH * 0.095f, stroke);
        }
        c.drawLine(cx - bodyW * 0.18f, top + bodyH * 0.145f,
                cx - bodyW * 0.30f, top + bodyH * 0.215f, stroke);
        c.drawLine(cx + bodyW * 0.18f, top + bodyH * 0.145f,
                cx + bodyW * 0.30f, top + bodyH * 0.215f, stroke);

        // 座舱 / 风挡
        RectF roof = new RectF(cx - bodyW * 0.32f, top + bodyH * 0.30f,
                cx + bodyW * 0.32f, top + bodyH * 0.63f);
        fill.setShader(new LinearGradient(0, roof.top, 0, roof.bottom,
                dark ? 0x5C000000 : 0x1A101820,
                dark ? 0x2E000000 : 0x0A101820, Shader.TileMode.CLAMP));
        c.drawRoundRect(roof, bodyW * 0.10f, bodyW * 0.10f, fill);
        fill.setShader(null);
        stroke.setStrokeWidth(Ui.px(1f));
        stroke.setColor(dark ? 0x66FFFFFF : 0x44101820);
        c.drawRoundRect(roof, bodyW * 0.10f, bodyW * 0.10f, stroke);
        // 玻璃反光
        stroke.setStrokeWidth(Ui.px(1.4f));
        stroke.setColor(dark ? 0x22FFFFFF : 0x66FFFFFF);
        c.drawLine(roof.left + roof.width() * 0.18f, roof.bottom - roof.height() * 0.12f,
                roof.left + roof.width() * 0.44f, roof.top + roof.height() * 0.14f, stroke);
        // 车顶行李架
        stroke.setStrokeWidth(Ui.px(1f));
        stroke.setColor(dark ? 0x88FFFFFF : 0x55101820);
        c.drawLine(cx - bodyW * 0.26f, top + bodyH * 0.345f,
                cx + bodyW * 0.26f, top + bodyH * 0.345f, stroke);

        Path windshield = new Path();
        windshield.moveTo(cx - bodyW * 0.30f, top + bodyH * 0.245f);
        windshield.quadTo(cx, top + bodyH * 0.205f, cx + bodyW * 0.30f, top + bodyH * 0.245f);
        windshield.lineTo(cx + bodyW * 0.26f, top + bodyH * 0.295f);
        windshield.quadTo(cx, top + bodyH * 0.265f, cx - bodyW * 0.26f, top + bodyH * 0.295f);
        windshield.close();
        fill.setShader(new LinearGradient(0, top + bodyH * 0.205f, 0, top + bodyH * 0.295f,
                dark ? 0xCC2A3B50 : 0x55101820,
                dark ? 0x88101A26 : 0x33101820, Shader.TileMode.CLAMP));
        c.drawPath(windshield, fill);
        fill.setShader(null);

        Path rearWindow = new Path();
        rearWindow.moveTo(cx - bodyW * 0.28f, bottom - bodyH * 0.245f);
        rearWindow.quadTo(cx, bottom - bodyH * 0.215f, cx + bodyW * 0.28f, bottom - bodyH * 0.245f);
        rearWindow.lineTo(cx + bodyW * 0.24f, bottom - bodyH * 0.295f);
        rearWindow.quadTo(cx, bottom - bodyH * 0.265f, cx - bodyW * 0.24f, bottom - bodyH * 0.295f);
        rearWindow.close();
        fill.setColor(dark ? 0xAA1E2C3E : 0x3A101820);
        c.drawPath(rearWindow, fill);

        // 中轴线
        stroke.setColor(dark ? 0x22FFFFFF : 0x22101820);
        stroke.setStrokeWidth(Ui.px(1f));
        c.drawLine(cx, top + bodyH * 0.31f, cx, bottom - bodyH * 0.10f, stroke);

        // 四轮 + 胎压/胎温
        drawWheel(c, leftWheelX, axleFrontY, wheelW, wheelH, 0, true);
        drawWheel(c, rightWheelX, axleFrontY, wheelW, wheelH, 1, false);
        drawWheel(c, leftWheelX, axleRearY, wheelW, wheelH, 2, true);
        drawWheel(c, rightWheelX, axleRearY, wheelW, wheelH, 3, false);

        // 4WD 轴扭矩：车轮外圈环形进度，不再在车体中间放竖条。
        // 前轴两轮同值、后轴两轮同值；本车 193/194 不可用时整组不画。
        if (frontAxleValid) {
            drawTorqueRing(c, leftWheelX, axleFrontY, wheelW, wheelH, frontAxle);
            drawTorqueRing(c, rightWheelX, axleFrontY, wheelW, wheelH, frontAxle);
        }
        if (rearAxleValid) {
            drawTorqueRing(c, leftWheelX, axleRearY, wheelW, wheelH, rearAxle);
            drawTorqueRing(c, rightWheelX, axleRearY, wheelW, wheelH, rearAxle);
        }
    }

    private void drawWheel(Canvas c, float x, float y, float w, float h, int idx, boolean leftSide) {
        float p = tireP[idx];
        float t = tireT[idx];
        boolean invalid = Float.isNaN(p);
        boolean bad = !invalid && (tireWarning || p < 200f || p > 300f);
        int color = invalid ? Theme.inkTertiary() : (bad ? Theme.warn() : Theme.good());

        if (bad) {
            fill.setColor(Design.alpha(Theme.warn(), 44));
            c.drawCircle(x + w / 2f, y + h / 2f, w * 1.9f, fill);
        }
        fill.setColor(Theme.isDark() ? 0xFF0D1219 : 0xFF1B2431);
        RectF tire = new RectF(x, y, x + w, y + h);
        c.drawRoundRect(tire, w * 0.36f, w * 0.36f, fill);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1.6f));
        stroke.setColor(color);
        RectF ring = new RectF(tire);
        ring.inset(Ui.px(1.2f), Ui.px(1.2f));
        c.drawRoundRect(ring, w * 0.31f, w * 0.31f, stroke);

        // 读数：左侧右对齐，右侧左对齐
        textNumber.setTextSize(Ui.px((large || detailMode ? 16f : 14f) * textScale));
        textNumber.setColor(invalid ? Theme.inkTertiary() : (bad ? Theme.warn() : Theme.ink()));
        String value = invalid ? "--" : String.valueOf(Math.round(p));
        float baseY = y + h * 0.42f;
        if (leftSide) {
            textNumber.setTextAlign(Paint.Align.RIGHT);
            c.drawText(value, x - Ui.px(7), baseY, textNumber);
            textMicro.setTextAlign(Paint.Align.RIGHT);
            textMicro.setColor(invalid ? Theme.inkTertiary() : (bad ? Theme.warn() : Theme.inkTertiary()));
            c.drawText("kPa", x - Ui.px(7), baseY + Ui.px(11f * textScale), textMicro);
            if ((large || detailMode) && !Float.isNaN(t)) {
                c.drawText(Math.round(t) + "℃", x - Ui.px(7), baseY + Ui.px(22f * textScale), textMicro);
            }
        } else {
            textNumber.setTextAlign(Paint.Align.LEFT);
            c.drawText(value, x + w + Ui.px(7), baseY, textNumber);
            textMicro.setTextAlign(Paint.Align.LEFT);
            textMicro.setColor(invalid ? Theme.inkTertiary() : (bad ? Theme.warn() : Theme.inkTertiary()));
            c.drawText("kPa", x + w + Ui.px(7), baseY + Ui.px(11f * textScale), textMicro);
            if ((large || detailMode) && !Float.isNaN(t)) {
                c.drawText(Math.round(t) + "℃", x + w + Ui.px(7), baseY + Ui.px(22f * textScale), textMicro);
            }
        }
    }

    /**
     * 4WD 轴扭矩环：贴在轮胎外圈的细环，从 12 点顺时针填充。
     * 比车体中间的竖条更干净，也让「前/后轴各多少」直接落在对应车轮上。
     */
    private void drawTorqueRing(Canvas c, float x, float y, float w, float h, int percent) {
        float pad = Ui.px(3f);
        RectF arc = new RectF(x - pad, y - pad, x + w + pad, y + h + pad);
        float strokeW = Ui.px(2.2f);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeWidth(strokeW);
        stroke.setColor(Theme.isDark() ? 0x26FFFFFF : 0x14101820);
        c.drawArc(arc, -90f, 360f, false, stroke);
        float p = Math.max(0f, Math.min(1f, percent / 100f));
        if (p > 0f) {
            stroke.setStrokeWidth(strokeW * 2.2f);
            stroke.setColor(Design.alpha(Theme.accent(), Theme.isDark() ? 30 : 18));
            c.drawArc(arc, -90f, 360f * p, false, stroke);
            stroke.setStrokeWidth(strokeW);
            stroke.setColor(Theme.accent());
            c.drawArc(arc, -90f, 360f * p, false, stroke);
        }
        stroke.setStrokeCap(Paint.Cap.BUTT);
    }

    // =====================================================================
    // 右侧读数
    // =====================================================================

    private void drawReadouts(Canvas c) {
        float x = layout.rightX;
        float w = layout.rightW;
        float top = layout.readoutTop;
        float bottom = layout.bottom;
        float h = bottom - top;
        boolean expanded = large || detailMode;

        if (!headerVisible) {
            drawModeChip(c, x, layout.top, layout.chipW, layout.chipH);
        }

        // 分区竖线
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1f));
        stroke.setColor(Theme.surfaceBorder());
        c.drawLine(x - Ui.px(6), layout.top, x - Ui.px(6), bottom, stroke);

        // 4×2 与 6×2/详情共用同一套读数骨架：2×2 指标 + 全宽扭矩条。
        // 4×2 只是没有车模/胎压，右侧栏因此更宽，字号与 6×2 一致。
        float cellW = w / 2f;
        float cellH = h * 0.34f;
        drawMetric(c, x, top, cellW, cellH, "海拔",
                altitudeValid ? String.valueOf(altitude) : "—", "m", altitudeValid, -1);
        drawMetric(c, x + cellW, top, cellW, cellH, "气压",
                baroValid ? String.valueOf(baro) : "—", "hPa", baroValid, -1);
        drawMetric(c, x, top + cellH, cellW, cellH, "扭矩",
                torqueValid ? formatTorque() : "—", torqueUnit, torqueValid, -1);
        drawMetric(c, x + cellW, top + cellH, cellW, cellH, "转速",
                rpmValid ? String.valueOf(engineRpm) : "—", "rpm", rpmValid, -1);

        float barY = top + cellH * 2f + Ui.px(4);
        drawBar(c, x, barY, w, Ui.px(5), torqueFraction, torqueValid);
        drawTorqueScale(c, x, barY, w);

        float footY = bottom - Ui.px(4);
        if (expanded) {
            // 6×2/详情：底部保留胎压摘要，作为整车态势的一部分
            String tireText;
            int tireColor;
            if (tireWarning) { tireText = "胎压异常"; tireColor = Theme.warn(); }
            else if (!Float.isNaN(tireP[0]) || !Float.isNaN(tireP[1])
                    || !Float.isNaN(tireP[2]) || !Float.isNaN(tireP[3])) {
                tireText = "胎压正常"; tireColor = Theme.good();
            } else { tireText = "胎压 —"; tireColor = Theme.inkTertiary(); }
            fill.setColor(tireColor);
            c.drawCircle(x + Ui.px(4), footY - Ui.px(3), Ui.px(3), fill);
            textMicro.setTextAlign(Paint.Align.LEFT);
            textMicro.setColor(tireColor);
            c.drawText(tireText, x + Ui.px(12), footY, textMicro);
        }
        // 4×2 已移除胎压；扭矩无效时量程行已写「扭矩信号未就绪」，这里不再重复来源。
        if (expanded || torqueValid) {
            textMicro.setTextAlign(Paint.Align.RIGHT);
            textMicro.setColor(Theme.inkTertiary());
            c.drawText(torqueSourceText(), x + w, footY, textMicro);
        }
    }

    private String formatTorque() {
        if (!torqueValid) return "—";
        return String.valueOf(Math.round(torqueValue));
    }

    private String torqueSourceText() {
        switch (torqueSource) {
            case OffroadState.TORQUE_ENGINE: return "发动机扭矩";
            case OffroadState.TORQUE_ESTIMATED: return "估算扭矩";
            case OffroadState.TORQUE_AXLE: return "轴扭矩";
            default: return "扭矩 —";
        }
    }

    private void drawMetric(Canvas c, float x, float y, float w, float h,
                            String label, String value, String unit,
                            boolean valid, float fraction) {
        float padX = Ui.px(4);
        textLabel.setTextAlign(Paint.Align.LEFT);
        textLabel.setColor(Theme.inkTertiary());
        c.drawText(label, x + padX, y + Ui.px(12f * textScale), textLabel);

        float baseline = y + h * 0.56f;
        textNumber.setTextAlign(Paint.Align.LEFT);
        textNumber.setTextSize(Ui.px(28f * textScale));
        textNumber.setColor(valid ? Theme.ink() : Theme.inkTertiary());
        c.drawText(value, x + padX, baseline, textNumber);
        float vw = textNumber.measureText(value);
        textUnit.setTextAlign(Paint.Align.LEFT);
        textUnit.setColor(valid ? Theme.inkTertiary() : Theme.inkTertiary());
        c.drawText(unit, x + padX + vw + Ui.px(4), baseline, textUnit);

        if (fraction >= 0) {
            float barY = baseline + Ui.px(12);
            drawBar(c, x + padX, barY, w - padX * 2f, Ui.px(4), fraction, valid);
        }
    }

    private void drawBar(Canvas c, float x, float y, float w, float h,
                         float fraction, boolean valid) {
        float r = h / 2f;
        fill.setColor(Theme.isDark() ? 0x1FFFFFFF : 0x140C1626);
        c.drawRoundRect(new RectF(x, y, x + w, y + h), r, r, fill);
        float f = Math.max(0f, Math.min(1f, fraction));
        if (f <= 0f) return;
        if (valid) {
            fill.setColor(Design.alpha(Theme.accent(), Theme.isDark() ? 40 : 24));
            c.drawRoundRect(new RectF(x, y - h * 0.6f, x + w * f, y + h * 1.6f),
                    r, r, fill);
        }
        fill.setColor(valid ? Theme.accent() : Theme.inkTertiary());
        c.drawRoundRect(new RectF(x, y, x + w * f, y + h), r, r, fill);
    }

    /** 扭矩条下方的量程刻度：让进度条读起来像仪表而不是装饰。 */
    private void drawTorqueScale(Canvas c, float x, float barY, float w) {
        textMicro.setColor(Theme.inkTertiary());
        float y = barY + Ui.px(17f * textScale);
        if (!torqueValid) {
            textMicro.setTextAlign(Paint.Align.LEFT);
            c.drawText("扭矩信号未就绪", x, y, textMicro);
            return;
        }
        boolean nm = "Nm".equals(torqueUnit);
        String mid = nm ? "200" : "50";
        String max = nm ? "400 Nm" : "100 %";
        textMicro.setTextAlign(Paint.Align.LEFT);
        c.drawText("0", x, y, textMicro);
        textMicro.setTextAlign(Paint.Align.CENTER);
        c.drawText(mid, x + w / 2f, y, textMicro);
        textMicro.setTextAlign(Paint.Align.RIGHT);
        c.drawText(max, x + w, y, textMicro);
    }

    // =====================================================================
    // 工具
    // =====================================================================

    private static float baseline(Paint p, float centerY) {
        Paint.FontMetrics fm = p.getFontMetrics();
        return centerY - (fm.ascent + fm.descent) / 2f;
    }

    private void drawTextFit(Canvas c, String s, float x, float y, float maxW, Paint p) {
        float original = p.getTextSize();
        float size = original;
        while (p.measureText(s) > maxW && size > Ui.px(9)) {
            size -= Ui.px(0.5f);
            p.setTextSize(size);
        }
        c.drawText(s, x, y, p);
        p.setTextSize(original);
    }

    private static final class Layout {
        float pad, headerH, top, bottom, bodyH;
        float leftX, leftW, carX, carW, rightX, rightW;
        float attCx, attCy, attR;
        float chipX, chipY, chipW, chipH;
        float readoutTop;
    }
}
