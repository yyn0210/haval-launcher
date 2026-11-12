# 桌面交互打磨（2026-11-09）

> 对照理想 Li OS / 问界 HarmonyOS 座舱 / 小米澎湃 OS 车机 / 蔚来 Banyan / 特斯拉 / 原车灵控球，
> 在 h6_28（1920×720，API 28）上逐条实操复现后实施。范围：P0 + P1 全量，另加 Dock IA 与控制中心。

## P0 硬伤修复

| # | 问题 | 修复 |
|---|---|---|
| 1 | 编辑态 → 添加小组件 → 返回：画廊留在最上层且 `currentOverlay` 已清空，× 也关不掉 | `HomeActivity.dispatchKeyEvent` 统一收口 BACK；`onBackPressed` 先关次级浮层再退编辑；`exitEdit()` 防御性移除残留浮层；`GalleryView` 补 Back |
| 2 | 非编辑态长按卡片无反应（内容子 View 消费事件） | `WidgetCard.dispatchTouchEvent` 560ms 超时检测；触发后给子 View 发 CANCEL 并吃掉 UP；`attachCardInteractions` 只对快捷方式保留 OnLongClick |
| 3 | 编辑态点空白不退出 | `Workspace` 增加空白单击回调（<450ms、位移<12px 才触发，避免和长按进编辑冲突） |
| 4 | 删除/重置无安全网 | 删除后 4.2s 底部撤销条；重置用 `GlassDialog.confirm` 二次确认；撤销时恢复 Favorite 快照并 `rebuildPages()`（重建后自动重挂编辑操作层） |
| 5 | HOME 键不关浮层、不回第 1 页 | `onNewIntent(ACTION_MAIN)` + `handleHomeIntent()`：关浮层 → 退编辑 → `snapToPage(0)` |

## P1 主流交互补齐

- **编辑拖拽**：编辑态 ACTION_DOWN 即 `requestDisallowInterceptTouchEvent(true)`，MOVE >8px 立即起拖（不再要求按住 450ms）；残影改为卡片 `drawToBitmap` 快照 + 抬升阴影；目标格高亮用 LayoutParams 计算，消除一帧偏移；去掉拖拽 Toast。
- **删除区**：顶部胶囊 56px 高，与 `y<104` 判定一致；悬停放大 1.08、加深红色、文案「松手删除」。
- **编辑操作层**：新增 `CardEditChrome`，半透明压暗 + 顶部居中真实跨度（如「导航 · 7×2」）+ 底部通栏「尺寸 6×3 / 移除」大按钮；取代原先压在导航搜索胶囊上的 64px 透明 ⤡ 热区。尺寸按钮明确写出下一档真实跨度。
- **浮层动效**：新增 `OverlayAnim`，抽屉/画廊/控制中心 260ms 上滑淡入、180ms 下沉淡出；设置菜单淡入 + 遮罩渐变。
- **玻璃弹层**：新增 `GlassDialog`（菜单/确认/信息/自定义内容），72px 行高、18px 正文、220ms 缩放入场；替换应用长按菜单、媒体音源选择、关于、首启、重置确认、胎压/越野/天气详情。注意：入场只做 scale，不把 decor alpha 设 0，避免窗口过渡卡在透明层。
- **画廊**：已添加显示 `已添加 ×N` 且加号始终可见；12×3 迷你网格高亮真实跨度；Back 返回编辑态。
- **应用常用**：菜单动态显示「设为常用/取消常用」+ 勾选，操作后 Toast。
- **热区**：空调 Dock 步进 44 圆/72 热区、循环 64、AC 92×72；媒体上一/下一/播放 72、进度条 44；空调面板 ± 72 热区、chips 56、关闭 56；抽屉/画廊关闭 64、页签 52、加号 44；状态轨蓝牙/账户放大。
- **长按连续步进**：`Design.repeatPress`，按住 420ms 后 110ms/步，用于空调温度/风量。
- **可读性**：Dock 标签 14、状态轨标签 13/值 26、媒体时间 14、应用抽屉图标 80/名称 16、页签 16。
- **空态出口**：能耗/胎压空态整卡可点「打开车辆设置」；失败态整卡点击重试。
- **安全**：行驶中应用抽屉搜索框不弹键盘，点击提示「行驶中请用语音搜索」。
- **降噪**：移除卡片整卡按压缩放与编辑态持续抖动；导航地图点击成功不再弹 Toast；无 HVAC 能力时 Dock/面板显示「--」并降透明。

## IA 调整（用户拍板）

- **Dock 左岛**：主页 / 导航 / 音乐 / 应用 / 语音 / 设置 + 页指示器；移除「编辑」入口（改为长按卡片 + 设置菜单「编辑桌面」）。
- **主页键**：关浮层、退编辑、回第 1 页。
- **顶部控制中心**：状态栏下方新增细横条下拉把手（v5 已改为「整条状态栏下滑」，不再有悬空把手）；面板含亮度/音量滑杆、蓝牙/Wi-Fi/静音/设置磁贴、更换壁纸/编辑桌面快捷。亮度写入 `Settings.System` 失败时自动降级为窗口亮度并显示「仅本桌面生效」。

## 追加修复（同日，跨度表与占位判定）

### 1. 按类型跨度表 `WidgetSpec.spanXFor/spanYFor`

默认布局是按「主视觉」手工排的，导航 7×2、媒体 5×2、最近应用 6×1、能耗/胎压 3×1 都与通用档位表
（小 2×1 / 中 4×2 / 大 6×2 / 纵扩 6×3）不一致。原来尺寸切换用通用表算目标跨度，于是：

- 媒体 5×2 → 中卡变 4×2，再切回大卡跳成 6×2，被导航挤到只剩 5 列 → 提示「空间不足」，回不到原跨度；
- 最近应用 6×1 → 中卡变 4×2，原 6×1 无法恢复；
- 导航 中卡变 4×2 后同样回不到 7×2。

现新增按类型的跨度表，尺寸切换、`applySizeChange`、添加组件、画廊预览、编辑层「尺寸 x×y」文案全部走它。
默认布局的跨度即该类型该档位的标准跨度，因此放大/还原可以精确往返。

| 类型 | SMALL | MEDIUM | LARGE | LARGE_TALL |
|---|---|---|---|---|
| 导航 | — | 7×2 | — | 6×3 |
| 媒体 | — | 4×2 | 5×2 | — |
| 最近应用 | 2×1 | 6×1 | — | — |
| 能耗 / 胎压 | 3×1 | — | — | — |
| 其余 | 2×1 | 4×2 | 6×2 | 6×3 |

空间不足时文案改为「放不下 6×3，请先移动相邻卡片」，说清目标尺寸和原因。

### 2. 占位判定改为矩形相交

`CellLayout.isFreeWithSelf/areaFreeFor` 原来按格遍历 `viewAt()`，而 `viewAt` 只返回**第一个**覆盖该格的视图。
放大卡片时自身已先按新跨度改过 `LayoutParams`，于是先命中自身 → 跳过 → 漏掉被压在下面的邻居，
导航放大到 6×3 会直接和能耗/胎压重叠（实测已复现，且重叠后底部操作条被后绘制的卡片盖住）。
改为逐子 View 做矩形相交、跳过自身，拖拽落位判定一并修正。

### 3. 原位换卡不再淡入

尺寸切换/撤销重建是「原位替换」，新增 `WidgetCard.suppressEntrance()`，避免重播 420ms 入场淡入
（曾在模拟器上出现替换后卡片整帧空档）。

## 验证（h6_28 模拟器）

- 长按卡片进编辑、点空白退出、直接拖拽（快照残影/目标格）、删除撤销、画廊 Back 两级返回、重置确认、HOME 回第 1 页、Dock 主页键、控制中心从编辑态进入先退编辑、应用常用勾选、首启/关于/重置玻璃弹层、天气详情玻璃面板、空调面板无数据态。
- 跨度往返：媒体 5×2→4×2→5×2；最近应用 6×1→2×1→6×1；导航放大 6×3 在默认页正确拒绝并保持 7×2。
- 画廊按类型显示真实跨度（导航 中卡 7×2 / 大卡 6×3，媒体 中卡 4×2 / 大卡 5×2，能耗/胎压 信息卡 3×1）。
- 无 `FATAL EXCEPTION`；环境相关日志仍为 adapter/media session 未连接（与本次改动无关）。
- 注意：本轮后期 h6_28 的 `screencap` 开始返回上一帧（视图树/数据库已更新、截图未刷新），
  功能验证改用 `uiautomator dump` + SQLite 核对；这是模拟器渲染层问题，实车需正常截图复核。

## 追加（同日）：下拉通知栏可切换为系统默认

- 设置菜单新增「下拉通知栏」：**系统默认（默认项）/ 桌面控制中心**，存
  `h6_launcher_settings.xml` 的 `pull_system_panel`。
- 系统默认：顶部下拉/点击 → 原车通知栏。本车 `GwmSystemUI` 的
  `CommandQueue.Callbacks.animateExpandNotificationsPanel` 是空实现，只有状态栏窗口上的手势
  才会拉起 `GwmDropMenuWindow`，因此 `util/SystemPanel` 优先在状态栏
  (x=屏宽/2, y≈8) 注入一次「按下→下滑→抬起」（platform 签名 + `INJECT_EVENTS`），
  注入不可用时退回 AOSP 的 `StatusBarManager.expandNotificationsPanel()`。
- 原车状态栏高度 `gwm_status_bar_height=80dp`（`SystemPanel.statusBarHeight` 从
  `com.android.systemui` 资源读取），比桌面预留的 40px 高：系统模式下不再叠加桌面把手，
  由原车状态栏自带的把手/手势接管；控制中心模式把桌面把手移到状态栏下方（y≈82），保证可点。
- 控制中心模式保持原 `ControlCenterView` 行为（亮度/音量/蓝牙/Wi-Fi/静音/设置 + 壁纸/编辑）。
- h6_28 模拟器验证：设置行切换后把手 `content-desc` 与行为同步；系统模式点把手弹出系统
  通知栏（AOSP 为 peek 态，约 2s 自动收起）；控制中心模式弹出原面板；无 FATAL。

### 2026-11-11 实车修复：状态栏把手打不开系统通知栏

上节的坐标/全屏假设在实车不成立，本节方案取代其注入细节。

实车现象：点击状态栏小横条无反应（旧实现注入 `x=屏宽/2`、`y≈8`）。

逆向结论（`com.gwmv3.systemui` classes.dex）：

- 原车状态栏是 `GwmStatusBarWindow`（`TYPE_STATUS_BAR`，`gwm_status_bar_height=80dp`，全宽）。
- 唯一入口是 `GwmStatusBarWindow.onTouchEvent`：ACTION_DOWN 命中状态栏热区才调用
  `StatusBarManager.addDropMenu()`；后者 attach `GwmDropMenuWindow`
  （`TYPE_SCREENSHOT` 2024 + `FLAG_FULLSCREEN`）。**实车实测（2026-11-11 12:42）**：
  `mStartX=960 / mStartY=40` 命中并打印 `startAddDropMenu`，而 x=12/120/300/520 均不命中、
  x=700/960 命中 → 当前运行版本的热区是 **x > 520 且 y < 80**（与手里那份 dexdump 的
  比较方向相反，说明该 dump 与实车运行版本不一致，坐标以实车为准）。
- 状态栏窗口的 content/visible frame 是 `[100,0][1920,80]`（整机 100px overscan），
  左侧 0..100 的注入连窗口都进不去。
- `addDropMenu()` 在 `mDropMenu == null` 时只调 `createDropMenu()`（`AsyncLayoutInflater`）并返回，
  **不会挂窗**；`mDropMenu` 只在 SystemUI 启动时 `createAndAddWindows()` 发现
  `SystemCommon.isSettingConnected()==true` 才会预 inflate。实车若 Setting 服务晚于 SystemUI 连上，
  第一次 DOWN 只完成异步 inflate，必须第二次 DOWN 才会 attach/打开面板。
- `IStatusBarService.expandNotificationsPanel` / `CommandQueue.Callbacks.animateExpandNotificationsPanel`
  都是空实现；`Settings.System.open_drop_menu` 只是 DropMenu 动画结束时写的状态位，不是触发器。
- 桌面主题 `Theme.*.Fullscreen` 让 WindowManager 把 `TYPE_STATUS_BAR` 窗口策略隐藏
  （模拟器 `dumpsys window`：`mPolicyVisibility=false / isVisible=false`），所以旧坐标的注入
  根本到不了 SystemUI；即使状态栏可见，`x=960` 也在原车 `x<520` 热区之外。

修复（`util/SystemPanel`）：

1. 点击把手 → `clearFlags(FLAG_FULLSCREEN)`（保留 `LAYOUT_FULLSCREEN`，桌面内容不重排）；
2. 轮询 `WindowInsets.systemWindowInsetTop > 0` 确认状态栏已对 input dispatcher 可见，再等 80ms；
3. 在屏幕正中 `(x=宽/2=960, y≈栏高/2=40)` 注入「DOWN → 4×MOVE → UP」，约 92ms；
   这里正是原车 `pull_icon` 所在位置（marginStart=925dp，70 宽），实测必中热区；
4. UP 后 16ms 恢复 `FLAG_FULLSCREEN`，另有 1.5s 硬兜底；
5. 注入后 1200ms 读 `Settings.System.open_drop_menu`：仍为 0 且注入没抛异常时，**自动再注入一次**
   （第二次 DOWN 才会 attach 已 inflate 的 DropMenu）；第二次仍为 0 才回调失败/Toast；
6. 可选遮挡：注入前加一层 `TYPE_SCREENSHOT`(2024) 快照窗（与 DropMenu 同层、确定在状态栏之上；
   先加所以 DropMenu 仍在其上；被拒则退 `TYPE_STATUS_BAR_PANEL`，再拒则无遮挡），
   再拒则无遮挡），把系统状态栏短暂可见的几十毫秒完全盖住；窗口 `NOT_TOUCHABLE`，注入穿透。
   AOSP 类 SystemUI 仍走 `expandNotificationsPanel()`，不切全屏、不注入。

验证：h6_28 模拟器上撤全屏后 insets `0→24`、`dumpsys input` 中 StatusBar `visible=true`；
用 shell 的 INJECT_EVENTS 在 `(12,12)` 下滑成功拉起 AOSP 通知栏；AOSP 标准路径回归通过。
**实车（GWM-V3-r8a7795，1920×720/80px 栏，2026-11-11 12:46 复测）通过**：
点击小横条 → `attempt=0 inject=(960,40)->180` → `bar visible` → `inject result=true` →
`open_drop_menu=true`，一次成功、无重试；连续 3 轮开合全部成功，收面板后状态栏回到
`isVisible=false`、焦点回桌面；整条状态栏空白区下滑同样可打开。
应用内注入在模拟器被 `SecurityException` 拒绝（模拟器系统非本项目 platform key），
车机 platform 签名下 `INJECT_EVENTS` 生效，与 `SET_PREFERRED_APPLICATIONS` 等同级。


## 已知/待实车

1. **卡片下方 1 格宽黑色残影 / 新卡整帧不显示**：仅 h6_28 模拟器出现，位置在底部行卡片下沿，`uiautomator` 中节点正常；本轮后期整个 `screencap` 开始返回旧帧（逻辑层已更新）。判定为模拟器 GPU/SurfaceFlinger 图层合成问题，实车复核；如实车复现，优先排查 `WidgetCard.setClipToOutline` 与入场 `translationY`。
2. **详情面板**：天气 1100×560 内容偏左上、留白较大；胎压/越野无数据时无法在模拟器验证真实内容，需实车回归。
3. 亮度控制受系统签名/权限影响；实车若 `WRITE_SETTINGS` 不生效，会走窗口亮度降级（仅桌面生效）。
4. 非默认页的第 2 个导航等大卡：默认页 12×3 已被占满，放大到 6×3 需要用户先挪走相邻卡片（主流桌面同样只拒绝、不自动搬家）。
