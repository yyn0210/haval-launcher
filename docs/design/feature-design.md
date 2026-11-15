# 哈弗三代 H6 车机桌面 · 功能设计（feature-design）

> 配套文档：[page-design.md](page-design.md)（页面设计）、[api-inventory.md](api-inventory.md)（API 清单，本文所有 API 映射引用其条目 ID）、[sources/](sources/)（逆向提取记录）。
> 技术假设（已确认）：全新独立 Android APK、platform 签名、注册 HOME 可与灵控球互切；风格对标鸿蒙座舱卡片风。

## 1. 概述与设计原则

**定位**：替换/并列于灵控球的个人化车机桌面，以"小组件 + 壁纸"为可定制核心，提供媒体、导航、车况等信息的一瞥式（glanceable）桌面体验。

**设计原则**
1. **一眼可读**：核心信息 1 秒可读，驾驶位主视角优先（左→右信息重要度递减）。
2. **卡片即模块**：所有内容以卡片（小组件）呈现，尺寸三档，网格自由排布，可增删移动。
3. **壁纸即个性**：全屏壁纸作为底层，卡片浮于其上，深浅色随壁纸自适应。
4. **数据可落地**：每个小组件只做有真实 API 支撑的功能（映射见 §5），不可行功能显式降级。
5. **可回退**：与灵控球 HOME 互切，随时回退，不破坏原车任何能力。

## 2. 环境与约束（每条标注来源）

| # | 事实 | 值 | 来源 |
|---|---|---|---|
| E1 | 车机平台 | APTIV GWM V3（Renesas R-Car + APTIV 服务），固件 4038-usb（CHWM_V3/V3_64/R7 分区） | 刷机包目录 |
| E2 | Android 版本 | Android 9（API 28） | 灵控球 manifest minSdk=targetSdk=28 + 实车实测（灵控球说明.md） |
| E3 | 中控分辨率 | **1920×720**（12.3" 横长屏，density 约 160-240，最终以实车 dumpsys 确认） | 实车截图 test_v6_1.png/v6-实车-封面正常.png（1920×720） |
| E4 | 多屏 | 仪表 + 中控（系统含 AptivMultiDisplayService、副屏判定 ScreenUtilKt） | init 服务表 + classes7 逆向 |
| E5 | 当前 HOME | com.gwm.dynamiclauncher/.ball.ball.DynamicLauncherActivity（category.HOME+LAUNCHER_APP） | manifest dump |
| E6 | HOME 切换机制 | 广播 com.gwm.app.gwmscenelauncher.CHANGE_HOME_COMPONENT | manifest + DockReceiver 逆向 |
| E7 | 签名体系 | AOSP platform 证书（sharedUserId=android.uid.system 先例）；用户已持 platform.pk8/x509.pem | 灵控球说明.md（v1-v7 覆盖安装实践验证） |
| E8 | 车型代码 | 哈弗 H6 = B06 系（B06/B06H/B06HEV/B06R），brand=APTIV → 媒体走 MediaV3Actor(partNumber=0) | VehicleV3Constant 逆向 + 4038 system.img 实测 |
| E9 | 实车调试 | WiFi ADB 192.168.40.161:5555 | 灵控球说明.md v5/v6 联调记录 |
| E10 | VHAL | android.hardware.automotive.vehicle@2.0-service.aptiv 存在；桌面生态经 GwmAdapterClient/android.car.* 取数 | init rc 清单 + 逆向 |

**Android 9（API 28）限制与替代方案**
| 限制 | 影响 | 替代方案 |
|---|---|---|
| 无系统深色模式（API 29+） | 桌面深浅色不能跟随系统设置 | 跟随壁纸亮度自适应（Palette 取色，参照原包 WallpaperDeskView#setStatusBarColor 机制）+ 手动切换开关 |
| 无 GestureNav/桌面 recents API 变化 | 无 | 车机无需 |
| 无 Bubbles/通知渠道增强 | 通知小组件 | NotificationListenerService（API 23+，可用） |
| 无 FileProvider scoped storage（API 29+ 强制） | 壁纸文件访问 | 直接文件路径（原包 FilePathUtil /gwm 目录规范） |
| Jetpack Compose 需 1.5 以下版本或 View 体系 | UI 技术选型 | 推荐 View 体系 + ConstraintLayout（与原包 Launcher3 血统一致，逆向参考代码可直接对照） |
| 无 overlay R 运行时权限细化 | 悬浮球能力 | SYSTEM_ALERT_WINDOW（签名级可获得） |

## 3. 总体架构

### 3.1 新 APK 模块划分

```
com.janeluo.launcher（正式包名，2026-11-05 用户指定）
├─ ui/                    桌面壳：HomeActivity(HOME) + Workspace(PagedView) + Dock + Drawer
├─ widget/                小组件框架：WidgetContainer/WidgetCard/BaseWidgetView + 各组件实现
├─ wallpaper/             壁纸系统：WallpaperLayer(自绘) + WallpaperRepo(Room) + UsbImporter
├─ data/                  数据桥层：AdapterBridge(GwmAdapterClient 移植) + EventBus(EventCenter 同义)
│                         + MediaBridge(type=1 语义) + CarBridge(android.car) + SysBridge(系统广播)
├─ model/                 首选方案：直接调用车机已装服务（adapter 服务/MultiMediaManager/DynamicService）
├─ persist/               LauncherProvider 同构（favorites 三表）+ 壁纸表
└─ service/               LauncherService（常驻，对齐原包 DynamicService 语义：数据订阅/保活）
```

**为什么直接调用而非移植类**：车机上已存在 adapter 服务、MultiMediaManager（uses-library aptiv.core）、DynamicService 等运行时（E5/E10）；新 APK 用 platform 签名（E7）即可绑定。原包中的键值语义（type/key、事件码、car.* 键）是协议，直接沿用，无需复制实现类；仅 GwmAdapterClient 客户端类建议整类移植（无 UI 依赖、自包含）。

### 3.2 与原包机制映射（对齐表）

| 能力 | 原包实现（逆向） | 新桌面方案 | api-inventory |
|---|---|---|---|
| 进程内事件 | EventCenter + EventInterface | 自建同名同义总线，事件码沿用 | EVT-01/02 |
| 数据分发 | CenterManager.onValueChange(type 1/2/3/4/6/9) | 自建 Dispatcher，type 语义一致 | EVT-03 |
| UI↔数据协议 | DynamicInterface.getValue/setValue(I,I,Object) | 同接口签名 | EVT-04 |
| 车况取数 | GwmAdapterClient + car.* 键 | 整类移植 + 同键订阅 | VEH-01~11 |
| 媒体 | WidgetMediaManager(type=1)→MediaV3Actor→MultiMediaManager | 同 key/事件码直连 MultiMediaManager | MED-02~06、MED-11 |
| 卡片宿主 | ICard/CardContainer/ICardSizeMode | WidgetCard 同构协议（SMALL/MEDIUM/LARGE） | WP-11~13 |
| 布局持久化 | LauncherProvider favorites 三表 | 自建同构 Provider（新 authorities） | WP-14 |
| 壁纸 | WallpaperDeskView 自绘 + Room + Provider | 同方案复刻 | WP-01~07 |
| 应用列表 | LauncherApps + TopActivityService + AppRecentUseManager | LauncherApps + 前台 callback 同义实现 | APP-01~04 |
| HOME 协同 | DockReceiver 广播集 + CHANGE_HOME_COMPONENT | 监听同一广播集 | SYS-02/03 |

## 4. 小组件框架设计

### 4.1 网格与尺寸（1920×720）

```
┌──────────────────────────────────────────────────────────── 1920 ────────────────────────────────────────────────────────────┐
│ 状态栏区（系统渲染，桌面提供取色） 0-40px                                                                                    │
├──────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
│  边距 48px   网格区（12 列 × 4 行，格距 16px）                                                          边距 48px  │
│  单元格：宽 (1920-48*2-16*11)/12 = 137.33 → 定为 137px（12×137+11×16=1820，余 4px 并入右边距）；高 (720-40-88-96-16*3)/4 = 111 → 定为 112px │
│  （88=顶部信息条留白，96=Dock 高度；实现时以 density 取整为准）                                                              │
├──────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┤
│ Dock 区（常驻底部，高 96px + 安全边距）                                                                                      │
└──────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┘
```

- 网格：**12 列 × 4 行**（与原包 spanX/spanY 语义兼容，cellX 0-11、cellY 0-3）。
- 尺寸档位（对齐原包 ICardSizeMode，WP-13）：

| 档位 | 占格 (spanX×spanY) | 像素（含格距） | 适用 |
|---|---|---|---|
| SMALL 小 | 2×1 | 290×112 | 时钟、胎压、蓝牙、快捷开关 |
| MEDIUM 中 | 4×2 | 596×240 | 天气、导航简版、车辆续航、应用列表(横排) |
| LARGE 大 | 6×2 | 902×240 | 媒体、场景卡组 |
| LARGE 纵扩（全高） | 6×4 | 902×496 | 导航大卡（Q6，整卡沉浸式地图） |
| WIDE 全宽（LARGE 横扩） | 12×1 | 1920-96=1824×112 | 车辆信息条（速度+续航+里程一行） |

> 原生卡片中还存在 2×2（MediaLargeCardView2x2）；新框架档位=小/中/大/全宽 四种，CUSTOM 档位（原包 ICardSizeMode.CUSTOM）本期不开放，留接口。

### 4.2 小组件生命周期与数据绑定协议

**状态机**：`IDLE → (bind) BOUND → (subscribe) ACTIVE → (编辑态) EDITING → (解绑) RECYCLED`

| 阶段 | 行为 | 对应原包语义 |
|---|---|---|
| bind | 创建视图、注入 WidgetContext（分辨率/主题/驾驶状态） | ICard#generateView（WP-11） |
| subscribe | 声明 `getAcceptIds()`（事件码列表）与 `dataKeys`（car.* 键列表），由 data 层统一注册 | EventInterface#getAcceptIds（EVT-02）+ registerDataChangeListener（VEH-01） |
| refresh | 收事件/键回调 → diff → 局部刷新（进度条 1s 节流） | onValueChange(type,key,values)（EVT-03） |
| action | 用户操作 → setValue(type,key) 或显式 Intent | DynamicInterface#setValue（EVT-04） |
| unsubscribe | 反注册，避免泄漏 | unregisterReceiver |
| edit | 进入编辑态：显示拖拽把手/删除/尺寸切换，数据订阅保持但暂停 action | CardContainer mEditMode（WP-12） |

**数据绑定声明式配置**（每个小组件一份）：
```kotlin
data class WidgetSpec(
  val type: WidgetType,            // MEDIA/NAVI/WEATHER/CLOCK/VEHICLE/TIRE/BLUETOOTH/APPLIST/QUICK/SCENE
  val events: IntArray,            // EventCenter 事件码（附录 A）
  val carKeys: List<String>,       // adapter car.* 键（附录 B）
  val query: List<Pair<Int,Int>>,  // 主动查询 (type,key)，如 (1,2) getMediaInfo
  val actions: Map<ActionKey, Pair<Int,Int>> // 操作映射，如 PLAY→(1,5)
)
```

### 4.3 编辑态

| 交互 | 行为 |
|---|---|
| 进入 | 桌面长按空白 800ms 或 Dock「编辑」按钮 → 所有卡片抖动 + 顶部出现「完成」 |
| 移动 | 长按卡片拖拽，网格高亮可放置区（占用检测，spanX/spanY 碰撞则推挤） |
| 缩放 | 卡片角部尺寸手柄，在小/中/大间循环（受限组件锁死档位） |
| 删除 | 拖至顶部「移除」热区（对齐原包 DeleteDropTarget 语义，WP-15）或卡片角部 × |
| 添加 | Dock「+」或编辑态「添加」→ 小组件画廊（page-design §5） |
| 换页 | 卡片拖至屏幕左右边缘 300ms 自动翻页 |
| 退出 | 「完成」或任意 HOME 键；布局写入 Provider（WP-14 三表语义） |
| 驾驶锁 | 车速 > 5km/h（car.basic.vehicle_speed，VEH-03）时禁入编辑态 |

### 4.4 布局持久化（对齐原包三表）

`favorites` 同构表（新 authorities `com.janeluo.launcher.settings`）：
`_id, screen, cellX, cellY, spanX, spanY, itemType(widget/shortcut/app), widgetType, title, intent, icon BLOB, del, profileId`
- 原包的 cardWidgets/dynamicCardWidgets（插件化卡片目录）合并为 `widgetType` 枚举 + 内置注册表（本期无插件化，留 itemType=PLUGIN 扩展位）。
- 迁移：提供「从灵控球导入布局」可选工具（读原包 `com.gwm.dynamiclauncher.settings/favorites`，WP-14——需原包数据格式兼容，风险项见 §9）。

## 5. 小组件清单（含 API 映射与可行性）

> 字段/单位与原型演示数据一致；可行性 A 直接复用 / B 需适配 / C 外部依赖 / D 权限受限（platform 签名满足）。

### 5.1 媒体播放（LARGE 6×2，MEDIUM 4×2 简版）
| 项 | 设计 |
|---|---|
| 展示 | 封面(cover)、标题(name)、歌手(singer)、进度 progress/duration(mm:ss)、播放态、音源名+图标、收藏态(collected)、（LARGE 含歌词逐行滚动 isSupportLrc） |
| 交互 | 播放/暂停/上一曲/下一曲；进度条拖动；点音源名→音源列表弹窗（含第三方：酷我/QQ 音乐，沿用「原生优先、MediaSession 兜底」经验）；点封面→startMediaApp；收藏 |
| API 映射 | 数据：MED-01/02/03（key 20/21/23/26/28）+ MED-06（事件 520/521/522）；控制：MED-04（key 5/6/7/8/10/12/17）；音源列表：MED-05/07/08；图标 MED-09/10；歌词 MED-14/15；兜底路径 MED-19 |
| 可行性 | **A**（链路已被灵控球 modding 实车验证；进度拖动需走 setValue(1,10)，WidgetMediaManager 未封装 setter，需 B 级适配） |
| 降级 | 无活跃音源时显示最近一次卡片数据（restoreLastCard 语义）+「打开音乐」引导 |

### 5.2 导航（MEDIUM 4×2 简版 / LARGE 全高 6×4 大卡〔Q6〕）
| 项 | 设计 |
|---|---|
| 展示 | **MEDIUM 简版**：转向图(img)+下一路名(nextRouteName)、剩余距离(residueDistance)、预计到达(arriveTime)；未导航时显示「回家/去公司」快捷 + 家/公司地址。**LARGE 全高大卡 6×4（902×496，对标灵控球导航大卡，原包 `NaviV3View`/`NaviWidgetV3View` + `MapTextureView`，实车形态见 S9 左球卡）**：**任何时候整卡只显示沉浸式地图**（导航态=简化路网+发光转向箭头+呼吸光环，未导航态=直行箭头路网示意），不设文字信息列；文字信息全部为地图浮层——导航态**底部引导浮层**（转向图+路名 30px、剩余距离/预计到达、车速 vehicle_speed、海拔〔事件 76 ALTITUDE〕），未导航态**底部地址浮层**（家/公司地址 NAV-04 + 回家/去公司/搜索三键） |
| 交互 | 点地图区（全卡即地图）→唤起地图（NAV-05 NaviAgentManager `doRequest(enterNavi)` / NAV-06 MapControl / NAV-07 高德 AUTONAVI_* / OPEN_MAP_PAGE 语义）；回家/去公司/搜索三键（MEDIUM 直排 / LARGE 地址浮层内）；编辑态 ⤡ 尺寸循环 MEDIUM↔LARGE(全高) 两档（空间不足时保持原档并提示） |
| API 映射 | NAV-01（事件 66-81/2022）+ NAV-02（TBTHmiData）+ NAV-03（setValue(2,51/52/53)）+ NAV-04（家/公司地址）；地图唤醒 NAV-05/06/07（MapTextureView 纹理由地图进程经 NaviAgentManager/高德协议推送，桌面侧仅做纹理宿主与点击透传） |
| 可行性 | **A**（事件/字段全量在包内，NaviV3View+MapTextureView 即原包大卡实现载体）；地图纹理/跳转 **B/C**（依赖高德车机版或 NaviAgentManager 通道存在） |
| 降级 | 地图通道不存在 → 地图区退化为静态路网示意 + 家/公司地址（R6）；仅事件无纹理时大卡仍可显示 TBT 引导信息列 |

### 5.3 天气（MEDIUM 4×2，SMALL 精简）
| 项 | 设计 |
|---|---|
| 展示 | 城市(cityName)、天气现象+图标(weather)、当前温(currentTmp)/最高最低(maxTmp/minTmp)、空气质量(air/airQuality)、预警(warnings)；SMALL 档仅现象+温度 |
| 交互 | 点卡片→详情面板（逐小时/三日，本地渲染） |
| API 映射 | WTH-01（事件 2016/2018）+ WTH-02/03（Bean）+ WTH-04（adapter 备份）；自取 WTH-05 |
| 可行性 | **A**（订阅即得）；无数据时 WTH-05 自取（需联网+定位）**B** |
| 降级 | 无网且服务无数据 → 显示「暂无天气」占位（emptyDataCode 语义） |

### 5.4 时钟（SMALL 2×1）
| 项 | 设计 |
|---|---|
| 展示 | HH:mm（大）+ 日期/星期；12/24h 跟随系统设置 |
| 交互 | 点→时间设置页（系统） |
| API 映射 | CLK-01（TIME_TICK/TIME_SET/TIMEZONE_CHANGED）+ CLK-02（time_12_24） |
| 可行性 | **A** |

### 5.5 车辆信息（WIDE 12×1 信息条 / MEDIUM 卡）
| 项 | 设计 |
|---|---|
| 展示 | 车外温度(outside_temp)、续航(remain_odometer，PHEV 分电/油)、SOC 电量、总里程(total_odometer)、小计里程(cur_journey_odometer)+小计能耗(avg_*)、档位(gear_status) |
| 交互 | 点→车辆设置页（CTL-01 gwm:// 深链）；长按切换显示项 |
| API 映射 | VEH-03~07、VEH-09、VEH-10（档位）、VEH-01 订阅 |
| 可行性 | **D→满足**（GET_DATA 签名级，platform 签名即得）；个别键车型不支持时按 VEH-14 isSupport 查询隐藏 |
| 降级 | 键不可订阅 → 项隐藏，不留空位 |

### 5.6 胎压（SMALL 2×1）
| 项 | 设计 |
|---|---|
| 展示 | 四轮胎压（kPa/bar 按系统单位）+胎温；异常胎高亮（tirepress/tiretemp_warning） |
| 交互 | 点→胎压详情浮层（四轮 + 状态历史） |
| API 映射 | VEH-08（tpms_status 系列）；V3 属性面 VEH-13 备份 |
| 可行性 | **D→满足**；注意 persist.vendor.gwm.cfg.tpms 配置探测（SYS-11） |
| 降级 | 车型无 TPMS → 画廊中该项置灰不可添加 |

### 5.7 蓝牙/电话（SMALL 2×1）
| 项 | 设计 |
|---|---|
| 展示 | 蓝牙连接态+设备名(BTConnectState/getBtDeviceName)；来电时全屏来电卡（号码 sys.tbox.cur_call_info） |
| 交互 | 点→系统蓝牙电话页；来电卡接听/挂断（系统接口） |
| API 映射 | CTL-06（SettingManager，事件 310）+ VEH-19（来电备份）+ APP-08（HFP 精细事件，可选） |
| 可行性 | **A**（状态）；来电卡 **C**（HFP adayo AIDL） |

### 5.8 应用列表/最近应用（MEDIUM 4×2）
| 项 | 设计 |
|---|---|
| 展示 | 最近应用横排 6 个（AppRecentUseManager 语义）+ 全部应用入口；或自定义常用应用 |
| 交互 | 点图标启动（LauncherApps.startApp）；长按设为常用 |
| API 映射 | APP-01/03/04 |
| 可行性 | **A**；互联应用（HiCar/EasyConn）联动置顶 **C**（APP-06/07） |

### 5.9 快捷开关（SMALL 2×1，可多实例）
| 项 | 设计 |
|---|---|
| 展示 | 空调除霜/座椅加热/氛围灯/方向盘加热等开关（可配置 4 项/卡） |
| 交互 | 点按即写车控键（setData） |
| API 映射 | CTL-04（car.hvac.*/car.light_setting.ambient_light.* 等 SET_DATA 键）+ VEH-14 能力查询 |
| 可行性 | **D→满足**（SET_DATA 签名级）；动作语义以「读取-回读-确认」闭环防误写 |
| 降级 | isSupport 为否 → 开关不显示 |

### 5.10 场景卡（MEDIUM 4×2，可选默认不装）
| 项 | 设计 |
|---|---|
| 展示 | 回家/公司/小憩/除雾等场景一键执行（对齐原包 13 张场景卡语义） |
| 交互 | 点→执行场景（写键 + 快照恢复，SceneManager 语义 SCN-03） |
| API 映射 | SCN-01~04 + CTL-04 |
| 可行性 | **B**（执行逻辑需按原包语义重写，工作量中等） |

### 组件-档位-默认布局建议（首页）
`车辆信息条(WIDE, 行0) + 媒体(LARGE 6×2, 行1-2 左) + 导航(MEDIUM 4×2, 行1-2 中) + 天气(MEDIUM 4×2, 行1-2 右) + 时钟(SMALL, 行3 左) + 胎压(SMALL, 行3) + 蓝牙(SMALL, 行3) + 最近应用(SMALL, 行3)`

## 6. 自定义壁纸系统

### 6.1 方案（复刻原包自绘路线，不依赖系统 WallpaperManager）

| 层 | 设计 | 原包参照 |
|---|---|---|
| 渲染 | 桌面最底层自绘 WallpaperLayer（Bitmap 渲染 + AlphaPager 淡入淡出切换动画） | WP-01 |
| 数据 | Room：`wallpapers(id,title,path,previewPath,type[image|video],source[builtin|local|usb],del)` + `active_wallpaper(screenId,path,previewPath,type)` | WP-04 |
| 来源①内置 | APK assets 预置 ≥8 张（含深色×3、浅色×5，1920×720 比例） | — |
| 来源②本地 | 车机图片目录（MediaStore 图片选择器） | WP-10 |
| 来源③U 盘 | 监听 USB_DEVICE_ATTACHED/MEDIA_MOUNTED 扫描 jpg/png/webp（>1920×720） | WP-03 |
| 裁剪 | 1920×720 固定比例裁剪（缩放+平移手势，参照 uCrop 交互） | WP-10 |
| 应用 | 选中→预览→应用（写入 active_wallpaper + 渲染层切换动画） | WP-02/08 |
| 状态栏取色 | Palette 取壁纸顶部 1920×120 主色 → 通知系统栏着色与前景色决策 | WP-06 |
| 深浅色 | 取壁纸全局亮度 → 卡片用「亮壁浅卡深字 / 暗壁深卡浅字」两套 token | 原包无，新设计（Android 9 无系统深色，见 §2 替代） |
| 轮播 | 多张壁纸按时间轮播（可选开关，默认关） | 新增 |
| 视频 | 动态壁纸（视频引擎）留接口本期不做（StaticWallpaperService 语义 WP-09） | WP-09 |

### 6.2 壁纸-卡片层级

z-order 自下而上：**壁纸层 → 网格/卡片层 → Dock → 状态栏（系统）**。卡片投影/毛玻璃规范见 page-design §3。壁纸与小组件互不干扰：编辑态壁纸加暗化遮罩（10% 黑）突出卡片。

## 7. 其余桌面功能

| 功能 | 设计 | API 映射 | 可行性 |
|---|---|---|---|
| **Dock（常驻）** | 左：应用抽屉（全部应用）、语音助手入口；中：**空调快捷控制条（Q5 三次补充：主驾/副驾温度 ±、风量 ±、内外循环按钮常驻，见 §7.1）**+「❄ 空调」按钮（打开完整面板）；右：编辑/壁纸/设置（弹出菜单）+ HOME 切换 | SYS-05(DOCK_CLICK VR-05)、SYS-02；空调见 §7.1 | A |
| **应用抽屉** | 全屏网格（图标+名），页签：全部/最近/常用；访客模式过滤 | APP-01/04、SYS-08（访客） | A |
| **最近应用** | 抽屉顶部横排 + 可选小组件 | APP-03 | A |
| **HOME 切换/回退** | Dock 设置菜单→「切换回灵控球」：发送 CHANGE_HOME_COMPONENT 或引导系统默认桌面对话框；首次安装引导设为默认 HOME | SYS-01/02 | A |
| **通知小组件（画廊可选）** | 未读通知列表（标题/应用/时间），点击跳转 | SYS-07 | D→满足 |
| **屏保联动** | 车机已装屏保服务（ScreenService）保持原行为；桌面不抢屏保 | SYS-05/06 | B（仅广播兼容，不自建屏保） |
| **驾驶模式适配** | 车速>5km/h：禁编辑态/壁纸裁剪/布局拖拽；键盘类操作引导「停车后操作」；**空调快捷面板除外（行车核心功能）** | VEH-03 | A |
| **快捷方式生态** | 监听原包 INSTALL_SHORTCUT/UNINSTALL_SHORTCUT 广播（兼容第三方现有投放） | APP-05、SYS-12 | A |
| **常驻服务** | LauncherService：数据订阅/最近应用记录/保活（对齐 DynamicService persistent 语义） | SYS-04 | A |

### 7.1 空调控制体系（Q5 · Dock 快捷条 + 完整面板双层，参考原车桌面内嵌空调区 S9）

**第一层：Dock 空调快捷控制条（默认常驻）**——高频控件免打开直接操作：

| 控件 | 行为 | API 映射（api-inventory） |
|---|---|---|
| 主驾温度 −/＋ | 步进 0.5，17-32.5℃ | `car.hvac.driver_temperature(_stepless)`；事件 10061 |
| 副驾温度 −/＋ | 同上 | `car.hvac.passenger_temperature`；事件 10062 |
| 风量 −/＋ | 1-7 级 | `car.hvac.fan_speed`；事件 10056 |
| 内外循环按钮 | 单键循环 内循环→外循环→自动 AQS | EventConstantV3 CYCLE / AQS |

**第二层：完整空调控制窗口**——点击 Dock「❄ 空调」在桌面内弹出（不离开桌面、行车可用）：

| 控件 | 行为 | API 映射（api-inventory） |
|---|---|---|
| A/C 开关 | 只开关压缩机，不影响其余控件（置灰判定见下） | 功能 2（AptivCarHvacFunction）/ `car.hvac.ac_enable` |
| 空调总开关 | 判定「空调是否开启」；关闭时温度/风量淡化，操作时先按一次总开关再执行 | 功能 7 / `car.hvac.power_mode`；事件 10007 |
| 主驾温度 +/- | 17-32.5℃，步进 0.5 | `car.hvac.driver_temperature(_stepless)`；事件 10061 |
| 副驾温度 +/- | 同步主驾或独立（SYNC 键） | `car.hvac.passenger_temperature`；事件 10062 |
| 风量等级 | 1-7 级方块 + 关 | `car.hvac.fan_speed`；事件 10056 (BLOWER) |
| **风向 / 吹风模式** | 自动 / 吹面 / 面+脚 / 吹脚 / 脚+霜 / 除霜 六段单选，点亮=ECU 回读值 | 功能 19（值型写入，`AIR_DISTRIBUTION_MODE_*`：0/1/2/3/4/7） |
| 前除霜 / 后除霜 | 开关，开启时互斥提示 | 事件 10059 (DEFROST) + CTL-04 |
| 座椅加热 / 通风 | 三档循环（关/1/2/3），chip 内三格档位条实时回显 | AptivCarSettingFunction 64-67（与库存 VehicleV3ActorSetting 同源）；回读优先此通道，原始属性仅兜底 |
| **内外循环** | 内循环 ↔ 外循环 ↔ 自动（AQS）三态 | EventConstantV3 **CYCLE** / **AQS**（10053-10066 系列） |
| 空调设置入口 | 跳转系统空调应用 | CTL-02（`com.gwm.app.hvac` + CLOSE_CUSTOM_VIEW） |

写入策略沿用 §5.9「读取-回读-确认」闭环：控件操作 → setData → registerDataChangeListener 回读生效后才变更 UI 状态，防误写。**两层共享同一空调状态模型并实时双向同步**（快捷条调整 → 面板数值一致，反之亦然）；语音 / 原车面板产生的改动由 2s 轮询回读并驱动面板回显（风向、座椅档位、除霜、A/C 均同源）。A/C 关闭只影响 A/C 按钮自身；空调总开关关闭只淡化温度/风量，其余控件保持可用（与原车组件一致）。可行性：**D→满足**（SET_DATA 签名级，platform 签名即得；V3 事件系列在 EventConstantV3 已定义）。降级：adapter 不可用时（R1）仅显示当前状态与系统空调设置入口。

## 8. 权限与签名

见 api-inventory 附录 C（权限汇总）。核心结论：新 APK 以 **platform 签名**（用户已持密钥，E7）+ 可选 `sharedUserId="android.uid.system"`；声明 `category.HOME`。**不加 sharedUserId 优先**（隔离崩溃域），仅签名级权限即可满足全部 D 级能力；若跨用户媒体控制（INTERACT_ACROSS_USERS）确需，再评估加 sharedUserId。

## 9. 风险与降级清单

| # | 风险 | 影响 | 缓解 |
|---|---|---|---|
| R1 | adapter 服务绑定失败/无权限（个别固件阉割） | 车况类小组件无数据 | 启动探测（connectServer 回调），失败→画廊置灰车况组件 + 提示；Car API（VEH-15/16）二路备份 |
| R2 | MultiMediaManager 需 uses-library aptiv.core，类库版本不匹配 | 媒体控制不可用 | manifest 声明 required=false + 反射探测；失败→仅显示（MediaSession 读取）不可控 |
| R3 | 第三方音乐（酷我/QQ）封面/歌词时序 | 媒体卡显示不全 | 沿用灵控球 v7 成熟方案：MediaSession 兜底 + 应用图标兜底 + 进度直发 |
| R4 | 原包 favorites 迁移格式差异 | 「导入灵控球布局」失败 | 迁移为可选工具，失败静默跳过并保留默认布局 |
| R5 | CHANGE_HOME_COMPONENT 广播语义被场景启动器独占 | HOME 互切不生效 | 兜底方案：系统默认桌面对话框（resolveActivity HOME）引导用户手选 |
| R6 | 高德/地图通道不存在 | 导航卡仅静态 | 降级显示家/公司地址 + 电话跳转 |
| R7 | 车型配置差异（B06 系分支） | 部分键不可用 | 全部能力走 VEH-14 isSupport 探测后显隐，不做死配置 |
| R8 | platform 签名审核/合规 | 无法分发 | 本项目为个人/定制用途，仅 adb 安装，不商店分发 |
