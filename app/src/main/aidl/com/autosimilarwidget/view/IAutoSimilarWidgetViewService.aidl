// 高德车机版多屏地图渲染服务（com.autonavi.amapauto.adapter.internal.widget.AutoSimilarWidgetService）
// 事务号由方法声明顺序决定：addSurface=1 removedSurface=2 isMapRunning=3 setWidgetStateControl=4 dispatchTouchEvent=5
// 与原包 blsdkconnectlib 的反编译结果一致，勿调整顺序。
package com.autosimilarwidget.view;

import android.view.MotionEvent;
import android.view.Surface;

import com.autosimilarwidget.view.IAutoWidgetStateProvider;

interface IAutoSimilarWidgetViewService {
    void addSurface(in Surface surface, int type);

    void removedSurface(in Surface surface, int type);

    boolean isMapRunning();

    void setWidgetStateControl(IAutoWidgetStateProvider provider);

    void dispatchTouchEvent(in MotionEvent event);
}
