# 哈弗三代 H6 车机桌面（设计包）完整目标规格

capability: `h6-launcher` — 本 change 交付该桌面的**功能设计与页面设计包**（设计文档 + HTML 高保真原型 + API 提取清单）；Android 实现工程属后续 change。

## 1. 交付物构成

| 交付物 | 路径 | 内容要求 |
| --- | --- | --- |
| 功能设计文档 | docs/design/feature-design.md | 小组件框架、壁纸系统、其余桌面功能的完整功能设计 |
| 页面设计文档 | docs/design/page-design.md | 信息架构、页面清单、布局规格、交互流程 |
| API 提取清单 | docs/design/api-inventory.md | 按功能域整理的逆向 API 清单（从提取记录 sources/extraction-*.md 汇编为正式产物） |
| HTML 高保真原型 | prototype/ | 1920×720 可交互原型 |
| 提取记录（已产出，Build 期间可修订） | docs/design/sources/*.md | 逆向原始事实，作为 api-inventory 的依据 |

所有文档中文；技术假设 = 全新独立 Android 9 原生 APK、platform 签名、注册 HOME 并可与灵控球互切。

## 2. 环境与约束（不得违背）

Scenario: 设计文档含环境约束章节，逐条记录：中控 1920×720（12.3" 横长屏）、Android 9（API 28，禁用 Android 10+ 专属 API）、APTIV GWM V3 平台（Renesas+APTIV）、当前 HOME 为 com.gwm.dynamiclauncher、HOME 切换走 CHANGE_HOME_COMPONENT 广播、新 APK 需 platform 签名才能获得 GET_DATA/SET_DATA、MEDIA_CONTENT_CONTROL、NotificationListener 等签名级权限；每条事实标注来源（刷机包/manifest/实车验证）。验收：A5

Scenario: 设计文档明确列出"Android 9 不可用能力清单"对设计的限制（如系统深色主题、手势导航 API），并给出替代方案。验收：A5

## 3. 功能设计要求

### 3.1 小组件框架（核心功能一）

Scenario: 功能设计定义小组件容器规范：基于网格布局（参照原包 cellX/cellY/spanX/spanY 语义），给出 1920×720 下的网格划分（列数×行数、格距、边距、安全区），以及小组件尺寸档位（至少小/中/大三档 + 占格数，参照原包 ICardSizeMode SMALL/MEDIUM/LARGE 语义）。验收：A1

Scenario: 功能设计定义小组件生命周期与数据绑定协议：订阅/反订阅、数据刷新、点击/长按/拖拽（编辑态）、尺寸切换行为；协议设计参照原包 DynamicInterface(type,key) + EventCenter 事件码体系，但不强制逐字复刻，需标注与原包机制的对应关系。验收：A1

Scenario: 功能设计定义小组件编辑态：进入/退出编辑、添加（画廊）、删除、排序、换页、缩放（档位切换）交互规则，以及布局持久化方案（参照原包 LauncherProvider favorites/cardWidgets 表结构给出新表结构）。验收：A1

### 3.2 小组件清单（含 API 映射）

Scenario: 功能设计给出小组件类型清单（不少于：媒体播放、导航、天气、时钟、车辆信息〔续航/里程/能耗〕、胎压、蓝牙/电话、应用列表/最近应用、快捷开关），每个小组件列出：展示字段、交互、数据绑定 API（类#方法/事件 key/car.* 键，引用 api-inventory 对应条目编号）、可行性结论（直接复用/需适配/降级方案）。不可行功能必须显式标注风险或降级方案。验收：A1

Scenario: 媒体小组件映射到实测提取的媒体 API：数据（MediaBean 字段、回调 key 20/21/22/23/26/28、事件 520/521/522）、控制（setValue key 5/6/7/8/10/12/17）、音源列表（getValue(1,18)+MediaSourceBean）、歌词（LyricManager.get3rdLrc）；进度拖动采用 setValue(1,10,progress)。验收：A1

Scenario: 车辆信息/胎压小组件映射到 GwmAdapterClient 的 car.* 键（vehicle_speed、remain_odometer、cur_battery_power_percentage、total_odometer/cur_journey_odometer、avg_*_hundred_km_consumption、tpms_status 系列、outside_temp 等）与 registerDataChangeListener 订阅方式。验收：A1

Scenario: 天气小组件映射 WeatherBean + 事件 2016-2018（或 SmartRequestWeatherRouter），导航小组件映射事件 66-81/2022 + setValue(2,51/52/53) 指令，时钟小组件映射 TIME_SET/TIME_TICK/TIMEZONE_CHANGED 广播 + time_12_24。验收：A1

Scenario: 导航小组件含 LARGE 全高大卡形态（Q6，6×4=902×496，LARGE 档纵向全扩，对标灵控球导航大卡：原包 NaviV3View/NaviWidgetV3View + MapTextureView）：任何时候整卡只显示沉浸式地图（导航态简化路网+发光转向箭头，非导航态直行箭头路网示意），不设文字信息列；文字信息全部为地图浮层——导航态底部引导浮层（转向图+nextRouteName、residueDistance、arriveTime、vehicle_speed/海拔事件76），未导航态底部地址浮层（家/公司地址 NAV-04 + 回家/去公司/搜索按钮 NAV-03 setValue(2,51/52/53)）；点击地图区经 NAV-05/06/07 唤醒地图应用；组件尺寸 MEDIUM↔LARGE(全高) 两档循环，空间不足保持原档。验收：A1

### 3.3 自定义壁纸系统（核心功能二）

Scenario: 功能设计定义壁纸系统：壁纸来源（内置预置、车机本地图片、U 盘导入）、裁剪/预览流程、应用与切换（含切换动画）、持久化（参照原包 ActiveWallpaper/Room + Provider 方案给出新方案）、多张轮播（可选）、桌面壁纸层自绘渲染方案（参照 WallpaperDeskView：自绘层 + Palette 状态栏取色），不依赖系统 WallpaperManager。验收：A2（含 A1 壁纸功能部分）

Scenario: 壁纸与小组件的层级关系明确：壁纸层 - 卡片层 - Dock 层 - 状态栏的 z-order 与视觉规范（卡片在壁纸上的投影/毛玻璃/透明度规则，鸿蒙卡片风格）。验收：A2

### 3.4 其余桌面功能（对标主流车载桌面）

Scenario: 功能设计覆盖：底部 Dock（应用抽屉入口、语音入口、全部应用）、应用抽屉/全部应用页（含最近应用）、负一屏或快捷页（可选，需给出取舍理由）、HOME 切换入口（与灵控球互切 + 回退路径）、屏保联动（可选）、驾驶模式适配（行驶中隐藏的功能，如编辑态/键盘）——每项含交互定义与 API 依据。验收：A1

Scenario: 底部 Dock 空调控制体系（Q5，含三次补充）：①Dock 默认内嵌**空调快捷控制条**——主驾温度（−/数值/＋，步进 0.5）、副驾温度（−/数值/＋）、风量（−/等级/＋，1-7 级）、内外循环按钮（内↔外↔自动 AQS 循环切换）四组控件常驻 Dock；②点击「❄ 空调」按钮弹出**完整空调控制窗口**，含 A/C 总开关、主驾/副驾温度、风量等级、前/后除霜、座椅加热/通风、内外循环切换、跳转系统空调设置（com.gwm.app.hvac 深链）入口；③快捷条与完整窗口共享同一空调状态、实时双向同步，A/C 关闭时两者一并置灰禁用；全部控件映射真实 API（car.hvac.* SET_DATA 键、EventConstantV3 10053-10066 含 CYCLE/AQS、CTL-02 深链）；空调为行车核心功能，行驶中可用，不受驾驶锁限制；设计参考原车桌面的内嵌空调控制区（S9）。验收：A1

## 4. 页面设计要求

Scenario: 页面设计文档覆盖核心页面：桌面主页（多页网格）、小组件编辑态、小组件添加画廊、壁纸设置页（来源选择/裁剪/预览）、应用抽屉页、Dock、空调快捷面板（Dock 空调按钮弹出，Q5）；每个页面给出 1920×720 的布局规格（区域划分坐标/占比、组件尺寸、字号、间距）与状态说明（默认/编辑/空态/加载失败态）。验收：A2

Scenario: 空调快捷面板页面（P7）给出弹出位置与尺寸、控件布局（A/C 开关、主驾/副驾温度、风量等级、前后除霜、座椅加热/通风、内外循环切换、系统空调设置入口）、开合动画与状态说明（空调关闭态/行驶态），控件规格符合驾驶安全规范。验收：A2

Scenario: Dock 空调快捷控制条布局：主驾/副驾温度（−/数值/＋）、风量（−/等级/＋）、内外循环按钮四组控件的排布位置、紧凑尺寸（适配 Dock 72px 高）与「❄ 空调」按钮的关系（快捷条=高频控件直操作，按钮=打开完整窗口），并与 P7 状态同步的说明。验收：A2

Scenario: 导航 LARGE 全高大卡（Q6）布局规格：格位（6×4=902×496 全高）、满卡地图与浮层规格（导航态引导浮层/未导航态地址浮层的尺寸、转向图/路名/距离/ETA/车速的字号层级、点击目标）、两种状态说明，及与 MEDIUM 简版的档位切换关系（空间不足保持原档）。验收：A2

Scenario: 页面设计文档给出全局信息架构图（页面关系与跳转）、交互流程（进入编辑态、添加/删除/移动小组件、更换壁纸、切换 HOME 的完整操作序列与反馈）、鸿蒙座舱卡片风的视觉规范（卡片圆角、层级投影、色彩体系、深浅色策略、状态栏适配）。验收：A2

Scenario: 页面设计明确驾驶安全规范：核心信息一眼可读（最小字号）、点击目标尺寸、行驶中禁用的交互（小组件编辑、壁纸裁剪等复杂操作）。验收：A2

## 5. HTML 高保真原型要求

Scenario: prototype/ 在浏览器 1920×720 视口直接打开可用（无构建步骤、无外网依赖），覆盖第 4 节全部核心页面；具备可交互性：页面切换（主页多页滑动）、小组件编辑态模拟（进入编辑、移动/删除/添加演示）、壁纸切换模拟（至少 3 张示例壁纸含暗色图）、Dock 与应用抽屉导航。原型视觉符合鸿蒙卡片风规范。验收：A3

Scenario: 原型内使用静态演示数据展示各小组件形态（媒体含封面/进度、天气、时钟、车辆续航、胎压等），数据形态与 api-inventory 中的真实 API 字段一一对应（字段名/单位一致）。验收：A3

Scenario: 原型 Dock 含空调快捷控制条（主驾/副驾温度 ±、风量 ±、内外循环循环切换，默认可见可交互）与「❄ 空调」按钮；点击按钮弹出完整空调控制窗口，控件可交互模拟（A/C 开关切换、温度 +/-、风量等级调节、除霜/座椅加热开关、内外循环切换、跳转系统空调设置提示）；快捷条与窗口状态实时双向同步（在快捷条调温度后打开窗口数值一致，反之亦然），A/C 关闭时两者置灰；控件旁标注对应 car.hvac.* 键或事件码。验收：A3

Scenario: 原型导航卡支持 MEDIUM↔LARGE(全高 6×4) 尺寸切换（编辑态尺寸手柄/档位循环，空间不足保持原档并提示），LARGE 大卡任何时候整卡只显示地图（静态示意路网 + 发光转向箭头），导航态为底部引导浮层（字段对齐 NAV-02：nextRouteName/residueDistance/arriveTime/车速），未导航态为地址浮层（家/公司地址 + 回家/去公司/搜索按钮），点击地图区以 Toast 标注 NAV-05/06/07 唤醒地图语义。验收：A3

## 6. API 提取清单要求

Scenario: api-inventory.md 按功能域（媒体/车辆数据/事件总线/壁纸与框架/导航/天气/时钟/语音/场景/车控入口/应用列表/HOME 与系统）组织，每条 API 含：来源（类#方法签名或事件 key/car.* 键）、用途、调用方式（订阅/查询/设置）、权限要求、可行性结论（直接复用/需适配/外部依赖/权限受限），并与 docs/design/sources/extraction-*.md 的提取记录可追溯。验收：A4

Scenario: api-inventory.md 含"事件码总表"（EventConstant 媒体 520-523/数据 20-28、导航 66-81、连接 310-313、车辆 2000-2045、场景 700-719、VC 1000-1073、其他 410/420/800-802/5002-5003 等）与"car.* 键速查表"（至少覆盖车速/续航/SOC/里程/能耗/胎压/温度/门窗/电话/天气）。验收：A4

## 7. 非目标（与 brief 一致）

不实现 Android 工程、不产出 APK、不修改固件、不设计仪表屏、不做在线服务端功能。
