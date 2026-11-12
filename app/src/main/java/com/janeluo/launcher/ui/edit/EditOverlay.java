package com.janeluo.launcher.ui.edit;

import android.content.Context;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.ui.GridGeometry;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 编辑态覆盖层（2026-11-12 重构）：
 * 顶部胶囊「拖到此处移除」+ 底部悬浮玻璃条「添加小组件 / 更换壁纸 / 重置布局 / 完成」
 * （对标鸿蒙/理想：编辑态一站式直达，更换壁纸不再要求先退出编辑）。
 * 根容器不消费触摸，网格区的拖拽/操作层可正常穿透。
 */
public class EditOverlay extends FrameLayout {
    private final LinearLayout remove;
    private final TextView removeText;
    private boolean removeHover;

    /**
     * 顶部删除热区底边（单源，DragController 判定共用）：
     * 状态栏隐藏后只占顶部 chrome 区（状态栏 10 + 仪表带 48 + 呼吸 6），不压第一行卡片。
     * 胶囊视觉（topMargin 8 + 高 56 = 底边 64）与此式恰好一致，视觉与热区不再双源漂移。
     */
    public static int removeZoneBottomPx() {
        return Ui.px(GridGeometry.STATUS_SAFE + GridGeometry.RAIL_H + 6);
    }

    public EditOverlay(Context c) {
        super(c);
        HomeActivity home = (HomeActivity) c;

        // 顶部移除热区：56px 高胶囊，拖拽悬停时放大并变红
        remove = new LinearLayout(c);
        remove.setOrientation(LinearLayout.HORIZONTAL);
        remove.setGravity(Gravity.CENTER_VERTICAL);
        remove.setPadding(Ui.px(18), 0, Ui.px(22), 0);
        remove.setBackground(Design.roundRect(0x40FF6B6B, Ui.px(28)));
        IconView trash = new IconView(c);
        trash.icon(Icons.TRASH).stroke(1.9f).color(0xFFFFB4B4).iconScale(0.48f);
        remove.addView(trash, new LinearLayout.LayoutParams(Ui.px(20), Ui.px(20)));
        removeText = new TextView(c);
        removeText.setText(R.string.edit_remove_zone);
        Design.label(removeText, 14f, 0xFFFFC9C9);
        LinearLayout.LayoutParams rtlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        rtlp.leftMargin = Ui.px(8);
        remove.addView(removeText, rtlp);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(56), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        rlp.topMargin = Ui.px(8);
        addView(remove, rlp);
        remove.setClickable(false);

        // 底部悬浮条：添加小组件 / 更换壁纸 / 重置布局 / 完成
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setPadding(Ui.px(10), Ui.px(10), Ui.px(10), Ui.px(10));
        bar.setBackground(new SurfaceDrawable(Theme.LEVEL_DOCK, Ui.px(28)));
        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        barLp.bottomMargin = Ui.px(12);
        addView(bar, barLp);

        LinearLayout add = pill(c, Icons.PLUS, getContext().getString(R.string.edit_add_widget), true);
        add.setOnClickListener(v -> home.showGallery());
        bar.addView(add);

        // 编辑态一站式直达：换壁纸（壁纸选择器内部自理驾驶锁的应用置灰）
        LinearLayout wp = pill(c, Icons.IMAGE, getContext().getString(R.string.edit_change_wallpaper), false);
        wp.setOnClickListener(v -> home.openWallpaperPicker());
        bar.addView(wp);

        // 重置布局：走既有 GlassDialog 二次确认 + 行驶锁检查
        LinearLayout reset = pill(c, Icons.SETTINGS, getContext().getString(R.string.edit_reset_layout), false);
        reset.setOnClickListener(v -> home.resetLayout());
        bar.addView(reset);

        LinearLayout done = pill(c, Icons.CHECK, getContext().getString(R.string.edit_done), false);
        done.setOnClickListener(v -> {
            home.closeOverlay();
            home.exitEdit();
        });
        bar.addView(done);

        // 根容器不消费触摸
        setClickable(false);
        setFocusable(false);
    }

    /** 拖拽悬停到删除区：放大 + 加深 + 文案切到「松手删除」。 */
    public void setRemoveHover(boolean on) {
        if (removeHover == on) return;
        removeHover = on;
        remove.animate().scaleX(on ? 1.08f : 1f).scaleY(on ? 1.08f : 1f)
                .setDuration(140).setInterpolator(Design.easeOut()).start();
        remove.setBackground(Design.roundRect(on ? 0x99FF5252 : 0x40FF6B6B, Ui.px(28)));
        removeText.setText(on ? R.string.edit_remove_zone_hover : R.string.edit_remove_zone);
        removeText.setTextColor(on ? 0xFFFFFFFF : 0xFFFFC9C9);
    }

    private LinearLayout pill(Context c, String icon, String label, boolean primary) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(Ui.px(22), 0, Ui.px(24), 0);
        int bg = primary ? Theme.accent() : Theme.chipBg();
        b.setBackground(Design.ripple(Design.roundRect(bg, Ui.px(27)), Ui.px(27), 0x33FFFFFF));
        IconView iv = new IconView(c);
        iv.icon(icon).stroke(2.1f)
                .color(primary ? Theme.accentInk() : Theme.ink()).iconScale(0.42f);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.px(20), Ui.px(20));
        ilp.rightMargin = Ui.px(8);
        b.addView(iv, ilp);
        TextView t = new TextView(c);
        t.setText(label);
        Design.label(t, 15f, primary ? Theme.accentInk() : Theme.ink());
        b.addView(t);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(54)));
        Design.press(b, 0.94f);
        return b;
    }
}
