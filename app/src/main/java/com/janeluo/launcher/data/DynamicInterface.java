package com.janeluo.launcher.data;

/**
 * UI↔数据桥协议（EVT-04 同签名）：
 * getValue(type,key,def) 主动取数；setValue(type,key,value) 发指令；
 * onValueChange(type,key,values) 数据推送回调（由各 Bridge 分发）。
 * type 域：1=媒体 2=导航 3=天气 4=车况 5=空调 6=设置/连接 9=账户。
 */
public interface DynamicInterface {
    Object getValue(int type, int key, Object def);
    void setValue(int type, int key, Object value);
    void onValueChange(int type, int key, Object[] values);
}
