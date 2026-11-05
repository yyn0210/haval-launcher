package com.janeluo.launcher.ui.edit;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 编辑态完成条（P2）：顶部移除热区提示 + 底部「完成」条 +「添加小组件」按钮。
 * 卡片缩放抖动/拖拽/删除交互在 HomeActivity.startDrag + Workspace.setEditMode 内。
 */
public class EditOverlay extends FrameLayout {
    public EditOverlay(Context c) {
        super(c);
        HomeActivity home = (HomeActivity) c;

        // 顶部移除热区
        TextView remove = new TextView(c);
        remove.setText(R.string.edit_remove_zone);
        remove.setTextColor(Color.WHITE);
        remove.setTextSize(Theme.T_MAIN * Ui.scale);
        remove.setGravity(Gravity.CENTER);
        remove.setBackgroundColor(Color.argb(140, 200, 60, 50));
        addView(remove, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(56), Gravity.TOP));

        // 底部完成条
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setPadding(0, Ui.px(10), 0, Ui.px(10));
        LayoutParams barLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        addView(bar, barLp);

        TextView add = pill(c, "＋ " + getContext().getString(R.string.edit_add_widget));
        add.setOnClickListener(v -> {
            home.showGallery();
        });
        bar.addView(add);

        TextView done = pill(c, getContext().getString(R.string.edit_done));
        done.setOnClickListener(v -> {
            home.closeOverlay();
            home.exitEdit();
        });
        bar.addView(done);
        // 根容器不消费触摸：网格区（卡片拖拽/⤡）需可穿透；仅顶部移除热区与底部完成条自身可交互
        setClickable(false);
        setFocusable(false);
        remove.setClickable(false);
        bar.setClickable(false);
    }

    private TextView pill(Context c, String label) {
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(Theme.T_MAIN * Ui.scale);
        t.setGravity(Gravity.CENTER);
        t.setBackground(WidgetCardShim.drawable(Theme.accent()));
        int pad = Ui.px(28);
        t.setPadding(pad, Ui.px(16), pad, Ui.px(16));
        t.setMinHeight(Ui.px(72));
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.px(16), 0, Ui.px(16), 0);
        lp.gravity = Gravity.CENTER;
        t.setLayoutParams(lp);
        return t;
    }

    /** 圆角 drawable 便捷构造（避免跨包引用 WidgetCard 内部类） */
    static final class WidgetCardShim {
        static android.graphics.drawable.GradientDrawable drawable(int color) {
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(color);
            g.setCornerRadius(Ui.px(28));
            return g;
        }
    }
}
