# 目标

依据已归档设计 change `h6-launcher-design` 的设计包（docs/design/feature-design.md、page-design.md、api-inventory.md 与 prototype/ 原型），实现哈弗三代 H6 车机（APTIV GWM V3，Android 9/API 28，中控 1920×720）新车机桌面的 **Android 工程与可安装 APK**：

- 包名 `com.janeluo.launcher`（用户 2026-11-05 指定），platform 签名，注册 `category.HOME`，可与灵控球互切回退；
- 实现 P1–P7 全部页面（主页多页网格、编辑态、小组件画廊、壁纸设置、应用抽屉、桌面设置菜单、空调快捷面板）；
- 实现 9 类小组件（媒体、导航〔含 LARGE 全高大卡〕、天气、时钟、车辆信息、胎压、蓝牙/电话、应用列表/最近应用、快捷开关）；
- 实现自定义壁纸系统（自绘层、内置/本地/U 盘来源、裁剪、取色深浅色 token）与 Dock 空调双层体系（快捷条 + P7 面板双向同步）；
- 数据桥按 api-inventory 对接车机服务（adapter 键值总线、EventCenter 事件码、MultiMediaManager 媒体、CHANGE_HOME_COMPONENT 等），车机服务不可用时按设计降级（失败态/空态/能力探测显隐）。

# 范围

## 目录结构

### 新建

- launcher/ — Android Gradle 工程（单模块 `app`，Java + 纯 android.* 框架 API，零第三方运行时依赖）
  - settings.gradle、build.gradle、gradle.properties、gradlew — 工程构建入口（AGP 7.4.x + Gradle 7.6.x + JDK 17；minSdk=targetSdk=compileSdk=28）
  - app/build.gradle — 模块构建配置；debug/release 均用 platform 密钥签名（密钥路径经 gradle 属性注入，默认指向 analysis/lingkongqiu/tools/keys/platform.pk8 + platform.x509.pem，不拷贝入库）
  - app/src/main/AndroidManifest.xml — HOME/LAUNCHER_APP 声明、签名级权限、Provider（authorities `com.janeluo.launcher.settings`）、常驻 LauncherService、自定义权限族 `com.janeluo.launcher.permission.*`、开机广播
  - app/src/main/java/com/janeluo/launcher/ui/ — HomeActivity(HOME)、Workspace 多页网格(PagedView 语义)、CellLayout、DragController、Dock、应用抽屉、编辑态、画廊/壁纸/设置/空调面板各浮层
  - app/src/main/java/com/janeluo/launcher/widget/ — WidgetCard/WidgetContainer/WidgetHost 协议 + 9 类小组件实现 + 导航 LARGE 全高大卡（整卡地图 + 双浮层 + 降级渲染）
  - app/src/main/java/com/janeluo/launcher/wallpaper/ — WallpaperLayer 自绘层、壁纸库(SQLite 同构 thememanager 两表)、来源扫描(本地/U 盘广播)、裁剪/预览、主色与亮度取色（Palette 同义自实现）
  - app/src/main/java/com/janeluo/launcher/data/ — GwmAdapterClient 移植（car.* 键值总线）、EventCenter 进程内总线（事件码沿用 EventConstant）、MediaBridge/MediaSession 兜底、HvacBridge(car.hvac.* + 10053-10066)、NaviBridge(TBT/地址/NAV-03)、SysBridge(时钟/连接态/驾驶锁)、DemoDataSource（演示模式专用）
  - app/src/main/java/com/janeluo/launcher/persist/ — favorites 同构表 Provider + 壁纸表
  - app/src/main/java/com/janeluo/launcher/service/ — LauncherService（常驻数据订阅/最近应用记录）
  - app/src/main/res/ + app/src/main/assets/wallpapers/ — 版式与绘图资源、内置壁纸 ≥8 张（深×3 浅×5，1920×720 比例）、应用图标
- scripts/（可选）— 构建/安装/模拟器验收辅助脚本

### 修改

- docs/design/feature-design.md — §3.1 暂定包名 `com.jianluo.h6launcher` 更正为正式包名 `com.janeluo.launcher`（普通文档更正，随 Build 落实）

### 删除

无

### 明确不建

- 场景卡（feature-design §5.10 标注"可选默认不装"）与通知小组件（SYS-07）— 本期不做，画廊不出现，协议留扩展位
- 灵控球布局导入工具 — P6 桌面设置中仅保留预留入口文案，不实现导入逻辑（设计 §4.4 标注可选 + R4 风险）
- 服务端/在线内容（壁纸商店、卡片商店、OTA）、视频动态壁纸、仪表屏/副屏 — 设计已定为非目标或留接口
- sharedUserId=android.uid.system — 设计 §8 明确不加（隔离崩溃域）

## Source coverage

覆盖边界（用户指定）：以已归档设计包整体作为需求来源 —— `docs/design/feature-design.md`、`docs/design/page-design.md`、`docs/design/api-inventory.md` 全文 + `prototype/index.html`（视觉/交互基准）+ 已发布规格 `docs/comet/specs/h6-launcher/spec.md`（设计交付物基线）。未限定章节边界，故按整份材料覆盖。

| 来源条目与位置 | 读取状态 | 需要保留的内容 | Spec 位置 | 验收 ID | 覆盖状态 | 理由或替代关系 |
| --- | --- | --- | --- | --- | --- | --- |
| S1：feature-design §1–2（定位/原则、环境 E1–E10、API28 限制替代表） | complete | 定位与五原则、环境事实约束、Android 9 替代方案（View 体系、自取色深浅色、直接文件路径） | specs/h6-launcher-apk/spec.md §1 §2 | A1 | covered | 当前有效需求 |
| S2：feature-design §3（模块划分、机制映射对齐表、包名暂定 com.jianluo.h6launcher） | complete | 分层架构（ui/widget/wallpaper/data/persist/service）、直接调用车机服务 + 移植 GwmAdapterClient、对齐表逐行；**暂定包名被替代** | specs/h6-launcher-apk/spec.md §3 | A1 | covered | 包名由用户决定 superseded 为 com.janeluo.launcher（2026-11-05） |
| S3：feature-design §4（网格 12×4、档位表、生命周期/绑定协议、编辑态交互、favorites 持久化） | complete | 网格/档位/像素、WidgetSpec 协议语义、编辑态全交互（含驾驶锁）、favorites 表结构（新 authorities） | specs/h6-launcher-apk/spec.md §4 | A3 A4 | covered | 当前有效需求 |
| S4：feature-design §5（9 类组件清单 + API 映射 + 可行性/降级；§5.10 场景卡可选） | complete | 每组件展示字段/交互/API 映射/降级；媒体 MED 系列、导航 NAV 系列、车况 VEH 系列、天气/时钟/蓝牙/应用/快捷开关；默认布局建议；**场景卡为可选项→非目标** | specs/h6-launcher-apk/spec.md §5 | A3 A4 A5 A7 | covered | 5.10 划入非目标（可选未选） |
| S5：feature-design §6（壁纸自绘方案、Room 两表语义、三来源、裁剪/取色/深浅色、轮播开关、z-order） | complete | 自绘层 + 两表持久化（SQLite 同构）、内置≥8/本地/U 盘、1920:720 裁剪、取色与 token 热切换、轮播开关默认关、视频留接口 | specs/h6-launcher-apk/spec.md §6 | A6 | covered | 当前有效需求 |
| S6：feature-design §7 + §7.1（Dock、抽屉、HOME 互切、通知/屏保/驾驶模式/快捷方式生态/常驻服务、空调双层体系） | complete | Dock 布局与空调快捷条、抽屉页签、CHANGE_HOME_COMPONENT 互切 + 兜底、驾驶禁用清单（空调除外）、INSTALL_SHORTCUT 兼容、LauncherService；空调双层控件/键映射/同步/置灰/闭环 | specs/h6-launcher-apk/spec.md §7 §8 | A2 A4 A5 A8 | covered | 通知小组件划入非目标；屏保=仅广播兼容不自建 |
| S7：feature-design §8–9（权限签名、R1–R8 风险降级） | complete | platform 签名不加 sharedUserId、权限清单（附录 C）、启动探测/反射探测/兜底方案逐条 | specs/h6-launcher-apk/spec.md §2 §9 | A1 A8 | covered | 当前有效需求 |
| S8：page-design §1–3（信息架构、全局栅格、视觉规范 token/字阶/动效） | complete | P1–P7 页面清单、栅格坐标、色彩 token 双模式、字阶、图标、动效参数 | specs/h6-launcher-apk/spec.md §4 §10 | A3 A6 A8 | covered | 当前有效需求 |
| S9：page-design §4（P1–P7 页面明细，含 Q6 导航全高大卡规格、P7 空调窗口 720×496 规格） | complete | 每页布局规格与状态说明；导航大卡 6×4=902×584 整卡地图 + 引导/地址浮层；P7 控件布局与同步/置灰/回读规则 | specs/h6-launcher-apk/spec.md §5 §7 §8 | A3 A5 A7 | covered | 当前有效需求 |
| S10：page-design §5–7（交互流程、状态反馈、驾驶安全规范） | complete | 编辑/壁纸/HOME 切换/多页全流程序列、加载/失败/Toast/来电表现、最小字号 18px、点击目标 ≥72px、行驶禁用清单 | specs/h6-launcher-apk/spec.md §8 §10 | A4 A6 A8 | covered | 来电卡依赖 HFP AIDL（C 级），本期实现到 sys.tbox.cur_call_info 备份源 + 系统页跳转 |
| S11：api-inventory 全文（12 域 API 条目 + 附录 A/B/C） | complete | 数据桥实现依据：键值/事件码/AIDL/广播/深链逐条；可行性分级对应实现路径（A 复用/B 适配/C 探测/D 签名） | specs/h6-launcher-apk/spec.md §9（附录映射） | A1 A5 A7 A8 | covered | 当前有效需求（实现协议依据） |
| S12：prototype/index.html（1920×720 可交互原型） | complete | 视觉与交互基准：布局比例、token、浮层节奏、演示数据字段形态 | specs/h6-launcher-apk/spec.md §4 §10 | A3 A8 | background | 视觉/交互参照物，非逐条需求；实现以 page-design 规格为准 |
| S13：已发布规格 docs/comet/specs/h6-launcher/spec.md（设计包能力规格） | complete | 设计交付物要求（A1–A5 为设计 change 验收，已随归档完结） | — | — | background | 该规格约束设计包本身；本 change 以其指向的设计文档为实现基线，不重复其交付物要求 |

提取产物（边界内全部来源条目已逐项记录如上表）。设计文档中与本 change 冲突处仅 S2 暂定包名一项，已按用户决定 superseded。

# 非目标

- 不实现场景卡、通知小组件、灵控球布局导入逻辑（入口预留文案除外）。
- 不实现在线服务端功能（壁纸/卡片商店、OTA）、视频动态壁纸、仪表屏/副屏界面。
- 不修改车机固件、不刷机、不替换原车系统页面；不上架分发（仅 adb 安装，个人/定制用途）。
- 不加 sharedUserId=android.uid.system；不做 CUSTOM 档位与插件化卡片（留接口）。

# 验收示例

- A1（工程与构建）：`launcher/` Gradle 工程在本机（JDK 17 + D:\Android\Sdk）一键构建成功，产出包名 `com.janeluo.launcher`、minSdk=targetSdk=28、platform 签名的 APK；构建可重复，签名可验证（apksigner verify 通过）。
- A2（HOME 与桌面设置菜单）：APK 安装到 Android 9 模拟器（1920×720）后出现在系统 HOME 候选列表，可设为默认桌面并直接启动主页；P6 菜单含「切换回灵控球」（发送 `CHANGE_HOME_COMPONENT` 广播，目标组件=com.gwm.dynamiclauncher/.ball.ball.DynamicLauncherActivity，无响应时引导系统默认桌面对话框兜底）、「演示模式」（默认关）、「布局重置」、「关于」四项。
- A3（主页框架与小组件）：主页按 12×4 网格渲染默认布局（网格 cell 137×134、左右边距 48；底部 96px 紧凑 Dock〔应用/语音/编辑/设置 + 空调快捷条 + 页指示器〕，无左侧栏；车辆信息条 WIDE(0,0,12,1) + 媒体 6×2 + 导航 3×2 + 天气 3×2 + 时钟/胎压/蓝牙 SMALL + 最近应用 4×1，格位符合 page-design §4）；多页左右滑动（320ms 视差）、页面指示器可点直达；布局写库持久化，进程重启后保持；空页自动删除。9 类组件按设计档位与字段渲染，且核心交互可用：媒体播放/暂停/上下曲/进度/音源列表、天气详情面板、时钟跳系统时间设置、胎压详情浮层与异常高亮、蓝牙跳系统蓝牙页、最近应用点击启动、快捷开关写入走回读闭环。
- A4（编辑态、画廊与应用抽屉）：长按空白 800ms 或底部 Dock「编辑」进入编辑态（卡片抖动 + 完成条 + 移除热区）；卡片可拖拽换位（碰撞高亮/推挤）、角部 ⤡ 循环档位、拖至移除热区删除、「添加小组件」打开 P3 画廊并可添加 9 类组件至首个空位（无空位自动新页）；车速>5km/h（或演示驾驶锁）时编辑态禁入并 Toast。应用抽屉（P5）含搜索框与最近/常用/全部页签，点击启动应用，长按菜单（设为常用/添加到桌面/应用信息）可用。
- A5（空调双层体系）：底部 Dock 空调快捷条（单行 72 高，不显示英文键标注行）含主驾/副驾温度 ±（0.5 步进 17–32.5）、风量 ±（1–7 级）、内外循环三态按钮；「❄ 空调」弹出 P7 完整面板（A/C 开关、双区温度、风量 7 级方块、前/后除霜、座椅加热/通风三档循环、内外循环三段选择、空调设置深链入口）；两层共享同一状态模型实时双向同步；A/C 关闭时两层一并置灰（仅 A/C 开关与设置入口可用）；写入走「读取-回读-确认」闭环（操作→setData→回读生效才变更 UI），模拟器环境经演示数据源验证同步与闭环逻辑。
- A6（壁纸系统）：P4 三步流程完整（内置 ≥8 张〔深×3 浅×5〕缩略网格 / 车机图片 / U 盘〔未插显示空态+监听〕→ 1920:720 裁剪〔拖动缩放/旋转〕→ 叠加桌面实时预览 → 应用 480ms 淡入 + Toast）；应用后主色取色更新状态栏建议色并热切换深浅色 token（自动/浅/深三态）；重启后壁纸保持；轮播开关默认关。
- A7（导航大卡）：导航组件编辑态 ⤡ 在 MEDIUM↔LARGE(全高 6×4=902×584) 两档循环（空间不足保持原档并提示）；LARGE 任何时候整卡只显示地图（降级=深色路网示意 + 发光转向箭头〔导航态呼吸光环/未导航态直行〕）；导航态底部引导浮层（转向图+路名+剩余距离/ETA+车速海拔）、未导航态底部地址浮层（家/公司地址 + 回家/去公司/搜索三键）同位置切换；点击地图区发出地图唤醒语义（NAV-05/06/07 通道探测，未接通时 Toast 标注）。
- A8（状态与安全）：卡片具备加载骨架/失败（⚠+最近数据灰显+重试）/空态；车控写入 loading 300ms→回读确认；Toast 底部居中 2.5s；最小字号 18px、点击目标 ≥72×72px；行驶禁用项（编辑态/壁纸应用/布局重置/HOME 切换）置灰并提示；任何浮层不覆盖状态栏；行驶态空调面板与快捷条正常可用。

# 约束与不变量

- 目标环境 Android 9（API 28，禁用 API 29+ 专属 API），1920×720 横长屏；minSdk=targetSdk=compileSdk=28。
- UI 采用 View 体系（不用 Compose），实现语言 Java，运行时零第三方依赖（纯 android.* 框架 API）；取色/深浅色等设计提及的 androidx 能力（Palette）以同义自实现替代。
- 所有小组件/壁纸/空调功能必须落到 api-inventory 提取的真实 API 或 Android 公共 API 上；不可用能力按设计显式降级（R1–R8），不得伪造数据；演示数据仅经 P6「演示模式」开关（默认关）启用且带演示标识。
- platform 签名（用户密钥），不加 sharedUserId；authority 与权限族使用 `com.janeluo.launcher.*` 命名空间，不与原包冲突。
- UI 与文档语言中文；驾驶安全规范（§7 page-design）全程适用。
- 空调为行车核心功能，不受驾驶锁限制；车控写入一律「读取-回读-确认」闭环。

# 决定

- 承接设计 change `h6-launcher-design` 全部已确认决定（Q1 全新独立 APK platform 签名 / Q3 可切换 HOME / Q4 鸿蒙卡片风 / Q5 Dock 空调双层 / Q6 导航全高大卡）；本 change 为其实现阶段。
- 单 Native change 不拆分 Supervisor：各模块（框架/组件/壁纸/数据桥）紧耦合于同一工程核心区域，拆分协调成本高于收益，且验收项无法独立于整体工程验证。
- **包名 = `com.janeluo.launcher`**（用户 2026-11-05 指定；替代 feature-design §3.1 暂定名 com.jianluo.h6launcher，S2 superseded）；Provider authorities=`com.janeluo.launcher.settings`；自定义权限族=`com.janeluo.launcher.permission.{READ_SETTINGS,WRITE_SETTINGS,INSTALL_SHORTCUT,UNINSTALL_SHORTCUT,PRELOAD_WORKSPACE}`。
- 构建形态：Gradle 单模块 + AGP 7.4.x/Gradle 7.6.x/JDK 17；debug 与 release 均以 platform 密钥签名；密钥经 gradle 属性注入绝对路径，不复制入库。
- 持久化实现采用 SQLiteOpenHelper 同构 favorites/壁纸两表（设计允许"参照 Room 方案给出新方案"），语义与设计一致。
- 演示数据源：仅当车机服务不可用且用户在 P6 打开「演示模式」（默认关）时启用，组件渲染演示数据并带演示标识；车机服务正常时永远以真实数据为准。
- **验收环境（Q1，采用推荐项）**：A1–A8 全部在本机 Android 9 模拟器（1920×720，API 28 x86_64 系统镜像）验证；实车联调（WiFi ADB 192.168.40.161:5555，媒体/车况/空调真实数据点亮）**不纳入本 change 验收项**，作为交付后用户自测（交付时提供安装与验证命令清单）；用户可在 Shape 确认时改选"含实车联调"。
- **首版范围（Q2，采用推荐项）**：全量按设计实现（P1–P7 + 9 类组件 + 空调双层 + 壁纸全流程 + 导航全高大卡），未接通车机服务处按设计降级；用户可在 Shape 确认时改选分期。
- **应用显示名（Q3，采用推荐项）**：`简洛桌面`（与包名 com.janeluo.launcher 呼应）；用户可在 Shape 确认时改选。
- **桌面布局修订（2026-11-05，用户依据实车参考图 + 灵控球实现核对）**：经核对，灵控球左侧 dock 为其自绘视图（left_dock_width=96dp、DragLayer marginStart=101dp、dock 背景 100×967、bottom_dock_height=0dp），并非系统悬浮层，换 HOME 后不可复用；按用户决定**不新增左侧栏**，只保留底部 Dock 并压缩高度 184→96（栏体 72 居中，y624..720，含应用/语音/编辑/设置 + 空调快捷条 + 页指示器；2026-11-05 二次修订：按用户要求移除栏底英文 car.hvac.* 键标注行）；网格 12×4 重排为 cell 137×134、左右边距 48、顶缘 40、底缘 624；P7 面板 720×496 自底部 Dock 上方右侧展开；P6 菜单左下。

# 未决问题

（无）
