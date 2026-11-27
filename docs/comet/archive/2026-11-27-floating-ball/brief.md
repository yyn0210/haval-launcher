# 目标

桌面（`com.janeluo.launcher`）增加一个系统级悬浮球：当本桌面不在前台（用户进入第三方应用或其他界面）时显示，回到桌面立即隐藏。悬浮球的外观与显示内容对齐原车灵控球（`com.gwm.dynamiclauncher`）的悬浮球：圆形球体、四选一显示样式（指南针 / 海拔气压 / 车速 / 车外温度）、媒体与导航展开胶囊；点击球回到桌面，可拖动并吸附屏幕边缘。显示样式与开关在桌面设置页配置并持久化。

已核实的灵控球事实（反编译 `_work/lkq_v9.apk`，v9）：

- 球体直径 `ball_circle_diameter` = 120dp（1920×608 为 112dp），圆形表盘样式，内容为「大数值 + 单位」。
- 设置项「悬浮球显示样式」（`ball_display_title`）提供四项：指南针、海拔气压、车速、车外温度（`ball_display_*`）。
- 空闲态（IdleState）点击球调用 `BallStateMachine.startDynamicLauncherActivity()`，即把原桌面任务带回前台，不展开面板。
- 球支持拖动与边缘吸附（`getWeltAdsorptionState`）。
- 媒体/导航胶囊（CommonState）：球 + 横向内容条，媒体条含播放/暂停、下一首、曲名与歌手（`view_notification_media_left`）；导航条含转向图标、距下一转向距离、路名、剩余里程与预计到达（`view_info_navi_left`），条高等于球径（`ball_circle_diameter`）。

# 范围

- 承载：悬浮球窗口由常驻 `LauncherService` 持有，使用系统级 overlay（沿用语音浮层的窗口类型回退链 `TYPE_APPLICATION_OVERLAY` → `TYPE_PHONE` → `TYPE_SYSTEM_ALERT`），第三方应用前台也能显示。
- 显示/隐藏：总开关开启且屏幕点亮时，仅当顶层应用既不是本应用、也不是任一 HOME 桌面时显示；本桌面回到前台立即隐藏；屏幕熄灭立即隐藏、点亮后按同一规则恢复。
- 球体：圆形、深/浅主题自适应；四种显示样式，默认车速；内容为「大数值 + 小单位」，数据无效时显示「—」而非 0。
- 数据：车速与车外温度取自 `VehicleBridge`；方位角（指南针）取自 `OffroadBridge` 的高德方位广播；海拔取自 `OffroadBridge` 的 GPS 海拔，气压取自 Aptiv 气压 function。
- 交互：点击球回到本桌面；拖动移动，松手后吸附到较近的左/右屏幕边缘，位置持久化。
- 胶囊：媒体播放中展开媒体胶囊（播放/暂停、下一首、曲名、歌手）；导航中展开导航胶囊（转向图标、下一段距离、路名、剩余里程、预计到达），导航优先于媒体；媒体暂停/无数据 5s 后收起。
- 设置：桌面设置页「桌面」分类提供悬浮球总开关、显示样式四选一、悬浮球大小滑块（96–176 设计像素，默认 128）与媒体胶囊宽度滑块（560–960 设计像素，默认 720），持久化在 `h6_launcher_settings`；修改后即时生效，导航胶囊宽度保持 720。

## 目录结构

### 新建

- app/src/main/java/com/janeluo/launcher/ui/ball/FloatingBallWindow.java — 系统级悬浮窗的挂载/卸载、显示条件判定（前台包名/亮屏轮询）、拖动与边缘吸附、位置持久化、胶囊展开/收起动画。
- app/src/main/java/com/janeluo/launcher/ui/ball/BallView.java — 圆形球体自绘（玻璃底、描边、投影、大数值 + 小单位）与四种显示样式的数据绑定。
- app/src/main/java/com/janeluo/launcher/ui/ball/BallCapsuleView.java — 媒体/导航横向胶囊的布局、数据绑定与按钮点击（播放暂停/下一首/打开高德）。
- app/src/main/java/com/janeluo/launcher/ui/ball/BallStyle.java — 显示样式枚举（指南针/海拔气压/车速/车外温度）与取数、单位与无效值格式化。
- app/src/main/java/com/janeluo/launcher/ui/settings/SettingsSlider.java — 设置页滑块控件（轨道/填充/拖点，支持最小值、最大值与步进），用于悬浮球大小与媒体胶囊宽度。

### 修改

- app/src/main/java/com/janeluo/launcher/service/LauncherService.java — 创建并持有悬浮球窗口，随服务生命周期 attach/detach。
- app/src/main/java/com/janeluo/launcher/data/DataHub.java — 新增悬浮球开关、显示样式、球径、媒体胶囊宽度、吸附边缘与纵向位置的读写（`h6_launcher_settings`）。
- app/src/main/java/com/janeluo/launcher/data/EventConstant.java — 新增悬浮球设置变更事件常量（设置页即时刷新）。
- app/src/main/java/com/janeluo/launcher/ui/HomeActivity.java — 在 `onResume`/`onPause` 推送本桌面前后台事件，触发悬浮球即时隐藏/重新判定。
- app/src/main/java/com/janeluo/launcher/ui/settings/SettingsCategories.java — 设置页「桌面」分类新增「悬浮球」卡片：开关行 + 四段显示样式行 + 悬浮球大小/媒体胶囊宽度两个滑块行。
- app/src/main/java/com/janeluo/launcher/ui/settings/SettingsRows.java — 增加带标题、说明与当前值的滑块行构建方法，行置灰与值回写复用现有 Row 句柄。

### 删除

无

### 明确不建

- 不新建独立进程/独立 APK — 悬浮球复用常驻 `LauncherService`，与语音浮层同进程即可满足系统级显示。
- 不新建车辆/媒体/导航数据通道 — 车速、车外温度、方位、海拔、气压、媒体与导航状态均由既有 Bridge 提供。
- 不复刻灵控球皮肤与 Lottie 资源 — 视觉按项目现有自绘 `SurfaceDrawable`/`Theme` 体系实现，不引第三方动画库。
- 不新建设置存储 — 沿用 `h6_launcher_settings` SharedPreferences 与 `DataHub` 读写模式。

# 非目标

- 不实现灵控球的「大卡」卡片列表、编辑态、皮肤、版本更新、壁纸更新、车机连接与签到等内容。
- 不实现长按球的「本次隐藏 / 永久隐藏」提示弹窗；关闭悬浮球只通过设置页总开关。
- 不支持在球上左右滑动切换显示样式。
- 不改动语音浮层、状态栏、控制中心与桌面卡片的既有行为。
- 不实现仪表屏/副屏显示，不做在线配置下发。
- 不改写灵控球 App 自身设置，也不复用其 SharedPreferences。

# 验收示例

- A1：总开关开启时，桌面在前台不显示悬浮球；进入任意第三方应用后悬浮球在屏幕边缘出现；返回桌面后悬浮球立即消失；屏幕熄灭时悬浮球消失，点亮后按当前顶层应用重新判定。
- A2：悬浮球为圆形球体，默认显示车速（大数值 + `km/h`）；在设置页切换为指南针 / 海拔气压 / 车外温度后，球体分别显示方位与度数、气压与海拔、温度与 `℃`；对应数据无效时显示「—」。
- A3：设置页「桌面」分类提供「悬浮球」总开关与四段显示样式；关闭开关后任何场景都不显示悬浮球且样式行置灰；重新开启后恢复；重启桌面后开关、样式与吸附位置保持。
- A4：点击悬浮球后回到本桌面（本应用任务置于前台），悬浮球随桌面回前台隐藏。
- A5：悬浮球可拖动，松手后吸附到较近的左/右屏幕边缘；纵向位置保持且不被屏幕边缘或状态栏裁切；重启后位置保持。
- A6：媒体播放中悬浮球展开媒体胶囊，显示播放/暂停按钮、下一首按钮、曲名与歌手；点击播放/暂停切换播放状态，点击下一首切歌；暂停或无媒体数据 5 秒后收起为圆球，恢复播放立即重新展开。
- A7：导航进行中悬浮球展开导航胶囊，显示转向图标、下一段距离、路名、剩余里程与预计到达；点击胶囊打开高德车机版；导航结束立即收起；导航与媒体同时活跃时显示导航胶囊。
- A8：设置页「悬浮球」卡片提供「悬浮球大小」与「媒体胶囊宽度」两个滑块；拖动后圆球直径与媒体胶囊可见宽度随之变化（导航胶囊宽度不变），球心位置保持、不裁切；数值重启桌面后保持；关闭总开关时两个滑块置灰不可点。

# Verification expectations

- 模拟器（`h6_28`，1920×720，API 28）：使用去掉 `sharedUserId` 的 debug 源集验证显示/隐藏、样式切换与「—」无效值、设置持久化、拖动吸附、媒体胶囊（演示数据）与导航胶囊（演示数据）；悬浮球窗口需要 `appops set com.janeluo.launcher SYSTEM_ALERT_WINDOW allow`。
- 实车（WiFi ADB）：验证车速/车外温度/方位/海拔/气压真实数值、媒体与导航胶囊在真实播放/导航下的展开收起、深/浅主题可读性，以及与灵控球悬浮球的目视一致性。

# Decisions

- D1：本体范围 = 圆球 + 四种显示样式 + 媒体/导航胶囊；不含灵控球的大卡列表、编辑态、皮肤等（用户选择）。
- D2：显示样式只在设置页四选一，球上不提供滑动切换（用户选择）。
- D3：关闭悬浮球只通过设置页总开关，不做长按球隐藏提示（用户选择）。
- D4：点击球回桌面，对齐灵控球 IdleState 的 `startDynamicLauncherActivity()` 行为。
- D5：默认开启、默认车速样式、默认右侧边缘垂直居中。
- D6：胶囊规则：导航优先于媒体；媒体仅播放中展示，暂停/无数据 5s 后收起；点击导航胶囊调用既有 `NaviBridge.wakeMap()`。
- D7：尺寸设置采用滑块：球径 96–176 设计像素（默认 128，步进 8），媒体胶囊宽度 560–960（默认 720，步进 8）；导航胶囊宽度保持 720。球内与胶囊内容随球径/128 等比缩放（0.85–1.4 倍），默认值下视觉不变（用户要求）。
