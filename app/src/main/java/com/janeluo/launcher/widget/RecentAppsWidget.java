package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.AppRepo;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.List;

/** 最近应用组件（SMALL/MEDIUM）：最近 6-8 个横排（LauncherApps 语义），点击启动。 */
public class RecentAppsWidget extends WidgetCard {
    private final LinearLayout strip;

    public RecentAppsWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        strip = new LinearLayout(c);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER);
        int pad = Ui.px(16);
        strip.setPadding(pad, pad, pad, pad);
        content.addView(strip, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        showState(ST_LOADING);
        render();
    }

    @Override protected int[] acceptIds() { return new int[]{EventConstant.BIND_DATA_COMPLETE}; }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    private void render() {
        strip.removeAllViews();
        List<AppRepo.AppInfo> recent = AppRepo.get(getContext()).recentApps(8);
        if (recent.isEmpty()) { showState(ST_EMPTY); return; }
        showContent();
        int size = Ui.px(72);
        for (AppRepo.AppInfo a : recent) {
            FrameLayout cell = new FrameLayout(getContext());
            cell.setMinimumWidth(size);
            cell.setMinimumHeight(size);
            ImageView iv = new ImageView(getContext());
            Drawable d = a.icon;
            if (d != null) iv.setImageDrawable(d.mutate());
            int pad2 = Ui.px(8);
            iv.setPadding(pad2, pad2, pad2, pad2);
            cell.addView(iv, new FrameLayout.LayoutParams(size, size));
            cell.setTag(a.pkg);
            cell.setOnClickListener(v -> AppRepo.get(getContext()).launch(getContext(), (String) v.getTag()));
            strip.addView(cell, new LinearLayout.LayoutParams(size, size));
        }
        setDemoBadge(demoActive());
    }

    @Override public void onThemeChanged() { render(); }
}
