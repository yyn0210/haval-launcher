package com.janeluo.launcher.ui.edit;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.widget.WidgetSpec;

/**
 * 编辑态卡片操作层（2026-11-09；2026-11-12 文案资源化）：
 * 半透明压暗 + 顶部居中标名（真实格数）+ 底部通栏「尺寸 / 移除」操作条。
 *
 * 不再用悬浮在右下角的小手柄：导航卡的搜索胶囊、媒体卡的控制键都不会再被盖住误触；
 * 卡片内容在编辑态整体压暗并由本层消费触摸，避免编辑时误播放/误跳转。
 * 压暗层固定深色底 + 白字：作为「编辑蒙层」语义在浅色/深色两套主题下都成立，
 * 不随 Theme token 翻转（翻转反而会在浅色主题下失去压暗可读性）。
 */
public final class CardEditChrome extends FrameLayout {

    public CardEditChrome(Context c, LauncherDb.Favorite f, Runnable onSize, Runnable onRemove) {
        super(c);
        setClickable(true);
        setFocusable(false);
        setBackground(Design.roundRect(0x73000000, Ui.px(Theme.R_CARD_S)));

        String name = f.itemType == 1
                ? (f.title == null ? c.getString(R.string.edit_shortcut_default) : f.title)
                : WidgetSpec.typeLabel(f.widgetType);
        // 真实跨度，不用 sizeMode 的档位名：默认布局存在 7×2 / 5×2 / 6×1 等非标跨度
        String span = f.spanX + "×" + f.spanY;
        TextView label = new TextView(c);
        label.setText(name + "  ·  " + span);
        Design.label(label, 13f, 0xE6FFFFFF);
        label.setPadding(Ui.px(14), Ui.px(6), Ui.px(14), Ui.px(6));
        label.setBackground(Design.roundRect(0x99000000, Ui.px(13)));
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        llp.topMargin = Ui.px(10);
        addView(label, llp);

        int next = WidgetSpec.nextSize(f.widgetType, f.sizeMode);
        boolean resizable = next >= 0;
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        bar.setPadding(Ui.px(10), 0, Ui.px(10), 0);
        bar.setBackgroundColor(0xB3000000);
        // 底部通栏：统一 64 高，按钮靠右；卡片圆角由 WidgetCard 的 outline 裁切
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(64), Gravity.BOTTOM);
        addView(bar, blp);

        if (resizable) {
            // 明确写出下一档的真实跨度，避免「点一下才知道跳到多大」
            String target = c.getString(R.string.edit_size_to,
                    WidgetSpec.spanXFor(f.widgetType, next), WidgetSpec.spanYFor(f.widgetType, next));
            bar.addView(action(c, Icons.RESIZE, target, false, onSize));
        }
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        if (resizable) rlp.leftMargin = Ui.px(8);
        View remove = action(c, Icons.TRASH, c.getString(R.string.edit_remove_action), true, onRemove);
        bar.addView(remove, rlp);
    }

    private View action(Context c, String icon, String text, boolean danger, Runnable click) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.px(12), 0, Ui.px(14), 0);
        b.setBackground(Design.ripple(Design.roundRect(
                danger ? 0x40FF6B6B : 0x2EFFFFFF, Ui.px(20)), Ui.px(20), 0x33FFFFFF));
        IconView iv = new IconView(c);
        iv.icon(icon).stroke(2f).color(danger ? 0xFFFFC9C9 : 0xE6FFFFFF).iconScale(0.46f);
        b.addView(iv, new LinearLayout.LayoutParams(Ui.px(20), Ui.px(20)));
        TextView t = new TextView(c);
        t.setText(text);
        Design.label(t, 14f, danger ? 0xFFFFC9C9 : 0xE6FFFFFF);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.px(6);
        b.addView(t, tlp);
        b.setMinimumWidth(Ui.px(112));
        b.setMinimumHeight(Ui.px(52));
        b.setOnClickListener(v -> { if (click != null) click.run(); });
        Design.press(b, 0.95f);
        return b;
    }
}
