package com.janeluo.launcher.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 胎压仪表视图（2026-11-10 重构，全自绘）。
 *
 * 两种形态共用一套车模与判读语言：
 *  - COMPACT：3×1 卡片。顶部结论（状态灯 + 一句话）+ 中央俯视车模 + 四角读数
 *    （胎压、胎温、量程条、偏低/偏高箭头）；
 *  - DETAIL：详情浮层。大车模 + 四轮胎压卡片 + 右侧诊断面板
 *    （均值/压差/最高/最低/平均胎温 + 判读说明 + 数据新鲜度）。
 *
 * 交互/动效：
 *  - 读数变化 420ms 缓动（无信号→有信号不滚动，避免从 0 跳变造成误导）；
 *  - alert 级异常有 1.6s 呼吸光晕，warn 级静态光晕；
 *  - 详情形态自行订阅 VEHICLE_CAR_STATE / 主题 / 单位事件，并每秒刷新「X 秒前更新」。
 *
 * 所有尺寸走 {@link Ui#px(float)}，主题热切换只 invalidate，不做 View 重建。
 */
public class TireView extends View implements EventCenter.EventInterface {
    public static final int MODE_COMPACT = 0, MODE_DETAIL = 1;

    private int mode = MODE_COMPACT;
    private TireReading reading;
    private int unit = TireUnit.KPA;

    // ---- 数值缓动 ----
    private boolean hasShown;
    private final float[] shownP = {Float.NaN, Float.NaN, Float.NaN, Float.NaN};
    private final float[] shownT = {Float.NaN, Float.NaN, Float.NaN, Float.NaN};
    private final float[] fromP = new float[4];
    private final float[] fromT = new float[4];
    private final float[] toP = new float[4];
    private final float[] toT = new float[4];
    private final boolean[] tweenP = new boolean[4];
    private final boolean[] tweenT = new boolean[4];
    private ValueAnimator valueAnim;

    // ---- 告警呼吸 ----
    private ValueAnimator pulseAnim;
    private float pulse;

    // ---- 详情刷新 ----
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (mode != MODE_DETAIL) return;
            invalidate();
            postDelayed(this, 1000);
        }
    };

    // ---- 画笔 ----
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textValue = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textUnit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textMicro = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textHeadline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    private float numSize, unitSize, labelSize, microSize, headlineSize;

    public TireView(Context c) {
        super(c);
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
    }

    public void setMode(int m) {
        if (mode == m) return;
        mode = m;
        applyType();
        if (mode == MODE_DETAIL) {
            if (isAttachedToWindow()) {
                EventCenter.register(this);
                postDelayed(ticker, 1000);
            }
            setReading(TireReading.from(DataHub.get().vehicle));
        } else {
            EventCenter.unregister(this);
            removeCallbacks(ticker);
        }
        invalidate();
    }

    public void setUnit(int u) {
        u = TireUnit.normalize(u);
        if (unit == u) return;
        unit = u;
        invalidate();
    }

    public void refreshTheme() {
        invalidate();
    }

    public void setReading(TireReading r) {
        reading = r;
        if (r == null) {
            hasShown = false;
            for (int i = 0; i < 4; i++) {
                shownP[i] = Float.NaN;
                shownT[i] = Float.NaN;
            }
            stopValueAnim();
            updatePulse();
            invalidate();
            return;
        }

        boolean animate = hasShown;
        boolean changed = false;
        for (int i = 0; i < 4; i++) {
            float np = r.wheels[i].pressure;
            float nt = r.wheels[i].temp;
            toP[i] = np;
            toT[i] = nt;
            fromP[i] = shownP[i];
            fromT[i] = shownT[i];
            boolean bothP = !Float.isNaN(shownP[i]) && !Float.isNaN(np);
            boolean bothT = !Float.isNaN(shownT[i]) && !Float.isNaN(nt);
            tweenP[i] = animate && bothP && Math.abs(shownP[i] - np) > 0.5f;
            tweenT[i] = animate && bothT && Math.abs(shownT[i] - nt) > 0.2f;
            changed |= tweenP[i] || tweenT[i];
            if (!animate || !bothP) shownP[i] = np;
            if (!animate || !bothT) shownT[i] = nt;
        }
        hasShown = true;

        if (changed) startValueAnim(); else invalidate();
        updatePulse();
    }

    private void startValueAnim() {
        stopValueAnim();
        valueAnim = ValueAnimator.ofFloat(0f, 1f);
        valueAnim.setDuration(420);
        valueAnim.setInterpolator(new DecelerateInterpolator(1.6f));
        valueAnim.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            for (int i = 0; i < 4; i++) {
                shownP[i] = tweenP[i] ? fromP[i] + (toP[i] - fromP[i]) * t : toP[i];
                shownT[i] = tweenT[i] ? fromT[i] + (toT[i] - fromT[i]) * t : toT[i];
            }
            invalidate();
        });
        valueAnim.start();
    }

    private void stopValueAnim() {
        if (valueAnim != null) {
            valueAnim.cancel();
            valueAnim = null;
        }
    }

    /** alert 级异常才呼吸；warn 静态光晕，避免整张卡持续闪动。 */
    private void updatePulse() {
        boolean need = reading != null && reading.anyAlert && isAttachedToWindow();
        if (need && pulseAnim == null) {
            pulseAnim = ValueAnimator.ofFloat(0f, 1f);
            pulseAnim.setDuration(1600);
            pulseAnim.setRepeatCount(ValueAnimator.INFINITE);
            pulseAnim.setRepeatMode(ValueAnimator.REVERSE);
            pulseAnim.addUpdateListener(a -> {
                pulse = (float) a.getAnimatedValue();
                invalidate();
            });
            pulseAnim.start();
        } else if (!need && pulseAnim != null) {
            pulseAnim.cancel();
            pulseAnim = null;
            pulse = 0f;
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updatePulse();
        if (mode == MODE_DETAIL) {
            EventCenter.register(this);
            postDelayed(ticker, 1000);
        }
    }

    @Override protected void onDetachedFromWindow() {
        EventCenter.unregister(this);
        removeCallbacks(ticker);
        stopValueAnim();
        if (pulseAnim != null) {
            pulseAnim.cancel();
            pulseAnim = null;
        }
        super.onDetachedFromWindow();
    }

    // ================= EventCenter（仅详情形态需要） =================

    @Override public int[] getAcceptIds() {
        return new int[]{EventConstant.VEHICLE_CAR_STATE,
                EventConstant.EVENT_THEME_CHANGE, EventConstant.EVENT_TIRE_UNIT};
    }

    @Override public void onReceive(EventCenter.Event event) {
        if (event.id == EventConstant.EVENT_THEME_CHANGE) {
            invalidate();
            return;
        }
        if (event.id == EventConstant.EVENT_TIRE_UNIT) {
            setUnit(TireUnit.load(getContext()));
            return;
        }
        setReading(TireReading.from(DataHub.get().vehicle));
    }

    // ================= 绘制入口 =================

    private void applyType() {
        boolean detail = mode == MODE_DETAIL;
        numSize = detail ? 40f : 27f;
        // 2026-11-22 E2E：紧凑卡 10px 级标签在车机上不可读，抬到 16/14；
        // micro 仅用于刻度注记，保持 12。
        unitSize = detail ? 16f : 14f;
        labelSize = detail ? 16f : 16f;
        microSize = detail ? 14f : 12f;
        headlineSize = detail ? 23f : 16f;

        textValue.setTypeface(Design.light());
        textValue.setTextSize(Ui.px(numSize));
        textValue.setLetterSpacing(-0.02f);
        textUnit.setTypeface(Design.medium());
        textUnit.setTextSize(Ui.px(unitSize));
        textUnit.setLetterSpacing(0.02f);
        textLabel.setTypeface(Design.medium());
        textLabel.setTextSize(Ui.px(labelSize));
        textLabel.setLetterSpacing(0.05f);
        textMicro.setTypeface(Design.medium());
        textMicro.setTextSize(Ui.px(microSize));
        textMicro.setLetterSpacing(0.02f);
        textHeadline.setTypeface(Design.medium());
        textHeadline.setTextSize(Ui.px(headlineSize));
        textHeadline.setLetterSpacing(0.01f);
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        applyType();
        if (reading == null) return;
        if (mode == MODE_DETAIL) drawDetail(c, w, h);
        else drawCompact(c, w, h);
    }

    // ================= 紧凑卡 =================

    private void drawCompact(Canvas c, int w, int h) {
        float pad = Ui.px(16);
        float top = Ui.px(9);
        drawStatusLine(c, pad, top + Ui.px(8), w - pad);

        float bodyTop = top + Ui.px(23);
        float bodyBottom = h - Ui.px(9);
        float bodyH = bodyBottom - bodyTop;
        float gap = Ui.px(8);
        float carZone = Math.max(Ui.px(76), Math.min(Ui.px(100), bodyH * 0.82f));
        float colW = (w - pad * 2 - carZone - gap * 2) / 2f;
        float leftX = pad;
        float rightX = w - pad - colW;
        float carCx = leftX + colW + gap + carZone / 2f;

        drawCar(c, carCx, bodyTop, bodyBottom, carZone + Ui.px(10), false);

        float rowH = bodyH / 2f;
        for (int i = 0; i < 4; i++) {
            float x = (i % 2 == 0) ? leftX : rightX;
            float y = bodyTop + (i < 2 ? 0 : 1) * rowH;
            drawWheelCompact(c, x, y, colW, rowH, i);
        }
    }

    private void drawStatusLine(Canvas c, float x, float cy, float right) {
        int dot = overallColor();
        fill.setShader(null);
        fill.setColor(dot);
        c.drawCircle(x + Ui.px(3), cy, Ui.px(3), fill);

        textHeadline.setTextAlign(Paint.Align.LEFT);
        textHeadline.setColor(reading.overallSeverity == TireReading.SEV_NONE
                ? Theme.inkSecondary() : dot);
        float tx = x + Ui.px(12);
        textMicro.setTextAlign(Paint.Align.RIGHT);
        textMicro.setColor(Theme.inkTertiary());
        c.drawText(TireUnit.label(unit), right, baseline(textMicro, cy), textMicro);
        float maxW = right - tx - Ui.px(40);
        drawTextFit(c, reading.headline, tx, baseline(textHeadline, cy), maxW, textHeadline);
    }

    private void drawWheelCompact(Canvas c, float x, float y, float w, float h, int idx) {
        TireReading.Wheel wh = reading.wheels[idx];
        boolean left = idx % 2 == 0;
        float outer = left ? x : x + w;
        float inner = left ? x + w : x;
        Paint.Align outerAlign = left ? Paint.Align.LEFT : Paint.Align.RIGHT;

        // 轮位
        textLabel.setTextAlign(outerAlign);
        textLabel.setColor(labelColor(wh));
        float labelBase = y + Ui.px(10.5f);
        c.drawText(TireReading.POSITION[idx], outer, labelBase, textLabel);

        // 胎温（贴向车模一侧）
        String temp = tempText(wh, false);
        textMicro.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
        textMicro.setColor(tempColor(wh));
        c.drawText(temp, inner, labelBase, textMicro);

        // 胎压
        float valueBase = y + Ui.px(38);
        String value = TireUnit.format(shownP[idx], unit);
        textValue.setTextAlign(outerAlign);
        textValue.setColor(valueColor(wh));
        c.drawText(value, outer, valueBase, textValue);

        float vw = textValue.measureText(value);
        if (wh.state == TireReading.ST_LOW || wh.state == TireReading.ST_HIGH) {
            float ax = left ? outer + vw + Ui.px(7) : outer - vw - Ui.px(7);
            drawArrow(c, ax, valueBase - Ui.px(numSize * 0.30f),
                    wh.state == TireReading.ST_HIGH, statusColor(wh));
        }

        // 量程条：正常区 + 当前值指针
        drawGauge(c, x, y + Ui.px(49), w, wh, false);
    }

    // ================= 详情 =================

    private void drawDetail(Canvas c, int w, int h) {
        float rightW = Math.min(Ui.px(330), w * 0.34f);
        float dividerX = w - rightW - Ui.px(22);
        float leftW = dividerX - Ui.px(10);
        float cardW = leftW * 0.355f;
        float cardH = Math.min(Ui.px(150), h * 0.38f);
        float topY = Ui.px(2);
        float botY = h - Ui.px(2) - cardH;
        float zoneW = leftW - 2 * cardW;
        float carCx = cardW + zoneW / 2f;

        drawCar(c, carCx, Ui.px(8), h - Ui.px(8), zoneW + Ui.px(12), true);

        drawWheelCard(c, 0, topY, cardW, cardH, 0);
        drawWheelCard(c, cardW + zoneW, topY, cardW, cardH, 1);
        drawWheelCard(c, 0, botY, cardW, cardH, 2);
        drawWheelCard(c, cardW + zoneW, botY, cardW, cardH, 3);

        // 分隔线
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1));
        stroke.setColor(Theme.surfaceBorder());
        c.drawLine(dividerX, Ui.px(6), dividerX, h - Ui.px(6), stroke);

        drawDetailPanel(c, dividerX + Ui.px(22), rightW, h);
    }

    private void drawWheelCard(Canvas c, float x, float y, float w, float h, int idx) {
        TireReading.Wheel wh = reading.wheels[idx];
        boolean left = idx % 2 == 0;
        float outer = left ? x : x + w;
        float inner = left ? x + w : x;
        Paint.Align outerAlign = left ? Paint.Align.LEFT : Paint.Align.RIGHT;

        textLabel.setTextAlign(outerAlign);
        textLabel.setColor(labelColor(wh));
        float headBase = y + Ui.px(15);
        c.drawText(TireReading.POSITION[idx], outer, headBase, textLabel);

        textMicro.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
        textMicro.setColor(statusColor(wh));
        c.drawText(TireReading.stateLabel(wh.state), inner, headBase, textMicro);

        // 胎压 + 单位：始终按「数值 单位」自然顺序；右列整体右对齐，
        // 不能把单位放到数值左侧（会读成「kPa 243」）。
        float valueBase = y + Ui.px(54);
        String value = TireUnit.format(shownP[idx], unit);
        float vw = textValue.measureText(value);
        float uw = wh.valid() ? textUnit.measureText(TireUnit.label(unit)) : 0f;
        float arrowX;
        if (left) {
            textValue.setTextAlign(Paint.Align.LEFT);
            textValue.setColor(valueColor(wh));
            c.drawText(value, outer, valueBase, textValue);
            if (wh.valid()) {
                textUnit.setTextAlign(Paint.Align.LEFT);
                textUnit.setColor(Theme.inkTertiary());
                c.drawText(TireUnit.label(unit), outer + vw + Ui.px(5), valueBase, textUnit);
            }
            arrowX = outer + vw + (wh.valid() ? Ui.px(5) + uw : 0f) + Ui.px(10);
        } else {
            if (wh.valid()) {
                textUnit.setTextAlign(Paint.Align.RIGHT);
                textUnit.setColor(Theme.inkTertiary());
                c.drawText(TireUnit.label(unit), outer, valueBase, textUnit);
            }
            textValue.setTextAlign(Paint.Align.RIGHT);
            textValue.setColor(valueColor(wh));
            c.drawText(value, outer - (wh.valid() ? uw + Ui.px(5) : 0f), valueBase, textValue);
            arrowX = outer - (wh.valid() ? uw + Ui.px(5) + vw : vw) - Ui.px(10);
        }

        if (wh.state == TireReading.ST_LOW || wh.state == TireReading.ST_HIGH) {
            drawArrow(c, arrowX, valueBase - Ui.px(numSize * 0.30f),
                    wh.state == TireReading.ST_HIGH, statusColor(wh));
        }

        // 胎温 + 相对均值
        float infoBase = y + Ui.px(78);
        textMicro.setTextAlign(outerAlign);
        textMicro.setColor(tempColor(wh));
        c.drawText(tempText(wh, true), outer, infoBase, textMicro);

        textMicro.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
        textMicro.setColor(Theme.inkTertiary());
        c.drawText(noteText(wh), inner, infoBase, textMicro);

        drawGauge(c, x, y + h - Ui.px(22), w, wh, true);
    }

    private void drawDetailPanel(Canvas c, float x, float w, float h) {
        // 结论
        int color = overallColor();
        float headBase = Ui.px(20);
        fill.setColor(color);
        c.drawCircle(x + Ui.px(4), headBase - Ui.px(7), Ui.px(4), fill);
        textHeadline.setTextAlign(Paint.Align.LEFT);
        textHeadline.setColor(reading.overallSeverity == TireReading.SEV_NONE
                ? Theme.ink() : color);
        drawTextFit(c, reading.headline, x + Ui.px(16), headBase, w - Ui.px(16), textHeadline);

        // 传感器 + 新鲜度
        textMicro.setTextAlign(Paint.Align.LEFT);
        long age = ageSeconds();
        boolean stale = reading.updatedAt > 0 && age > 300;
        textMicro.setColor(stale ? Theme.warn() : Theme.inkTertiary());
        String sub = reading.validCount + " 个传感器在线 · " + freshness(age);
        c.drawText(sub, x, Ui.px(42), textMicro);

        hairline(c, x, w, Ui.px(54));

        float gy = Ui.px(66);
        float cellW = w / 2f;
        float cellH = Ui.px(62);
        drawMetric(c, x, gy, cellW, "四轮均值", stat(reading.meanKpa),
                reading.validCount > 0 ? TireUnit.label(unit) : "", null);
        drawMetric(c, x + cellW, gy, cellW, "四轮压差", statDelta(reading.spreadKpa),
                reading.validCount > 1 ? TireUnit.label(unit) : "", null);
        drawMetric(c, x, gy + cellH, cellW, "最高胎压", stat(reading.maxKpa),
                reading.validCount > 0 ? TireUnit.label(unit) : "",
                reading.maxIndex >= 0 ? TireReading.POSITION[reading.maxIndex] : null);
        drawMetric(c, x + cellW, gy + cellH, cellW, "平均胎温",
                reading.validTempCount > 0 ? String.valueOf(Math.round(reading.meanTempC)) : "—",
                reading.validTempCount > 0 ? "℃" : "", null);

        hairline(c, x, w, gy + cellH * 2f + Ui.px(8));

        float ny = gy + cellH * 2f + Ui.px(26);
        textLabel.setTextAlign(Paint.Align.LEFT);
        textLabel.setColor(Theme.inkTertiary());
        c.drawText("判读说明", x, ny, textLabel);

        textMicro.setTextAlign(Paint.Align.LEFT);
        textMicro.setColor(Theme.inkTertiary());
        float line = Ui.px(17);
        c.drawText("· 冷态测量更准确，行驶后胎压随胎温上升。", x, ny + line, textMicro);
        c.drawText("· 偏离按四轮均值定位，用于快速找到嫌疑轮。", x, ny + line * 2f, textMicro);

        String third;
        int thirdColor = Theme.inkTertiary();
        if (reading.systemWarningOnly) {
            third = "· 整车 TPMS 已告警，四轮读数均在范围。";
            thirdColor = Theme.warn();
        } else if (anyOffline()) {
            third = "· 灰色轮位表示传感器暂无信号。";
        } else {
            third = "· 胎温 ≥ 65℃ 提示，≥ 80℃ 告警。";
        }
        textMicro.setColor(thirdColor);
        c.drawText(third, x, ny + line * 3f, textMicro);

        hairline(c, x, w, ny + line * 4f);

        drawPressureChart(c, x, ny + line * 4f + Ui.px(18), w, h - Ui.px(24));
    }

    /** 四轮压力分布：以 200 kPa 正常下限为基线，向上/向下表示偏离量。 */
    private void drawPressureChart(Canvas c, float x, float titleY, float w, float baseline) {
        textLabel.setTextAlign(Paint.Align.LEFT);
        textLabel.setColor(Theme.inkTertiary());
        c.drawText("压力分布", x, titleY, textLabel);
        textMicro.setTextAlign(Paint.Align.RIGHT);
        textMicro.setColor(Theme.inkTertiary());
        c.drawText(TireUnit.format(TireReading.NORMAL_MIN_KPA, unit) + "–"
                + TireUnit.format(TireReading.NORMAL_MAX_KPA, unit) + " "
                + TireUnit.label(unit) + " 正常区", x + w, titleY, textMicro);

        float top = baseline - Ui.px(56);
        float y200 = chartY(200f, top, baseline);
        float y300 = chartY(300f, top, baseline);

        // 正常区：极淡底 + 两条参考线；柱子以 200 线为零点，避免正常值看起来「低于下限」
        fill.setShader(null);
        fill.setColor(Design.alpha(Theme.good(), Theme.isDark() ? 14 : 10));
        c.drawRect(x, y300, x + w, y200, fill);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1));
        stroke.setColor(Design.alpha(Theme.good(), Theme.isDark() ? 72 : 58));
        c.drawLine(x, y200, x + w, y200, stroke);
        c.drawLine(x, y300, x + w, y300, stroke);

        float colW = w / 4f;
        for (int i = 0; i < 4; i++) {
            TireReading.Wheel wh = reading.wheels[i];
            float cx = x + colW * (i + 0.5f);

            if (wh.valid()) {
                float py = chartY(shownP[i], top, baseline);
                int color = pressureStatusColor(wh);
                // 棒棒糖图：细杆 + 精确落点，比短柱更清楚
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(Ui.px(2));
                stroke.setColor(Design.alpha(color, 170));
                c.drawLine(cx, y200, cx, py, stroke);
                fill.setColor(color);
                c.drawCircle(cx, py, Ui.px(4.2f), fill);

                textMicro.setTextAlign(Paint.Align.CENTER);
                textMicro.setColor(Theme.inkSecondary());
                c.drawText(TireUnit.format(shownP[i], unit), cx,
                        Math.min(py, y200) - Ui.px(9), textMicro);
            } else {
                textMicro.setTextAlign(Paint.Align.CENTER);
                textMicro.setColor(Theme.inkTertiary());
                c.drawText("—", cx, y200 - Ui.px(9), textMicro);
            }
            textMicro.setTextAlign(Paint.Align.CENTER);
            textMicro.setColor(Theme.inkTertiary());
            c.drawText(TireReading.POSITION[i], cx, baseline + Ui.px(15), textMicro);
        }
    }

    /** 图表纵轴：150–350 kPa 指针区间，但图形聚焦 180–320，避免正常读数全挤在底部。 */
    private static float chartY(float kpa, float top, float baseline) {
        float f = (kpa - 180f) / 140f;
        f = Math.max(0f, Math.min(1f, f));
        return baseline - (baseline - top) * f;
    }

    private void drawMetric(Canvas c, float x, float y, float w,
                            String label, String value, String unit, String sub) {
        textLabel.setTextAlign(Paint.Align.LEFT);
        textLabel.setColor(Theme.inkTertiary());
        c.drawText(label, x, y + Ui.px(10), textLabel);

        textValue.setTextAlign(Paint.Align.LEFT);
        textValue.setTextSize(Ui.px(23f));
        textValue.setColor("—".equals(value) ? Theme.inkTertiary() : Theme.ink());
        c.drawText(value, x, y + Ui.px(36), textValue);
        float vw = textValue.measureText(value);
        textValue.setTextSize(Ui.px(numSize));

        if (unit != null && !unit.isEmpty()) {
            textUnit.setTextAlign(Paint.Align.LEFT);
            textUnit.setColor(Theme.inkTertiary());
            c.drawText(unit, x + vw + Ui.px(4), y + Ui.px(36), textUnit);
        }
        if (sub != null) {
            textMicro.setTextAlign(Paint.Align.RIGHT);
            textMicro.setColor(Theme.inkTertiary());
            c.drawText(sub, x + w - Ui.px(2), y + Ui.px(36), textMicro);
        }
    }

    private void hairline(Canvas c, float x, float w, float y) {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1));
        stroke.setColor(Theme.surfaceBorder());
        c.drawLine(x, y, x + w, y, stroke);
    }

    // ================= 车模 =================

    private void drawCar(Canvas c, float cx, float top, float bottom, float maxW, boolean rich) {
        float avail = bottom - top;
        float carH = Math.min(avail * 0.98f, maxW / 0.56f);
        float bodyW = carH * 0.44f;
        float cy = (top + bottom) / 2f;
        float carTop = cy - carH / 2f;
        float carBottom = cy + carH / 2f;
        boolean dark = Theme.isDark();

        // 地面阴影
        fill.setShader(new LinearGradient(0, carBottom - carH * 0.02f, 0, carBottom + carH * 0.08f,
                dark ? 0x44000000 : 0x2216203A, 0x00000000, Shader.TileMode.CLAMP));
        c.drawOval(cx - bodyW * 0.92f, carBottom - carH * 0.02f,
                cx + bodyW * 0.92f, carBottom + carH * 0.08f, fill);
        fill.setShader(null);

        // 车身
        path.reset();
        path.moveTo(cx - bodyW * 0.44f, carTop + carH * 0.040f);
        path.quadTo(cx, carTop - carH * 0.008f, cx + bodyW * 0.44f, carTop + carH * 0.040f);
        path.lineTo(cx + bodyW * 0.50f, carTop + carH * 0.135f);
        path.lineTo(cx + bodyW * 0.51f, carTop + carH * 0.800f);
        path.quadTo(cx + bodyW * 0.46f, carBottom - carH * 0.005f,
                cx + bodyW * 0.30f, carBottom);
        path.lineTo(cx - bodyW * 0.30f, carBottom);
        path.quadTo(cx - bodyW * 0.46f, carBottom - carH * 0.005f,
                cx - bodyW * 0.51f, carTop + carH * 0.800f);
        path.lineTo(cx - bodyW * 0.50f, carTop + carH * 0.135f);
        path.close();
        fill.setShader(new LinearGradient(0, carTop, 0, carBottom,
                Design.alpha(Theme.accent(), dark ? 44 : 26),
                Design.alpha(Theme.ink(), dark ? 16 : 8), Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
        fill.setShader(null);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.px(1.6f));
        stroke.setColor(dark ? 0x99FFFFFF : 0x66101820);
        c.drawPath(path, stroke);

        // 后视镜
        fill.setColor(dark ? 0xAAFFFFFF : 0x77101820);
        float mw = bodyW * 0.14f, mh = Math.max(Ui.px(2), carH * 0.014f);
        float my = carTop + carH * 0.175f;
        c.drawRoundRect(cx - bodyW * 0.62f, my, cx - bodyW * 0.62f + mw, my + mh,
                mh / 2f, mh / 2f, fill);
        c.drawRoundRect(cx + bodyW * 0.62f - mw, my, cx + bodyW * 0.62f, my + mh,
                mh / 2f, mh / 2f, fill);

        // 前大灯 / 尾灯
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(Ui.px(1.4f), carH * 0.008f));
        stroke.setColor(dark ? 0xE6DCEBFF : 0xAA6E86A0);
        float hy = carTop + carH * 0.058f;
        c.drawLine(cx - bodyW * 0.34f, hy, cx - bodyW * 0.15f, hy, stroke);
        c.drawLine(cx + bodyW * 0.15f, hy, cx + bodyW * 0.34f, hy, stroke);
        stroke.setColor(dark ? 0xCCFF7C7C : 0xAA9E3030);
        float ty = carBottom - carH * 0.058f;
        c.drawLine(cx - bodyW * 0.34f, ty, cx - bodyW * 0.17f, ty, stroke);
        c.drawLine(cx + bodyW * 0.17f, ty, cx + bodyW * 0.34f, ty, stroke);

        if (rich) {
            // 格栅 + 机盖折线（小尺寸下省略，避免发糊）
            stroke.setStrokeWidth(Ui.px(1));
            stroke.setColor(dark ? 0x44FFFFFF : 0x26101820);
            float gy = carTop + carH * 0.102f;
            c.drawLine(cx - bodyW * 0.20f, gy, cx + bodyW * 0.20f, gy, stroke);
            for (int i = -1; i <= 1; i++) {
                float gx = cx + i * bodyW * 0.09f;
                c.drawLine(gx, gy - carH * 0.014f, gx, gy, stroke);
            }
            c.drawLine(cx - bodyW * 0.18f, carTop + carH * 0.150f,
                    cx - bodyW * 0.31f, carTop + carH * 0.215f, stroke);
            c.drawLine(cx + bodyW * 0.18f, carTop + carH * 0.150f,
                    cx + bodyW * 0.31f, carTop + carH * 0.215f, stroke);
        }

        // 座舱（2026-11-10 比例修正：加长座舱、收紧后悬，避免读成厢式车）
        rect.set(cx - bodyW * 0.33f, carTop + carH * 0.290f,
                cx + bodyW * 0.33f, carTop + carH * 0.665f);
        fill.setShader(new LinearGradient(0, rect.top, 0, rect.bottom,
                dark ? 0x5C000000 : 0x1A101820,
                dark ? 0x2E000000 : 0x0A101820, Shader.TileMode.CLAMP));
        c.drawRoundRect(rect, bodyW * 0.11f, bodyW * 0.11f, fill);
        fill.setShader(null);
        stroke.setStrokeWidth(Ui.px(1));
        stroke.setColor(dark ? 0x66FFFFFF : 0x33101820);
        c.drawRoundRect(rect, bodyW * 0.11f, bodyW * 0.11f, stroke);

        if (rich) {
            stroke.setStrokeWidth(Math.max(Ui.px(1.2f), carH * 0.006f));
            stroke.setColor(dark ? 0x22FFFFFF : 0x55FFFFFF);
            c.drawLine(rect.left + rect.width() * 0.18f, rect.bottom - rect.height() * 0.12f,
                    rect.left + rect.width() * 0.44f, rect.top + rect.height() * 0.14f, stroke);
            stroke.setStrokeWidth(Ui.px(1));
            stroke.setColor(dark ? 0x88FFFFFF : 0x44101820);
            c.drawLine(cx - bodyW * 0.26f, carTop + carH * 0.335f,
                    cx + bodyW * 0.26f, carTop + carH * 0.335f, stroke);
            // 车门缝：让俯视车模从「胶囊」变成可识别的车身
            stroke.setColor(dark ? 0x2EFFFFFF : 0x1F101820);
            float d1 = carTop + carH * 0.405f, d2 = carTop + carH * 0.560f;
            c.drawLine(cx - bodyW * 0.50f, d1, cx - bodyW * 0.34f, d1, stroke);
            c.drawLine(cx + bodyW * 0.34f, d1, cx + bodyW * 0.50f, d1, stroke);
            c.drawLine(cx - bodyW * 0.50f, d2, cx - bodyW * 0.34f, d2, stroke);
            c.drawLine(cx + bodyW * 0.34f, d2, cx + bodyW * 0.50f, d2, stroke);
        }

        // 前风挡 / 后窗
        path.reset();
        path.moveTo(cx - bodyW * 0.30f, carTop + carH * 0.235f);
        path.quadTo(cx, carTop + carH * 0.195f, cx + bodyW * 0.30f, carTop + carH * 0.235f);
        path.lineTo(cx + bodyW * 0.26f, carTop + carH * 0.288f);
        path.quadTo(cx, carTop + carH * 0.252f, cx - bodyW * 0.26f, carTop + carH * 0.288f);
        path.close();
        fill.setShader(new LinearGradient(0, carTop + carH * 0.195f, 0, carTop + carH * 0.288f,
                dark ? 0xCC2A3B50 : 0x55101820,
                dark ? 0x88101A26 : 0x33101820, Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
        fill.setShader(null);

        path.reset();
        path.moveTo(cx - bodyW * 0.28f, carTop + carH * 0.720f);
        path.quadTo(cx, carTop + carH * 0.692f, cx + bodyW * 0.28f, carTop + carH * 0.720f);
        path.lineTo(cx + bodyW * 0.24f, carTop + carH * 0.668f);
        path.quadTo(cx, carTop + carH * 0.696f, cx - bodyW * 0.24f, carTop + carH * 0.668f);
        path.close();
        fill.setColor(dark ? 0x991E2C3E : 0x2E101820);
        c.drawPath(path, fill);

        // 中轴线
        stroke.setColor(dark ? 0x1FFFFFFF : 0x1A101820);
        stroke.setStrokeWidth(Ui.px(1));
        c.drawLine(cx, carTop + carH * 0.31f, cx, carBottom - carH * 0.10f, stroke);

        // 四轮
        float ww = bodyW * 0.20f, whh = carH * 0.145f;
        float axleF = carTop + carH * 0.215f;
        float axleR = carTop + carH * 0.785f;
        float xL = cx - bodyW * 0.50f - ww * 0.58f;
        float xR = cx + bodyW * 0.50f - ww * 0.42f;
        drawWheel(c, xL, axleF, ww, whh, 0, dark);
        drawWheel(c, xR, axleF, ww, whh, 1, dark);
        drawWheel(c, xL, axleR, ww, whh, 2, dark);
        drawWheel(c, xR, axleR, ww, whh, 3, dark);
    }

    private void drawWheel(Canvas c, float x, float y, float w, float h, int idx, boolean dark) {
        TireReading.Wheel wh = reading.wheels[idx];
        int color = statusColor(wh);
        float ccx = x + w / 2f, ccy = y + h / 2f;
        boolean detail = mode == MODE_DETAIL;

        if (wh.severity == TireReading.SEV_ALERT) {
            int a = (int) (36 + (detail ? 36 : 52) * pulse);
            fill.setColor(Design.alpha(Theme.bad(), a));
            c.drawCircle(ccx, ccy, w * (detail ? 1.55f : 2.0f), fill);
        } else if (wh.severity == TireReading.SEV_WARN
                && wh.state != TireReading.ST_OFFLINE) {
            fill.setColor(Design.alpha(Theme.warn(), detail ? 22 : 30));
            c.drawCircle(ccx, ccy, w * (detail ? 1.4f : 1.85f), fill);
        }

        fill.setColor(dark ? 0xFF0C1118 : 0xFF1B2431);
        c.drawRoundRect(x, y, x + w, y + h, w * 0.36f, w * 0.36f, fill);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(Ui.px(1.2f), w * 0.09f));
        stroke.setColor(color);
        rect.set(x, y, x + w, y + h);
        rect.inset(Ui.px(1), Ui.px(1));
        c.drawRoundRect(rect, w * 0.31f, w * 0.31f, stroke);
    }

    // ================= 量程条 =================

    private void drawGauge(Canvas c, float x, float y, float w, TireReading.Wheel wh, boolean scale) {
        float gh = Ui.px(scale ? 4.5f : 3.2f);
        float r = gh / 2f;
        fill.setShader(null);
        fill.setColor(Theme.chipBgStrong());
        c.drawRoundRect(x, y - r, x + w, y + r, r, r, fill);

        float b0 = x + w * TireReading.normalStartFraction();
        float b1 = x + w * TireReading.normalEndFraction();
        fill.setColor(Design.alpha(Theme.good(), Theme.isDark() ? 38 : 30));
        c.drawRoundRect(b0, y - r, b1, y + r, r, r, fill);

        if (wh.valid()) {
            float px = x + w * TireReading.bandFraction(shownP[wh.index]);
            int color = pressureStatusColor(wh);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            // 先画柔光再画针：绿色正常区内也能看清指针
            stroke.setStrokeWidth(Ui.px(scale ? 6.5f : 5.5f));
            stroke.setColor(Design.alpha(color, 70));
            c.drawLine(px, y - gh * 1.5f, px, y + gh * 1.5f, stroke);
            stroke.setStrokeWidth(Ui.px(scale ? 2.6f : 2.2f));
            stroke.setColor(wh.state == TireReading.ST_LOW || wh.state == TireReading.ST_HIGH
                    ? color : Theme.ink());
            c.drawLine(px, y - gh * 1.3f, px, y + gh * 1.3f, stroke);
            stroke.setStrokeCap(Paint.Cap.BUTT);
        }

        if (scale) {
            textMicro.setTextAlign(Paint.Align.CENTER);
            textMicro.setColor(Theme.inkTertiary());
            float by = y + Ui.px(17);
            c.drawText(TireUnit.format(TireReading.NORMAL_MIN_KPA, unit), b0, by, textMicro);
            c.drawText(TireUnit.format(TireReading.NORMAL_MAX_KPA, unit), b1, by, textMicro);
        }
    }

    // ================= 语义颜色/文案 =================

    private int overallColor() {
        if (reading.validCount == 0 && !reading.pressureWarning && !reading.tempWarning) {
            return Theme.inkTertiary();
        }
        if (reading.overallSeverity == TireReading.SEV_ALERT) return Theme.bad();
        if (reading.overallSeverity == TireReading.SEV_WARN) return Theme.warn();
        return Theme.good();
    }

    private int statusColor(TireReading.Wheel wh) {
        if (wh.state == TireReading.ST_OFFLINE) return Theme.inkTertiary();
        if (wh.severity == TireReading.SEV_ALERT) return Theme.bad();
        if (wh.severity == TireReading.SEV_WARN) return Theme.warn();
        return Theme.good();
    }

    private int valueColor(TireReading.Wheel wh) {
        if (!wh.valid()) return Theme.inkTertiary();
        // 颜色只表达「胎压」本身：胎温高时压力数字保持 ink，避免误读为压力异常
        if (wh.state == TireReading.ST_LOW || wh.state == TireReading.ST_HIGH) {
            return wh.severity == TireReading.SEV_ALERT ? Theme.bad() : Theme.warn();
        }
        return Theme.ink();
    }

    /** 压力语义色：只看压力（用于量程指针/图表），胎温异常不影响压力颜色。 */
    private int pressureStatusColor(TireReading.Wheel wh) {
        if (!wh.valid()) return Theme.inkTertiary();
        if (wh.state == TireReading.ST_LOW || wh.state == TireReading.ST_HIGH) {
            return wh.severity == TireReading.SEV_ALERT ? Theme.bad() : Theme.warn();
        }
        return Theme.good();
    }

    private int labelColor(TireReading.Wheel wh) {
        if (wh.state == TireReading.ST_OFFLINE) return Theme.inkTertiary();
        if (wh.severity == TireReading.SEV_ALERT) return Theme.bad();
        if (wh.severity == TireReading.SEV_WARN) return Theme.warn();
        return Theme.inkTertiary();
    }

    private int tempColor(TireReading.Wheel wh) {
        if (wh.state == TireReading.ST_HOT) {
            return wh.severity == TireReading.SEV_ALERT ? Theme.bad() : Theme.warn();
        }
        return Theme.inkTertiary();
    }

    private String tempText(TireReading.Wheel wh, boolean withPrefix) {
        if (Float.isNaN(wh.temp)) {
            return wh.valid() ? (withPrefix ? "胎温 —" : "") : (withPrefix ? "胎温 —" : "无信号");
        }
        String v = Math.round(wh.temp) + "℃";
        return withPrefix ? "胎温 " + v : v;
    }

    private String noteText(TireReading.Wheel wh) {
        if (!wh.valid()) return "传感器无信号";
        if (Float.isNaN(wh.deviation)) return "";
        if (Math.abs(wh.deviation) < 0.5f) return "与均值一致";
        return "较均值 " + TireUnit.signedDelta(wh.deviation, unit);
    }

    private String stat(float kpa) {
        return TireUnit.format(kpa, unit);
    }

    private String statDelta(float kpa) {
        return TireUnit.formatDelta(kpa, unit);
    }

    private boolean anyOffline() {
        for (TireReading.Wheel wh : reading.wheels) {
            if (wh.state == TireReading.ST_OFFLINE) return true;
        }
        return false;
    }

    private long ageSeconds() {
        if (reading.updatedAt <= 0) return Long.MAX_VALUE;
        return Math.max(0, (System.currentTimeMillis() - reading.updatedAt) / 1000);
    }

    private String freshness(long age) {
        if (reading.updatedAt <= 0) {
            return reading.validCount > 0 ? "同步时间未知" : "尚未同步";
        }
        if (age < 5) return "刚刚更新";
        if (age < 60) return age + " 秒前更新";
        if (age < 3600) return (age / 60) + " 分钟前更新";
        return (age / 3600) + " 小时前更新";
    }

    // ================= 工具 =================

    private void drawArrow(Canvas c, float cx, float cy, boolean up, int color) {
        float s = Ui.px(5);
        path.reset();
        if (up) {
            path.moveTo(cx, cy - s);
            path.lineTo(cx - s * 0.85f, cy + s * 0.55f);
            path.lineTo(cx + s * 0.85f, cy + s * 0.55f);
        } else {
            path.moveTo(cx, cy + s);
            path.lineTo(cx - s * 0.85f, cy - s * 0.55f);
            path.lineTo(cx + s * 0.85f, cy - s * 0.55f);
        }
        path.close();
        fill.setShader(null);
        fill.setColor(color);
        c.drawPath(path, fill);
    }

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
}
