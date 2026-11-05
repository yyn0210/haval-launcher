# 目标

为哈弗三代 H6（APTIV GWM V3 车机）设计一个新车机桌面（launcher）：以**小组件体系**与**自定义壁纸**为核心功能，其余功能对标市面上主流车载桌面（鸿蒙座舱、理想、特斯拉等，风格待用户确认）。本 change 交付**功能设计与页面设计**：功能清单 + 小组件框架设计 + 页面/交互设计 + API 提取清单（API 从 `com.gwm.dynamiclauncher-2.1.046800.apk` 逆向提取，作为设计的可行性依据）。

已查明环境事实（来源见 Source coverage）：

- 车机：APTIV GWM V3 平台（Renesas R-Car + APTIV 服务），Android 9（API 28），多屏（仪表 + 中控），中控屏 **1920×720**（实车截图实测）。
- 当前 HOME 为 `com.gwm.dynamiclauncher`（灵控球）的 `DynamicLauncherActivity`（声明 `category.HOME` / `LAUNCHER_APP`）；系统存在 `com.gwm.app.gwmscenelauncher.CHANGE_HOME_COMPONENT` 广播可切换 HOME 组件。
- 灵控球包 `sharedUserId=android.uid.system`、platform 签名；用户已持有 platform 签名密钥与整套 smali 构建/回编工具链（`analysis/lingkongqiu/`）。
- 已知可复用桥接：EventCenter/CenterManager 事件通道（520/521/522、0x208 媒体、0x20a 进度）、`WidgetMediaManager`、`MediaManager` 分品牌 Actor（MediaV3Actor/MediaV3HyActor/MediaV3EActor，按 `VehicleV3Manager.getSPartNumber()` 选择）、`com.gwm.android.adapter.permission.GET_DATA/SET_DATA` 车载数据适配权限、VHAL 2.0（`android.hardware.automotive.vehicle@2.0-service.aptiv`）、`LauncherProvider`（`com.gwm.dynamiclauncher.settings`）设置存取、华阳参考包内 `CardDesktopWallpaperBridge` 车机壁纸桥。

# 范围

## 目录结构

### 新建

- docs/design/ — 设计交付物目录
  - feature-design.md — 功能设计：小组件框架（组件清单/尺寸/数据绑定/API 映射）、自定义壁纸系统、其余桌面功能（Dock、应用抽屉、负一屏等）设计
  - page-design.md — 页面设计：信息架构、各页面 1920×720 布局规格、交互流程与状态说明
  - api-inventory.md — API 提取清单：从 APK 提取的每个 API 的来源位置（类/方法/事件通道）、用途、调用方式、权限要求与可行性结论
  - sources/ — 逆向提取记录（Source coverage 完整覆盖的原始事实，Shape 期已产出：extraction-media/vehicle/framework/features.md、environment-facts.md），Build 期汇编为 api-inventory.md 并可修订
- prototype/ — HTML 高保真原型（Q2 已确认交付；含 index.html 及各页面，浏览器 1920×720 可交互预览）
- prototype/assets/ — 原型用图片/图标资源（含设计占位壁纸）

### 修改

无（本 change 为纯新增设计产物，不改代码）

### 删除

无

### 明确不建

- Android 工程与 APK 编译产物 — 实现属后续 change，本 change 只做设计与 API 提取清单
- 服务端/在线内容服务（主题商店、在线壁纸库后端）— 桌面设计仅覆盖车机端能力
- 仪表屏（副屏）界面设计 — 仅设计中控主屏 1920×720

## Source coverage

覆盖边界（用户指定）：

1. **`com.gwm.dynamiclauncher-2.1.046800.apk`**：仅覆盖"桌面功能设计所需的、可提取复用的 API 面"——组件清单（activity/service/provider/receiver）、事件通道、数据/媒体/壁纸/导航/车况相关桥接类与权限。**不**逐字节覆盖包内全部资源（图片、so、多语言包、第三方 SDK 内部实现）。
2. **`4038-usb` 刷机包**：仅覆盖"运行环境事实"——Android 版本、硬件/系统服务、HOME 机制、签名体系、预装桌面相关应用。**不**逆向全部系统应用。
3. 辅助背景材料（不作为需求来源，仅事实参考）：`灵控球-加QQ音乐酷我-说明.md`、既有 dexdump/manifest 分析产物、实车截图。

| 来源条目与位置 | 读取状态 | 需要保留的内容 | Spec 位置 | 验收 ID | 覆盖状态 | 理由或替代关系 |
| --- | --- | --- | --- | --- | --- | --- |
| S1：APK AndroidManifest（组件、权限、provider、HOME 声明） | complete | 组件清单、HOME/CHANGE_HOME_COMPONENT 机制、GET_DATA/SET_DATA 等权限面 | specs/h6-launcher/spec.md §2 环境与约束 | A4, A5 | covered | 已从 manifest dump 完整读取（extraction-framework.md §8） |
| S2：APK 媒体链路（MediaManager、WidgetMediaManager、EventCenter 520-522、MediaSource、Radio、LyricManager、MultiMediaManager） | complete | 媒体小组件可绑定 API：MediaBean 字段、事件 key 20/21/22/23/26/28、控制 setValue key 0/5/6/7/8/10/12/17、音源列表/图标、歌词、收音机 | specs/h6-launcher/spec.md §4 小组件-API 映射 | A1, A4 | covered | 全量 dexdump 提取完成，见 sources/extraction-media.md |
| S3：APK 事件与数据桥（CenterManager type 1/2/3/4/6/9、EventConstant 事件码总表、VehicleV3Manager、GwmAdapterClient 249 个 car.* key、smartdata AIDL、蓝牙 HFP/PBAP、Car API） | complete | 车况信号清单与取数路径（车速/续航/SOC/里程/胎压/温度/门窗/电话）、事件总线架构 | specs/h6-launcher/spec.md §4 小组件-API 映射 | A1, A4 | covered | 全量 dexdump 提取完成，见 sources/extraction-vehicle.md |
| S4：APK 壁纸/主题能力（thememanager 壁纸商店、WallpaperDeskView 自绘层、ActiveWallpaperProvider、Static/DynamicWallpaperService、USB 导入、裁剪、多屏 displayId） | complete | 自定义壁纸实现路径：应用内自绘壁纸层 + Room 持久化 + Provider 跨进程 + USB/本地来源；确认本包无华阳壁纸桥 | specs/h6-launcher/spec.md §5 壁纸系统 | A2, A4 | covered | 全量 dexdump 提取完成，见 sources/extraction-framework.md §1-2 |
| S5：APK 桌面框架与其余功能（卡片框架 ICard/CardContainer/ICardSizeMode、LauncherProvider 三表、卡片清单、AppList/最近应用、Dock/快捷方式、屏保、导航/天气/时钟/语音/场景/车控入口、多屏） | complete | 卡片宿主协议、网格/尺寸模型、布局持久化、各功能域 API 可行性分级 | specs/h6-launcher/spec.md §3 §4 §6 | A1, A2, A4 | covered | 全量 dexdump 提取完成，见 sources/extraction-framework.md §3-7、extraction-features.md |
| S6：刷机包环境事实（Android 版本、品牌、init.rc 服务、VHAL、预装 launcher、签名、HOME 机制） | complete | 环境约束：Android 9/API 28、APTIV/Renesas 服务清单、VHAL 2.0、HOME 机制、platform 签名/密钥、实车 ADB | specs/h6-launcher/spec.md §2 环境与约束 | A5 | covered | manifest + init 服务表 + 说明.md 实测交叉验证，见 sources/environment-facts.md |
| S7：灵控球-加QQ音乐酷我-说明.md（背景材料） | complete | 媒体链路事实、Actor 分品牌机制、构建工具链位置 | —（作为设计输入，不直接进 Spec 正文） | — | background | 佐证材料，非需求来源 |
| S8：实车截图 test_v6_1.png 等（背景材料） | complete | 中控分辨率 1920×720 | specs/h6-launcher/spec.md §2 环境与约束 | A5 | background | 事实佐证 |
| S9：用户参考截图 D:\h6vm\_b1.png（原车桌面，存档 sources/ref-original-launcher-left-dock.png） | complete | 原车桌面形态：左侧竖向 dock（车辆/导航/音乐/全部应用四按钮）+ 桌面右区内嵌空调控制区（A/C 开关、温度+调节、风量等级、座椅加热通风）；据此在新桌面底部 Dock 增加空调控制按钮与桌面内空调快捷面板 | specs/h6-launcher/spec.md §3.4 Dock 空调快捷面板、§4 页面 P7 | A1, A2, A3 | covered | 用户新增需求来源（2026-11-04），目标周期 2 补充 |

提取产物（边界内全部来源条目的逐项记录）：`docs/design/sources/extraction-media.md`（S2）、`extraction-vehicle.md`（S3）、`extraction-framework.md`（S1/S4/S5 框架与壁纸部分）、`extraction-features.md`（S5 功能域部分）、`environment-facts.md`（S6/S8）、`ref-original-launcher-left-dock.png`（S9）。设计期（Build）据此撰写正式 `docs/design/api-inventory.md`。

# 非目标

- 不实现 Android 工程、不产出可安装 APK（后续 change 处理）。
- 不修改车机固件、不刷机。
- 不设计仪表屏/副屏界面。
- 不做需要外部服务端支撑的在线功能（主题商店后端、云端壁纸库）。
- 不替换/破坏原车功能（导航、空调、360 等系统页面的设计不在范围内，仅设计桌面与其入口）。

# 验收示例

- A1（功能设计）：`docs/design/feature-design.md` 完成小组件框架设计——给出组件类型清单、尺寸/网格规范、每个组件的数据绑定到 S2/S3/S5 提取的具体 API（类/方法/事件通道），并覆盖自定义壁纸系统设计（来源：用户需求"小组件、自定义壁纸"）。
- A2（页面设计）：`docs/design/page-design.md` 覆盖桌面主页、小组件编辑态、壁纸设置页、应用抽屉/Dock 等全部核心页面，每个页面含 1920×720 布局规格与交互说明。
- A3（高保真原型，Q2 已确认交付）：`prototype/` 在浏览器 1920×720 视口下可打开，覆盖 A2 全部核心页面，具备基本可交互性（页面切换、小组件编辑模拟、壁纸切换模拟）。
- A4（API 提取清单）：`docs/design/api-inventory.md` 按功能域列出提取的 API，每条含来源位置（类/方法/dex/事件通道）、用途、调用方式、权限要求，并与 S1–S5 覆盖表逐项对应。
- A5（环境约束）：设计文档中环境约束章节完整记录 Android 版本、分辨率、HOME 切换机制、签名要求，且每条事实标注来源（刷机包/manifest/实车验证）。

# 约束与不变量

- 目标环境：Android 9（API 28），中控 1920×720，横长屏；设计稿与原型必须按该分辨率与安全驾驶可视性（大字号、高对比、低操作层级）执行。
- 所有小组件/壁纸功能设计必须落到 S2–S5 提取出的真实 API 或 Android 公共 API 上，不得设计无法落地的"理想功能"；不可行功能须显式标注风险或降级方案。
- 文档语言：中文。
- 设计需考虑与灵控球（当前 HOME）的共存/切换路径，保留可回退性。

# 决定

- 采用 Comet Native 工作流，change 名 `h6-launcher-design`，当前工作区（current，无 Git 仓库）。
- 本 change 只交付设计产物；实现（Android 工程）为后续 change。
- 覆盖边界按上文 Source coverage 中用户指定口径执行（APK 只覆盖功能设计相关 API 面，刷机包只覆盖环境事实）。
- Q1（已确认）：实现形态 = **全新独立 APK**——新写 Android 9 原生桌面应用，platform 签名安装，API 按逆向提取的桥接（EventCenter/VHAL/adapter）接入；设计文档以此为技术假设。
- Q2（已确认）：交付物 = **设计文档 + HTML 高保真原型**——prototype/ 交付 1920×720 可交互原型，A3 验收生效。
- Q3（已确认）：与原桌面关系 = **可切换 HOME**——新桌面注册 HOME（CHANGE_HOME_COMPONENT 机制），与灵控球互切、可回退；设计需包含切换/回退入口。
- Q4（已确认）：页面风格 = **鸿蒙座舱卡片风**——卡片化、大圆角、景深壁纸、服务卡片；单一参考，不混排其他风格。
- Q5（已确认，2026-11-04 修订；同日三次补充）：**底部 Dock 空调控制体系**——参考原车桌面（左侧竖向 dock + 桌面内嵌空调控制区，S9 截图）。①Dock 栏**默认内嵌空调快捷控制条**：主驾温度（−/数值/＋，步进 0.5）、副驾温度（−/数值/＋）、风量（−/等级/＋，1-7 级）、**内外循环按钮**（内循环↔外循环↔自动 AQS 循环切换）四组控件常驻；②点击「❄ 空调」按钮弹出**完整空调控制窗口**（A/C 总开关、主驾/副驾温度、风量、前/后除霜、座椅加热/通风、内外循环、跳转系统空调设置入口）；③快捷条与完整窗口共享同一空调状态、实时双向同步，A/C 关闭时两者一并置灰；控制映射 car.hvac.* SET_DATA 键、EventConstantV3 10053-10066（含 CYCLE/AQS）与 CTL-02 深链；空调为行车核心功能，不受驾驶锁限制。总体布局仍保持底部 Dock（不改左侧），原车左 dock 仅作交互参考。
- Q6（已确认，2026-11-04；同日修订为全高形态）：**导航大卡片**——导航小组件在 MEDIUM 简版外增加 **LARGE 全高大卡形态（6×4 = 902×496，LARGE 档纵向全扩）**，对标灵控球导航大卡（原包 `NaviV3View`/`NaviWidgetV3View` + `MapTextureView` 地图纹理视图，类名见 extraction-framework.md §4 卡片清单；实车形态见 S9 截图左球卡：整卡地图 + 发光转向箭头）。**任何时候整卡只显示地图**（沉浸式满卡地图纹理：导航态=简化路网+发光转向箭头+呼吸光环，未导航态=直行箭头路网示意），不设文字信息列；文字信息全部为**地图浮层**——导航态底部引导浮层（转向图+下一路名 `nextRouteName`、剩余距离 `residueDistance`、预计到达 `arriveTime`、车速 `vehicle_speed`/海拔事件76），未导航态底部地址浮层（家/公司地址 NAV-04 + 回家/去公司/搜索按钮 NAV-03 setValue(2,51/52/53)）；点击地图区经 NAV-05/06/07 唤醒地图应用；组件尺寸循环 MEDIUM↔LARGE(全高) 两档，空间不足保持原档。

# 未决问题

（无）
