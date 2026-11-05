package com.janeluo.launcher.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.widget.WidgetSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * 小组件画廊（P3）：Tab 推荐|车辆|媒体|信息|快捷；4 列预览卡 + 尺寸标签 + 已添加角标；
 * 添加落至当前页首个空位（无空位自动新页）；不支持能力置灰。
 */
public class GalleryView extends FrameLayout {
    private final HomeActivity home;
    private final LinearLayout tabs;
    private final GridView grid;
    private int currentTab = 0;
    private static final String[] TABS = {"推荐", "车辆", "媒体", "信息", "快捷"};

    public GalleryView(HomeActivity home) {
        super(home);
        this.home = home;
        LinearLayout root = new LinearLayout(home);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.px(48);
        root.setPadding(pad, Ui.px(40), pad, pad);
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout head = new LinearLayout(home);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        TextView title = new TextView(home);
        title.setText(R.string.gallery_title);
        title.setTextColor(Theme.onDarkPrimary());
        title.setTextSize(Theme.T_MAIN_LG * Ui.scale);
        head.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView close = new TextView(home);
        close.setText("✕");
        close.setTextColor(Theme.onDarkPrimary());
        close.setTextSize(Theme.T_MAIN * Ui.scale);
        close.setPadding(Ui.px(24), Ui.px(12), Ui.px(24), Ui.px(12));
        close.setOnClickListener(v -> home.closeOverlay());
        head.addView(close);

        tabs = new LinearLayout(home);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(tabs, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            TextView t = new TextView(home);
            t.setText(TABS[i]);
            t.setTextSize(Theme.T_MAIN * Ui.scale);
            t.setTextColor(Theme.textSecondary());
            int p = Ui.px(20);
            t.setPadding(p, p, p, p);
            t.setOnClickListener(v -> {
                currentTab = idx;
                refreshTabs();
                refreshGrid();
            });
            tabs.addView(t);
        }

        grid = new GridView(home);
        grid.setNumColumns(4);
        root.addView(grid, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        refreshTabs();
        refreshGrid();
        setBackgroundColor(Color.argb(220, 12, 16, 28));
        setClickable(true);
    }

    private void refreshTabs() {
        for (int i = 0; i < tabs.getChildCount(); i++) {
            TextView t = (TextView) tabs.getChildAt(i);
            t.setTextColor(i == currentTab ? Theme.accent() : Theme.onDarkSecondary());
        }
    }

    private void refreshGrid() {
        List<Item> items = listItems();
        grid.setAdapter(new android.widget.BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int position) { return items.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public android.view.View getView(int position, android.view.View convertView, android.view.ViewGroup parent) {
                Item it = items.get(position);
                LinearLayout cell = new LinearLayout(getContext());
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                int pad = Ui.px(10);
                cell.setPadding(pad, pad, pad, pad);
                FrameLayout preview = new FrameLayout(getContext());
                preview.setBackground(new com.janeluo.launcher.widget.WidgetCard.CardDrawable(
                        Theme.cardBgGlass(), Theme.cardStroke(), Ui.px(12)));
                TextView ph = new TextView(getContext());
                ph.setText(WidgetSpec.typeLabel(it.type));
                ph.setTextColor(Theme.onDarkPrimary());
                ph.setTextSize(Theme.T_MAIN * Ui.scale);
                ph.setGravity(Gravity.CENTER);
                preview.addView(ph, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(220)));
                if (it.added) {
                    TextView badge = new TextView(getContext());
                    badge.setText("已添加");
                    badge.setTextColor(Color.WHITE);
                    badge.setTextSize(Theme.T_SUB * Ui.scale);
                    badge.setPadding(Ui.px(10), Ui.px(4), Ui.px(10), Ui.px(4));
                    badge.setBackgroundColor(Theme.accent());
                    badge.setGravity(Gravity.CENTER);
                    FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.TOP);
                    badge.setLayoutParams(blp);
                    preview.addView(badge);
                }
                cell.addView(preview);
                TextView size = new TextView(getContext());
                size.setText(WidgetSpec.sizeLabel(it.sizeMode));
                size.setTextColor(Theme.onDarkSecondary());
                size.setTextSize(Theme.T_SUB * Ui.scale);
                size.setGravity(Gravity.CENTER);
                cell.addView(size);
                if (it.disabled) cell.setAlpha(0.4f);
                cell.setOnClickListener(v -> {
                    if (it.disabled) {
                        android.widget.Toast.makeText(getContext(), "该功能车机不支持，已置灰", android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    LauncherDb.Favorite f = new LauncherDb.Favorite();
                    f.itemType = 0; f.widgetType = it.type; f.sizeMode = it.sizeMode;
                    home.addWidget(f);
                    home.closeOverlay();
                });
                return cell;
            }
        });
    }

    private static final class Item {
        int type, sizeMode;
        boolean added, disabled;
    }

    private List<Item> listItems() {
        List<Item> out = new ArrayList<>();
        boolean carAvail = DataHub.get().carAvailable() || DataHub.get().demoActive();
        // 已添加集合（类型+档位）
        java.util.Set<String> added = new java.util.HashSet<>();
        for (com.janeluo.launcher.persist.LauncherDb.Favorite fav : com.janeluo.launcher.persist.LauncherDb.get(getContext()).loadFavorites()) {
            added.add(fav.widgetType + ":" + fav.sizeMode);
        }
        int[] types = {WidgetSpec.TYPE_MEDIA, WidgetSpec.TYPE_NAVI, WidgetSpec.TYPE_WEATHER, WidgetSpec.TYPE_CLOCK,
                WidgetSpec.TYPE_VEHICLE, WidgetSpec.TYPE_TIRE, WidgetSpec.TYPE_BT, WidgetSpec.TYPE_RECENT, WidgetSpec.TYPE_QUICK};
        for (int type : types) {
            int tab = WidgetSpec.galleryTab(type);
            if (currentTab != 0 && tab != currentTab) continue;
            for (int size : WidgetSpec.supportedSizes(type)) {
                Item it = new Item();
                it.type = type; it.sizeMode = size;
                it.disabled = !carAvail && (type == WidgetSpec.TYPE_VEHICLE || type == WidgetSpec.TYPE_TIRE);
                it.added = added.contains(type + ":" + size);
                out.add(it);
            }
        }
        return out;
    }
}
