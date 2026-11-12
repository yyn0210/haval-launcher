package com.janeluo.launcher.util;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * 默认桌面切换（2026-11-09）：与灵控球同一条路径——直接写系统首选 HOME，而不是让用户去系统设置里手选。
 *
 * 平台签名满足 SET_PREFERRED_APPLICATIONS，调用 PackageManager.addPreferredActivity 把本桌面
 * 加入 HOME 候选并标记为首选；读取回校验，确认系统解析结果已切到目标组件。
 * 权限被 ROM 收窄（SecurityException）时返回 false，由调用方退回「系统默认桌面选择器」。
 *
 * 是否抢占默认桌面记在 {@link #KEY_OPT_IN}：用户点过「设为默认」才在开机时重新申明；
 * 「切换回灵控球」会清掉该标记，避免下次开机又被抢回来。
 */
public final class HomeSwitcher {
    private static final String SP = "h6_launcher_settings";
    private static final String KEY_OPT_IN = "default_home_opt_in";
    private static final String KEY_ASKED = "default_home_asked";
    private static final String SELF_ACTIVITY = "com.janeluo.launcher.ui.HomeActivity";

    public static ComponentName self(Context c) {
        return new ComponentName(c.getPackageName(), SELF_ACTIVITY);
    }

    /** 原车灵控球主活动（见 docs/design/sources/环境约束） */
    public static ComponentName lingkongqiu() {
        return new ComponentName("com.gwm.dynamiclauncher",
                "com.gwm.dynamiclauncher.ball.ball.DynamicLauncherActivity");
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    public static boolean optedIn(Context c) {
        return sp(c).getBoolean(KEY_OPT_IN, false);
    }

    public static void setOptIn(Context c, boolean on) {
        sp(c).edit().putBoolean(KEY_OPT_IN, on).apply();
    }

    /** 是否已经问过「设为默认桌面」（首启引导/升级后一次性提示）。 */
    public static boolean wasAsked(Context c) {
        return sp(c).getBoolean(KEY_ASKED, false);
    }

    public static void markAsked(Context c) {
        sp(c).edit().putBoolean(KEY_ASKED, true).apply();
    }

    /** 系统当前解析到的默认 HOME；解析不到返回 null。 */
    public static ComponentName currentHome(Context c) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = c.getPackageManager()
                    .resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null) {
                return new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
            }
        } catch (Throwable t) {
            L.e("currentHome", t);
        }
        return null;
    }

    public static boolean isSelfDefault(Context c) {
        ComponentName cur = currentHome(c);
        return cur != null && c.getPackageName().equals(cur.getPackageName());
    }

    /**
     * 把 target 设为系统首选 HOME。
     * @return true 表示写入后系统解析结果确实指向 target
     */
    public static boolean setDefault(Context c, ComponentName target) {
        if (target == null) return false;
        ComponentName cur = currentHome(c);
        if (cur != null && cur.getPackageName().equals(target.getPackageName())) {
            L.i("setDefaultHome already " + cur.flattenToShortString());
            return true;
        }
        PackageManager pm = c.getPackageManager();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);

        // 首选活动必须带上「当前所有候选」，否则解析器会把不完整集合当成不可用
        List<ComponentName> set = new ArrayList<>();
        try {
            List<ResolveInfo> all = pm.queryIntentActivities(home, 0);
            for (ResolveInfo ri : all) {
                if (ri.activityInfo == null) continue;
                ComponentName cn = new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
                if (!set.contains(cn)) set.add(cn);
            }
        } catch (Throwable t) {
            L.e("query home candidates", t);
        }
        if (!set.contains(target)) set.add(target);

        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_HOME);
        filter.addCategory(Intent.CATEGORY_DEFAULT);
        try {
            pm.addPreferredActivity(filter, IntentFilter.MATCH_CATEGORY_EMPTY,
                    set.toArray(new ComponentName[0]), target);
        } catch (SecurityException se) {
            L.w("addPreferredActivity denied: " + se.getMessage());
            return false;
        } catch (Throwable t) {
            L.e("addPreferredActivity", t);
            return false;
        }
        ComponentName now = currentHome(c);
        boolean ok = now != null && now.getPackageName().equals(target.getPackageName());
        L.i("setDefaultHome " + target.flattenToShortString()
                + " -> " + (now == null ? "null" : now.flattenToShortString()) + " ok=" + ok);
        return ok;
    }

    /**
     * 设本桌面为默认并记录 opt-in。
     * 即使用户 ROM 收紧了 SET_PREFERRED_APPLICATIONS（写偏好被拒），用户意图仍是「开机进简洛桌面」，
     * 因此 opt-in 照记，由 {@link #applyOnBoot} / BootReceiver 的后台拉起兜底。
     * @return 系统首选 HOME 是否真的写成功
     */
    public static boolean setSelfAsDefault(Context c) {
        boolean ok = setDefault(c, self(c));
        setOptIn(c, true);
        return ok;
    }

    /** 开机时（若用户选过「设为默认」）重新申明，避免 ROM 清偏好后又回到原桌面。 */
    public static void applyOnBoot(Context c) {
        if (!optedIn(c)) return;
        if (!isSelfDefault(c)) setDefault(c, self(c));
    }

    private HomeSwitcher() {}
}
