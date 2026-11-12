# 桌面编辑模式重构验收归档（2026-11-12）

重构目标：对标鸿蒙座舱（问界 M9）/理想 OTA 8.0/小米 HyperOS 的编辑模式共性范式——拖拽即所得、错误前置、删除有撤销安全网、连续添加。

## 代码变更

| 文件 | 变更 |
|---|---|
| `ui/edit/DragController.java` | **新建** 拖拽全链路：ghost 快照/抬起感/吸附动画/落点红蓝预览/推挤预判/边缘翻页/跨页落点重算；快捷卡触摸驱动（补齐原失效路径） |
| `ui/edit/EditModeController.java` | **新建** 编辑态状态机 + 驾驶锁动态中断（车速>5km/h 自动退出，事件 2014） |
| `ui/edit/EditOverlay.java` | 底部条 2→4 键（添加小组件/更换壁纸/重置布局/完成）；删除热区阈值单源 `removeZoneBottomPx()` |
| `ui/edit/CardEditChrome.java` | 文案资源化；固定深色蒙层语义说明 |
| `ui/CellLayout.java` | 高亮双态（蓝=可放/红=不可放）；`canPlaceWithPush` 跨跨度模拟（拖拽预判+尺寸腾位）；推挤平移动画 250ms |
| `ui/HomeActivity.java` | 编辑段 ~350 行迁出至两控制器；撤销队列（连删合并「已移除 N 个组件」）；addWidget 落位感知脉冲；删除死代码 DragTouchListener；文案入 strings.xml |
| `ui/Workspace.java` | 进入编辑错峰缩放（12ms 阶梯）+ 一次性呼吸脉冲（保留不持续抖动决策） |
| `ui/GalleryView.java` | 连续添加：不关画廊、角标即时刷新（保留滚动位）、底部提示条+返回编辑 |
| `ui/WidgetCard.java` | intercept UP 死路径清理 |
| `wallpaper/WallpaperLayer.java` | 编辑压暗 10% 淡入淡出 200ms |
| `res/values/strings.xml` | 编辑态文案收口（23 条新增） |

## 模拟器验收（h6_28 / API 28 / 1920×720）

| # | 截图 | 验收项 | 结果 |
|---|---|---|---|
| 01 | 01-home.png | 基准桌面（浅色） | ✓ |
| 02 | 02b-after-longpress.png | 长按进入编辑：压暗+chrome+4键编辑条+删除胶囊 | ✓ |
| 03 | 07-after-drag.png | 拖拽落位（媒体 3×2 (2,0)→(4,1)）+ 吸附 | ✓ |
| 04 | — | 无效落点（与 7×2 导航重叠推不动）：红高亮+松手回飞+toast | ✓ |
| 05 | — | 推挤落位（2×2 拖入 4×2 区域：4×2 被推 (4,1)→(8,1) 带平移动画） | ✓ |
| 06 | — | 尺寸切换（7×2↔4×3 循环、3×2→4×2 原位放大）+ 弹入动画 | ✓ |
| 07 | — | 拖拽到顶部删除区 + 撤销条出现/恢复 | ✓ |
| 08 | — | 连续删除合并文案「已移除 2 个组件」→ 一次撤销全部恢复 | ✓ |
| 09 | 06-gallery-continuous-add.png | 画廊连续添加：不关闭、角标 ×N 即时刷新、提示条+返回编辑、返回后新卡脉冲 | ✓ |
| 10 | — | 编辑条直达「重置布局」→ GlassDialog 确认 → 默认布局恢复 | ✓ |
| 11 | 08-final-home.png | 重置后默认桌面 | ✓ |
| 12 | — | 普通翻页 + BACK/点空白退出编辑 | ✓ |
| 13 | — | 行驶锁静态拒绝（编辑入口） | ✓ |

## 跨页拖拽修复（2026-11-12 实车反馈复现后）

**实车症状**：组件跨屏拖动松开后没有移动过去，而是回到原位。

**根因**：`DragController.dropDragged` 只在 `workspace.currentPage()` 上做落位判定并更新卡片 LayoutParams，但源卡视图仍挂在旧页——跨页松手时：新页判定通过 → 改的是旧页卡片的格坐标（对新页 requestLayout 无视觉变化）→ ghost 飞到新页后消失，源卡 alpha 恢复 → 视觉上"回到原位"；且旧页被写入非法格坐标（越界/重叠），直到下次启动 normalizeLayout 才兜底。

**修复**（`DragController.dropDragged`）：
1. 检测 `srcPage != currentPage` → **先把卡片从旧页摘到目标页**（removeView + addView 带目标格 lp + 双方 rebuildOccupied），再做常规落位判定（areaFreeFor / placeWithPush 推挤）
2. 落位失败 → **弹回原页原格**（搬回 + snapToPage 翻回原页 + ghost 回飞）
3. 落位成功 → **同步 Favorite 内存数据**（cellX/cellY/screen），保证取消拖拽回飞与撤销语义正确

**验证工具**：新增 `util/EditDragDebug`（演示模式门禁的调试手势注入）——`adb shell am broadcast -a com.janeluo.launcher.action.DEBUG_EDIT_DRAG --es start "x,y" --es edge "x,y" --es target "x,y"`，用 Instrumentation.sendPointerSync（同 SystemPanel，platform 签名持 INJECT_EVENTS）构造「DOWN→拖到边缘→驻留>300ms 触发翻页→拖到目标格→UP」完整手势。注意：同一手势的事件必须共享 downTime（DOWN 的 uptime）、eventTime 单调递增，否则 InputDispatcher 丢弃；sendPointerSync 禁止主线程调用。

**模拟器端到端日志链**（h6_28）：
```
drag start 5x2 at 0#7,0
drag page flip -> 1
drag end (900,300)
drag drop -> page 1 cell 3,0 cross=true placed=true
```
DB 确认媒体 5×2 由 page0(7,0) → **page1(3,0)**。同页拖拽回归：`drag drop -> page 1 cell 6,0 cross=false placed=true` ✓。

**附带诊断记录**：调试中发现的既有隐患——编辑态横滑翻页在进程状态异常（scrollX 冻结在中间位）时失效，重启进程自愈；已加 `workspace up/CANCEL` 与 `drag start/flip/drop/cancel` 低频日志（L.i）供实车联调定位。

## 模拟器无法端到端验证（代码走查覆盖）

- **驾驶锁动态中断**：demo 车速 receiver 注册在 Aptiv 桥初始化内（模拟器无该服务）。走查：EditModeController 订阅 VEHICLE_CAR_SPEED(2014) → drivingLocked → exit()+toast，与既有 systemEvents 同模式；实车联调时验证。

## 已知后续项（本期明确不做）

- 画廊长按拖出组件到桌面（鸿蒙式，二期）
- persistAll 全清重插改造（与 DockReceiver 竞态靠 rebuildPages 缓解）
- 多选/批量、页面管理、自由 resize、第三方 AppWidget
