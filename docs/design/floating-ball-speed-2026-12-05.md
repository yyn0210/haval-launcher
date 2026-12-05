# 悬浮球车速显示修复（2026-12-05）

## 问题

用户反馈悬浮球车速与灵控球/实际车速不一致。上一轮（2026-11-28）为了修「表显 30 多、悬浮球 300 多」，
把所有来源都按 0.1km/h 定点处理，并在 Aptiv VHAL 通路上加了基于 `CarPropertyConfig.max` 的
量纲猜测（`max>300` 或 `raw>260` 即除以 10）。实车复测后仍然不正确。

## 根因

对照本机反编译的灵控球 v9（`analysis/lingkongqiu/smali`，包 `com.gwm.dynamiclauncher`）：

1. 悬浮球车速 `BallWatchSpeedModel.getSpeed()` 调用
   `BallManager.getValue(4, 0xc9, "car.basic.vehicle_speed")`；
2. `CenterManager.parseVehicleCmd` 把它路由到 `VehicleManager.getValue` → `VehicleActor.getSpeed()`；
3. `VehicleActor.getSpeed()` 读 `GwmCarSettingManager.getFloatProperty(ID_GWM_VEHSPD, 0)`（`0x11600207`），
   再调用 `VehicleConverUtilExtKt.speedWithQnx(raw)`：

   ```text
   raw < 1.0  -> 0
   否则       -> roundToInt(raw * 1.03 + 1.3)
   ```

   `VehicleActor.cmdSpeedChange` 的实时回调同样走 `speedWithQnx`，**没有任何 0.1 量纲分支**。

因此灵控球的车速值是「VHAL 原始 float × 1.03 + 1.3」，30km/h 显示约 32，30.5 显示 33。
我们的 11-28 实现有两个偏差：

- `speedRawScale` 可能把原始值误判为 0.1km/h，把 30 变成 3（或把 533 变成 53）；
- `car.basic.vehicle_speed` 来自 GWM adapter 总线，是另一条 0.1km/h 定点链路（30.5→"305"），
  会与 Aptiv VHAL 的结果互相覆盖，导致悬浮球在两个数之间跳。

## 修复

| 文件 | 改动 |
| --- | --- |
| `app/src/main/java/com/janeluo/launcher/util/SpeedUnit.java` | `vhalKmh(raw)` 改为灵控球 `speedWithQnx`（`raw<1→0`，否则 `round(raw*1.03+1.3)`，夹 0–240）；删除量纲参数与 1.02929 近似值；`adapterKmh`（0.1km/h→km/h）保留 |
| `app/src/main/java/com/janeluo/launcher/data/adapter/AptivFunctionClient.java` | 删除 `speedRawScale()` 与 `CarPropertyConfig.max` 猜测；每 2s 轮询都回放一次车速（数值不变也刷新在线时间） |
| `app/src/main/java/com/janeluo/launcher/data/VehicleBridge.java` | Aptiv VHAL 样本 10s 内优先；adapter 仅在 VHAL 不可用时兜底；新增 `aptivSpeedAtMs` |
| `app/src/main/java/com/janeluo/launcher/data/VehicleState.java` | 新增 `speedValid`，悬浮球无有效车速时显示「—」 |
| `app/src/main/java/com/janeluo/launcher/ui/ball/BallStyle.java` | 车速样式改用 `speedValid` |
| `app/src/test/java/com/janeluo/launcher/util/SpeedUnitTest.java` | 3 组 JVM 单测锁住换算 |

## 验证

- `:app:testDebugUnitTest --tests com.janeluo.launcher.util.SpeedUnitTest`：3/3 通过。
  关键用例：`vhalKmh(30)=32`、`vhalKmh(30.5)=33`、`vhalKmh(0.9)=0`、`vhalKmh(1000)=240`、
  `vhalKmh(533)=240`（旧实现会得到 53）、`adapterKmh("305")=31`。
- `:app:assembleDebug`：BUILD SUCCESSFUL。
- 实车离线，未做车上复测；连车后可用日志
  `aptiv vehicle speed=… rawSpeed=…` 与 `vehicle adapter speed raw=… ignored (aptiv wins)` 核对。

## 已知限制

- 不同车型（非 APTIV/QNX 平台）灵控球使用 `checkSpeed`（仅 clamp 0–260、不做 1.03 标定）；本项目目标车型为
  APTIV H6，沿用 `speedWithQnx`。若后续适配其他平台，需要在 `SpeedUnit` 增加分支。
- 悬浮球显示按整数 km/h，与灵控球一致；不做小数位。
