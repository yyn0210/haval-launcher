// 高德车机版多屏小组件状态回调（原包 MapTextureView 使用同一 AIDL，勿改方法顺序）
package com.autosimilarwidget.view;

interface IAutoWidgetStateProvider {
    void onWidgetFirstFrameDrawn();
}
