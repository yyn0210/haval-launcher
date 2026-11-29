# 简洛桌面（haval-launcher / H6Launcher）

> 哈弗三代 H6 车机（安波福 / Aptiv GWM V3 平台）第三方 Android 桌面（Launcher）。
> 包名 `com.janeluo.launcher`，最低 Android 9（API 28），**必须使用车机平台签名（platform 签名）** 并以 `android.uid.system` 运行，否则车机数据与车控能力不可用。

本 README 面向三类读者：**想把它编译出来的人**、**想把它刷进车机的人**、**想在它基础上二次开发的人**。下文所有版本号、命令、包名、权限均与仓库真实配置核对（见 `app/build.gradle`、`build.gradle`、`settings.gradle`、`gradle/wrapper/gradle-wrapper.properties`、`app/src/main/AndroidManifest.xml`）；**未在代码中确认的能力不会写成已支持**，受限项见「已实现 / 未实现与受限」。

---

## 1. 项目简介

- **项目名**：`H6Launcher`（Gradle 根工程 `rootProject.name`），应用显示名 **简洛桌面**（`app/src/main/res/values/strings.xml` 的 `app_name`）。
- **定位**：替代 / 并列于原车桌面「灵控球」（`com.gwm.dynamiclauncher`）的个人化车机桌面。以「卡片（小组件）+ 壁纸」为可定制核心，提供媒体、导航、车况、空调、越野、天气等一瞥式（glanceable）信息；注册 `category.HOME`，可与原车桌面互切（`com.gwm.app.gwmscenelauncher.CHANGE_HOME_COMPONENT`）。详见 `docs/design/feature-design.md`、`docs/design/page-design.md`、`docs/design/api-inventory.md`（设计规格及原包逆向 API 清单）。
- **设计语言**：「深空座舱」（`docs/design/ui-redesign-2026-11-06.md`），纯 `android.*` View 体系，**零第三方运行时依赖**，不使用 AndroidX / Jetpack / Kotlin / Compose。
- **屏幕基线**：车机中控 **1920×720 横长屏**（`android:screenOrientation="landscape"`，设计分辨率 1920×720，`GridGeometry`）；Android 9（API 28），只使用 API 28 可用 API。桌面网格 **12 列 × 3 行**，cell 137×170、格距 16、左右边距 48，顶部 48px 状态轨 + 10px 安全区，底部 96px Dock（`app/src/main/java/com/janeluo/launcher/ui/GridGeometry.java`）。

### 支持车型

本项目面向**安波福（Aptiv）车机**，车型支持说明如下：

- 项目定位声明：支持**哈弗三代 H6（Gen-3 H6）**、**一代大狗（Dagou）**、**一代坦克 300（Tank 300）** 的安波福（Aptiv）车机。
- **代码中不硬编码车型**：应用运行在共享的 **Aptiv GWM V3** 车机平台（`docs/design/sources/environment-facts.md`：APTIV GWM V3、`ro.product.brand=APTIV`、`android.hardware.automotive.vehicle@2.0-service.aptiv`、车型代码 H6 = B06 系 `B06/B06H/B06HEV/B06R`，取数走 `GwmAdapterClient` / `android.car.*`）。车型/配置差异通过运行时**能力探测**处理（`AptivFunctionClient` 读 `state=64 NORMAL`、否则视为不可用；`VehicleSupportInterface.isSupportXXX` 语义；读不到的项显示「—」/置灰/隐藏，**不伪造数据**）。
- **车型相关差异**（代码已确认，详见 `OffroadBridge`、`AptivFunctionClient`、`docs/design/api-inventory.md` VEH-21）：
  - 越野卡的**轴扭矩（Aptiv function 193/194）仅 4WD 车型（如大狗 / 坦克）可用**；本车 `state=16` 时自动隐藏，并回落发动机净扭矩 `EMS_NET_ENGINE_TRQ` → 估算扭矩 `BCM_ESTIMATED_TORQUE`。
  - **胎压 TPMS**、**驾驶模式**、**方向盘力度 EPS**、**座椅记忆**、**车辆设置服务**等随车型/配置不同，读不到或 `NOT_EXIST` 时置灰/不显示。
  - 差速锁相关 function（187–198）实车 `NOT_EXIST`，**已移除**。
- **语音唤醒词**与原车语音共用系统配置（`Settings.System` `def_vr_*`，`WakeWordSettings`），内置预设 **「你好，哈弗」/「大狗大狗」/「坦克坦克」/「腾讯唤醒词」** + 自定义词——同样反映 H6 / 大狗 / 坦克车型族。
- **模拟器 / 非安波福车机**：可编译、可安装，但 `aptiv.core`、`android.car`、adapter 服务、Aptiv/iFlytek/高德等系统服务缺席时，`LinkageError` 兜底降级、车况/车控为空态，**不崩溃**（见 `AptivFunctionClient`、`GwmAdapterClient`）。车机桌面核心能力**只在真车上完整生效**。

---

## 2. 功能特性

以下功能均有对应源码（目录见第 5 节）；逐项边界见第 6 节。

### 桌面框架
- **多页网格主页**：12×3 网格，多页左右滑动（页间视差）、页码指示、空页自动清理、分辨率/密度取整（`HomeActivity` + `Workspace` + `CellLayout` + `PageIndicator` + `GridGeometry`）。
- **底部 Dock（双岛）**：左岛 = 主页 / 导航 / 音乐 / 应用 / 设置 + 页码；右岛 = 车辆控制（空调快捷）；高 96px（`Dock` / `DockBarView`）。
- **底部上滑呼出浮层 Dock**：任意界面底部上滑唤出，内含空调面板，可配置开关/时长（`DockPullupWindow`，事件 `EVENT_DOCK_PULLUP_SETTINGS`）。
- **系统级悬浮球**：桌面进后台时显示、回桌面隐藏；可开关、样式、大小、位置（`FloatingBallWindow` / `BallView` / `BallCapsuleView`，事件 `EVENT_FLOAT_BALL_SETTINGS`；`SYSTEM_ALERT_WINDOW`，被拒时回退窗口类型）。
- **系统级语音浮层**：跨应用显示（`VoiceOverlayWindow`），由常驻 `LauncherService` 承载。

### 小组件系统
- **12 类小组件**（`WidgetSpec` + `WidgetFactory`）：
  1. **媒体** `MediaWidget`
  2. **导航** `NaviWidget`
  3. **天气** `WeatherWidget`
  4. **时钟** `ClockWidget`
  5. **车辆信息** `VehicleInfoWidget`
  6. **胎压** `TireWidget`
  7. **蓝牙** `BtWidget`
  8. **最近应用** `RecentAppsWidget`
  9. **快捷开关** `QuickTilesWidget`
  10. **越野** `OffroadWidget`
  11. **状态轨** `StatusRailWidget`
  12. **能耗** `EnergyWidget`
- **尺寸档位 6 档**（`WidgetSpec`）：小 `SMALL`、中 `MEDIUM`、大 `LARGE`、大纵扩 `LARGE_TALL`、宽 `WIDE`、紧凑 `COMPACT`；每类有受限支持档，超空间保持原档。（`CUSTOM` 档不开放。）
- **编辑模式**（`EditModeController` + `DragController` + `CardEditChrome` + `EditOverlay` + `GalleryView`）：长按进入；拖拽移动（跨页、边缘翻页）、角部缩放档位、删除热区、**撤销**、**添加小组件画廊**（置灰不支持项）、更换壁纸、重置布局、完成退出；编辑中车速超阈值**自动退出**。
- **默认布局**（仅首次安装/重置，`HomeActivity.defaultLayout()`）：导航 4×3 + 媒体 4×2 + 越野 4×2 + 天气 2×1 + 胎压 2×1 + 蓝牙 2×1。
- **持久化**：SQLite `h6_launcher.db`，`favorites` 表（screen/cellX/cellY/spanX/spanY/itemType/widgetType/sizeMode/title/intent/icon/del…），原包同构语义（`LauncherDb`）。
- **驾驶锁**：车速 > **5 km/h**（`DataHub.drivingLocked()`，`car.basic.vehicle_speed` 换算 km/h，`SpeedUnit`）禁止进入/停留编辑、重置布局、应用壁纸、关键设置；**空调为行车核心功能不受限**；无车速数据时不锁定。
- **演示模式**（默认关）：**仅当车机服务不可用 ∧ 用户在设置中打开**时填充模拟数据，带「演示」标识；任一真实服务恢复即切回真实数据（`DataHub`）。

### 空调（HVAC）
- **完整空调面板**（`HvacPanelView` / `HvacPanelHost` + Dock 空调快捷条 `HvacQuickBar`，`HvacBridge`）：
  - 空调总开关 / **A/C** / **AUTO**（功能 3，开启时风量风向由 ECU 接管）；
  - 主驾/副驾温度 **±0.5℃**，`HvacState.TEMP_MIN=17` ~ `TEMP_MAX=32`（`car.hvac.driver_temperature_stepless` / `car.hvac.passenger_temperature`）；
  - 风量 **1–7**（`car.hvac.fan_speed`）；
  - 六档风向 `car.hvac.air_distribution_mode`（吹面/面+脚/吹脚/脚+霜/除霜/自动，Aptiv 功能 19）；
  - **前除霜 / 后除霜**（互斥提示，`car.hvac.front_defrost` / `car.hvac.rear_defrost`）；
  - 座椅加热 / 通风主副驾**三档**（Aptiv `car.comfort_setting.*_seat_heat_level` / `*_seat_ventilation_level`，AptivCarSettingFunction 64–67）；
  - **内外循环 + AQS**（`car.hvac.cycle_mode` / `car.hvac.aqs_enable`；功能 4 瞬时翻转 + VR 兜底）；
  - **双区同步**（`car.hvac.dual_sync`，功能 5/6）；跳转系统空调设置（`com.gwm.app.hvac` + `CLOSE_CUSTOM_VIEW`）。
- **写入闭环**：所有写入「读取 → setData/setHvacFunctionValue → **回读确认**」；pending ≥300ms、确认超时 1500ms、轮询 200ms；失败回弹 + Toast，**不用写入值伪造状态**。数据源 `AptivCarHvacFunction` 功能通道优先（按钮 `press+release`，温度/风量 VR 通道），**GwmAdapter `car.hvac.*` 兜底**（`AptivHvacClient` + `AptivHvacFunctionChannel` + `AptivSeatFunctionChannel`）；2s 轮询回读（原车不主动上报）。V3 事件 10053–10066 转发（`EventConstant.V3_*`）。
- **屏蔽原车空调面板**（`HvacWidgetBridge` + `hvacguard`）：写 `Settings.System.home_widget_hvac_create=2`（周期重写）；主应用 `sharedUserId=android.uid.system` + `WRITE_SECURE_SETTINGS` 直写；**hvacguard 独立小 APK 兜底**（targetSdk=22 + platform 签名 `WRITE_SECURE_SETTINGS`，provider `com.janeluo.launcher.hvacguard`，`assert(2)`/`get`；**不支持 release(1)** 防第三方恢复原车面板；仅同平台签名包可调用）。从灵控球切回时写 1。见 `docs/design/hvac-panel-block-2026-11-15.md`。

### 控制中心
- **下拉控制中心**（`ControlCenterView` + `CcTile`/`CcSlider`/`CcSegments`，`SystemPanel` 透传、`INJECT_EVENTS`）：快捷开关、快捷入口、**亮度**（读不到系统亮度时降级「仅本桌面生效」，`WRITE_SETTINGS`）、**音量**（优先 `CarAudioManager` 音量组 VG_MEDIA `CAR_CONTROL_AUDIO_VOLUME`，回退 `STREAM_MUSIC`，`MODIFY_AUDIO_SETTINGS`，`CarVolumeClient`）、静音、**蓝牙**、**Wi-Fi**、主题（自动/浅/深）、壁纸、编辑桌面、设置、应用、续航、档位、**驾驶模式**（标准/运动/经济）、**方向盘力度 EPS**（轻便/舒适/运动）、**座椅记忆**（主驾位置保存/切换，超时只提示「指令已下发」）、天气；不支持项置灰「暂不可用」。
- **车辆设置**（`VehicleSettingBridge`）：驾驶模式 function 57、方向盘力度 function 58、座椅记忆 function 155（`setSettingFunctionValue`），「下发 → 2s 轮询回读 → 成功/超时」闭环；失败仅 Toast。

### 壁纸
- **自绘壁纸层**（`WallpaperLayer`，z0，不依赖系统 `WallpaperManager`）。
- **来源**：内置 8 张（`app/src/main/assets/wallpapers`，亮/暗成对 `WallpaperPairs`）、车机本地图片、**U 盘**（`MEDIA_MOUNTED`/`USB_DEVICE_ATTACHED` 刷新）、自定义。
- **裁剪/预览/应用**（`WallpaperPickerActivity`，1920×720 比例裁剪，来源→裁剪→预览→应用）；**轮播**（关/30 分钟/每天）；**深浅色主题**（自动/浅/深；自动跟随车灯夜间 `CAR_EXTERIOR_ENVIRONMENT` + 车机昼夜 + 本地时间 7:00–18:00，`Theme`）；**取色**（`ColorExtractor` 自实现 Palette：顶部条主色 + 全图亮度）；`SET_WALLPAPER`、读存储权限。
- **持久化**：`wallpapers` + `active_wallpaper` 两表；应用后 480ms 淡入淡出。

### 应用抽屉 / 应用管理
- **全部应用**（`AllAppsView`，`LauncherApps` + `PackageManager`，`QUERY_ALL_PACKAGES`，`<queries>` MAIN+LAUNCHER）；搜索；**最近应用**（`PACKAGE_USAGE_STATS` + 常用记录，`AppRepo`）；**常用**；添加到桌面；应用信息；启动（`startApp`/`startMainActivity`）；访客受限空态；`REORDER_TASKS`。
- **快捷方式生态**：监听 `com.gwm.dynamiclauncher.action.INSTALL_SHORTCUT/UNINSTALL_SHORTCUT`、`com.android.launcher.action.*`（`DockReceiver`，`INSTALL_SHORTCUT`/`UNINSTALL_SHORTCUT` 自定义权限）；应用内快捷方式持久化。
- **HOME 协同**（`DockReceiver` + `HomeSwitcher`）：`CLOSE_CUSTOM_VIEW`/`CLOSE_APP`/`CLOSE_SYSTEM_DIALOGS`、`CHANGE_HOME_COMPONENT`、`MEDIA_MOUNTED`、`USB_DEVICE_ATTACHED`；**设为默认桌面**（`SET_PREFERRED_APPLICATIONS` 写系统首选 HOME + 回读，回退系统选择器；opt-in 开机重新申明 `BootReceiver`）；**切换回灵控球**（回退 `com.gwm.dynamiclauncher`，清除 opt-in，并写回 `home_widget_hvac_create=1`）。
- **语音唤起入口**广播：原车 `com.gwm.voice.action.DOCK_CLICK`、`com.android.systemui.intent.action.DOCK_CLICK`（`INTERACT_ACROSS_USERS_FULL`、`INJECT_EVENTS`）。

### 车况 / 车辆数据
- **数据桥** `VehicleBridge` + `GwmAdapterClient` 订阅 `car.*` 键，不可订阅项为空、**不伪造**（`docs/design/api-inventory.md` VEH-01~21，`VehicleState`）。
- 覆盖（按车型可用性）：车速（0.1 km/h 定点 → km/h，`SpeedUnit`，clamp 240）、档位（P/R/N/D/M…）、**总里程 / 小计里程**、**续航**（总/纯电/燃油 PHEV 分列）、**SOC**、**能耗**（平均/瞬时油耗、油量、电耗）、外温、**胎压/胎温 + 告警**（kPa/bar/psi `EVENT_TIRE_UNIT`）、门窗/天窗、车灯、电源/`driving_ready_state`/`engine_state`、**VIN**、蓝牙电话 `car.basic.bt_connect_state`、`sys.tbox.cur_call_info`、车型/配置查询。
- **Aptiv 双通道**（`AptivFunctionClient`，`compileOnly aptiv.core.jar`，**运行时 `LinkageError` 兜底降级**）：`AptivCarSettingFunction` **2s 轮询 + 写**（function 状态 `state=64 NORMAL`、`reason`、无效哨兵 `-128`/`0xFFFF`；function 160–167 胎压/胎温、186 气压、196 海拔、193/194 轴扭矩、57/261/262 驾驶模式、58 方向盘力度、155/156 座椅记忆、64–67 座椅…）；**android.car** `Car`/`CarPropertyManager` 高频 + `CAR_VENDOR_EXTENSION`（`compileOnly android.car.jar` + 反射，`android.car.hardware.*`）；车灯/夜间/昼夜；CarAudio 音量组。
- **越野** `OffroadBridge` + `OffroadWidget` + `OffroadDetailPanel`：姿态/坡度/航向（高德广播 10065/10066，回落 `Settings.System slope_value/roll_value`）、海拔、气压、驾驶模式、**扭矩三级**（4WD 轴扭矩→`EMS_NET_ENGINE_TRQ`→`BCM_ESTIMATED_TORQUE`）；无效显示「—」；事件 `EVENT_OFFROAD_STATE`。
- **车辆设置服务** `VehicleSettingBridge`（见控制中心）；事件 `EVENT_VEHICLE_SETTING`。
- **连接态** `ConnectivityBridge` + `SysBridge`：Wi-Fi、蓝牙（HFP `com.gwmv3.bluetooth`）、信号（`READ_PHONE_STATE`/`READ_PRIVILEGED_PHONE_STATE`，缺失时只显示制式不画假格）、网络、USB、事件 310/311/312/313/2030；时钟 `TIME_TICK`/`TIME_SET`/`TIMEZONE_CHANGED` + `time_12_24`；12/24h。
- **空调组件登记/原车面板屏蔽**见空调节。

### 媒体
- **MediaSession 主通道**（`MediaBridge` + `MediaSessionClient`，`MEDIA_CONTENT_CONTROL`；**通知使用权回退** `MediaNotificationListener` `BIND_NOTIFICATION_LISTENER_SERVICE`，非平台签名时可手动开启）。
- 数据：标题/歌手/专辑/封面/时长/进度（每秒轮询 + `playbackSpeed` 外推）/播放态/播放模式/音源/收藏；**封面三级兜底**（ALBUM_ART→URI→应用图标）；**音源列表**；**歌词**（原生 `MEDIA_LRC` + 第三方 + **蓝牙车载歌词还原** `BluetoothLyric`：TITLE=歌词/ARTIST=「歌名 - 歌手」拆分）；事件 20/21/22/23/26/28、520–523。
- 控制：播放/暂停/上一首/下一首/进度拖动/播放模式/音源切换/拉起音乐应用（`MediaController.TransportControls`；**原生 `MultiMediaManager` 增强** `com.gwmv3.multimedia` uses-library `aptiv.core` + 反射，缺席降级仅显示）。
- 卡片形态：媒体卡 2×2/3×2/4×2/6×2。

### 导航
- **TBT 导航卡**（`NaviBridge` + `NaviWidget` + `NaviMapView`）：转向图、路名、剩余距离、预计到达、海拔；事件 66/70/72/76/77/78/80/81/2022、家/公司地址 718/719；**回家 / 去公司 / 搜索**；事件 66/70/72/76/77/78/80/81/2022、718/719。
- **地图唤醒链**：`NaviAgentManager` AIDL 反射探测 → 高德 `AUTONAVI_STANDARD_BROADCAST_RECV` → Toast 降级。
- **高德车机版多屏地图** `AmapMapClient`（`com.autonavi.amapauto` `AutoSimilarWidgetService`，AIDL `IAutoSimilarWidgetViewService`/`IAutoWidgetStateProvider`，`buildFeatures.aidl`，Surface 交给地图进程渲染，`onWidgetFirstFrameDrawn`）；**高德 JSON 协议** `AmapJsonClient`（`JsonProtocolService`，`IJsonProtocolInterface`，destType 回家/公司 + 旧 protocolId 6001/6002 兜底）；**通道不可用降级静态示意图**。
- **依赖高德车机版**；未安装/禁用时不崩溃。

### 天气
- **天气卡 + 详情**（`WeatherBridge` + `WeatherWidget` + `WeatherDetailPanel` + `WeatherHourlyView` + `WeatherIconView` + `WeatherVisuals`）：城市/现象/当前温/高低温/空气质量/预警/逐时/三日；事件 2016/2017/2018；adapter 键 `weather.forecast.*`；**V3 网关自取** `V3WeatherClient`（联网 + 定位，`ACCESS_*_LOCATION`；高德广播优先、无权限回退默认坐标、不弹运行时授权提示；中国范围过滤；**最近成功缓存 2h** `SharedPreferences`）；**无数据显示「暂无天气」不伪造**。
- **网络安全**（`network_security_config.xml`）：默认禁止明文 HTTP（`base-config cleartextTrafficPermitted=false`），仅 `127.0.0.1`/`localhost` 允许（本地 Mock）；`INTERNET`/`ACCESS_NETWORK_STATE`。

### 语音助手
- **系统级语音浮层**（`VoiceAssistant` + `VoiceOverlayWindow` + `VoiceChatView` + `VoiceCapsuleView`…，常驻 `LauncherService`，`SYSTEM_ALERT_WINDOW` 回退链）。
- **唤醒**（`voice/wake`）：原车唤醒广播 `com.iflytek.autofly.WAKEUP_PROPERTY`；调试入口 `com.janeluo.launcher.action.VOICE_WAKE` / `VOICE_MOCK_TEXT`；Dock 语音键；**硬按键**（`HardKeyChannel`，`INTERACT_ACROSS_USERS_FULL` 绑 `CarCustomerKeyService`）；原车唤醒桥（`StockWakeBridge`/`StockSourceChannel`）；`VIBRATE`；**唤醒词与原车共用 `Settings.System def_vr_*`**（`WakeWordSettings`，预设 + 自定义，`WRITE_SETTINGS` 写回，原车语音页双向一致）；`WakeReceiver` 优先级 600。
- **录音** `RECORD_AUDIO`（运行时权限；system uid 不自动授予，**未授权时语音入口给提示**）。
- **ASR**（`voice/asr`）：云端 **OpenAI 兼容**（`CloudAsrEngine`，HTTP）、**OpenAI Realtime** WebSocket（`OpenAiRealtimeAsrEngine`，`WebSocketLite`）、**Mock**（`MockAsrEngine`/`MockRealtimeAsrEngine` + 本地 `MockRealtimeServer`，`127.0.0.1` 明文豁免）。
- **TTS**（`voice/tts`）：系统 TTS、**iFlytek**（`com.iflytek.platformservice.PlatformService`，AIDL `PlatformAidlService`/`PlatformCallback`）、**原车 GWM TTS**（`GwmTtsEngine`）、适配、播放控制、`AudioFocusHelper`。
- **LLM**（`voice/llm`）：**OpenAI 兼容** `chat/completions` + function calling；`LlmConfig`；**默认** `https://api.siliconflow.cn/v1`、ASR `FunAudioLLM/SenseVoiceSmall`、LLM `Qwen/Qwen2.5-7B-Instruct`（`VoiceConfig`，可整体替换 baseUrl + key）；**API key 落盘明文但界面/日志脱敏**（`maskedKey`）；本地 Mock LLM 可用 `127.0.0.1`；`HttpLite` 自写；无内置密钥；**需要联网 + 自备 key**。
- **技能**（`voice/skill`，8 类暴露为 LLM tools，同时本地快表 `IntentFastPath`）：**空调** `CarControlSkills.Hvac`、**车控** `CarControlSkills.Feature`、**导航** `NavigationSkills`、**点歌** `MediaSkills.PlayMusic`、**媒体控制** `MediaSkills.Control`、**开应用** `AppSkills.OpenApp`、**开页面** `AppSkills.OpenPage`、**车辆查询** `VehicleInfoSkills`；不支持项返回可读原因；事件 `VOICE_STATE`/`VOICE_LEVEL`/`VOICE_VISIBLE`。
- **原车 SDS 语义执行**（`voice/sds`）：绑 `com.aptiv.sdsservice` iFlytek `PlatformService`（`PlatformAidlService.onNLPResult`，后台线程 + 看门狗，失败不崩）；**爱趣听点歌** `AiQutingClient`（`com.tencent.wecarflow` `UpdateWidgetService` semanticSearch）；可选。
- **隐私**：不读取通知内容；本地配置 `SharedPreferences h6_voice_settings`；语音数据仅按用户配置发往所选云端端点；网络安全默认 HTTPS。

### 常驻服务 / 开机 / 探针
- **`LauncherService`** 前台服务（通知渠道 `h6_launcher_service`，`FOREGROUND_SERVICE`，START_STICKY）：持有数据订阅、语音、语音浮层、悬浮球、上滑 Dock；**`BootReceiver`** `BOOT_COMPLETED`/`LOCKED_BOOT_COMPLETED`（优先级 500）开机恢复 + 恢复默认 HOME（仅用户 opt-in）。
- **`LauncherProvider`** ContentProvider `com.janeluo.launcher.settings`（favorites/wallpapers/active_wallpaper/settings，`READ/WRITE_SETTINGS` 自定义权限，grant-uri）。
- **诊断探针**（`probe` + `ui.probe`）：**`ProbeServer` 本地 HTTP**（`ServerSocket`，无第三方；端口 **18765** 起顺延最多 21 个；仅 GET/HEAD；**5 个固定路径**；请求即时生成快照；**不做目录浏览**；面板关闭即停）；`ProbeReport`/`ProbeExport`/`ProbeLog`/`ProbePanel`；**手机扫码**（`QrCodeView` + 自写 `QrCode`，`NetInfo`）下载快照；**WiFi ADB 一键开启**（`AdbWifiClient`，`vendor.aptiv.system.ISystem` `SettingFactoryUSBMode(2)` + `service.adb.tcp.port=5555`，platform_app SELinux 放行，**无需 root**；车机原有 WiFi ADB 5555）；本地统计（`LocalStats`）。
- **主题/国际化**：明暗三态 + 用户强调色预留；`resConfigs 'zh','en'`；`android:supportsRtl=false`；`android:largeHeap=true`；`android:allowBackup=false`；`android:hardwareAccelerated=true`。

---

## 3. 环境要求

| 项 | 要求（与仓库配置一致） | 证据 |
|---|---|---|
| **JDK** | **JDK 17**（工程文档记载；AGP 7.4.2 最低 JDK 11；本仓库以 JDK 17 验证可构建）。Java 编译目标为 **Java 8**（`sourceCompatibility/targetCompatibility VERSION_1_8`）。 | `docs/comet/specs/h6-launcher-apk/spec.md`、`app/build.gradle` |
| **Gradle** | **Gradle 7.6.1**，仓库自带 **wrapper**（`gradlew` / `gradlew.bat`，`gradle-wrapper.properties` `gradle-7.6.1-bin.zip`），**无需单独安装**。 | `gradle/wrapper/gradle-wrapper.properties` |
| **Android Gradle Plugin** | **AGP 7.4.2**（`com.android.application` version `7.4.2`，根 `build.gradle` `apply false`）。 | `build.gradle` |
| **Android SDK** | **platform `android-28`（Android 9, API 28）**；`compileSdk 28`、`minSdk 28`、`targetSdk 28`；**build-tools** 提供 `apksigner`（平台签名；可用 `launcher.buildTools` 指向具体 build-tools 目录，仓库 `gradle.properties` 示例值为 `.../build-tools/35.0.0`；默认回退 `SDK/build-tools/<android.buildToolsVersion>`）。`ndkVersion 'none'`，无 NDK。 | `app/build.gradle`、`gradle.properties` |
| **SDK 位置** | `local.properties` 的 `sdk.dir`（见 `local.properties.example`，本地文件不入库）或环境变量 `ANDROID_HOME`。 | `local.properties.example` |
| **车机平台库（编译期 `compileOnly`）** | `app/libs/aptiv.core.jar`、`app/libs/android.car.jar`（已随仓库提供）；manifest `<uses-library android:name="aptiv.core" android:required="false"/>`，**运行时由车机提供，缺席 `LinkageError` 兜底降级**。 | `app/build.gradle`、`app/src/main/AndroidManifest.xml` |
| **签名密钥** | **AOSP platform 证书 `platform.pk8` + `platform.x509.pem`（不在仓库内，必须自备）**；与车机平台**同签名**；属性 `launcher.platformKey` / `launcher.platformCert` / `launcher.buildTools` 注入（命令行 `-P` 或 `gradle.properties`；**仓库自带的 `gradle.properties` 中示例绝对路径指向作者本机，请覆盖；切勿提交自己的密钥**）。 | `app/build.gradle`、`hvacguard/build.gradle`、`gradle.properties` |
| **运行环境** | 安波福车机 **Aptiv GWM V3、Android 9（API 28）、1920×720**；**platform 签名 + `android.uid.system`**；车机 adapter / Aptiv / android.car / 原车系统服务（见第 7 节）。**模拟器/普通 Android 可编译安装但车机能力降级**。 | `AndroidManifest.xml`、`docs/design/sources/environment-facts.md` |

**仓库模块**（`settings.gradle`，`RepositoriesMode.FAIL_ON_PROJECT_REPOS`，镜像 **阿里云** `maven.aliyun.com` + `google()` + `mavenCentral()` + `gradlePluginPortal()`；`org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8`；**AndroidX 关闭** `android.useAndroidX=false`、`android.enableJetifier=false`；**无 Kotlin、无第三方运行时依赖**）：
- `include ':app'` —— 主桌面。
- `include ':hvacguard'` —— 空调面板屏蔽守护小 APK（`com.janeluo.launcher.hvacguard`，`compileSdk 28`、**minSdk 22**、**targetSdk 22**，Java 8，platform 签名，同一把钥匙；见 `hvacguard/build.gradle` 注释：AOSP 9 SettingsProvider 对未知 System 键 targetSdk≤22 只告警不抛错）。

---

## 4. 构建与安装

> 命令以 **Windows PowerShell** 为例；macOS/Linux 用 `./gradlew` 替代 `.\gradlew.bat`。以下命令均与仓库真实任务名一致（`gradlew tasks` 可查）。

### 4.1 获取代码与配置

```powershell
git clone https://github.com/yyn0210/haval-launcher.git
cd haval-launcher

# Android SDK 位置（二选一）
Copy-Item local.properties.example local.properties   # 编辑 sdk.dir=D\:/Android/Sdk
# 或设置环境变量 $env:ANDROID_HOME = "D:\Android\Sdk"
```

### 4.2 准备 platform 签名密钥

车机级能力**必须 platform 签名 + `android.uid.system`**（见第 7 节）。准备 `platform.pk8` + `platform.x509.pem`（**车机自带原车平台密钥，非本仓库提供，不要提交**），通过 Gradle 属性注入：

```powershell
.\gradlew.bat :app:signDebugApk `
  -Plauncher.platformKey=D:/keys/platform.pk8 `
  -Plauncher.platformCert=D:/keys/platform.x509.pem `
  -Plauncher.buildTools=D:/Android/Sdk/build-tools/35.0.0
```

（也可写入 `gradle.properties` 的 `launcher.platformKey` / `launcher.platformCert` / `launcher.buildTools`；属性名与 `app/build.gradle` / `hvacguard/build.gradle` `findProperty` 一致。**仓库已跟踪的 `gradle.properties` 里有作者本机示例路径，必须用 `-P` 或本地修改覆盖。**）

### 4.3 构建

```powershell
# 清理
.\gradlew.bat clean                                  # 根 task：删除 rootProject.buildDir；模块产物另跑 :app:clean

# ---- 主应用 :app ----
.\gradlew.bat :app:assembleDebug                     # unsigned：app/build/outputs/apk/debug/debug-unsigned.apk
.\gradlew.bat :app:signDebugApk                      # 平台签名 -> app/build/outputs/apk/debug/com.janeluo.launcher-debug.apk
.\gradlew.bat :app:verifyDebugSignature              # apksigner verify --print-certs

.\gradlew.bat :app:assembleRelease                   # unsigned：.../release/release-unsigned.apk
.\gradlew.bat :app:signReleaseApk                    # -> app/build/outputs/apk/release/com.janeluo.launcher-release.apk
.\gradlew.bat :app:verifyReleaseSignature

# 文档/仓库验证过的组合：clean assembleDebug signDebugApk
.\gradlew.bat clean :app:assembleDebug :app:signDebugApk

# ---- 守护小应用 :hvacguard ----
.\gradlew.bat :hvacguard:assembleDebug               # hvacguard/build/outputs/apk/debug/debug-unsigned.apk
.\gradlew.bat :hvacguard:signDebugApk                # -> .../hvacguard-debug.apk
.\gradlew.bat :hvacguard:assembleRelease :hvacguard:signReleaseApk   # -> hvacguard-release.apk

# 一次构建两个模块
.\gradlew.bat assembleDebug
```

- 签名实现：`apksigner sign --key <pk8> --cert <x509>`；**app `--min-sdk-version 28 --max-sdk-version 28`**；**hvacguard `--min-sdk-version 22 --max-sdk-version 28`**；产出未签名 `*-unsigned.apk` 后签名输出（**不使用 keystore；AGP 自身签名被改写为 unsigned**）；debug/release **同钥**。
- `minifyEnabled=false`（release 也不混淆/不裁剪）；`abortOnError=false`、`checkReleaseBuilds=false`；`buildFeatures.aidl=true`。
- **本环境实测**（JDK 17.0.4.1 + `ANDROID_HOME=D:\Android\Sdk`，无 `local.properties`）：`.\gradlew.bat :app:assembleDebug` **BUILD SUCCESSFUL**、`.\gradlew.bat :hvacguard:assembleDebug` **BUILD SUCCESSFUL**，产出 `debug-unsigned.apk`。**`signDebugApk`/`signReleaseApk` 需自备 platform 密钥，本环境未验证平台签名与真车安装。**

### 4.4 安装到车机

1. **进入 WiFi ADB**：车机原车开启 WiFi 调试，或在本桌面「设置 → 诊断」用 **WiFi ADB 一键开启**（平台签名无需 root，`AdbWifiClient`），端口 **5555**。
   ```powershell
   adb connect <车机IP>:5555
   ```
2. **安装**（**必须同平台签名**；`sharedUserId=android.uid.system`）：
   ```powershell
   adb install -r -d app/build/outputs/apk/debug/com.janeluo.launcher-debug.apk
   adb install -r -d hvacguard/build/outputs/apk/debug/hvacguard-debug.apk   # 可选守护
   ```
   - **覆盖安装**需同签名；`versionCode`（app `10001`）升级需调高。
   - **签名变化 / `sharedUserId` 变化**：旧包不兼容，**必须先 `adb uninstall com.janeluo.launcher`（应用数据会清空）再装**（`AndroidManifest` 注释；`docs/design/sources/environment-facts.md`）。
   - **`adb install -t`** 等普通 Android 流程不能绕过平台签名要求。
3. **设为默认桌面**：应用内首次引导/设置「**设为默认桌面**」（`HomeSwitcher` 平台签名写系统首选 HOME，回读校验，回退系统选择器），或在车机系统设置选择本桌面；**切回原车**用「**切换回灵控球**」。开机自启仅在用户 opt-in 后重新申明（`BootReceiver`）。
4. **授权**（平台签名下 signature 级自动授予；个别车型收窄时按提示）：`RECORD_AUDIO`（运行时，语音）、通知使用权（非平台签名媒体回退，`MediaNotificationListener`）、`SYSTEM_ALERT_WINDOW`（悬浮，平台签名自动；模拟器 `appops` 授予）、`WRITE_SETTINGS`/`WRITE_SECURE_SETTINGS`/`PACKAGE_USAGE_STATS`（平台签名）、`ACCESS_FINE_LOCATION`/`ACCESS_COARSE_LOCATION`（天气定位，不弹则回退默认坐标）等。`READ_EXTERNAL_STORAGE`/`WRITE_EXTERNAL_STORAGE`（壁纸）。
5. **语音 LLM**（可选）：在「设置 → 语音」填写 OpenAI 兼容 baseUrl + API key + 模型（默认 SiliconFlow；**无内置密钥**；key 脱敏显示；日志不输出）；界面支持本地 Mock 自测（`127.0.0.1`）。未配置/无网时语音闲聊与车控云端部分降级，**本地车控快表与原车 SDS 不依赖本应用云端 key**。

---

## 5. 目录结构

```
haval-launcher/                      # rootProject.name=H6Launcher
├── app/                             # :app 主桌面模块 com.janeluo.launcher
│   ├── build.gradle                 # compileSdk/minSdk/targetSdk 28, Java8, platform 签名 task
│   ├── libs/aptiv.core.jar          # compileOnly（车机运行时提供）
│   ├── libs/android.car.jar         # compileOnly（android.car API 28）
│   ├── proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml      # HOME、权限、sharedUserId、uses-library、组件
│       ├── aidl/                    # com.autosimilarwidget.view.*（高德地图）/ com.iflytek.platform.aidl.*（iFlytek）
│       ├── assets/wallpapers/       # 8 张内置壁纸（亮/暗成对）
│       ├── java/com/janeluo/launcher/
│       │   ├── LauncherApplication.java
│       │   ├── ui/                  # 桌面壳：HomeActivity(HOME)、Workspace、CellLayout、GridGeometry、Dock、PageIndicator、AllAppsView、GalleryView、GlassDialog
│       │   │   ├── edit/            # 编辑态：EditModeController、DragController、CardEditChrome、EditOverlay
│       │   │   ├── control/         # 控制中心：ControlCenterView、CcTile/CcSlider/CcSegments
│       │   │   ├── hvac/            # 空调：HvacPanelHost/HvacPanelView/HvacQuickBar
│       │   │   ├── dock/            # 上滑呼出浮层 Dock：DockPullupWindow、DockBarView
│       │   │   ├── ball/            # 系统悬浮球：FloatingBallWindow、BallView、BallCapsuleView
│       │   │   ├── voice/           # 语音浮层 UI
│       │   │   ├── settings/        # 桌面设置 P6（6 分类）
│       │   │   └── probe/           # 探针面板 + 二维码
│       │   ├── widget/              # 小组件框架：WidgetCard、WidgetSpec、WidgetFactory + 12 类组件 + media/*
│       │   ├── wallpaper/           # 自绘壁纸层、WallpaperPairs、ColorExtractor、WallpaperPickerActivity
│       │   ├── data/                # 数据层：DataHub、EventCenter、EventConstant、DynamicInterface、AppRepo
│       │   │   │                    #   各 Bridge（Media/Navi/Weather/Vehicle/Hvac/Offroad/Sys/Connectivity/VehicleSetting/HvacWidget）
│       │   │   └── adapter/         # 车机适配器（见第 6 节）
│       │   ├── persist/             # LauncherDb(SQLite) + LauncherProvider
│       │   ├── service/             # LauncherService(前台)、BootReceiver、MediaNotificationListener
│       │   ├── probe/               # ProbeServer(本地HTTP 18765)、ProbeReport/ProbeExport/ProbeLog
│       │   ├── voice/               # 语音助手：asr/audio/intent/llm/net/sds/skill/tts/wake
│       │   └── util/                # Theme、Ui、Design、Icons、HomeSwitcher、SpeedUnit、NetInfo、QrCode、SystemPanel…
│       └── res/                     # layout/values(strings)/xml(network_security_config)/mipmap…
├── hvacguard/                       # :hvacguard 空调屏蔽守护（com.janeluo.launcher.hvacguard，minSdk22/targetSdk22）
│   └── src/main/.../HvacGuardProvider.java / HvacGuardReceiver.java
├── docs/                            # design/（feature/page/api-inventory/UI…）、comet/（specs+archive）、analysis/
├── prototype/                       # 1920×720 可交互 HTML 原型（index.html）
├── scripts/  tools/                 # 一次性维护/资产生成脚本（非运行时）
├── gradle/  gradlew  gradlew.bat  settings.gradle  build.gradle  gradle.properties
├── local.properties.example         # sdk.dir 示例（local.properties 不入库）
└── .gitignore
```

> 说明：`docs/comet/specs/*/h6-launcher-apk` 等设计文档中部分条目（如“单模块”、“12×4 网格”、“9 类组件”）为早期规格；**以实际代码为准**（两模块、12×3、12 类）。

---

## 6. 架构与数据层（桥接 / 适配器）

### 6.1 总体分层

```
┌─────────────────────────── 简洛桌面 APK（platform 签名 + android.uid.system）───────────────────────────┐
│ UI 层 ui/            HOME 主页网格 12×3 / 编辑态 / 画廊 / 抽屉 / Dock / 上滑浮层 / 控制中心 / 空调 / 语音 / 设置 │
│ 卡片框架 widget/     WidgetCard + WidgetSpec + WidgetFactory；订阅→刷新→操作→反订阅；编辑态                         │
│ 壁纸层 wallpaper/    自绘 WallpaperLayer（z0）+ 壁纸仓库 + 取色                                                     │
│ 数据层 data/         DataHub（状态 + 桥接 + 可用性/演示/驾驶锁）                                                    │
│   ├─ 进程内总线      EventCenter（EventInterface getAcceptIds/onReceive）+ EventConstant（原包事件码，不可改语义）   │
│   ├─ 协议           DynamicInterface getValue/setValue/onValueChange(type,key,…)；type：1媒体 2导航 3天气 4车况 5空调 6设置/连接 9账户 │
│   ├─ 桥接 Bridges   MediaBridge / NaviBridge / WeatherBridge / VehicleBridge / HvacBridge / OffroadBridge / SysBridge / ConnectivityBridge / VehicleSettingBridge / HvacWidgetBridge │
│   └─ 适配 adapter/  GwmAdapterClient + Aptiv* + android.car + 高德 + 媒体 + 天气 + …（见 6.3）                       │
│ 持久化 persist/      LauncherDb(SQLite) + LauncherProvider（favorites/wallpapers/active_wallpaper/settings）      │
│ 服务 service/        LauncherService 前台 + BootReceiver + MediaNotificationListener                              │
│ 探针 probe/          ProbeServer/ProbeReport/ProbeExport                                                           │
└──────────────────────────────────────────────────────────────────────────────────────────────────────────────────┘
```

### 6.2 数据总线与协议（事件码沿用原包，值不可改语义）

- **`EventCenter`**：`registerReceiver`/`unregisterReceiver`/`sendEvent(id[,data])`，主线程分发；`BIND_DATA_COMPLETE=666666`。
- **`EventConstant`**（`app/src/main/java/com/janeluo/launcher/data/EventConstant.java`，对齐原包 `EventConstant`/`EventConstantV3` + `docs/design/api-inventory.md` 附录 A），主要：
  - 媒体：`MEDIA_INFO=20`、`MEDIA_STATE=21`、`MEDIA_MODE=22`、`MEDIA_PROGRESS=23`、`MEDIA_SOURCE_LIST=26`、`MEDIA_LRC=28`；卡内 `520/521/522/523`。
  - 导航：`66/70/72/76/77/78/80/81`、`NAVI_HOME_ADDRESS=718`、`NAVI_COMPANY_ADDRESS=719`、`VEHICLE_NAVI=2022`。
  - 天气：`WEATHER_INFO=2016`、`WEATHER_HOUR=2017`、`WEATHER_RECENT=2018`。
  - 连接：`310/311/312/313`、`SETTING_CHANGE_STATE=2030`；车辆：`VEHICLE_CAR_SPEED=2014`、`VEHICLE_CAR_STATE=2013`、`VEHICLE_HVAC=2011`、`VEHICLE_POWER_STATE=2038`、`EVENT_OFFROAD_STATE=2050`、`EVENT_VEHICLE_SETTING=2051`。
  - 空调 V3：`V3_HVAC_POWER=10053`、`10055/10056/10059/10060/10061/10062/10063/10064/10065/10066`。
  - 语音：`VOICE_STATE=2060`、`VOICE_LEVEL=2061`、`VOICE_VISIBLE=2062`。
  - 系统杂项：`EVENT_WALLPAPER=420`、`EVENT_THEME_CHANGE=410`、`EVENT_TIRE_UNIT=411`、`EVENT_FLOAT_BALL_SETTINGS=412`、`EVENT_HOME_FOREGROUND=413`、`EVENT_DOCK_PULLUP_SETTINGS=414`、`EVENT_TOAST=601`、`EVENT_ACCOUNT=600`、浮层 `429`、USB `431`。
- **`DynamicInterface`**：`getValue(type,key,def)` / `setValue(type,key,value)` / `onValueChange(type,key,values)`；`CenterManager` 同义分发（媒体/导航/天气/车况/设置/账户）。
- **不伪造数据**：任何桥在服务不可用/键不支持/无效哨兵（`-128`、`0xFFFF`、`NaN`、`state≠64`、`NOT_EXIST`）时置空/`valid=false`/「—」，不填 0；**仅演示模式**提供模拟数据。

### 6.3 车机适配器（`data.adapter`，均运行时探测 + 降级，无硬依赖第三方）

| 适配器 | 对接对象 | 说明 |
|---|---|---|
| **`GwmAdapterClient`** | `com.gwm.android.adapter` 系统服务 `IGwmAdapterService` | 整类移植原包 `GwmAdapterClient v1.0.6`，线路协议对齐；服务 `com.gwm.intent.action.ADAPTER_SERVICE_START` + `gwm.android.intent.action.START_ADAPTER_SERVICE`；服务端点 `gwm_adapter`/`gwm_adapter_sys`；**`getData`/`setData`/`registerDataChangeListener`**；`car.*` 键 + 事件（`docs/design/api-inventory.md` 附录 B）；`GET_DATA`/`SET_DATA`。 |
| **`AptivFunctionClient`** | `com.aptiv.*` `AptivCarSettingFunction`（`compileOnly aptiv.core.jar`，`<uses-library aptiv.core required=false>`） | **2s 轮询 + 写** `setSettingFunctionValue(id,value)`；状态 `state<<4\|reason`、`state=64 NORMAL`、哨兵；车辆/车灯/昼夜/动力/轴扭矩/座椅/驾驶模式…；**`LinkageError` 兜底**；`android.car` 高频补充。 |
| **`AptivHvacClient` + `AptivHvacFunctionChannel` + `AptivSeatFunctionChannel`** | `AptivCarHvac` + `AptivCarHvacFunction`（原车 `VehicleV3ActorHVAC` 同源） + `AptivCarSettingFunction` | 空调功能通道优先（开关 `press+release`、温度/风量 VR 通道、循环 4 瞬时翻转 + VR 兜底、双区 5/6）+ 原始属性兜底；座椅 64–67；2s 轮询回读；`CONTROL_CAR_CLIMATE`。 |
| **`CarVolumeClient`** | `android.car.audio.CarAudioManager`（`compileOnly android.car.jar` + 反射） | 音量组 VG_MEDIA；回退 `AudioManager.STREAM_MUSIC`；`CAR_CONTROL_AUDIO_VOLUME` + `MODIFY_AUDIO_SETTINGS`。 |
| **android.car** | `android.car.Car` / `CarPropertyManager` / `CarAudioManager` / `android.car.hardware.*`（`android.car.permission.*`） | 车速高频、vendor 属性、`CAR_VENDOR_EXTENSION`、`CAR_EXTERIOR_ENVIRONMENT`、`CAR_POWERTRAIN`；缺席降级。 |
| **`MediaSessionClient`** | `MediaSessionManager` + `MediaController` + `MediaNotificationListener` | 第三方媒体为主；每秒轮询；进度外推；封面/音源/歌词兜底；`MEDIA_CONTENT_CONTROL`。 |
| **原生媒体 `MultiMediaManager`** | `com.gwmv3.multimedia`（`aptiv.core` uses-library） | **反射探测** `MultiMediaManager`；增强控制；缺席仅显示/走 MediaSession；原车 `MediaV3Actor partNumber=0`。 |
| **`BluetoothLyric`** | 蓝牙 AVRCP 车载歌词元数据 | 纯 Java 还原 song/artist/lyric。 |
| **`AmapJsonClient`** | 高德车机版 `com.autonavi.amapauto` `JsonProtocolService` + `IJsonProtocolInterface` | 回家/公司/搜索；旧 `AUTONAVI_*` protocolId 6001/6002 兜底；`AUTONAVI_STANDARD_BROADCAST_SEND/RECV`。 |
| **`AmapMapClient`** | 高德车机版 `AutoSimilarWidgetService` + AIDL `IAutoSimilarWidgetViewService`/`IAutoWidgetStateProvider` | 多屏地图 Surface 渲染；`buildFeatures.aidl`；缺席降级示意图。 |
| **`V3WeatherClient`** | V3 网关自取 + 定位 + 联网 | 天气备份/主源；缓存 2h；`weather.forecast.*` adapter 键；HTTPS。 |
| **`AdbWifiClient`** | `vendor.aptiv.system.ISystem` | WiFi ADB `SettingFactoryUSBMode(2)` + `service.adb.tcp.port=5555`；无需 root。 |
| **`HvacWidgetBridge`** + **`hvacguard`** | `Settings.System` + `hvacguard` provider | `home_widget_hvac_create=2/1`；system uid 直写 + 独立 targetSdk22 守护；`WRITE_SECURE_SETTINGS`。 |
| **`ConnectivityBridge` / `SysBridge`** | `Bluetooth*`、`WifiManager`、`ConnectivityManager`、`TelephonyManager`、`Settings` | 连接态/信号/HFP `com.gwmv3.bluetooth`；时钟；蓝牙电话入口；`MODIFY_AUDIO_SETTINGS`、`CHANGE_WIFI_STATE`、`BLUETOOTH*`、`READ_PHONE_STATE*`。 |
| 语音通道 | iFlytek `PlatformService`、原车 `com.aptiv.sdsservice`、`com.tencent.wecarflow`、GWM TTS | 见语音节。 |

### 6.4 持久化

- `LauncherDb`：SQLite `h6_launcher.db`，**`favorites`**、**`wallpapers`**、**`active_wallpaper`**、**`settings`** 四表（原包同构；`LauncherProvider` authority `com.janeluo.launcher.settings`）。
- `SharedPreferences`：`h6_launcher_settings`、`h6_voice_settings`、`weather.v3.cache*`、主题、悬浮球、上滑 Dock、本地统计等。
- `android:allowBackup=false`。

---

## 7. 依赖的车机服务与权限

### 7.1 必须具备的平台条件

- **platform 签名**（与车机平台证书一致）+ **`android:sharedUserId="android.uid.system"`**（`AndroidManifest`）。原车灵控球即 system uid；多数 **signature/privileged 级权限靠平台签名授予**，**不是普通 Android 应用可用**。
- **安波福车机运行时**：`aptiv.core` uses-library、`android.car`、`com.gwm.android.adapter`、Aptiv HVAC/Setting/Audio/vehicle services、GWM SystemUI、AptivMultiDisplayService、VHAL `...vehicle@2.0-service.aptiv` 等（`docs/design/sources/environment-facts.md`）。
- **Android 9 / API 28**；不使用 API 29+；`android.hardware.type.automotive required=false`。

### 7.2 依赖的车机服务（外部，运行时探测；缺席降级）

- **`com.gwm.android.adapter`**（`com.gwm.android.adapter.IGwmAdapterService`；`gwm_adapter`/`gwm_adapter_sys`；`ADAPTER_SERVICE_START`/`START_ADAPTER_SERVICE`）——车况/空调/媒体备份/天气/连接 `car.*`。
- **`aptiv.core` uses-library**；**AptivCarSettingFunction / AptivCarHvac(+Function) / AptivCarAudio / `com.aptiv.*`**；**android.car / android.car.hardware / CarAudio**；`android.hardware.automotive.vehicle@2.0-service.aptiv`。
- **GWM SystemUI / 场景启动器**：`com.gwm.app.gwmscenelauncher.CHANGE_HOME_COMPONENT`、`com.gwm.intent.action.CLOSE_CUSTOM_VIEW`、`com.gwm.intent.action.CLOSE_APP`、`CLOSE_SYSTEM_DIALOGS`、`DOCK_CLICK`、下拉注入、`GwmSystemUI`。
- **原车灵控球** `com.gwm.dynamiclauncher`（回退/互切；`SET_PREFERRED_APPLICATIONS`）；原车空调 `com.gwm.app.hvac`；车辆 `com.gwmv3.vehicle`；蓝牙电话 `com.gwmv3.bluetooth`；原车语音 `com.gwmv3.setting.voiceassistant`（`def_vr_*`）。
- **`CarCustomerKeyService`**（`INTERACT_ACROSS_USERS_FULL`，跨用户）——方向盘语音键。
- **高德车机版** `com.autonavi.amapauto`（`AutoSimilarWidgetService`、`JsonProtocolService`、`AUTONAVI_*`）——地图纹理/导航；**可选**。
- **语音后端** `com.aptiv.sdsservice`（iFlytek `PlatformService`）、**iFlytek** `com.iflytek.*`（TTS + `com.iflytek.autofly.WAKEUP_PROPERTY`）、**爱趣听** `com.tencent.wecarflow`——**可选**；**云端 ASR/LLM/TTS 需用户自备网络与 key**。
- **`vendor.aptiv.system.ISystem`**（`aptiv.system`）——WiFi ADB。
- **`com.gwm.android.adapter.permission.GET_DATA/SET_DATA`** 等车机自定义权限（平台签名满足）。

### 7.3 Manifest 权限（`app/src/main/AndroidManifest.xml`，逐字）

**车辆 / 车控（signature 级，平台签名满足）**
`com.gwm.android.adapter.permission.GET_DATA`、`com.gwm.android.adapter.permission.SET_DATA`、`android.car.permission.CAR_VENDOR_EXTENSION`、`android.car.permission.CONTROL_CAR_CLIMATE`、`android.car.permission.CAR_CONTROL_AUDIO_VOLUME`、`android.car.permission.CAR_EXTERIOR_ENVIRONMENT`、`android.car.permission.CAR_POWERTRAIN`、`android.permission.WRITE_SECURE_SETTINGS`、`android.permission.WRITE_SETTINGS`、`android.permission.SET_PREFERRED_APPLICATIONS`、`android.permission.SET_WALLPAPER`、`android.permission.MODIFY_AUDIO_SETTINGS`、`android.permission.WRITE_EXTERNAL_STORAGE`、`android.permission.READ_EXTERNAL_STORAGE`、`android.permission.REAL_GET_TASKS`、`android.permission.INTERACT_ACROSS_USERS_FULL`、`android.permission.INJECT_EVENTS`、`android.permission.STATUS_BAR_SERVICE`、`android.permission.INTERNAL_SYSTEM_WINDOW`、`android.permission.SYSTEM_ALERT_WINDOW`、`android.permission.PACKAGE_USAGE_STATS`、`android.permission.READ_PRIVILEGED_PHONE_STATE`、`android.permission.QUERY_ALL_PACKAGES`、`android.permission.MEDIA_CONTENT_CONTROL`。

**系统 / 普通**
`android.permission.RECEIVE_BOOT_COMPLETED`、`android.permission.FOREGROUND_SERVICE`、`android.permission.INTERNET`、`android.permission.ACCESS_NETWORK_STATE`、`android.permission.ACCESS_FINE_LOCATION`、`android.permission.ACCESS_COARSE_LOCATION`、`android.permission.REORDER_TASKS`、`android.permission.EXPAND_STATUS_BAR`、`android.permission.RECORD_AUDIO`（**运行时**）、`android.permission.VIBRATE`、`android.permission.BLUETOOTH`、`android.permission.BLUETOOTH_ADMIN`、`android.permission.CHANGE_WIFI_STATE`、`android.permission.ACCESS_WIFI_STATE`、`android.permission.READ_PHONE_STATE`。

**应用自定义权限**：`com.janeluo.launcher.permission.READ_SETTINGS`(normal)、`com.janeluo.launcher.permission.WRITE_SETTINGS`(normal)、`com.janeluo.launcher.permission.INSTALL_SHORTCUT`(dangerous)、`com.janeluo.launcher.permission.UNINSTALL_SHORTCUT`(dangerous)、`com.janeluo.launcher.permission.PRELOAD_WORKSPACE`(signatureOrSystem，**代码中无消费者**)、`com.janeluo.launcher.hvacguard.permission.GUARD`(signature，**仅兼容旧版，provider 已改为运行时校验**)；**hvacguard 自身** `WRITE_SECURE_SETTINGS`/`WRITE_SETTINGS` + `com.janeluo.launcher.hvacguard.permission.GUARD`(signature)。

**通知使用权** `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE`（`MediaNotificationListener`，**手动授权回退**，不读通知内容）。

> `tools:ignore="ProtectedPermissions"` 标注的权限**仅在平台签名/系统应用下生效**；非平台环境会静默降级，不崩溃。

### 7.4 组件（Manifest）

`HomeActivity`（HOME + LAUNCHER + LAUNCHER_APP + DEFAULT + MONKEY，singleTask，landscape，`clearTaskOnLaunch`，`com.android.launcher3.grid.control=12x4` 元数据**原包兼容声明**；**实际网格 12×3**；`janeluo://launcher` 深链）、`WallpaperPickerActivity`、`LauncherProvider`、`LauncherService`、`MediaNotificationListener`、`BootReceiver`、`WakeReceiver`（`WAKEUP_PROPERTY`/`VOICE_WAKE`/`VOICE_MOCK_TEXT`，优先级 600）、`DockReceiver`（多 action，500/600）、**hvacguard** `HvacGuardProvider` + `HvacGuardReceiver`。

---

## 8. 已实现 / 未实现与受限

### 已实现（代码可证）
见第 2 节；要点：多页 12×3 + 12 类卡 + 6 档 + 编辑 + 持久化 + 驾驶锁 + 演示模式；空调全面板 + 快捷 + 控制中心车辆项 + 原车面板屏蔽 + hvacguard；壁纸全链；应用抽屉 + 快捷方式 + HOME 互切 + 灵控球回退 + 设为默认 + 开机自启；车况/胎压/越野/车辆设置/连接；媒体 MediaSession + 原生增强 + 歌词 + 音源；导航 TBT + 高德地图 + 回家公司；天气；语音全链；常驻 + 探针 + WiFi ADB + 本地统计；纯 android.* 无第三方。

### 未实现 / 明确受限（**不**写成已支持）
- **视频 / 动态壁纸**：未实现（设计 `WP-09` 留接口；代码无 video 路径；`wallpapers` 仅图片）。
- **在线壁纸商店 / 壁纸下载 / 壁纸推送**：未实现（`docs/design/api-inventory.md` WP-08/WP-17 标注本期不做；外部 `hugdm.gwmcloudcn.com` 等仅参考）。
- **场景卡 SCN**：无小组件；仅语音经原车 SDS 透传场景语义（`docs/design/feature-design.md` 标注需适配、默认不装）。
- **插件化卡片**：`itemType=PLUGIN` 仅留扩展位，未实现；**CUSTOM 尺寸档**不开放。
- **从灵控球导入布局迁移**：未实现（设计 R4 可选工具，代码无 `com.gwm.dynamiclauncher.settings` 读取）。
- **`com.janeluo.launcher.permission.PRELOAD_WORKSPACE`**：声明但未接线；**`hvacguard` 不支持 `release(1)`**（仅 `assert(2)`/`get` + adb 诊断）。
- **车型/固件差异**：不保证所有车型/配置均支持车控；**4WD 轴扭矩仅 4WD**（如大狗/坦克）；TPMS/EPS/座椅记忆/驾驶模式/双区/原车 SDS/高德/iFlytek 等按车型/服务**置灰或降级**；差速锁已移除；**本应用不修改车辆 ECU 功能，只调用车机已暴露的合法接口**。
- **Android 9 限制**：无系统深色模式（自建明暗 + 取色）；无 scoped storage（直接文件路径）；仅 Android 9 API；部分能力 signature/privileged（**必须平台签名 + system uid，模拟器/普通机降级**）；亮度若被 ROM 限制则「仅本桌面生效」；系统状态栏遮挡窗口被拒时自动退化。
- **媒体**：原生 `MultiMediaManager` 可选；第三方音源能力（歌词/封面/控制）随音乐 App 与车机原生能力；非平台签名需手动**通知使用权**；无数据显示空态。
- **天气**：依赖车机天气服务或**联网 + 定位**；缓存 2h；无数据「暂无天气」；不伪造。
- **导航**：地图纹理/导航发起**依赖高德车机版**等原车服务；缺席降级示意图 + 地址 + Toast；**不内置地图**。
- **语音**：`RECORD_AUDIO` 未授予时提示；**云端 ASR/LLM/TTS 需用户自备 key + 网络**；无内置密钥；不保证云端可用；key 本地明文存储但**脱敏展示/不记日志**；网络安全仅本地 mock 允许明文；原车 SDS/爱趣听/iFlytek/GWM TTS 可选；车控能力仍受车机 + 权限约束；唤醒词依赖原车引擎 + `WRITE_SETTINGS`。
- **WiFi ADB**：仅平台签名 + 车机 `vendor.aptiv.system` + SELinux 放行场景；**暴露 ADB 有安全风险**，仅供调试，用后关闭。
- **探针 HTTP**：仅本地、固定路径、无目录浏览；**不做鉴权，仅供局域网调试**；面板关闭即停；**勿在不可信网络开启**。
- **悬浮球/上滑 Dock/状态栏**：`SYSTEM_ALERT_WINDOW` 等需平台签名/授权；被拒时回退窗口类型或退化，**功能不保证**；Android 9 无手势导航 API。
- **驾驶安全**：**驾驶锁 >5 km/h**；行驶中不编辑/不应用壁纸/不重置；空调除外；**请勿行车操作**。
- **工程**：**无单元测试 / androidTest**；不使用 AndroidX；**不做在线分发**；`minifyEnabled=false`；`allowBackup=false`；`hvacguard` 历史兜底（system uid 下不再必需）。
- **版本**：`versionCode 10001`、`versionName 1.0.1-systemuid`（`app`）；`hvacguard versionCode 1 versionName 1.0`；应用「关于」字符串与 `app_name` 不必然等于 build 版本号；`app_name=简洛桌面`。

---

## 9. 常见问题（FAQ）

**Q：为什么必须 platform 签名 / `android.uid.system`？**
A：车机 adapter、Aptiv、android.car、`WRITE_SECURE_SETTINGS`、`WRITE_SETTINGS`、`MEDIA_CONTENT_CONTROL`、`SET_PREFERRED_APPLICATIONS`、`INJECT_EVENTS`、`INTERACT_ACROSS_USERS_FULL`、`PACKAGE_USAGE_STATS` 等为 **signature/privileged 级**，只有与车机平台同签名才能授予；`sharedUserId=android.uid.system` 与原车灵控球一致，用于写原车未知 System 键 `home_widget_hvac_create`（AOSP 9 SettingsProvider restricted 检查先放行 system/root/shell uid）并访问车机服务。**普通签名/模拟器只能编译安装，车机能力降级。**

**Q：`signDebugApk` 报 apksigner 找不到 / key 路径错？**
A：确认 Android SDK build-tools 已安装并有 `apksigner(.bat)`；用 `-Plauncher.buildTools=<.../build-tools/X>` 指定；`-Plauncher.platformKey=...` / `-Plauncher.platformCert=...` 指向真实 `platform.pk8`/`platform.x509.pem`；**注意仓库 `gradle.properties` 自带示例绝对路径需覆盖**；Windows 下 `.bat` 自动 `cmd /c`。**先 `assemble*` 出 `*-unsigned.apk` 再 `sign*Apk`**。

**Q：构建找不到 Android SDK / `sdk.dir`？**
A：`local.properties`（从 `local.properties.example` 复制，**不入库**）设 `sdk.dir=D\:/Android/Sdk` 或设 `ANDROID_HOME`；`RepositoriesMode.FAIL_ON_PROJECT_REPOS`，依赖只走根 `settings.gradle` 镜像。

**Q：`maven.google.com` 不可达？**
A：`settings.gradle` 已把 Google 镜像指向 **阿里云 `maven.aliyun.com/repository/google` + `central` + `gradle-plugin`**，并保留 `google()`/`mavenCentral()`；无额外依赖下载（仓库已含 `app/libs/*.jar`）。

**Q：JDK 版本？Gradle 版本？AGP？**
A：**JDK 17**（文档；AGP 7.4.2 最低 JDK 11；本仓库以 17 验证）；**Gradle 7.6.1 wrapper**；**AGP 7.4.2**；**Java 8** 源/目标；**API 28**。版本号与仓库 `gradle-wrapper.properties`/`build.gradle`/`app/build.gradle` 一致。

**Q：安装报签名不一致 / `INSTALL_FAILED_UPDATE_INCOMPATIBLE` / `sharedUserId` 问题？**
A：必须**同平台签名**覆盖（`adb install -r -d`）；**签名或 `sharedUserId` 变更必须 `adb uninstall com.janeluo.launcher` 后重装（数据清空）**；升级 `versionCode` 需调高；**不要混用不同 keystore**。

**Q：设为默认桌面 / 如何回原车？**
A：应用内「设为默认桌面」（平台签名写系统首选，回读校验；失败回退系统选择器）或系统设置；**「切换回灵控球」**回退 `com.gwm.dynamiclauncher` 并清除开机抢占、写回 `home_widget_hvac_create=1`。

**Q：开机不自启？**
A：需 `RECEIVE_BOOT_COMPLETED` + `BootReceiver`；**仅用户点过「设为默认」（opt-in）才在开机重新申明 HOME 并拉起**；部分 ROM 需平台签名 + system uid。

**Q：车况/空调/胎压为空或「—」/置灰？**
A：车机 adapter 未连接、非平台签名、权限收窄、**车型不支持该键/function**、行驶/数据无效、模拟器；**不伪造**；可开**演示模式**（默认关，仅车机服务不可用时生效）预览。

**Q：空调写入失败/不生效？**
A：检查平台签名 + `CONTROL_CAR_CLIMATE` + `CAR_VENDOR_EXTENSION` + `WRITE_SECURE_SETTINGS`；功能通道 `press+release`；**回读确认超时回弹**；车型不支持置灰；行车中空调仍可用（不受驾驶锁）。

**Q：原车空调面板弹出？**
A：本桌面写 `home_widget_hvac_create=2` 屏蔽；原车灵控球等可能改写；可用 **hvacguard** 兜底；切回灵控球时写 1。见 `docs/design/hvac-panel-block-2026-11-15.md`。

**Q：媒体无数据/无控制？**
A：平台签名 `MEDIA_CONTENT_CONTROL`；或非平台签名开**通知使用权**（`MediaNotificationListener`，不读内容）；确认有活跃 MediaSession；原生 `MultiMediaManager` 可选。

**Q：地图/导航不显示地图纹理或回家公司不生效？**
A：需**高德车机版** `com.autonavi.amapauto` 及 `AutoSimilarWidgetService`/`JsonProtocolService`；缺席降级示意图 + Toast；地址需车机已设家/公司。

**Q：天气不显示？**
A：车机天气服务或联网 + 定位；缓存 2h；无数据「暂无天气」；HTTPS。

**Q：语音用不了？**
A：`RECORD_AUDIO` 运行时授权（system uid 不自动授予）；唤醒词原车引擎 + `WRITE_SETTINGS`；**云端 ASR/LLM 需网络 + 自备 key**（默认 SiliconFlow，可换 OpenAI 兼容）；未授权语音入口给提示；**不泄露 key**（脱敏/不记日志）。

**Q：模拟器能跑吗？**
A：**可编译安装**；但 `aptiv.core`/`android.car`/adapter/Aptiv/iFlytek/高德缺席时 **`LinkageError` 兜底降级**、车机能力空态；`SYSTEM_ALERT_WINDOW` 需 `appops`；1920×720 横屏；车机桌面核心仅真车完整生效。

**Q：怎么接二次开发 / 加卡片？**
A：`ui/widget` + `WidgetSpec`/`WidgetFactory`/`WidgetCard`；订阅 `EventCenter`/`EventConstant` + `DynamicInterface`；数据走 `DataHub` + `Bridge`/`adapter`；**不伪造数据**、不破坏事件码语义；**无第三方运行时**；**保持 Java 8 + API28**；布局写 `favorites`；**不要动与你无关的模块**。设计/API 见 `docs/design/*`、`docs/comet/specs/*`。

**Q：怎么调试？**
A：设置→诊断 **探针** + `ProbeServer`（127.0.0.1/局域网 `:18765` 起，**固定路径、扫码下载、勿在不可信网络开**）；`adb logcat`；**WiFi ADB 一键**（设置→诊断，`AdbWifiClient`，5555，**调试用后关闭**）；`VOICE_MOCK_TEXT`/`VOICE_WAKE`；Mock 语音端点；演示模式。**探针无鉴权，仅限本地调试。**

**Q：`hvacguard` 是什么？必须装吗？**
A：独立 targetSdk=22 守护小 APK，仅为无法直写的系统 uid 开发/模拟场景兜底；**主桌面 `sharedUserId=android.uid.system` + platform 签名下通常不需要**；provider `com.janeluo.launcher.hvacguard` `assert(2)`/`get`，**不暴露 `release(1)`**；不设 provider 权限而在 `call()` 校验「包名 + 同签名」；root/system/shell 放行诊断。

**Q：会不会修改车辆 / 原车数据？**
A：只调用车机**已暴露的合法接口**写空调/驾驶模式/座椅/显示等（需平台权限）；写 `Settings.System home_widget_hvac_create`、`def_vr_*`；**不刷写 ECU、不修改车辆固件**；布局/壁纸等为应用本地数据（`allowBackup=false`）。**仍建议在安全环境测试，风险自负。**

---

## 10. 参考文档与设计资产

- `docs/design/feature-design.md` / `page-design.md` / `ui-redesign-2026-11-06.md` / `api-inventory.md`（API 清单 + 事件/键表 + 权限附录 + 风险）/ `docs/design/sources/*`（原包逆向 + 车机环境事实 + 越野探针）/ `docs/design/*-2026-*.md`。
- `docs/comet/specs/*`、`docs/comet/archive/*`、`docs/analysis/*`（设计包/实现规格/验收，含 `h6-launcher`、`h6-launcher-apk`、`h6-launcher-polish`、`h6-floating-ball`、`h6-dock-pullup`、`h6-voice-assistant`、`h6-voice-overlay`、`h6-voice-realcar`、`h6-settings-page`）。
- `prototype/index.html`（1920×720 交互原型）；源码内 JavaDoc 注释；**以实际代码为准**。

---

## 11. 免责声明

- 本项目为**第三方个人/研究用途的车机桌面**，**非官方、与车企/安波福（Aptiv）/GWM/哈弗/原车软件及商标权利人无隶属或背书关系**；文中提及的车型、车机平台、系统服务、第三方应用、商标仅为技术事实说明。
- **安全第一**：本桌面与车辆控制相关能力**仅限在安全、停车或测试环境使用**；**驾驶中请勿操作**；应用已实现驾驶锁（>5 km/h 限制编辑/壁纸/部分设置，**空调除外**），但**不构成对驾驶安全的保证**。任何车机系统修改、签名、ADB、WiFi ADB、探针、语音车控、空调/车辆设置写入**均可能带来功能失效、数据丢失、系统不稳定、安全风险**，请自行评估。
- **需要 platform 签名 + `android.uid.system` + 车机原车服务**；这意味着对车机系统的高权限访问。**刷入/安装可能破坏原车桌面或系统**，**可能导致车机无法启动、保修/责任问题**；请**备份数据、保留原车回退（灵控球）路径**，知道如何 `adb uninstall` / 恢复原车。**任何“刷机/改系统”请遵循车机制造商与法律法规。**
- **数据**：车机数据仅本地展示；**不伪造**；缺失显示空；**语音云端**仅在用户配置后向**用户选择的端点**发送数据；**API key 本地明文存储，界面/日志脱敏，请自行保管，勿提交**；探针/WiFi ADB **无鉴权，勿在不可信网络开启**；`allowBackup=false`；**本应用不承诺数据安全/隐私合规**。
- **车型/固件**：功能以车机实际固件与车型配置为准；**不保证在所有车型/配置/固件/模拟器上均可用**；未确认能力不视为已支持。
- **无担保**：本软件按“**现状**”提供，**不附带任何明示或默示担保**（适销性、特定用途、非侵权、可用性、安全性、正确性等）；**作者/贡献者不对任何直接/间接损失、车辆损害、人身伤害、数据丢失、责任负责**；**使用者自行承担风险**。
- **未实现**：见第 8 节；**不要将设计文档中的“可选/本期不做/留接口/未实现”误认为已实现**。
