# 越野组件重构（2026-11-10）

> 2026-11-13 更新：4×2 已去掉车模/胎压并重排信息架构，见 §6；§3.1 的 4×2 结构仅作历史记录。

> 目标：按实车能力重做越野卡——去掉取不到的差速锁，查清扭矩的 OEM 实现并接入 H6 可用的扭矩源，
> 视觉参考大狗越野卡（GwmLauncher `vehicle_cross_country_*`）的车 + 四轮骨架，交付一张
> 4×2 / 6×2 自适应、深浅色自适应、可进详情的越野仪表。

## 1. 实车能力与取舍

| 指标 | 数据源 | H6 实车结论 | 本次处理 |
| --- | --- | --- | --- |
| 坡度 / 侧倾 | 高德广播 10066 + `Settings.System` 兜底 | 可用 | 保留，人工地平仪 |
| 方位 | 高德广播 10065 | 可用 | 保留，罗盘环 + 方位数字 |
| 海拔 | Aptiv function 196 | `-128` 无效哨兵 | 保留，无效显示「—」 |
| 气压 | Aptiv function 186 | 可用（171 → 1009 hPa） | 保留 |
| 驾驶模式 | Aptiv function 57 / 262 | 可用 | 保留，模式胶囊 |
| 前/中/后差速锁 | function 187/188/189/190/191/197/198 | 全部 `NOT_EXIST`（state=0） | **删除**：模型、轮询、UI、详情全部移除 |
| 前/后轴扭矩 | Aptiv function 193/194 | `state=16/3 NOT_ACCESSIBLE` | 代码保留为 4WD 车型兼容路径；可用时以四轮外圈扭矩环展示 |
| 发动机净扭矩 | VHAL `EMS_NET_ENGINE_TRQ` `0x11600D0F` | 待实车探针确认 | **H6 主扭矩源** |
| 估算扭矩 | VHAL `BCM_ESTIMATED_TORQUE` `0x116002ED` | 待实车探针确认 | 第二优先级 |
| 转速 | VHAL `ENGINE_RPM 0x11600305` → AOSP `0x00000405` → `EMS_VD_SPD_ENG 0x11400D50` | `0x11600305` 本车未发布 | 三级候选 + raw 日志标定 |
| 四轮胎压/胎温 | Aptiv function 160-167（既有 VehicleBridge） | 可用 | 复用，画在四轮旁 |

无效值语义不变：字节通道 `-128`、16 位通道 `65535`、`state≠64` 一律 `valid=false`，UI 显示「—」。

## 2. 扭矩 OEM 调研结论

### 2.1 灵控球（`com.gwm.dynamiclauncher`）

- 越野卡在 `floatcard/crosscountry/`，`CrossCountryManager` 只读
  `car.off_road_info.tod.systemoper_mode / front.edl.state / rear.edl.state /
  bar_connect_state / cur_lvl_mode` 与 `car.drive_setting.drive_mode`。
- **没有扭矩指标**；`VehicleV3Actor.getEngineTorque()` / `getOffroadDriveAxleTorqueEnable()`
  在 V3 Aptiv 实现里是直接返回 `-1` 的桩。
- `car.off_road_info.*` 这批 VHAL 属性在 Android 侧没有实现，由 QNX/CAN 网关运行时发布；
  本车无 4WD 硬件，不可用。

### 2.2 原车桌面 / 车控（`GwmLauncher` + `GwmVehicle`）

- `OffRoadVehicleWidget`（桌面越野卡）与 `SuvPropertyFragment`（车控越野信息页）的扭矩 =
  **Aptiv function 193/194 前/后轴扭矩**，以四个车轮旁的竖向进度条呈现
  （`AlexProgressBar`，`offroad_axle_progress`）。本次改为车轮外圈的扭矩环，不再使用竖向进度条。
- 显示受两个车型配置开关控制：
  - `def_offroad_drive_axle_torque_enable`（Settings.System，轴扭矩是否启用）；
  - `def_torque_display_enable`（用户「扭矩显示」开关）。
- function state `16`（NOT_ACCESSIBLE）时进度条归零/隐藏；本车 193/194 正是 `16/3`，
  且 `def_offroad_drive_axle_torque_enable` 未设置 → 原车方案在 H6 上同样没有扭矩。
- 大狗越野卡的布局骨架（`res/layout/vehicle_cross_country_huge.xml`）：
  3D 车模居中、四轮旁胎压/胎温、轮旁竖向扭矩条、右上圆形罗盘、右侧坡度/侧倾/海拔/气压读数、
  底部差速锁状态与 CCO/扭矩开关。本次保留「车 + 四轮 + 罗盘 + 姿态」骨架，去掉差速锁/CCO。

### 2.3 本工程的新路径

VHAL 属性表（原车 `VehiclePropertyIds`）里有：

```
EMS_NET_ENGINE_TRQ   = 291507471 = 0x11600D0F (float)
BCM_ESTIMATED_TORQUE = 291504877 = 0x116002ED (float)
ENGINE_RPM           = 291504901 = 0x11600305 (float，本车未发布)
AOSP ENGINE_RPM      =           0x00000405 (float)
EMS_VD_SPD_ENG       = 289410384 = 0x11400D50 (int32，H6 最可能可用)
```

`AptivFunctionClient` 在既有 2s 轮询里通过 `CarPropertyManager.getFloatProperty(id, 0)` /
`getIntProperty(id, 0)` 读取，首次读取前用 `getCarPropertyConfig(id)` 探测是否被整车支持；
不支持只记一条日志并永久跳过，不刷异常。转速按「GWM float → AOSP float → EMS int」顺序取第一个可用值，
`EMS_VD_SPD_ENG` 的 raw 按量级归一化（rpm / 0.25rpm / 0.125rpm），日志带 raw 便于实车标定。扭矩优先级：

```
4WD 前/后轴扭矩 (%) > 发动机净扭矩 (Nm) > 整车估算扭矩 (%)
```

UI 只展示当前最高优先级；4WD 车型轴扭矩可用时，车模四轮外圈出现环形进度，
右侧扭矩读数同步切到「轴扭矩」；本车轴扭矩不可用，右侧显示发动机净扭矩。

## 3. UI 结构

### 3.1 4×2（596×332）

> 2026-11-13 起 4×2 已改为「姿态球 + 2×2 读数栏」，不再含车模/胎压，见 §6。以下为历史结构。

```
┌──────────────────────────────────────────────────────────┐
│ ● 越野仪表  OFF-ROAD                        [⛰ 越野]     │
│ ┌──────────┐   ┌─────────┐   ┌────────────────────────┐ │
│ │ 姿态球    │   │ 俯视车模 │   │ 海拔 1280 m            │ │
│ │ 人工地平仪│   │ 四轮胎压 │   │ 气压 1009 hPa          │ │
│ │ 罗盘环    │   │ 胎温(大) │   │ 扭矩 · 1800 rpm        │ │
│ │ 12° -3°  │   │ 四轮扭矩环│   │ 240 Nm  ▓▓▓▓▓░░        │ │
│ │ 269°     │   │          │   │ 发动机扭矩             │ │
│ └──────────┘   └─────────┘   └────────────────────────┘ │
└──────────────────────────────────────────────────────────┘
```

### 3.2 6×2（902×332）

- 左：更大的姿态球（罗盘 N/E/S/W + 横滚弧 + 俯仰刻度）。
- 中：更大的车模，四轮旁胎压 + 胎温；轴扭矩可用时四轮外圈扭矩环，车体中间不再放任何竖条。
- 右：模式胶囊 + 2×2 读数网格（海拔/气压/扭矩/转速）+ 全宽扭矩条与量程刻度（0/200/400 Nm 或 0/50/100%）+ 胎压摘要/扭矩来源。

### 3.3 详情页

- 复用同一 `OffroadDashboardView` 的 `large + detailMode` 版本（1240×680 玻璃浮层）。
- **实时刷新**：打开期间订阅 `EVENT_OFFROAD_STATE` / `VEHICLE_CAR_STATE` / `EVENT_THEME_CHANGE`，
  仪表、顶部数据源胶囊和底部四项角标随 2s 轮询/胎压事件更新；关闭时注销，避免 EventCenter 强引用泄漏。
- 底部四项数据源状态：姿态/海拔/扭矩/胎压；说明文字明确「差速锁已移除、轴扭矩本车不可用、
  4WD 车型可用时以四轮外圈扭矩环展示」。

### 3.4 视觉与交互

- 深空座舱 token：三级玻璃表面、发丝描边、壁纸氛围色；深浅色自动切换。
- 姿态变化 420ms 缓动；罗盘方位走最短角度；扭矩条带柔和光晕；坡度/侧倾绝对值 >30° 时数字与标签转琥珀色警示。
- 无效值一律「—」，不伪造 0；演示模式有琥珀色 live 点，演示数据只用于无车机环境。
- 卡片点击进入详情；⤡ 切换 4×2/6×2 时 `setLarge` 原位重排，不重建卡片。

## 4. 代码改动

| 文件 | 改动 |
| --- | --- |
| `data/OffroadState.java` | 删除差速锁字段；新增发动机/估算/轴扭矩、转速、统一扭矩展示字段；新增 `TORQUE_*` 常量与 `torqueSourceLabel` |
| `data/OffroadBridge.java` | 取消 187-191/197-198 注册与解析；新增 `PowertrainListener`；三级扭矩 `recomputeTorque`；演示数据改为发动机扭矩 240 Nm / 1800 rpm |
| `data/adapter/AptivFunctionClient.java` | 新增 `P_ENGINE_TORQUE_NM/P_ESTIMATED_TORQUE/P_ENGINE_RPM/P_ENGINE_RPM_STD/P_ENGINE_SPEED_VD`、`PowertrainListener`、`readSupportedFloat/readSupportedInt`（config 探测 + 一次失败降级）、`readRpm` 三级候选与 `normalizeRpm`、`replayPowertrain` |
| `widget/OffroadDashboardView.java` | 新增：姿态球/罗盘/车模/四轮/扭矩条/读数全部自绘，4×2/6×2/详情三档 |
| `widget/OffroadWidget.java` | 改为承载 Dashboard；移除网格重建；监听 `EVENT_OFFROAD_STATE + VEHICLE_CAR_STATE`；失败态先清快照 |
| `widget/OffroadDetailPanel.java` | 改为大尺寸 Dashboard + 数据源角标 + 说明 |
| `data/EventConstant.java` | 事件注释去掉差速锁 |
| `docs/design/offroad-widget-2026-11-10.md` | 本文档 |

## 5. 验证

### 5.1 模拟器（h6_28，1920×720，API 28，演示模式）

- 4×2 / 6×2 正常显示；⤡ 切换往返正常。
- 详情页打开/关闭正常，数据源角标与说明完整；打开期间用高德广播实测 12°/-3° → 5°/-12°，
  仪表与角标实时刷新，关闭后注销无异常。
- 深色（深空壁纸）与浅色（浅紫壁纸）均走查；无 FATAL/ANR。
- 演示关闭后失败态不再透出上一次演示读数（先清 Dashboard 快照再显示失败态）。

### 5.2 实车待验证

1. `adb logcat | grep "aptiv prop"`：
   - 期望看到 `aptiv prop 0x11600d0f supported min=... max=...` / `0x116002ed supported ...`；
   - 转速依次看 `0x11600305` / `0x405` / `0x11400d50` 哪条是 `supported`；H6 预计 `0x11400d50 supported`。
   - 若出现 `unsupported`，对应指标会显示「—」，其余指标不受影响。
   - `min/max` 来自 `CarPropertyConfig`，用于核对量纲（例如 max=325 说明单位就是 Nm，max=100 说明是百分比）。
2. `adb logcat | grep "aptiv powertrain"`：核对 `torqueNm/torquePct/rpm` 量纲：
   - `EMS_NET_ENGINE_TRQ` 期望 Nm（怠速接近 0，加速 100-300 Nm）；
   - `BCM_ESTIMATED_TORQUE` 期望 0-100%；若返回 Nm 量级，需要调整 `OffroadBridge` 的阈值/单位；
   - `rpm` 日志会带 `(src=ems-vd raw=... rpm=...)`：若 raw 与仪表转速差 4 倍/8 倍，`normalizeRpm` 已覆盖
     0.25rpm / 0.125rpm；若差 2 倍，需要补 0.5rpm 档。
3. 若发动机扭矩属性不可用：确认 193/194 仍为 `state=16`，组件按设计隐藏扭矩条并显示「—」；
   此时建议保持 `AptivFunctionClient` 的探测日志，后续换用其他可用属性。
4. 姿态/海拔/气压/模式/胎压回归；差速锁相关字段不应再出现在任何界面。

## 6. 2026-11-13 调整：4×2 去胎压并重排

### 6.1 决策

4×2 不再绘制俯视车模与四轮，因此也不再显示胎压/胎温。三个层面的依据：

1. **产品**：胎压已有独立 3×1 胎压卡（四轮压力/温度/量程/异常方向，可进详情切换单位），
   越野卡重复展示同一组数据，属于信息冗余；
2. **数据**：H6 前/后轴扭矩 193/194 不可用，车模四轮在 4×2 里没有可承载的数据，
   只剩装饰，却占掉约 30% 宽度；本车扭矩来自发动机，四轮外圈扭矩环不会出现；
3. **设计**：车模+四轮把姿态球挤到 R≈70，越野卡最核心的坡度/侧倾/方位反而成为最小元素；
   4×2 是「扫一眼」尺寸，应把面积给姿态主视觉与动力读数。

6×2 与详情页保留车模+四轮：尺寸足够，且 4WD 车型的轴扭矩环、胎压在该尺寸有信息价值。
4×2 若遇到 4WD 车型，轴扭矩只显示在右侧「扭矩」数值与扭矩条上，来源标为「轴扭矩」；
四轮扭矩环保留在 6×2/详情。

### 6.2 新 4×2 结构（596×332）

```
┌──────────────────────────────────────────────────────────┐
│ ● 越野仪表  OFF-ROAD                        [⛰ 越野]     │
│ ┌──────────────┐   ┌──────────────────────────────────┐ │
│ │              │   │ 海拔 1280 m        气压 1009 hPa │ │
│ │   姿态球      │   │                                  │ │
│ │  人工地平仪   │   │ 扭矩 240 Nm        转速 1800 rpm │ │
│ │  罗盘环       │   │ ▓▓▓▓▓▓▓░░░░░░░░░░░░░░░░░░░░░░░░ │ │
│ │              │   │ 0            200            400 Nm│ │
│ │ 12° -3° 269° │   │                      发动机扭矩   │ │
│ └──────────────┘   └──────────────────────────────────┘ │
└──────────────────────────────────────────────────────────┘
```

![4×2 越野卡（2026-11-13，演示数据）](offroad-4x2-2026-11-13.png)

- 左栏 35%：姿态球 R 提升约 19%（≈70 → ≈83），坡度/侧倾/方位数字 22 → 24px；
  球心略上移、数字行下让，修复罗盘 S 字与「侧倾」数字原有的重叠；
- 右栏 65%：2×2 指标（海拔/气压/扭矩/转速）+ 全宽扭矩条 + 量程 + 来源，
  与 6×2 右栏同构，4×2 ↔ 6×2 切换时读数位置不跳变；
- 扭矩无效时量程行显示「扭矩信号未就绪」，不再在底部重复「扭矩 —」；
- 无数据时全部显示「—」，不伪造 0；姿态角 >30° 仍转琥珀色。

### 6.3 代码

- `OffroadDashboardView#computeLayout`：非 expanded（4×2）改为左 35% + 右读数栏，
  `attR` 按左栏与高度的 40% 取小值，姿态球心从 0.46 上移到 0.44；expanded（6×2/详情）保持原三栏；
- `OffroadDashboardView#onDraw`：仅 expanded 绘制 `drawCar`（车模+四轮+胎压+轴扭矩环）；
- `OffroadDashboardView#drawReadouts`：4×2 与 6×2 共用 2×2 读数骨架；
  胎压摘要仅 expanded 绘制，4×2 无扭矩时不显示重复来源；
- `OffroadDashboardView#drawAttitude`：方位三角尖端从 `R+7` 收到 `R+2`，
  避免 182°/0° 等正南/正北方向压住 S/N 方位字；
- `OffroadWidget` 类注释同步。

### 6.4 验证

- 模拟器 h6_28（1920×720，API 28）：4×2 / 6×2 / 详情页；深色与浅色主题；
  演示数据与无数据两态；编辑态 4×2 ↔ 6×2 原位切换往返，均无花屏/错位。
- 4×2 无数据态不再出现「kPa」空标签，失败态观感由「像坏了」变为「待就绪」。
- 实车 GWM-V3-r8a7795（Android 9，1920×720，2026-11-13）：
  - 4×2：海拔 56 m、坡度/侧倾 1°、方位 182° 实时刷新；无胎压/车模；
    方位 182° 时发现三角压住 S 字，已按 §6.3 修复并复测通过；
  - 详情页：四轮胎压 291/285/287/285 kPa、胎温 23/23/21/20℃，气压 1009 hPa，
    「整车实时」角标与模式「标准」正常；日志无 FATAL；
  - 车机首页单页 6 卡已排满，未在实车切 6×2，避免改动用户布局；6×2 以模拟器验证为准。

