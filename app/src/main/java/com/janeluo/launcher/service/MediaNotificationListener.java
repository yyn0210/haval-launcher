package com.janeluo.launcher.service;

import android.service.notification.NotificationListenerService;

/**
 * 媒体会话访问的「通知使用权」回退通道。
 *
 * 本类不读取任何通知内容，只作为 MediaSessionManager#getActiveSessions(ComponentName)
 * 的合法 reviewer 组件：当应用未被授予 MEDIA_CONTENT_CONTROL（非 platform 签名场景）时，
 * 在系统设置中为桌面开启「通知使用权」即可继续读取媒体会话。
 * platform 签名场景不会使用本通道，也无需用户开启。
 */
public class MediaNotificationListener extends NotificationListenerService {
    // 无需覆写业务逻辑：仅提供组件身份。
    /** 数据探针：系统是否已真正连上本监听器（通知使用权已授权且服务存活）。 */
    public static volatile boolean connected;

    @Override public void onListenerConnected() { connected = true; }
    @Override public void onListenerDisconnected() { connected = false; }
}
