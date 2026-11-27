package com.janeluo.launcher.ui.ball;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 悬浮球球体自绘（2026-11-25）。
 *
 * 视觉对齐灵控球：圆形玻璃球 + 发丝描边 + 柔和外投影，内容为「大数值 + 小单位」；
 * 海拔气压样式多一行副文案（海拔）。颜色全部取 Theme token，深浅主题随主题事件重建。
 */
public final class BallView extends View {
    private static final float T_VALUE = 46f, T_UNIT = 20f, T_SUB = 16f;

    /** 视图外框 = 球径 + 两侧投影留白；球体绘制在外框正中，外圈投影不会被窗口裁切。 */
    private final int frame;
    private final int diameter;
    /** 内容缩放系数：球径可设置，字号/行距随球径等比缩放；默认 128 时为 1。 */
    private final float k;
    private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private BallStyle style = BallStyle.SPEED;
    private BallStyle.Reading reading = style.read();
    private boolean light;
    private int shaderSize = -1;

    public BallView(Context c, int frame, int diameter) {
        super(c);
        this.frame = frame;
        this.diameter = diameter;
        this.k = Math.max(0.85f, Math.min(1.4f, diameter / (float) Ui.px(128f)));
        light = !Theme.isDark();
        valuePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        unitPaint.setTypeface(Design.medium());
        subPaint.setTypeface(Design.regular());
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, Ui.px(1.4f)));
        valuePaint.setTextAlign(Paint.Align.LEFT);
        unitPaint.setTextAlign(Paint.Align.LEFT);
        subPaint.setTextAlign(Paint.Align.CENTER);
        setContentDescription("悬浮球");
    }

    /** 供布局工具/预览使用的默认构造（运行时由 FloatingBallWindow 指定球径）。 */
    public BallView(Context c) {
        this(c, Ui.px(144f), Ui.px(128f));
    }

    public BallView(Context c, android.util.AttributeSet attrs) {
        this(c);
    }

    public BallView(Context c, android.util.AttributeSet attrs, int defStyleAttr) {
        this(c);
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    public void setStyle(BallStyle s) {
        if (s == null || s == style) return;
        style = s;
        reading = s.read();
        invalidate();
    }

    public BallStyle style() { return style; }

    public void setReading(BallStyle.Reading r) {
        if (r == null) return;
        if (r.value.equals(reading.value) && r.unit.equals(reading.unit)
                && r.sub.equals(reading.sub)) return;
        reading = r;
        setContentDescription(style.label + " " + reading.value + reading.unit
                + (reading.hasSub() ? " " + reading.sub : ""));
        invalidate();
    }

    /** 主题切换后重建时同步底色；避免旧主题字色残留。 */
    public void applyTheme() {
        boolean nowLight = !Theme.isDark();
        if (nowLight != light) {
            light = nowLight;
            shaderSize = -1;
            invalidate();
        }
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(frame, frame);
    }

    @Override protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        // 球体半径取视觉球径的一半，而不是视图外框半径：外框多出的 halo 留给外圈投影，
        // 否则 1.06r 的投影会超出窗口表面，被窗口边界裁成缺角的方形。
        float r = diameter / 2f;
        ensureShaders(cx, cy, r);

        // 外投影：径向渐变，压在球外的 6px 环上（不用软件层，硬件绘制同样有效）
        c.drawCircle(cx, cy + Ui.px(1f), r * 1.06f, shadow);
        // 玻璃底
        c.drawCircle(cx, cy, r - Ui.px(1f), glass);
        // 发丝描边
        rim.setColor(light ? 0x22000000 : 0x38FFFFFF);
        c.drawCircle(cx, cy, r - Ui.px(1f), rim);

        float valueSize = Ui.px(T_VALUE * k), unitSize = Ui.px(T_UNIT * k);
        valuePaint.setTextSize(valueSize);
        unitPaint.setTextSize(unitSize);
        subPaint.setTextSize(Ui.px(T_SUB * k));
        valuePaint.setColor(Theme.ink());
        unitPaint.setColor(Theme.inkSecondary());
        subPaint.setColor(Theme.inkTertiary());

        // 数值自适应：球内安全宽度约 70% 球径，超宽时缩字号（指南针 269°/气压 1009 会用到）
        float maxW = diameter * 0.70f;
        float textW = valuePaint.measureText(reading.value);
        if (textW > maxW && textW > 0) {
            valueSize = Math.max(Ui.px(28f * k), valueSize * maxW / textW);
            valuePaint.setTextSize(valueSize);
            textW = valuePaint.measureText(reading.value);
        }
        Paint.FontMetrics vm = valuePaint.getFontMetrics();
        float unitW = unitPaint.measureText(reading.unit);

        if (reading.hasSub()) {
            // 海拔气压：数值 / 单位 / 海拔三行，避免 4 位数值 + 单位同行溢出球体
            c.drawText(reading.value, cx - textW / 2f, cy - Ui.px(12f * k), valuePaint);
            if (!reading.unit.isEmpty()) {
                c.drawText(reading.unit, cx - unitW / 2f, cy + Ui.px(16f * k), unitPaint);
            }
            c.drawText(reading.sub, cx, cy + Ui.px(40f * k), subPaint);
        } else {
            // 车速 / 温度 / 指南针：数值居中，单位（或方位）在下
            float unitBaselineBoost = reading.unit.isEmpty() ? 0 : Ui.px(30f * k);
            float baseline = cy - unitBaselineBoost / 2f - (vm.ascent + vm.descent) / 2f;
            c.drawText(reading.value, cx - textW / 2f, baseline, valuePaint);
            if (!reading.unit.isEmpty()) {
                c.drawText(reading.unit, cx - unitW / 2f,
                        baseline + Ui.px(28f * k), unitPaint);
            }
        }
    }

    private void ensureShaders(float cx, float cy, float r) {
        int key = getWidth() * 31 + getHeight() + (light ? 7 : 0);
        if (key == shaderSize) return;
        shaderSize = key;
        int top = light ? 0xF2FFFFFF : 0xE6151D2B;
        int bottom = light ? 0xE6EDF1F7 : 0xCC0A0F18;
        glass.setShader(new LinearGradient(cx, cy - r, cx, cy + r,
                top, bottom, Shader.TileMode.CLAMP));
        shadow.setShader(new RadialGradient(cx, cy + Ui.px(2f), r * 1.06f,
                new int[]{0x00000000, 0x00000000, 0x40000000},
                new float[]{0f, 0.86f, 1f}, Shader.TileMode.CLAMP));
    }
}
