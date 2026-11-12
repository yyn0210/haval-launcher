# 越野/胎压 function 实车探针结论（2026-11-05）

> 来源：车机实车探针 `com.haval.h6.offroadprobe` 报告（`offroadprobe_report.txt`）。
> 环境：APTIV GWM V3，Android 9；探针侧屏幕 1920×608、左侧避让 110px（探针窗口语境，非本桌面布局）。

## 1. 连接与调用方式

- `AptivCarSettingFunction` 连接成功，常量表 332 项，已注册 function 60 个。
- 读取 API：`getVehicleFunctionValue(int)` / `getVehicleFunctionState(int)`；写：`setVehicleFunctionValue(int,int)`。
- **整车不主动上报这些 function**（注册 value/state callback 后 4 秒无事件），必须周期性轮询。
- 状态 packed = `state | reason`（`getState(packed) = packed & 0xF0`，`getReason = packed & 0x0F`）：
  - `64`（0x40）= NORMAL，可采信；
  - `16`（0x10）= NOT_ACCESSIBLE，`0` = NOT_EXIST，`48` = INITIALIZE，`255`/`240` = INVALID；
  - 探针实测 `state=64/0` 为正常，`state=16/3` 为不可访问（轴扭矩）。

## 2. 实车读数（H6）

| function | id | 实测值 | state | 结论 |
| --- | --- | --- | --- | --- |
| TIRE_PRESSURE_FL/FR/RL/RR | 160-163 | 225090 / 223717 / 227835 / 225090 | 64/0 | 原始单位 **Pa**，`toTirePressureKPA = round(raw/1000)` → 225/224/228/225 kPa |
| TIRE_TEMPERATURE_FL/FR/RL/RR | 164-167 | 10 / 11 / 9 / 10 | 64/0 | 原始单位 **℃** |
| TIRE_PRESSURE_UNIT / TEMP_UNIT | 184/185 | 0 / 0 | 64/0 | 单位配置 |
| BAROMETER_PRESSURE | 186 | 171 | 64/0 | `toBarometerPressureHPA = round(raw*0.59*10)` → **1009 hPa** |
| ALTITUDE | 196 | -128 | 64/0 | -128 为无效哨兵；GPS/NMEA 均无海拔 → 本车显示「—」 |
| DRIVING_MODE_CONFIG / OPTION | 261/262 | 1 / 8 | 64/0 | 驾驶模式支持（配置 SK，8 档） |
| DRIVING_MODE_DIS | 57 | 0 | 64/0 | 模式 0 = 标准 |
| FRONT/REAR_DIFF_ONOFF | 197/198 | 0 / 0 | 0/0 | NOT_EXIST → 本车无前/后差速锁 |
| MIDDLE_DIFF_LOCK / CITY | 188/189 | 0 / 0 | 0/0 | NOT_EXIST → 无中差速锁 |
| FRONT/REAR_AXLE_TORQUE | 193/194 | 0 / 0 | 16/3 | NOT_ACCESSIBLE → 轴扭矩不可用 |
| DIFFERENTIAL_LOCK_STATE | 187 | -128 | 64/0 | 值无效（无效哨兵） |

无效值哨兵：字节通道 `-128`（0x80），16 位胎压通道 `65535`（0xFFFF）。

## 3. 姿态 / 方位（高德广播）

- Action `AUTONAVI_STANDARD_BROADCAST_SEND`，`KEY_TYPE=10066` + `EXTRA_LOCATION_INFO` JSON：
  `slopeValid` / `slopeValue` / `rollValue`；实测坡度 0.1°（valid）、侧倾 -0.1°。
- `KEY_TYPE=10065` 同 JSON 携带 `bearing`；实测方位 269.2°。
- 无效时回落 `Settings.System.slope_value` / `roll_value`（-9999 为无效；实测均 0）。
- GPS 海拔无、NMEA 报文 0 → 海拔仅能依赖 function 196（本车无效）。

## 4. 本工程接入（2026-11-06）

- `data/adapter/AptivFunctionClient`：`aptiv.core` compileOnly + `<uses-library required=false>`；
  单例轮询 2s（`HandlerThread`），回调仅作提前刷新；模拟器 `LinkageError` 一次性降级。
- `VehicleBridge`：胎压/胎温 160-167 接入；`hasTireData` 与 `hasData` 解耦；
  Pa/0.1kPa/kPa 三档归一化；state≠NORMAL、-128、65535 → NaN（UI 显示「--」）。
- `OffroadBridge` + `OffroadState`：姿态/方位（高德广播 + Settings 兜底）、海拔、气压、
  驾驶模式、前/中/后差速锁、前/后轴扭矩；无效项 valid=false。
- `OffroadWidget`（MEDIUM 4×2 / LARGE 6×2）+ `OffroadDetailPanel`；画廊「车辆」页可添加。
- 权限：`android.car.permission.CAR_VENDOR_EXTENSION`（platform 签名满足）。

## 5. 已知限制

- 差速锁为只读展示，未做写入（本车 function NOT_EXIST，实车无法验证写路径）。
- 胎压告警色未接入 168-183 的 COLOR function（语义未探明），仍用 200-300kPa 阈值 + car.* 告警位。
- Aptiv 服务死亡未做重连（当前仅首次连接成功后轮询）。

## 6. 2026-11-10 重构补充

- **差速锁已移除**：187/188/189/190/191/197/198 实车全部 `NOT_EXIST`，模型、轮询、UI 均删除。
- **扭矩 OEM 结论**：灵控球越野卡不读扭矩（`getEngineTorque` 为 -1 桩）；原车桌面/车控走
  Aptiv function 193/194 轴扭矩，受 `def_offroad_drive_axle_torque_enable` 开关控制；
  本车 193/194 为 `state=16/3 NOT_ACCESSIBLE`，原车方案同样无数据。
- **新扭矩源**：`AptivFunctionClient` 增加 VHAL float 属性探测
  `EMS_NET_ENGINE_TRQ(0x11600D0F)`、`BCM_ESTIMATED_TORQUE(0x116002ED)`、`ENGINE_RPM(0x11600305)`，
  按「发动机净扭矩 > 估算扭矩 > 轴扭矩」展示；不支持时只记一次日志并显示「—」。
- 视觉与数据流详见 `docs/design/offroad-widget-2026-11-10.md`。
