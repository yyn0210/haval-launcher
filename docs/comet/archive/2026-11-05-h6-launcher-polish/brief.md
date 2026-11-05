# 目标

修复哈弗三代 H6 车机桌面（`com.janeluo.launcher`，实现 change `h6-launcher-apk` 已归档）第 10 轮验收报告中记录的非阻塞 UI 缺陷，这些缺陷不影响 A1–A8 判定，但实车体验不达标：

- **驾驶锁只有 Toast、没有置灰**：编辑/Dock 编辑入口、P6「布局重置」「切换回灵控球」、P4 应用壁纸在行驶态应置灰并可提示，当前仅点击后 Toast，视觉上仍像可用；且模拟器无法模拟车速（演示模式车速恒 0），该项从未实测。
- **车控写入无可见 loading**：`HvacState` 有 300ms 等待与回读确认，但界面无任何「写入中」反馈，用户会以为点击无响应。
- **导航 LARGE 编辑态 ⤡ 手柄被编辑工具条遮挡**：卡片位于下半区时右下角手柄与 y544..614 的编辑操作条重叠，无法点击换档。
- **胎压卡「演示」角标遮挡第 4 个读数**（右后胎压/胎温）。
- **快捷开关小卡标签拥挤换行**（290×134 内 4 项标签换行、难读）。

目标：上述 5 项在模拟器可复现、可验证地修复，且不回归已验收的 A1–A8 行为。

# 范围

## 目录结构

### 新建

- 无（不新增页面/模块）

### 修改

- `launcher/app/src/main/java/com/janeluo/launcher/data/VehicleBridge.java` — 演示模式车速模拟通道（调试广播，仅演示模式开启时生效，符合已发布规格「车速驾驶锁（car.basic.vehicle_speed，无数据时演示模式可模拟）」）
- `launcher/app/src/main/java/com/janeluo/launcher/ui/Dock.java` — 编辑入口行驶态置灰（alpha .38）并刷新
- `launcher/app/src/main/java/com/janeluo/launcher/ui/SettingsMenu.java` — 「布局重置」「切换回灵控球」行驶态置灰
- `launcher/app/src/main/java/com/janeluo/launcher/wallpaper/WallpaperPickerActivity.java` — 裁剪页「设为壁纸」/预览页「应用」行驶态置灰
- `launcher/app/src/main/java/com/janeluo/launcher/ui/hvac/HvacQuickBar.java` + `HvacPanelView.java` — 写入等待期可见 loading（控件降透明 + 文案/进度指示）
- `launcher/app/src/main/java/com/janeluo/launcher/ui/HomeActivity.java` — 编辑态 ⤡ 手柄避让底部操作条（下缘进入条区时改放右上角）
- `launcher/app/src/main/java/com/janeluo/launcher/widget/TireWidget.java` — 演示角标移出第 4 读数区域
- `launcher/app/src/main/java/com/janeluo/launcher/widget/QuickTilesWidget.java` — 小卡标签排版（不换行/不裁切、热区 ≥72）
- `launcher/app/src/main/res/values/strings.xml` — 新增文案（如「写入中…」）

### 删除

- 无

### 明确不建

- 不新增驾驶锁相关的用户开关/菜单项（用调试广播模拟车速，避免改变 P6 四项验收）
- 不新增页面、组件或接口

# 非目标

- 不重新设计 P1–P7 视觉，不改变已归档的 Dock 96/网格 137×134 布局。
- 不做实车联调（仍以 Android 9 模拟器验收；实车自测属交付后）。
- 不修复模拟器环境问题（Settings NPE、GPU 残影）。

# 验收示例

- A1（驾驶锁置灰与模拟）：模拟器演示模式开启后，通过调试广播把车速设为 30km/h，主页 Dock「编辑」、P6「布局重置」「切换回灵控球」、P4「设为壁纸/应用」均呈置灰态（opacity≈.38），点击 Toast「请停车后操作」且不执行；车速回到 0 后全部恢复可用（无需重启）。广播仅在演示模式开启时生效。
- A2（车控写入 loading）：点击 Dock 快捷条或 P7 的温度/风量/循环按钮后 300ms 内，控件区出现可见 loading 反馈（如「写入中…」文案 + 控件透明度降低），回读确认后消失；超时/失败仍回弹并 Toast；双层同步逻辑不变。
- A3（导航 LARGE ⤡ 不遮挡）：编辑态下把导航卡置于页面下半区并切到 LARGE(6×4)，其 ⤡ 手柄完整可见且可点击（热区 ≥72 不被编辑操作条覆盖），可完成 LARGE→MEDIUM 回缩；其它卡片位置不受影响。
- A4（胎压角标不遮挡）：胎压 SMALL 卡在演示模式下，四轮胎压与胎温全部可读，无文字被「演示」角标覆盖。
- A5（快捷开关标签）：快捷开关 SMALL 卡 4 项标签在 290×134 内完整显示（不裁切、不重叠），每项点击热区 ≥72；深浅色模式下文字对比度 ≥4.5:1。

# 来源

- 第 10 轮独立验收报告的风险项（`docs/comet/archive/2026-11-05-h6-launcher-apk/verification.md`）。
- 用户 2026-11-05 决定：接受归档后继续修复上述非阻塞限制。

# 决定

- 以新 change `h6-launcher-polish` 承载修复，不改写已归档 change 的验收结论。
- 车速模拟采用调试广播 `com.janeluo.launcher.action.DEMO_SPEED`（extra `speed` int；仅演示模式开启时生效），既满足已发布规格「演示模式可模拟」，也可在实车自测时复现行驶态。
- 其余 4 项为纯 UI 修复，不改变数据协议与接口。
