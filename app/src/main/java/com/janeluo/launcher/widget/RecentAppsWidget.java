package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.AppRepo;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.List;

/**
 * 最近应用（6×1）：横向应用带 + 「全部应用」入口。
 *
 * 图标带名称，避免只靠记忆认图标；无最近记录时依次回落常用/全部，
 * 保证卡片在任何数据状态下都是一条可用的入口，而不是空白。
 */
public class RecentAppsWidget extends WidgetCard {
    private final LinearLayout strip;
    private final TextView title;

    public RecentAppsWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(Ui.px(20), Ui.px(10), Ui.px(18), Ui.px(10));
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(head, new LinearLayout.LayoutParams(Ui.px(110), LayoutParams.MATCH_PARENT));
        title = new TextView(c);
        Design.label(title, 15f, Theme.inkSecondary());
        head.addView(title);
        LinearLayout more = new LinearLayout(c);
        more.setOrientation(LinearLayout.HORIZONTAL);
        more.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.px(4);
        head.addView(more, mlp);
        TextView all = new TextView(c);
        all.setText("全部应用");
        Design.label(all, 12f, Theme.inkTertiary());
        more.addView(all);
        IconView chev = new IconView(c);
        chev.icon(Icons.CHEVRON).stroke(2f).color(Theme.inkTertiary()).iconScale(0.58f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.px(14), Ui.px(14));
        clp.leftMargin = Ui.px(2);
        more.addView(chev, clp);
        more.setOnClickListener(v -> openAllApps());
        head.setOnClickListener(v -> openAllApps());

        strip = new LinearLayout(c);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
        slp.leftMargin = Ui.px(8);
        root.addView(strip, slp);

        showContent();
        render();
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.BIND_DATA_COMPLETE, EventConstant.SETTING_CHANGE_STATE};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    private void render() {
        strip.removeAllViews();
        List<AppRepo.AppInfo> apps = AppRepo.get(getContext()).recentApps(6);
        String t = "最近使用";
        if (apps.isEmpty()) {
            apps = AppRepo.get(getContext()).commonApps();
            if (apps.size() > 6) apps = apps.subList(0, 6);
            t = "常用应用";
        }
        if (apps.isEmpty()) {
            List<AppRepo.AppInfo> all = AppRepo.get(getContext()).allApps();
            apps = all.size() > 6 ? all.subList(0, 6) : all;
            t = "应用";
        }
        title.setText(t);
        if (apps.isEmpty()) {
            showState(ST_EMPTY);
            return;
        }
        showContent();
        for (AppRepo.AppInfo a : apps) {
            LinearLayout cell = new LinearLayout(getContext());
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            ImageView iv = new ImageView(getContext());
            Drawable d = a.icon;
            if (d != null) iv.setImageDrawable(d.mutate());
            cell.addView(iv, new LinearLayout.LayoutParams(Ui.px(50), Ui.px(50)));
            TextView label = new TextView(getContext());
            label.setText(a.label);
            Design.body(label, 12f, Theme.inkSecondary());
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setMaxWidth(Ui.px(104));
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            llp.topMargin = Ui.px(6);
            cell.addView(label, llp);
            cell.setOnClickListener(v -> AppRepo.get(getContext()).launch(getContext(), a.pkg));
            Design.press(cell, 0.92f);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
            strip.addView(cell, clp);
        }
    }

    @Override public void onThemeChanged() {
        title.setTextColor(Theme.inkSecondary());
        render();
    }

    private void openAllApps() {
        if (getContext() instanceof HomeActivity) ((HomeActivity) getContext()).showAllApps();
    }
}
