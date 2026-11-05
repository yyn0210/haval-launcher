package com.janeluo.launcher.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.AppRepo;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * 应用抽屉（P5）：全屏浮层 y120..720、顶部搜索框、页签 最近|常用|全部、网格 8 列
 * （图标 72+名称 18px）、长按菜单（设为常用/添加到桌面/应用信息）；访客受限空态。
 */
public class AllAppsView extends FrameLayout {
    private final HomeActivity home;
    private final GridView grid;
    private final EditText search;
    private int tab = 2; // 0 最近 1 常用 2 全部
    private static final String[] TABS = {"最近", "常用", "全部"};

    public AllAppsView(HomeActivity home) {
        super(home);
        this.home = home;
        LinearLayout root = new LinearLayout(home);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.px(48);
        root.setPadding(pad, Ui.px(40), pad, Ui.px(24));
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 搜索框
        search = new EditText(home);
        search.setHint(R.string.drawer_search_hint);
        search.setTextColor(Theme.textPrimary());
        search.setHintTextColor(Theme.textSecondary());
        search.setTextSize(Theme.T_MAIN * Ui.scale);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.cardBgGlass());
        bg.setCornerRadius(Ui.px(36));
        search.setBackground(bg);
        int sp = Ui.px(28);
        search.setPadding(sp, sp / 2, sp, sp / 2);
        root.addView(search, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(76)));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refresh(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        // 页签
        LinearLayout tabs = new LinearLayout(home);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(tabs, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            TextView t = new TextView(home);
            t.setText(TABS[i]);
            t.setTextSize(Theme.T_MAIN * Ui.scale);
            t.setTextColor(i == tab ? Theme.accent() : Theme.textSecondary());
            int p = Ui.px(20);
            t.setPadding(p, p, p, p);
            t.setOnClickListener(v -> {
                tab = idx;
                for (int j = 0; j < tabs.getChildCount(); j++)
                    ((TextView) tabs.getChildAt(j)).setTextColor(j == idx ? Theme.accent() : Theme.textSecondary());
                refresh();
            });
            tabs.addView(t);
        }

        // 关闭
        TextView close = new TextView(home);
        close.setText("✕ 关闭");
        close.setTextColor(Theme.onDarkSecondary());
        close.setTextSize(Theme.T_SUB * Ui.scale);
        close.setMinHeight(Ui.px(72));
        close.setPadding(0, 0, 0, 0);
        close.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        close.setOnClickListener(v -> home.closeOverlay());
        root.addView(close);

        grid = new GridView(home);
        grid.setNumColumns(8);
        root.addView(grid, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        refresh();
        setBackgroundColor(Color.argb(235, 10, 14, 26));
        setClickable(true);
    }

    private void refresh() {
        List<AppRepo.AppInfo> list;
        if (!search.getText().toString().isEmpty()) {
            list = filter(AppRepo.get(getContext()).allApps(), search.getText().toString());
        } else {
            switch (tab) {
                case 0: list = AppRepo.get(getContext()).recentApps(16); break;
                case 1: list = AppRepo.get(getContext()).commonApps(); break;
                default: list = AppRepo.get(getContext()).allApps(); break;
            }
        }
        grid.setAdapter(new android.widget.BaseAdapter() {
            @Override public int getCount() { return list.size(); }
            @Override public Object getItem(int position) { return list.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public android.view.View getView(int position, android.view.View convertView, android.view.ViewGroup parent) {
                AppRepo.AppInfo a = list.get(position);
                LinearLayout cell = new LinearLayout(getContext());
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                int pad = Ui.px(12);
                cell.setPadding(pad, pad, pad, pad);
                android.widget.ImageView iv = new android.widget.ImageView(getContext());
                if (a.icon != null) iv.setImageDrawable(a.icon.mutate());
                int size = Ui.px(72);
                iv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
                cell.addView(iv);
                TextView name = new TextView(getContext());
                name.setText(a.label);
                name.setTextColor(Theme.onDarkPrimary());
                name.setTextSize(Theme.T_MIN * Ui.scale);
                name.setGravity(Gravity.CENTER);
                name.setMaxLines(1);
                cell.addView(name, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
                cell.setMinimumHeight(Ui.px(120));
                cell.setOnClickListener(v -> AppRepo.get(getContext()).launch(getContext(), a.pkg));
                cell.setOnLongClickListener(v -> {
                    showMenu(a);
                    return true;
                });
                return cell;
            }
        });
        if (list.isEmpty()) {
            TextView empty = new TextView(getContext());
            empty.setText("应用列表为空（访客受限或无应用）");
            empty.setTextColor(Theme.onDarkSecondary());
            empty.setTextSize(Theme.T_MAIN * Ui.scale);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, Ui.px(160), 0, 0);
        }
    }

    private List<AppRepo.AppInfo> filter(List<AppRepo.AppInfo> src, String q) {
        List<AppRepo.AppInfo> out = new ArrayList<>();
        for (AppRepo.AppInfo a : src) if (a.label.toLowerCase().contains(q.toLowerCase())) out.add(a);
        return out;
    }

    /** 长按菜单：设为常用/添加到桌面/应用信息 */
    private void showMenu(AppRepo.AppInfo a) {
        android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(getContext(),
                android.R.style.Theme_Material_Light_Dialog_Alert);
        b.setTitle(a.label);
        b.setItems(new String[]{getContext().getString(R.string.drawer_menu_common),
                        getContext().getString(R.string.drawer_menu_desktop), getContext().getString(R.string.drawer_menu_info)},
                (d, w) -> {
                    switch (w) {
                        case 0:
                            boolean now = !AppRepo.get(getContext()).isCommon(a.pkg);
                            AppRepo.get(getContext()).setCommon(a.pkg, now);
                            refresh();
                            break;
                        case 1: {
                            com.janeluo.launcher.persist.LauncherDb.Favorite f = new com.janeluo.launcher.persist.LauncherDb.Favorite();
                            f.itemType = 1;
                            f.title = a.label;
                            android.content.Intent launch = getContext().getPackageManager()
                                    .getLaunchIntentForPackage(a.pkg);
                            if (launch != null) f.intent = launch.toUri(0);
                            f.spanX = 1; f.spanY = 1;
                            f.screen = home.workspace().pageCount() - 1;
                            home.addWidget(f);
                            break;
                        }
                        case 2: AppRepo.get(getContext()).openAppInfo(getContext(), a.pkg); break;
                        default: break;
                    }
                });
        b.show();
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK) {
            home.closeOverlay();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }
}
