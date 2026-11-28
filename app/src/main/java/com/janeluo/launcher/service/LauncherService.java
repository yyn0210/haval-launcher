package com.janeluo.launcher.service;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.util.L;

/** 常驻数据服务（SYS-04 语义）：持有数据订阅与最近应用记录，前台服务保活。 */
public class LauncherService extends Service {
    private com.janeluo.launcher.ui.voice.VoiceOverlayWindow voiceOverlay;
    private com.janeluo.launcher.ui.ball.FloatingBallWindow floatingBall;
    private com.janeluo.launcher.ui.dock.DockPullupWindow dockPullup;

    @Override public void onCreate() {
        super.onCreate();
        L.i("LauncherService onCreate");
        // 服务可能由 START_STICKY 独立重启（无桌面首帧），先初始化设计像素换算
        com.janeluo.launcher.util.Ui.init(this);
        // API 28 需通知渠道
        android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            android.app.NotificationChannel ch = new android.app.NotificationChannel(
                    "h6_launcher_service", getString(com.janeluo.launcher.R.string.app_name),
                    android.app.NotificationManager.IMPORTANCE_MIN);
            nm.createNotificationChannel(ch);
        }
        startForeground(1001, new android.app.Notification.Builder(this, "h6_launcher_service")
                .setSmallIcon(android.R.drawable.ic_menu_more)
                .setContentTitle(getString(com.janeluo.launcher.R.string.app_name))
                .build());
        DataHub.get().init(this);
        // 语音助手随常驻服务启动：唤醒通道（广播/方向盘键/原车唤醒）在这里注册，
        // 因此桌面不在前台时也能被语音唤起。
        com.janeluo.launcher.voice.VoiceAssistant voice =
                com.janeluo.launcher.voice.VoiceAssistant.get();
        voice.init(this);
        voice.start();
        // 系统级语音浮层：跟随常驻服务创建，桌面/第三方应用前台都能显示
        voiceOverlay = new com.janeluo.launcher.ui.voice.VoiceOverlayWindow(this);
        voiceOverlay.attach();
        // 系统级悬浮球（h6-floating-ball）：桌面进后台时显示，回桌面隐藏
        floatingBall = new com.janeluo.launcher.ui.ball.FloatingBallWindow(this);
        floatingBall.attach();
        // 底部上滑呼出 Dock（h6-dock-pullup）：桌面进后台时布防底部热区
        dockPullup = new com.janeluo.launcher.ui.dock.DockPullupWindow(this);
        dockPullup.attach();
    }

    @Override public void onDestroy() {
        if (dockPullup != null) dockPullup.detach();
        if (floatingBall != null) floatingBall.detach();
        if (voiceOverlay != null) voiceOverlay.detach();
        super.onDestroy();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
