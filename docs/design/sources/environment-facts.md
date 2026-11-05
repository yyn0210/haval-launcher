# 提取记录：车机环境事实 — 来源 4038-usb 刷机包 + 实车证据

> 对应 brief Source coverage S6/S8。已交叉验证。

## 硬件与系统

| 事实 | 值 | 来源 |
|---|---|---|
| 平台 | APTIV GWM V3（Renesas R-Car + APTIV 服务），固件包 4038-usb（CHWM_V3 / CHWM_V3_64 / R7 分区） | 刷机包目录结构 |
| Android 版本 | Android 9（API 28） | launcher manifest minSdk=targetSdk=28；灵控球说明.md 实车实测 |
| 品牌 | ro.product.brand=APTIV（4038 system.img 实测；走 MediaV3Actor partNumber=0） | 灵控球说明.md v2 记录 |
| 中控分辨率 | **1920×720**（12.3" 横长屏） | 实车截图 test_v6_1.png / v6-实车-封面正常.png（1920×720） |
| 多屏 | 是（仪表+中控；系统含 AptivMultiDisplayService、ScreenUtilKt.hasMultiDisplay/hasFrontPassengerScreen/hasTopPassengerScreen） | init 服务表 + classes7 |
| VHAL | android.hardware.automotive.vehicle@2.0-service.aptiv 存在；桌面经 GwmAdapterClient/android.car.* 间接取数 | 4038-usb/system init rc 清单 |
| 关键系统服务 | aptiv：audio/automotive.audiocontrol/evs/gnss/light/sensors@aptiv；renesas：audio/graphics.composer/health/keymaster/usb；gwmv3：bluetooth；broadcastradio@1.1-aptiv | analysis/init 目录（4038 提取） |
| 预装桌面相关 | com.gwmv3.launcher（旧桌面）、com.gwm.dynamiclauncher（灵控球，当前 HOME）、com.android.car/systemui、com.aptiv.*（car/mediator/media/navigation/radio/settingservice…）、com.iflytek、com.woapp.hebei | 车机/ 目录（4038 提取的 APK）+ 逆向目录 |
| 实车调试 | WiFi ADB 192.168.40.161:5555（gwmv3/APTIV） | 灵控球说明.md v5/v6 联调记录 |

## HOME 与签名

| 事实 | 值 | 来源 |
|---|---|---|
| 当前 HOME | com.gwm.dynamiclauncher/.ball.ball.DynamicLauncherActivity（category.HOME + LAUNCHER_APP + DEFAULT + LAUNCHER） | manifest_base.txt |
| HOME 切换机制 | 广播 com.gwm.app.gwmscenelauncher.CHANGE_HOME_COMPONENT（DockReceiver 监听，场景启动器下发） | manifest_base.txt + DockReceiver |
| 灵控球签名 | AOSP platform 证书（CN=Android, SHA256 c8a2e9bc…192ab8），sharedUserId=android.uid.system | 灵控球说明.md |
| 用户持有的密钥 | platform.pk8/x509.pem（D:\工作文件\00. 简洛\哈弗H6\车机\analysis\lingkongqiu\tools\keys\） | 灵控球说明.md 构建目录 |
| 覆盖安装 | platform 同签名可 adb install -r -d 覆盖；versionCode 需调高便于覆盖 | 灵控球说明.md v1-v7 实践 |
| 主题包 | GWM theme apk 体系（theme0201/0301/0302/0401.apk，2022-12 版） | 逆向目录 |
| 车型代码 | 哈弗 H6 = B06 系（B06/B06H/B06HEV/B06R），VehicleV3Constant.TYPE_* | classes9 常量 |
| 空调面板 | gwm_hvac_panel_status（屏保联动）；TOGGLE_HVAC_CONTROLS protected-broadcast | screensaver + manifest |

## 对设计的约束结论

1. 设计分辨率固定 1920×720，density 参考实车（横长屏，非手机比例）。
2. 新 APK 必须 platform 签名（sharedUserId=android.uid.system 或至少签名级权限）才能：绑定 adapter 服务（GET_DATA/SET_DATA）、MEDIA_CONTENT_CONTROL、NotificationListener、wecarspeech SYSTEM_EVENT、INSTALL_SHORTCUT。
3. HOME 切换：注册 category.HOME + 监听 CHANGE_HOME_COMPONENT 保持与场景启动器兼容；保留回退到灵控球的入口。
4. Android 9：不可用 Android 10+ API（如深色主题系统支持、GestureNav、屏幕录制 API）；Compose 需旧版本兼容或直接传统 View 体系。
