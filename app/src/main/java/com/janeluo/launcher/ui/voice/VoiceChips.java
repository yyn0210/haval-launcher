package com.janeluo.launcher.ui.voice;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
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
        // 设计基线：空态建议芯片硬性 ≤3
        int count = Math.min(3, items.length);
        for (int i = 0; i < count; i++) {
            TextView chip = new TextView(c);
            chip.setText(items[i]);
            Design.body(chip, VoiceTokens.T_LABEL, Theme.voiceTextPrimary());
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setPadding(Ui.px(24), 0, Ui.px(24), 0);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Theme.isDark() ? 0x1AFFFFFF : 0x0D000000);
            bg.setCornerRadius(Ui.px(VoiceTokens.CHIP_RADIUS));
            bg.setStroke(Math.max(1, Ui.px(1)), Theme.voiceCardBorder());
            chip.setBackground(bg);
            chip.setClickable(true);
            final int index = i;
            chip.setTag(index);
            chip.setOnClickListener(v -> {
                Design.tick(v);
                l.onChip(items[index]);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, Ui.px(VoiceTokens.CHIP_H));
            if (i > 0) lp.leftMargin = Ui.px(VoiceTokens.CHIP_GAP);
            addView(chip, lp);
        }
    }

    public void setItemsVisible(boolean visible) {
        setVisibility(visible ? View.VISIBLE : View.GONE);
    }
}
