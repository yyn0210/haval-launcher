package com.iflytek.platform.aidl;

import com.iflytek.platform.aidl.PlatformCallback;

/**
 * 原车 SDS 平台适配器执行接口（反编译自 AptivSds.apk 内 AIDL，方法顺序必须一致）。
 * 服务端：com.aptiv.sdsservice/com.iflytek.platformservice.PlatformService（exported，无权限）。
 */
interface PlatformAidlService {
    void setPlatformCallback(in PlatformCallback callback);
    String onNLPResult(in String result);
    String onDoAction(in String actionJson);
    int onGetState(in int state);
    String onGetLocation();
    int onRequestAudioFocus(in int streamType, in int durationHint, in int requestCode);
    void onAbandonAudioFocus();
    int onRequestUIFocus(int requestCode);
    void onAbandonUIFocus();
    int changePhoneState(int state);
    String onGetCarNumbersInfo();
    boolean searchPlayList(in String paramsJson);
    String onGetContacts(in String paramsJson);
}
