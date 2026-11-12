package com.janeluo.launcher.ui.edit;

import android.view.View;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.ui.Workspace;

/**
 * 编辑态状态机（2026-11-12 自 HomeActivity 迁出重构）：
 * - 进入/退出编排：网格编辑化、壁纸压暗、Dock/仪表带隐藏、编辑条挂载、落库；
 * - 驾驶锁动态中断（安全兜底）：编辑过程中车速超过阈值 → 强制退出 + 提示。
 *   原先只在 {@code tryEnterEdit} 检查一次，编辑中起步不会中断（隐患）。
 *
 * 通过 {@link Host} 回调宿主 Activity（装配/持久化触发留在 HomeActivity）。
 */
public final class EditModeController implements EventCenter.EventInterface {

    /** 宿主回调：HomeActivity 提供装配与共享视图访问 */
    public interface Host {
        Workspace workspace();
        void setResizeHandles(boolean on);
        void setWallpaperDim(boolean on);
        View dock();
        View statusRail();
        /** 创建并挂载编辑条（幂等），返回后调用方无需持有 */
        void ensureEditOverlay();
        /** 移除编辑条与编辑态内打开的次级浮层（防御性），currentOverlay 置空 */
        void removeEditOverlay();
        void persistLayout();
        void refreshPageIndicator();
        boolean drivingLocked();
        void toast(String msg);
        /** 宿主文案资源（编辑控制器不直接持 Context） */
        String str(int resId);
    }

    private final Host host;
    private boolean editing;

    public EditModeController(Host host) {
        this.host = host;
        EventCenter.register(this);
    }

    /** Activity 销毁时注销事件订阅 */
    public void destroy() { EventCenter.unregister(this); }

    public boolean isEditing() { return editing; }

    /** 进入编辑（驾驶锁拒绝时 toast 并保持现状） */
    public void enter() {
        if (editing) return;
        if (host.drivingLocked()) {
            host.toast(host.str(R.string.toast_driving_lock));
            return;
        }
        editing = true;
        host.workspace().setEditMode(true);
        host.setWallpaperDim(true);        // 编辑态 10% 暗化
        host.setResizeHandles(true);
        // 编辑条移入底部 Dock 区（y624..720），隐藏 Dock 避免遮挡卡片操作条
        if (host.dock() != null) host.dock().setVisibility(View.GONE);
        // 仪表带是只读 chrome，编辑态隐藏，给顶部移除胶囊让出干净背景
        if (host.statusRail() != null) host.statusRail().setVisibility(View.GONE);
        host.ensureEditOverlay();
    }

    /** 退出编辑：恢复 chrome、清操作层、落库、刷新页指示器 */
    public void exit() {
        if (!editing) return;
        editing = false;
        host.setResizeHandles(false);
        host.workspace().setEditMode(false); // 内部触发空页清理
        host.setWallpaperDim(false);
        host.removeEditOverlay();
        if (host.dock() != null) host.dock().setVisibility(View.VISIBLE);
        if (host.statusRail() != null) host.statusRail().setVisibility(View.VISIBLE);
        host.persistLayout();
        host.refreshPageIndicator();
    }

    /** 驾驶锁动态中断：编辑态中车速起来 → 强制退出（对齐 tryEnter 的静态检查） */
    @Override public int[] getAcceptIds() {
        return new int[]{EventConstant.VEHICLE_CAR_SPEED};
    }

    @Override public void onReceive(EventCenter.Event event) {
        if (event.id != EventConstant.VEHICLE_CAR_SPEED || !editing) return;
        if (host.drivingLocked()) {
            exit();
            host.toast(host.str(R.string.edit_exit_driving));
        }
    }
}
