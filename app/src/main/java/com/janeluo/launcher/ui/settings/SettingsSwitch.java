package com.janeluo.launcher.ui.settings;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 设置页自绘胶囊开关（2026-11-21 设置页重构）。
 *
 * 车机深色主题下系统 {@code Switch} 的轨道与滑块颜色不可控，这里统一 56×32 胶囊：
 * 开态 accent 轨道 + 白色滑块，关态半透明中性轨道，切换 160ms 过渡。
 * 只负责画：点击由整行承担（行高 84，满足触控），避免出现「点开关不灵、点行才灵」的分裂。
 */
public class SettingsSwitch extends View {
    /** 行内开关值变化回调（由整行点击触发）。 */
    public interface OnToggle { void onToggle(boolean on); }

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean on;
    private float pos;          // 0 = 关，1 = 开
    private ValueAnimator anim;

    public SettingsSwitch(Context c) {
        super(c);
        setClickable(false);
        setFocusable(false);
        knob.setColor(0xFFFFFFFF);
    }

    public boolean isOn() { return on; }

    /** 外部状态回写：默认播动画，首次渲染传 animate=false 直接落位。 */
    public void setOn(boolean value, boolean animate) {
        if (on == value && (pos == (value ? 1f : 0f))) return;
        on = value;
        float target = value ? 1f : 0f;
        if (anim != null) { anim.cancel(); anim = null; }
        if (!animate) {
            pos = target;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(pos, target).setDuration(Design.DUR_BASE);
        anim.setInterpolator(Design.easeOut());
        anim.addUpdateListener(a -> {
            pos = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(Ui.px(56), Ui.px(32));
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        track.setColor(on ? Theme.accent() : offTrack());
        c.drawRoundRect(0, 0, w, h, h / 2f, h / 2f, track);
        float d = Ui.px(26);
        float travel = w - d - Ui.px(6);
        float left = Ui.px(3) + travel * pos;
        c.drawCircle(left + d / 2f, h / 2f, d / 2f, knob);
    }

    /** 关态轨道：深色 24% 白，亮色 20% 墨，保证白色滑块与轨道在两种主题下都有对比。 */
    private static int offTrack() {
        return Theme.isDark() ? 0x3DFFFFFF : 0x330C1320;
    }
}
