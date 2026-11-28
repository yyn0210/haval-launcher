# 目标

桌面（`com.janeluo.launcher`）在后台运行、前台是第三方应用时，提供「底部上滑呼出」的系统级手势入口：从屏幕最底部的隐形热区向上滑动，浮出与桌面底部 Dock 完全一致的玻璃岛控制栏（左应用岛 + 右空调岛）；在设定的空闲时长内没有任何操作就自动收回。用户在导航、音乐、视频等应用前台时不离开当前应用，即可回桌面、唤醒导航/音乐、进入全部应用/设置，以及调节空调；点浮出栏里的「空调」还能在浮层内展开完整空调面板。

已确认的用户决定（2026-11-28）：

- 呼出内容 = 完整 Dock（左应用岛：语音/主页/导航/音乐/应用/设置；右空调岛：主驾/副驾温度、风量、循环、风向、自动、空调），去掉仅桌内才有意义的页码指示器。
- 触发手势 = 屏幕最底部 24 设计像素的隐形热区，向上滑动 ≥48 设计像素且以竖向为主才触发；不显示常驻把手。
- 自动隐藏 = 设置页提供 5 / 10 / 15 秒三档，默认 10 秒。
- 「空调」按钮 = 在浮层内展开完整空调面板，不离开当前应用。

# 范围

- 承载：常驻 `LauncherService` 持有系统级 overlay（沿用悬浮球/语音浮层的窗口类型回退链 `TYPE_APPLICATION_OVERLAY` → `TYPE_PHONE` → `TYPE_SYSTEM_ALERT`）。底部热区、浮出 Dock、空调面板各自独立窗口，均不获取焦点（面板窗口除外，需接收 BACK）。
- 生效条件：总开关开启 + 屏幕点亮 + 本桌面不在前台（顶层不是本应用、也不是任一 HOME 桌面）。回桌面、熄屏、关闭开关时立即撤销热区与浮层。
- 手势：底部隐形热区只用于识别上滑；点击、短滑、横滑不触发，也不弹提示。触发阈值 48 设计像素（竖向位移大于横向位移）。
- 浮出 Dock：与桌内 Dock 同一组件、同一尺寸（窗口高 96、岛高 80、底距 12、左右 50、圆角 28、玻璃底与主题色）；从底部滑入（约 220ms），无遮罩、不改变下方应用内容。
- 自动隐藏：浮出后开始计时，Dock 内任意触控重置计时；手指按住期间不隐藏；到时收回（约 180ms）并重新布防底部热区。
- 应用岛动作：主页回桌面第一页、导航唤醒地图、音乐拉起媒体应用、应用/设置打开桌面对应页面、语音按既有「屏幕入口」开关唤起；除空调操作外，动作执行后浮层收起。
- 空调岛与完整面板：直接复用 `HvacQuickBar` 与 `HvacPanelView`，数据与写入通道、置灰/写入等待规则与桌内完全一致；面板在浮层内展开（不切回桌面），位置与桌内一致（底栏上方、右对齐 760×560、右侧 48、距底栏 16），点面板外或关闭按钮只收面板、Dock 保留。
- 设置：设置页「桌面」分类新增「上滑呼出」卡片（开关 + 自动隐藏时长分段），持久化在 `h6_launcher_settings`，即时生效；关闭开关时时长行置灰。
- 复用既有能力：前台判定事件 `EVENT_HOME_FOREGROUND`、`Theme`、`Ui.px()`、`DataHub.hvac`、`HvacQuickBar`、`HvacPanelView`、`LocalStats`。

## 目录结构

### 新建

- `app/src/main/java/com/janeluo/launcher/ui/dock/DockBarView.java` — 与桌内 Dock 同视觉的玻璃岛控制栏视图（左应用岛 + 右空调岛 + 可选尾随槽位），通过 `Host` 接口解耦 Activity；负责主题刷新与语音入口可见性，桌内与浮层共用同一实现。
- `app/src/main/java/com/janeluo/launcher/ui/dock/DockPullupWindow.java` — 系统级底部热区、浮出 Dock 与空调面板三个窗口的控制器：前台/亮屏判定、上滑手势识别、窗口原点校准、滑入滑出动画、空闲计时与触控重置、窗口类型回退链。
- `app/src/main/java/com/janeluo/launcher/ui/hvac/HvacPanelHost.java` — 完整空调面板的宿主回调接口（关闭、Toast、打开原车空调设置、Context），桌内与浮层各实现一份。

### 修改

- `app/src/main/java/com/janeluo/launcher/ui/Dock.java` — 改为继承/委托 `DockBarView`，页码指示器作为尾随槽位接入；桌内视觉与行为保持不变。
- `app/src/main/java/com/janeluo/launcher/ui/hvac/HvacPanelView.java` — 构造参数从 `HomeActivity` 改为 `HvacPanelHost`；面板布局、样式与车控行为不变。
- `app/src/main/java/com/janeluo/launcher/ui/hvac/HvacQuickBar.java` — 增加可注入的「打开完整面板」回调，浮出态可打开浮层面板；桌内回落到现有 `HomeActivity.showHvacPanel()`。
- `app/src/main/java/com/janeluo/launcher/service/LauncherService.java` — 创建/销毁 `DockPullupWindow`；补一次 `Ui.init(this)`，保证服务独立重启时设计像素换算可用。
- `app/src/main/java/com/janeluo/launcher/data/DataHub.java` — 新增 `dock_pullup_enabled`（默认 true）与 `dock_pullup_timeout_sec`（5/10/15，默认 10）读写。
- `app/src/main/java/com/janeluo/launcher/data/EventConstant.java` — 新增 `EVENT_DOCK_PULLUP_SETTINGS = 414`。
- `app/src/main/java/com/janeluo/launcher/ui/settings/SettingsCategories.java` — 「桌面」分类新增「上滑呼出」卡片（开关 + 三档时长分段，关闭时置灰）。
- `app/src/main/java/com/janeluo/launcher/ui/HomeActivity.java` — 实现 `HvacPanelHost` 适配；支持从浮层带 `extra` 启动到「全部应用 / 设置」页（`singleTask` + `onNewIntent`）。

### 删除

无

### 明确不建

- 不新建无障碍服务或独立手势服务 — 底部 overlay 热区即可，不引入额外权限与常驻负担。
- 不复制一套 Dock 视觉 — 抽取 `DockBarView` 共用，避免桌内与浮层外观漂移。
- 不新建车辆/空调数据通道 — 全部复用 `HvacState` / `HvacBridge` / `Aptiv` function 通道。
- 不新建存储 — 沿用 `h6_launcher_settings` SharedPreferences。
- 不改写灵控球（`com.gwm.dynamiclauncher`）的设置或资源。

# 非目标

- 不改变桌面内 Dock 的外观、布局、页码指示器与既有行为。
- 不实现系统级全局手势导航（上滑回桌面、多任务、返回手势）。
- 不改变悬浮球、语音浮层、控制中心、下拉通知栏、状态栏的既有行为。
- 不提供「常驻不隐藏」档位（用户选择 5/10/15 三档，默认 10 秒）。
- 不在浮出 Dock 上提供页码指示器、编辑桌面、长按菜单等仅桌内语义的功能。
- 不做横竖屏适配与多分辨率重构（沿用 1920×720 基准 + `Ui.px()` 缩放）。

# 验收示例

- A1：桌面在前台、熄屏、或总开关关闭时，底部上滑不呼出任何浮层；桌面进入后台（第三方应用前台）后，从屏幕最底部 24 设计像素区域向上滑动 ≥48 设计像素，浮出完整 Dock（左应用岛 + 右空调岛、无页码指示器）；返回桌面后浮层立即消失。
- A2：在底部热区内点击、向上滑动不足 48 设计像素、或横向位移大于竖向位移时不呼出；从热区以上区域起手也不呼出；浮出 Dock 只占屏幕底部 96 设计像素高度，不显示遮罩、不改变下方应用内容。
- A3：浮出后默认 10 秒无操作自动收回；期间任意触控都重新计时；按住按钮不放期间不隐藏；收回后底部热区立即恢复，可再次上滑呼出；把时长改成 5 秒或 15 秒后按新值生效，重启桌面后保持。
- A4：浮出 Dock 的应用岛可回桌面第一页、唤醒高德导航、拉起当前/上次媒体应用、进入全部应用页、进入设置页，动作执行后浮层收起；语音入口按设置页「屏幕入口」开关显示或隐藏，点击可唤起语音助手。
- A5：浮出 Dock 的空调岛可调主驾/副驾温度（0.5 步进）、风量、内外循环、风向、AUTO 与空调总开关，写入后数值/状态实时回显；空调关闭时温度/风量按桌内规则变淡且点按先上电；服务不可用时整组置灰；调节过程中浮层不隐藏。
- A6：点浮出 Dock 的「空调」按钮，在浮层内展开完整空调面板（不切回桌面、不离开当前应用），可操作 A/C、自动、双区同步、温度、风量、风向、循环/除霜、座椅加热通风；面板为底栏上方右对齐 760×560、右侧 48、距底栏 16，与桌内一致；点面板外区域或关闭按钮只收起面板，Dock 保留并继续计时。
- A7：设置页「桌面」分类新增「上滑呼出」卡片：总开关默认开启，自动隐藏时长三档为 5/10/15 秒、默认 10 秒；关闭总开关后底部上滑无响应、时长行置灰不可点；重新开启后恢复；重启桌面后两项设置保持。
- A8：浮出 Dock 与桌内 Dock 视觉一致：岛高 80、距底 12、左右 50、圆角 28、玻璃底与图标/文字颜色随深浅主题切换；1280×480 屏等比缩放后不裁切、不超出屏幕；深色与浅色主题下文字对比度不小于 4.5:1。

# Decisions

- D1：呼出内容为完整 Dock（左应用岛 + 右空调岛），不含页码指示器（用户选择）。
- D2：触发区为底部 24 设计像素隐形热区，上滑 ≥48 设计像素且竖向为主才触发，不显示常驻把手（用户选择）。
- D3：自动隐藏时长 5/10/15 秒三档，默认 10 秒，在设置页配置（用户选择）。
- D4：「空调」按钮在浮层内展开完整面板，不切回桌面（用户选择）。
- D5：浮出 Dock 的应用岛动作执行后浮层收起；空调岛的调节操作保持浮层可见，由空闲计时收回。
- D6：复用桌内 Dock 组件与空调面板，不复制视觉与车控逻辑。
- D7：默认开启「上滑呼出」，与悬浮球默认开启保持一致；关闭只通过设置页。

# Verification expectations

- 模拟器（`h6_28`，1920×720，API 28，演示数据）：安装去 `sharedUserId` 的 debug 源集，`appops set com.janeluo.launcher SYSTEM_ALERT_WINDOW allow`；用 `adb shell input swipe` 从底部上滑验证呼出、阈值、自动隐藏与重复呼出；打开第三方应用（系统设置）作为前台；验证应用岛跳转、空调快捷调节、浮层内完整面板与设置持久化；截图核对与桌内 Dock 的视觉一致性。
- 实车（WiFi ADB）：验证真实前台判定（system uid `getRunningTasks`）、真实空调写入与回显、系统侧栏/状态栏不遮挡、深浅主题可读性，以及 1280×480 屏缩放。

# Open questions

（无）
