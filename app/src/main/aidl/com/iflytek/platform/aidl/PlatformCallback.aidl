package com.iflytek.platform.aidl;

/**
 * 原车平台适配器回调接口（AptivSds 内 PlatformCallback 同签名，供本地代理实现）。
 * 由 PlatformClient 以 Stub 形式注册给 com.aptiv.sdsservice 的 PlatformService。
 */
interface PlatformCallback {
    void audioFocusChange(int audioFocusChange, int requestCode);
    void uiFocusChange(int uiFocusChange, int requestCode);
    void onLocationGet(String json);
    int uploadCustomData(int dataType, in String[] customData);
    int phoneCallStateChange(String stateChangeJson);
    int systemStateChange(int stateChange);
    void onSearchPlayListResult(int type, String result);
    void pushMessage(String jsonString);
}
