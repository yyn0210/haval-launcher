package com.janeluo.launcher.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.AppRepo;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * 应用抽屉（P5，2026-11-06 重构）：全屏暗色玻璃、顶部标题 + 搜索、胶囊页签、8 列图标网格。
 *
 * 视觉与桌面统一：真实矢量图标、胶囊 chip、15px 标签、按压缩放；不再使用 ✕ 字符和原始 EditText 方块。
 */
public class AllAppsView extends FrameLayout {
    private final HomeActivity home;
    private final GridView grid;
    private final EditText search;
    private final LinearLayout tabs;
    private final TextView countText;
    private final TextView emptyView;
    private int tab = 2;
    private static final String[] TABS = {"最近", "常用", "全部"};
    private int[] counts = new int[3];

    public AllAppsView(HomeActivity home) {
        super(home);
        this.home = home;
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF0A0E16, 0xFF05070C});
        setBackground(bg);
        setClickable(true);

        LinearLayout root = new LinearLayout(home);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.px(44), Ui.px(24), Ui.px(44), Ui.px(16));
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 头部：标题 + 搜索 + 关闭
        LinearLayout head = new LinearLayout(home);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(80)));

        LinearLayout titleBox = new LinearLayout(home);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(titleBox, new LinearLayout.LayoutParams(Ui.px(220), LayoutParams.MATCH_PARENT));
        TextView title = new TextView(home);
        title.setText("应用");
        Design.type(title, 36f, Theme.onDarkPrimary(), Design.light(), -0.02f);
        titleBox.addView(title);
        countText = new TextView(home);
        Design.body(countText, 13f, Theme.onDarkSecondary());
        titleBox.addView(countText);

        View spacer = new View(home);
        head.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        LinearLayout searchPill = new LinearLayout(home);
        searchPill.setOrientation(LinearLayout.HORIZONTAL);
        searchPill.setGravity(Gravity.CENTER_VERTICAL);
        searchPill.setPadding(Ui.px(18), 0, Ui.px(18), 0);
        searchPill.setBackground(new com.janeluo.launcher.util.SurfaceDrawable(
                Theme.LEVEL_SUBTLE, Ui.px(26)));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Ui.px(540), Ui.px(56));
        head.addView(searchPill, slp);
        IconView searchIcon = new IconView(home);
        searchIcon.icon(Icons.SEARCH).stroke(1.7f).color(Theme.onDarkSecondary()).iconScale(0.42f);
        searchPill.addView(searchIcon, new LinearLayout.LayoutParams(Ui.px(22), Ui.px(22)));
        search = new EditText(home);
        search.setHint(R.string.drawer_search_hint);
        search.setTextColor(Theme.onDarkPrimary());
        search.setHintTextColor(Theme.onDarkSecondary());
        search.setTextSize(18f * Ui.scale);
        search.setSingleLine(true);
        search.setBackground(null);
        search.setPadding(Ui.px(10), 0, 0, 0);
        searchPill.addView(search, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refresh(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        // 行驶中禁止弹出全键盘：点击搜索框改用语音提示（主流座舱安全策略）
        if (com.janeluo.launcher.data.DataHub.get().drivingLocked()) {
            search.setHint("行驶中请用语音搜索");
        }
        search.setOnTouchListener((v, e) -> {
            if (com.janeluo.launcher.data.DataHub.get().drivingLocked()) {
                home.toast("行驶中请用语音搜索");
                return true;
            }
            return false;
        });

        FrameLayout close = new FrameLayout(home);
        close.setBackground(Design.ripple(Design.roundRect(0x1AFFFFFF, Ui.px(26)),
                Ui.px(26), 0x22FFFFFF));
        IconView x = new IconView(home);
        x.icon(Icons.CLOSE).stroke(2f).color(Theme.onDarkPrimary()).iconScale(0.42f);
        close.addView(x, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        close.setOnClickListener(v -> home.closeOverlay());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.px(64), Ui.px(64));
        clp.leftMargin = Ui.px(18);
        head.addView(close, clp);
        Design.press(close, 0.9f);

        // 页签
        tabs = new LinearLayout(home);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(64));
        tlp.topMargin = Ui.px(6);
        root.addView(tabs, tlp);

        // 网格
        FrameLayout gridWrap = new FrameLayout(home);
        root.addView(gridWrap, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));
        grid = new GridView(home);
        grid.setNumColumns(8);
        grid.setVerticalSpacing(Ui.px(4));
        grid.setHorizontalSpacing(0);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        grid.setClipToPadding(false);
        grid.setPadding(0, Ui.px(12), 0, 0);
        gridWrap.addView(grid, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        emptyView = new TextView(home);
        emptyView.setText("没有找到应用");
        Design.body(emptyView, 18f, Theme.onDarkSecondary());
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setVisibility(GONE);
        gridWrap.addView(emptyView, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        TextView hint = new TextView(home);
        hint.setText("长按应用可添加到桌面或设为常用");
        Design.body(hint, 12f, Theme.onDarkSecondary());
        hint.setGravity(Gravity.CENTER);
        root.addView(hint, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(26)));

        refresh();
    }

    private void refreshTabs() {
        tabs.removeAllViews();
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            boolean active = i == tab;
            LinearLayout chip = new LinearLayout(getContext());
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.px(22), 0, Ui.px(22), 0);
            chip.setBackground(active
                    ? Design.roundRect(Theme.accentSoft(0x2E), Ui.px(20))
                    : Design.roundRect(0x00000000, Ui.px(20)));
            TextView label = new TextView(getContext());
            label.setText(TABS[i]);
            Design.label(label, 16f, active ? Theme.accent() : Theme.onDarkSecondary());
            chip.addView(label);
            TextView cnt = new TextView(getContext());
            cnt.setText("  " + counts[i]);
            Design.body(cnt, 13f, active ? Design.alpha(Theme.accent(), 190) : 0x66FFFFFF);
            chip.addView(cnt);
            chip.setOnClickListener(v -> {
                tab = idx;
                refreshTabs();
                refresh();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, Ui.px(52));
            lp.rightMargin = Ui.px(10);
            tabs.addView(chip, lp);
            Design.press(chip, 0.94f);
        }
    }

    private void refresh() {
        List<AppRepo.AppInfo> recent = AppRepo.get(getContext()).recentApps(16);
        List<AppRepo.AppInfo> common = AppRepo.get(getContext()).commonApps();
        List<AppRepo.AppInfo> all = AppRepo.get(getContext()).allApps();
        counts[0] = recent.size();
        counts[1] = common.size();
        counts[2] = all.size();
        refreshTabs();
        countText.setText("共 " + all.size() + " 个应用");

        List<AppRepo.AppInfo> list;
        if (!search.getText().toString().isEmpty()) {
            list = filter(all, search.getText().toString());
        } else {
            switch (tab) {
                case 0: list = recent; break;
                case 1: list = common; break;
                default: list = all; break;
            }
        }
        emptyView.setVisibility(list.isEmpty() ? VISIBLE : GONE);
        final List<AppRepo.AppInfo> data = list;

        grid.setAdapter(new android.widget.BaseAdapter() {
            @Override public int getCount() { return data.size(); }
            @Override public Object getItem(int position) { return data.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public android.view.View getView(int position, android.view.View convertView, android.view.ViewGroup parent) {
                AppRepo.AppInfo a = data.get(position);
                LinearLayout cell = new LinearLayout(getContext());
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                ImageView iv = new ImageView(getContext());
                if (a.icon != null) iv.setImageDrawable(a.icon.mutate());
                int size = Ui.px(80);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(size, size);
                cell.addView(iv, ilp);
                TextView name = new TextView(getContext());
                name.setText(a.label);
                Design.body(name, 16f, Theme.onDarkPrimary());
                name.setGravity(Gravity.CENTER);
                name.setMaxLines(1);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                name.setPadding(Ui.px(4), Ui.px(9), Ui.px(4), 0);
                cell.addView(name, new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
                cell.setMinimumHeight(Ui.px(128));
                cell.setOnClickListener(v -> AppRepo.get(getContext()).launch(getContext(), a.pkg));
                cell.setOnLongClickListener(v -> {
                    showMenu(a);
                    return true;
                });
                Design.press(cell, 0.93f);
                return cell;
            }
        });
    }

    private List<AppRepo.AppInfo> filter(List<AppRepo.AppInfo> src, String q) {
        List<AppRepo.AppInfo> out = new ArrayList<>();
        for (AppRepo.AppInfo a : src) if (a.label.toLowerCase().contains(q.toLowerCase())) out.add(a);
        return out;
    }

    /** 长按菜单：常用状态动态化 + 勾选；使用统一玻璃弹层，不再用平台灰色对话框。 */
    private void showMenu(AppRepo.AppInfo a) {
        final boolean common = AppRepo.get(getContext()).isCommon(a.pkg);
        String[] items = {
                common ? "取消常用" : getContext().getString(R.string.drawer_menu_common),
                getContext().getString(R.string.drawer_menu_desktop),
                getContext().getString(R.string.drawer_menu_info)
        };
        GlassDialog.menu(getContext(), a.label, items, common ? 0 : -1, which -> {
            switch (which) {
                case 0:
                    AppRepo.get(getContext()).setCommon(a.pkg, !common);
                    home.toast(!common ? "已设为常用" : "已取消常用");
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
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK) {
            home.closeOverlay();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }
}
