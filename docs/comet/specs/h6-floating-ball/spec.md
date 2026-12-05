# H6 桌面悬浮球（h6-floating-ball）完整目标规格

capability: `h6-floating-ball` — 为已归档能力 `h6-launcher-apk` 增加一个系统级悬浮球：桌面进入后台时显示，回到桌面隐藏；外观与显示内容对齐原车灵控球（`com.gwm.dynamiclauncher` v9）悬浮球，包括四选一显示样式与媒体/导航胶囊。本能力只新增悬浮球及其设置，不改变桌面卡片、状态栏、语音浮层与控制中心的既有行为。

设计基准 **1920×720** 横屏，全部尺寸经 `Ui.px()` 换算；1280×480 车载屏等比缩放后不得裁切。主题沿用 `Theme`（深/浅 + 大灯自动）。

## 1. 承载与生命周期

Scenario: 悬浮球由常驻 `LauncherService` 在 `onCreate` 创建 `FloatingBallWindow` 并 `attach()`，`onDestroy` 时 `detach()`；窗口使用 `WindowManager`，类型按 `TYPE_APPLICATION_OVERLAY` → `TYPE_PHONE` → `TYPE_SYSTEM_ALERT` 回退，前两者失败才尝试下一个；`SYSTEM_ALERT_WINDOW` 未获授权时悬浮球静默不显示，不弹窗、不影响桌面其他功能。验收：A1

Scenario: 窗口尺寸由状态与设置决定：圆球态宽高 = 球径 + 2×8 设计像素 halo，胶囊态宽 = 胶囊可见宽度 + 2×8 halo、高 = 球径 + 2×8 halo；默认球径 128、媒体胶囊宽 720，即圆球态 144×144、媒体胶囊态 736×144。可见球体直径与胶囊高度 = 球径（可设 96–176，默认 128），媒体胶囊可见宽度可设 560–960（默认 720），导航胶囊宽度固定 720；flags 含 `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS`，不获取焦点、不拦截窗口外触摸；窗口内只处理球体与胶囊区域的触摸。验收：A1、A8

## 2. 显示与隐藏规则

Scenario: 悬浮球只在同时满足以下条件时可见：总开关开启、屏幕点亮、顶层应用不是本应用（`com.janeluo.launcher`）、顶层应用不是任一声明了 `android.intent.category.HOME` 的桌面 Activity；判定以 `ActivityManager.getRunningTasks(1)` 的顶层 Activity 为准（按组件匹配 HOME，而非整包：系统 Settings 包内的 FallbackHome/CryptKeeper 是开机/加密回退 Activity，普通设置页不算桌面），每 500ms 轮询一次，仅在总开关开启且屏幕点亮时轮询。验收：A1

Scenario: 本桌面 `HomeActivity` 的 `onResume` / `onPause` 通过事件中心通知悬浮球：`onResume` 立即隐藏，`onPause` 立即重新判定；不等待下一次轮询。从第三方应用返回桌面时悬浮球消失延迟不得超过 200ms。验收：A1

Scenario: 收到 `ACTION_SCREEN_OFF` 立即隐藏并停止轮询；收到 `ACTION_SCREEN_ON` 恢复轮询并按当前顶层应用判定。验收：A1

Scenario: 总开关关闭时窗口不添加、轮询停止；重新开启后立即按当前条件判定，不需要重启服务。验收：A3

## 3. 球体外观与尺寸

Scenario: 球体为圆形，直径默认 128 设计像素（`Ui.px(128)`），可经设置项调整到 96–176 设计像素（步进 8），任何屏幕上不小于 48dp 触控目标；底色为深色半透明玻璃（深色主题约 `#CC0E1622`）或浅色玻璃（浅色主题约 `#E6F7F9FC`），带 1px 发丝描边与柔和外投影，球心内容水平垂直居中。验收：A2、A8

Scenario: 球体内容为「大数值 + 小单位」两段：数值用 `Design.number` 46 设计像素、主文字色；单位用 `Design.label` 20 设计像素、次要文字色；深色主题文字对比度不小于 4.5:1，浅色主题同样。验收：A2

## 4. 四种显示样式

Scenario: 显示样式由设置项决定，默认车速；四选一取值与内容如下，数据无效时不显示 0，显示「—」：
- 车速：整数 km/h，如 `30` + `km/h`，取自 `DataHub.vehicle.vehicle_speed`（`speedValid=false` 时「—」）。数值按灵控球 v9 算法换算：VHAL `0x11600207` 原始 float → `raw<1 ? 0 : round(raw*1.03+1.3)`；`car.basic.vehicle_speed`（0.1km/h 定点）仅在 VHAL 样本超过 10s 不可用时兜底；
- 车外温度：整数摄氏度带正负号，如 `26` + `℃`，取自 `DataHub.vehicle.outside_temp`（`outsideTempValid=false` 时「—」）；
- 指南针：大字为方位角整数度数（如 `32°`），小字为八方位汉字（北/东北/东/东南/南/西南/西/西北），取自 `DataHub.offroad.bearing`（`bearingValid=false` 时「—」）；
- 海拔气压：大字为气压整数（如 `1013`）+ 小字 `hPa`，下方副行小字显示 `海拔 123 m`；气压取自 `offroad.baroHpa`、海拔取自 `offroad.altitude`，单项无效时该行「—」，两项都无效时整体「—」。
验收：A2

Scenario: 球体数据在悬浮球可见期间随事件中心（`VEHICLE_CAR_SPEED`/`VEHICLE_CAR_STATE`/`EVENT_OFFROAD_STATE`/`MEDIA_STATE`/`NAVI_STATE`）刷新，UI 刷新按 250ms 节流合并；悬浮球不可见期间不刷新 UI，只保留数据。验收：A2

Scenario: 球径变化时按新球径重建窗口与球视图，球体纵向比例与左右吸附边缘保持不变，窗口仍完整落在屏幕可用区域内；球内字号、单位与行距按 `球径/128` 等比缩放（系数限制在 0.85–1.4），默认 128 时与既有视觉一致。验收：A8

## 5. 点击、拖动与位置

Scenario: 单击球体（按下到抬起位移 < 8dp 且时长 < 400ms）回到本桌面：优先用 `ActivityManager` 将本应用任务 `moveTaskToFront`，失败时回落到 `ACTION_MAIN`/`CATEGORY_HOME` 的 `startActivity`；成功后悬浮球随 `HomeActivity.onResume` 隐藏。验收：A4

Scenario: 长按拖动球体跟手移动，位移超过阈值后不触发点击；松手后吸附到较近的左/右屏幕可用区域边缘，球的外沿与该边缘齐平（允许 8 设计像素内缩；车机左侧存在 systemui 侧栏时贴侧栏右沿，不遮挡系统栏）；纵向位置夹在 `Ui.px(STATUS_SAFE) + 球半径` 与 `屏高 - 球半径 - 8` 之间，不覆盖系统状态栏、不被屏幕底边裁切。验收：A5

Scenario: 吸附位置持久化为「边缘（左/右）+ 纵向比例 0..1」，默认右边缘、比例 0.5；重启服务后按屏幕尺寸还原，屏幕分辨率变化时保持比例。验收：A5

## 6. 媒体/导航胶囊

Scenario: 悬浮球在「圆球」与「胶囊」两态间切换。胶囊态可见高度 = 球径（与球同高），媒体胶囊可见宽度默认 720 设计像素、可设 560–960，导航胶囊宽度固定 720；窗口在球体四周预留 8 设计像素透明 halo（球体外投影不被窗口表面裁切），球位于吸附边缘一侧、胶囊向屏幕内侧展开，球心位置与圆球态完全一致；切换使用 160ms 淡入/淡出，窗口尺寸在切换时一次性变更，不逐帧改变窗口布局。验收：A6、A8

Scenario: 媒体胶囊宽度随设置项变化：胶囊窗口与可见宽度按新值重建，内容区弹性伸缩（文本区吃掉剩余宽度，跑马灯继续生效），按钮与图标尺寸随球径等比缩放；导航胶囊宽度保持 720，导航/媒体切换时按各自宽度重排窗口。媒体宽度设置不影响圆球态尺寸。验收：A8

Scenario: 媒体胶囊在 `media.hasData && media.playing && !navi.navigating` 时展示，内容自屏边向内依次为：播放/暂停按钮（56 设计像素）、下一首按钮（56 设计像素）、曲名（单行，超长跑马灯，26 设计像素加粗）与歌手（单行省略，20 设计像素次要色）；点击播放/暂停调用 `MediaBridge.toggle()`，点击下一首调用 `MediaBridge.next()`。验收：A6

Scenario: 媒体胶囊在媒体暂停、停止或 `hasData=false` 后保持 5 秒再收起为圆球；5 秒内恢复播放则保持展开；媒体数据消失立即收起。验收：A6

Scenario: 导航胶囊在 `navi.navigating` 时展示并优先于媒体胶囊，内容自屏边向内依次为：转向图标（`navi.turnBitmap`，为空时按 `turnType` 画直行/左转/右转/掉头箭头）、距下一转向距离（`navi.residueDistance`，40 设计像素加粗）、路名（`navi.nextRouteName`，22 设计像素）、剩余里程与预计到达（`navi.remainDistance` / `navi.arriveTime`，20 设计像素次要色）；点击胶囊调用 `NaviBridge.wakeMap()` 打开高德车机版。验收：A7

Scenario: 导航结束（`navi.navigating=false`）立即收起导航胶囊；若此时媒体正在播放则转为媒体胶囊，否则回到圆球。球体本身在两种胶囊下仍可单击回桌面、可拖动。验收：A7

## 7. 设置与持久化

Scenario: 设置页「桌面」分类新增「悬浮球」卡片：开关行标题「悬浮球」、副标题「离开桌面时显示悬浮球」，默认开启；分段行「悬浮球显示样式」，四段依次为「指南针 / 海拔气压 / 车速 / 车外温度」，默认「车速」；滑块行「悬浮球大小」（96–176，默认 128，步进 8）与「媒体胶囊宽度」（560–960，默认 720，步进 8），行尾实时显示当前值（如 `128 px`）；总开关关闭时分段行与两个滑块行置灰不可点。验收：A3、A8

Scenario: 开关、样式、球径、媒体胶囊宽度、边缘与纵向比例持久化在 `h6_launcher_settings`：`float_ball_enabled`(boolean，默认 true)、`float_ball_style`(int，0 指南针/1 海拔气压/2 车速/3 车外温度，默认 2)、`float_ball_size`(int 设计像素 96–176，默认 128)、`float_ball_media_width`(int 设计像素 560–960，默认 720)、`float_ball_edge`(int，0 左/1 右，默认 1)、`float_ball_y`(float 0..1，默认 0.5)；设置变更通过事件中心广播，悬浮球即时应用，不需要重启服务或桌面。验收：A3、A8

## 8. 非目标

- 不实现灵控球的「大卡」卡片列表、编辑态、皮肤、版本更新、壁纸更新、车机连接与签到。
- 不实现长按球的「本次隐藏 / 永久隐藏」提示弹窗；关闭只通过设置页总开关。
- 不支持球上滑动切换显示样式。
- 不实现仪表屏/副屏显示，不做在线配置下发。
- 不改写灵控球 App 自身设置，也不复用其 SharedPreferences。
- 不改变桌面卡片、状态栏、控制中心、语音浮层的既有行为。
