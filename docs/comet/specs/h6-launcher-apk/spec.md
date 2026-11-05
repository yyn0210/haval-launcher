# 哈弗三代 H6 车机桌面 APK（com.janeluo.launcher）完整目标规格

capability: `h6-launcher-apk` — 本 change 交付已归档设计包（capability `h6-launcher`）的 **Android 实现**：可安装 APK 与其源码工程。需求基线 = docs/design/{feature-design,page-design,api-inventory}.md + prototype/ 原型；包名等关键决定见 brief「决定」。

## 1. 交付物与工程形态

| 交付物 | 路径 | 内容 |
| --- | --- | --- |
| Android 工程 | launcher/ | Gradle 单模块 `app`；Java + 纯 android.* 框架 API（零第三方运行时依赖，无 androidx/Compose） |
| APK 产物 | launcher/app/build/outputs/apk/ | 包名 `com.janeluo.launcher`，minSdk=targetSdk=compileSdk=28，platform 签名（debug/release 同钥） |
| 实车自测清单 | 交付说明 | 安装/设默认 HOME/联调验证命令清单（adb 192.168.40.161:5555） |

Scenario: 在本机（JDK 17 + D:\Android\Sdk，platform android-28）执行一次构建命令即可重复产出上述 APK；apksigner verify 确认签名证书为用户 platform 密钥；构建不依赖 workspace 外的可变状态（密钥路径经 gradle 属性注入，默认指向 analysis/lingkongqiu/tools/keys/）。验收：A1

Scenario: 工程分层与设计 §3 一致：ui（HomeActivity/Workspace/Dock/浮层）、widget（卡片框架与 9 类组件）、wallpaper（自绘壁纸层）、data（GwmAdapterClient/EventCenter/各 Bridge/DemoDataSource）、persist（favorites+壁纸两表）、service（LauncherService）；GwmAdapterClient 为整类移植（自包含、无 UI 依赖），其余桥接为自建同义层（键值/事件码沿用原包协议）。验收：A1

## 2. 环境与签名约束（不得违背）

Scenario: 仅使用 Android 9（API 28）可用 API——不引用 API 29+ 类与方法；1920×720 横长屏布局（12×4 网格，cell 137×134/格距 16/左右边距 48，底部 Dock 区 96 高〔y624..720〕，无左侧栏，以运行时密度取整为准）；Manifest 声明 category.HOME+LAUNCHER_APP、签名级权限（GET_DATA/SET_DATA、MEDIA_CONTENT_CONTROL、QUERY_ALL_PACKAGES、RECEIVE_BOOT_COMPLETED、FOREGROUND_SERVICE 等，对齐 api-inventory 附录 C）、authorities `com.janeluo.launcher.settings`、权限族 `com.janeluo.launcher.permission.*`；不加 sharedUserId。验收：A1

Scenario: Android 9 限制替代方案落地：无系统深色模式→壁纸取色双 token + 手动三态；无 scoped storage→直接文件路径（/gwm 目录规范）；Palette→同义自实现（顶部条主色 + 全图亮度）；Car API/android.car、aptiv.core 类库等编译期不可得类一律反射访问 + 运行期探测，缺席时降级不崩溃。验收：A1 A8

## 3. 数据桥与总线

Scenario: 进程内 EventCenter 总线实现 EventInterface#getAcceptIds/onReceive 协议，事件码沿用 EventConstant（媒体 20/21/22/23/26/28、520-523；导航 66/70/72/76/718/719/2022；天气 2016-2018；连接 310；V3 HVAC 10053-10066 等，见 api-inventory 附录 A）；CenterManager 同义分发层按 type 1/2/3/4/6/9 路由；DynamicInterface getValue/setValue(I,I,Object) 协议同签名。验收：A3

Scenario: GwmAdapterClient 连接 `com.gwm.intent.action.ADAPTER_SERVICE_START`（及 gwm.android.intent.action.START_ADAPTER_SERVICE）服务，支持 getData/setData/registerDataChangeListener（car.* 键，附录 B 键表）；启动探测（连接回调）驱动 R1 降级：绑定失败→车况类组件画廊置灰+提示，已上屏组件进入失败态；媒体链路按「WidgetMediaManager 语义→MultiMediaManager（反射，uses-library 缺席降级 MediaSession 兜底）」实现，控制键 5/6/7/8/10/12/17、查询 (1,1)(1,2)(1,18)(1,29)。验收：A3 A8

Scenario: HvacBridge 收敛 car.hvac.* 写入（power_mode/fan_speed/driver(_stepless)/passenger_temperature、comfort 座椅通风、light_setting）与 V3 事件 10053-10066 回读；所有写入走「读取-回读-确认」闭环：setData 后 300ms loading，仅当订阅回读值生效才变更 UI，超时/失败回弹并 Toast。验收：A5 A8

Scenario: NaviBridge 订阅 TBT 数据（NAV-02 TBTHmiData 语义：img/nextRouteName/residueDistance/arriveTime）、家/公司地址（NAV-04）、海拔事件 76；发起导航 setValue(2,51/52/53)；地图唤醒按 NAV-05（NaviAgentManager AIDL 反射探测）→NAV-07（高德 AUTONAVI_STANDARD_BROADCAST_RECV）→Toast 标注降级链。SysBridge 覆盖时钟广播（TIME_TICK/TIME_SET/TIMEZONE_CHANGED + time_12_24）、连接态（事件 310）、车速驾驶锁（car.basic.vehicle_speed，无数据时演示模式可模拟）。验收：A3 A5 A7

Scenario: DemoDataSource 仅在「车机服务不可用 ∧ 演示模式开启（P6，默认关）」时生效，字段名/单位与 api-inventory 一致（remain_odometer、cur_battery_power_percentage、nextRouteName、driver_temperature 等），组件带演示标识；任一真实服务恢复连接即切换真实数据源。验收：A5 A8

## 4. 主页框架与页面（P1/P2/P3/P5/P6）

Scenario: 主页 12×4 网格（cellX 0-11/cellY 0-3），档位 SMALL 2×1(290×134)/MEDIUM 4×2(596×284)/LARGE 6×2(902×284)/LARGE 纵扩 6×4(902×584)/WIDE 12×1(1820×134)；底部 96px 紧凑 Dock（应用/语音/编辑/设置 + 空调快捷条 + 页指示器，栏体 72 高居中，不显示英文键标注行；无左侧栏）；默认第 1 页布局 = 车辆信息条 WIDE(0,0,12,1) + 媒体 LARGE(0,1,6,2) + 导航 MEDIUM(6,1,3,2) + 天气 MEDIUM(9,1,3,2) + 时钟(0,3,2,1)/胎压(2,3,2,1)/蓝牙(4,3,2,1) + 最近应用(6,3,4,1)；支持多页（左右滑动 320ms、视差 0.6、页指示器点按直达、拖卡至边缘 300ms 翻页、空页自动删除）。验收：A3

Scenario: 布局持久化 favorites 同构表（_id/screen/cellX/cellY/spanX/spanY/itemType/widgetType/title/intent/icon/del 等，authorities com.janeluo.launcher.settings），编辑完成/删除/缩放即写库；进程重启与开机后布局、当前页、壁纸、设置全部保持。验收：A3

Scenario: 编辑态（P2）：长按空白 800ms 或底部 Dock「编辑」进入；卡片 0.96 缩放+抖动、左上 ×（热区 72）、右下 ⤡ 档位循环（受限组件锁档）、拖拽半透明跟手+目标格高亮（碰撞推挤）、拖至顶部移除热区删除；「添加小组件」打开 P3 画廊（Tab：推荐|车辆|媒体|信息|快捷；4 列预览卡 420×220 + 尺寸标签 + 已添加角标；添加落至当前页首个空位，无空位自动新页）；「完成」退出并写库。行驶锁（车速>5km/h）禁入。验收：A4

Scenario: 应用抽屉（P5）：全屏浮层（y40..720，不覆盖状态栏）、顶部搜索框（弹系统输入法）、页签 最近|常用|全部、网格 8 列（图标 72+名称 18px）、长按菜单（设为常用/添加到桌面〔写 favorites〕/应用信息）；数据源 LauncherApps+前台回调（最近应用语义对齐 APP-03/04）；访客受限时显示提示空态。验收：A4

Scenario: 桌面设置菜单（P6，底部 Dock ⋯ 弹出 360px 卡片，卡片锚定左下）：「切换回灵控球」（发送 CHANGE_HOME_COMPONENT 指向 com.gwm.dynamiclauncher/.ball.ball.DynamicLauncherActivity；无响应 800ms → 引导系统默认桌面对话框）、「演示模式」开关（默认关）、「布局重置」（恢复默认布局，行驶中禁用）、「关于」（版本信息）；首次启动引导「设为默认桌面？」对话框。验收：A2

Scenario: 页面视觉按 page-design §2-3 执行：状态栏区 0-40 不被浮层覆盖、浮层自内容区上沿展开圆角 32 毛玻璃（全屏抽屉/画廊覆盖底栏）、z-order 壁纸<卡片<底部 Dock<浮层<编辑控件<Toast、色彩 token 双模式、字阶（主 28-30/辅 18 最小、时钟 64）、卡片圆角 24（小卡 20）、点击目标 ≥72×72。验收：A3 A8

## 5. 小组件（9 类）

Scenario: 媒体组件（LARGE 6×2 默认/MEDIUM 简版）：封面 176×176 圆角 16、标题/歌手/音源名+图标/收藏、进度条 1s 节流推进（事件 522）、播放/暂停/上一曲/下一曲、进度拖动 setValue(1,10)、音源列表弹窗（key 26 + 主动 (1,18)）、点封面 startMediaApp(1,0)；LARGE 含歌词逐行（key 28）；无活跃音源→最近数据灰显 + 「打开音乐」。验收：A3

Scenario: 天气（MEDIUM，SMALL 精简=现象+温度）：城市/现象图标/当前温/最高最低/空气质量/预警；事件 2016/2018 订阅；点卡→本地渲染详情面板（逐小时/三日，WeatherHourBean/RecentBean 字段）；无数据→「暂无天气」占位。时钟（SMALL）：HH:mm 64px + 日期星期、12/24h 跟随 time_12_24、点击跳系统时间设置。验收：A3

Scenario: 车辆信息（WIDE 12×1）：外温/续航（PHEV 电+油双条 remain_odometer/electric_mode/fuel_mode）/SOC/总里程/小计+能耗/档位，段距 48、图标 32；键不可订阅或 isSupport 否→该项隐藏不留空位；点击跳 gwm://vehicle 深链（CTL-01，缺席 Toast）。胎压（SMALL）：四轮胎压+胎温、异常高亮（tirepress/tiretemp_warning）、点击详情浮层；无 TPMS→画廊置灰。蓝牙（SMALL）：连接态+设备名（type=6 事件 310）、点击跳系统蓝牙电话页。快捷开关（SMALL 可多实例）：4 项可配（除霜/座椅加热/氛围灯/方向盘加热等），点按写 CTL-04 键并走回读闭环，isSupport 否不显示。验收：A3 A5

Scenario: 最近应用（SMALL/MEDIUM）：最近 6-8 个横排（LauncherApps 前台回调），点击启动；导航 MEDIUM 简版：转向图 96×96+路名 28px+距离/ETA 22px+回家/去公司/搜索三键 72×56（setValue(2,51/52/53)），未导航显示家/公司地址。全部组件具备加载骨架（800ms shimmer，超 3s 转失败）、失败（⚠+最近数据灰显+重试）、空态三态。验收：A3 A8

## 6. 自定义壁纸系统

Scenario: 壁纸自绘层（WallpaperLayer）位于 z0，不依赖系统 WallpaperManager；切换 480ms 淡入淡出；数据存 SQLite 两表同构 thememanager（wallpapers[id,title,path,previewPath,type,source,del] + active_wallpaper[screenId,path,previewPath,type]）；z-order 与编辑态 10% 暗化遮罩符合设计 §6.2。验收：A6

Scenario: P4 三步流程：来源页（内置|车机图片|U 盘三 Tab；内置 ≥8 张 1920×720 比例〔深×3 浅×5〕网格缩略 420×236 选中蓝描边；U 盘未插显示空态+USB_DEVICE_ATTACHED/MEDIA_MOUNTED 监听提示）→ 裁剪页（1920:720 固定框拖动/双指缩放/旋转 90°/取消|设为壁纸）→ 预览页（叠加当前桌面实时所见即所得 + 应用|重选）；应用后 Toast「壁纸已更新」；行驶中可浏览不可应用。验收：A6

Scenario: 取色与深浅色：应用壁纸后提取顶部 1920×120 主色供状态栏着色建议、按全图亮度自动判定亮/暗模式并热切换全套 token（卡片底/描边/文字/强调色/Dock 底，双模式值按 page-design §3.1）；P4 ⚙ 提供三态覆盖（自动/浅/深）与轮播开关（关/30 分钟/每天，默认关）；重启后壁纸与模式保持。验收：A6

## 7. 空调双层体系（底部 Dock 快捷条 + P7 完整面板）

Scenario: 底部 Dock 空调快捷控制条常驻（单行 72 高；主驾温度 −/24.0°/＋、副驾温度 −/＋、风量 −/阶梯条/＋、内外循环单键三态 内循环→外循环→自动 AQS，按钮 38×38 圆角 12、点击目标满足 ≥72 热区）＋「❄ 空调」按钮；不在 Dock 显示英文键标注行（2026-11-05 用户修订）；A/C 关闭时快捷条置灰（opacity .38）。验收：A5

Scenario: P7 完整面板（720×496，底部 Dock 上方右侧展开 y112/x1152、圆角 24 毛玻璃、240ms 上滑渐显、点外部关闭）：A/C 总开关（power_mode/10053）、双区温度大数字 48px ± 64×64（17–32.5℃ 步进 0.5）、风量 7 方块 48×32（fan_speed/10056）、前/后除霜开关（10059 + CTL-04，互斥提示）、座椅加热/通风三档循环（10065 + comfort 键）、内外循环三段选择器（CYCLE/AQS）、底部「⚙ 空调设置 ›」深链 com.gwm.app.hvac（CTL-02，缺席 Toast）。验收：A5

Scenario: 双层共享同一 HvacState 状态模型：任一侧调整温度/风量/循环，另一侧 150ms 内一致；A/C 关闭时两层一并置灰（仅 A/C 开关与设置入口可用）；行驶态两层正常可用（不受驾驶锁限制）；模拟器（演示数据源）下验证同步与「读取-回读-确认」闭环全链路。验收：A5

## 8. 导航 LARGE 全高大卡（Q6）

Scenario: 导航组件编辑态 ⤡ 在 MEDIUM↔LARGE(6×4=902×584) 两档循环，空间不足保持原档并 Toast 提示；LARGE 任何时候整卡只显示沉浸式地图（降级渲染=深色夜景底图+简化路网/楼块示意+发光转向箭头 11px 描边 #6aa2ff+呼吸光环 2.2s；导航态随 TBTHmiData.img 左转/右转/直行，未导航态=直行箭头），不设文字信息列；真机存在地图纹理通道（MapTextureView/NaviAgentManager 探测成功）时以纹理承接，桌面侧仅做宿主与点击透传。验收：A7

Scenario: 浮层（同位置切换，玻璃拟态深底 rgba(7,13,24,.66)+blur+描边 圆角 18、左右缩进 14 距底 14）：导航态引导浮层=转向图 64×64+路名 30px+剩余距离/ETA 20px+车速/海拔 18px 右对齐；未导航态地址浮层=家/公司地址两行 20px（NAV-04）+ 回家/去公司/搜索三键 52px 高（setValue(2,51/52/53)）；点击地图区走 NAV-05→NAV-06→NAV-07 唤醒链，未接通时 Toast 标注唤醒语义。验收：A7

## 9. 状态反馈与驾驶安全

Scenario: 全局反馈按 page-design §6：卡片骨架 shimmer 800ms/超 3s 失败态、车控写入 loading 300ms→回读确认、Toast 底部 y≈520 居中 ≤600×64 圆角 32 且 2.5s 消失；驾驶安全按 §7：最小字号 18px、点击目标 ≥72×72（含间距）、车速>5km/h 禁用编辑态/壁纸裁剪与应用/布局拖拽/布局重置/HOME 切换（置灰+首次点击 Toast「请停车后操作」）、单页可交互卡片 ≤8、文字对比度 ≥4.5:1、浮层不覆盖状态栏；行驶态空调面板与快捷条不受限。验收：A8

Scenario: 常驻与兼容：LauncherService 常驻（数据订阅/最近应用记录，FOREGROUND_SERVICE）；监听 DockReceiver 协同广播集（CLOSE_CUSTOM_VIEW/CLOSE_SYSTEM_DIALOGS/CHANGE_HOME_COMPONENT/DOCK_CLICK 等，SYS-03）；兼容 INSTALL_SHORTCUT/UNINSTALL_SHORTCUT 快捷方式广播（APP-05，含 com.android.launcher.action.* 兼容）；开机自启（RECEIVE_BOOT_COMPLETED）后恢复桌面状态。验收：A2 A8

## 10. 非目标（与 brief 一致）

场景卡、通知小组件、灵控球布局导入逻辑、在线服务端功能、视频动态壁纸、仪表屏/副屏、sharedUserId、CUSTOM 档位与插件化卡片、实车联调验收（用户交付后自测）。
