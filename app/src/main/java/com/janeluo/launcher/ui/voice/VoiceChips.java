package com.janeluo.launcher.ui.voice;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Ui;

/**
 * 空态建议词（Spec §9 / A15）：最多 4 枚胶囊，点击等价于说出该句。
 *
 * 首轮对话后即隐藏——参考图里的对话卡没有建议词，这里只在"不知道能说什么"的
 * 第一次提供引导，避免长期占据对话空间。
 */
public final class VoiceChips extends LinearLayout {
    public interface Listener {
        void onChip(String text);
    }

    public VoiceChips(Context c, Listener l) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        String[] items = SuggestionProvider.initial();
        for (int i = 0; i < items.length; i++) {
            TextView chip = new TextView(c);
            chip.setText(items[i]);
            Design.body(chip, 18f, VoicePalette.chipText());
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setPadding(Ui.px(16), 0, Ui.px(16), 0);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(VoicePalette.chipBg());
            bg.setCornerRadius(Ui.px(22));
            bg.setStroke(VoicePalette.stroke(), VoicePalette.chipStroke());
            chip.setBackground(bg);
            chip.setClickable(true);
            final int index = i;
            chip.setTag(index);
            chip.setOnClickListener(v -> {
                Design.tick(v);
                l.onChip(items[index]);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, Ui.px(40));
            if (i > 0) lp.leftMargin = Ui.px(8);
            addView(chip, lp);
        }
    }

    public void setItemsVisible(boolean visible) {
        setVisibility(visible ? View.VISIBLE : View.GONE);
    }
}
