package com.janeluo.launcher;

import android.app.Application;

import com.janeluo.launcher.data.AppRepo;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.Ui;

/** 应用入口：初始化数据中枢、应用仓库与设计像素换算。 */
public class LauncherApplication extends Application {
    private static LauncherApplication sApp;

    @Override public void onCreate() {
        super.onCreate();
        sApp = this;
        L.i("LauncherApplication onCreate");
        Ui.init(this);
        com.janeluo.launcher.util.Theme.restoreOverride(this);
        DataHub.get().init(this);
        AppRepo.get(this);
    }

    public static LauncherApplication app() { return sApp; }
}
