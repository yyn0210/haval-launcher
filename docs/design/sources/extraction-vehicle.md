# 提取记录：车辆数据/系统事件桥 API 面 — 来源 com.gwm.dynamiclauncher-2.1.046800.apk

> 对应 brief Source coverage S3。dexdump -d 静态实测。

## 1. CenterManager / EventCenter 架构

**进程内事件总线（两套同构）**
- `utils.eventcenter.EventCenter`（单例，HandlerThread 异步）：registerReceiver(EventInterface)/unregisterReceiver/sendEvent(I)/sendEvent(I,Object)/sendEvent(Event)/destroy；`EventInterface#getAcceptIds()[I + onReceive(Event)`；SparseArray<eventId, receivers>
- `lib.base.eventcenter.EventCenterV3`（V3 车型库）：EventInterfaceV3/EventV3/EventConstantV3

**数据分发中枢**
- `presenter.CenterManager`（实现 DynamicInterface+EventInterface）
  - getAcceptIds()=[666666]：启动/绑定完成事件 → bindData() 注册到各 Manager
  - `onValueChange(II[Object])` — **type=命令域**：1=Media、2=Navi、3=Weather、4=Vehicle、6=Setting、9=Account；key=子命令。按 type 转发 BallManager/FloatCardDataManager/LargeCardNotifyManager/WallPaper2PresenterManager/VehicleCollectInfoManager/VCSignalManager/SceneManagerV3V3E/ScreenSaverManager/WidgetMediaManager
  - getValue/setValue → parseMediaCmd/parseNaviCmd/parseWeatherCmd/parseVehicleCmd/parseSettingCmd/parseAccountCmd
  - bindData() 注册进 BallManager/WidgetMediaManager/SceneManagerV3V3E（registerDynamicInterface）、VCSignalManager/FloatCardDataManager/ScreenSaverManager/WallPaper2PresenterManager（registerDynamicListener）
- parseVehicleCmd key：isSupport/onClear/setValue/getValue/startApp（经 presenter.manager.vehicle.VehicleManager）；parseSettingCmd key→SettingManager.getBTConnectState/getWlanConnectState/getHotspotConnectState/getUSBConnectState/get*DeviceName

## 2. 事件码总表（EventConstant，classes2）

- 媒体卡片：520 MEDIA_CARD_KEY_CHANGE_INFO、521 CHANGE_STATE、522 CHANGE_PROGRESS、523 LAUNCHER_SCROLL；媒体数据：20 INFO/21 STATE/22 MODE/23 PROGRESS/26 SOURCELIST/28 LRC
- 导航：66 EVENT_NAVI_KEY_SCREEN、70 NAVI_KEY_CHANGE_STATE、72 CHANGE_INFO、76 ALTITUDE、77 CAMERA、78 NAVI_TYPE、80 FORM_STATE、81 LIGHT_STATE
- 设置/连接：310 BT_STATE、311 WLAN、312 HOTSPOT、313 USB、2030 SETTING_CHANGE_STATE
- 车辆：2000 DRIVE_CONTROL、2001 WINDOW、2002 HUD、2003 MONITORING、2004 DRIVE_SEAT、2005 PASS_SEAT、2007 MIRROR、2008 BASIC_LIGHT、2009 PERSONAL_LIGHT、2010 ATMOSPHERE_LIGHT、2011 WIRELESS_CHARGE、2012 HVAC、2013 CAR_STATE、2014 POWER_STATE、2015 CAR_SPEED、2016 WEATHER_INFO、2017 WEATHER_HOUR、2018 WEATHER_RECENT、2022 VEHICLE_NAVI、2038 CAR_POWER；里程能耗：2031 SEED_WARING、2032 ENERGY_WARING、2036 CUR_JOURNEY_DRIVETIME、2037 TIRE_TEMP_WARNING、2040 SPEED_SINCE_RESET、2041 ACCUMULATED_ODOMETER、2042 AVG_ENERGY_SINCE_RESET、2045 ACCUMULATED_DRIVETIME
- 场景卡：510 CHANGE_MEDIA、511 CHANGE_VEHICLE、512 CHANGE_NAVI、513 CHANGE_NEWS、700-719 场景开闭（NAP/CHILD/COOL/FOGGY/AVAS/HVAC/HOME/COMPANY/屏保VR）
- VC→ECO 空调联动：1000-1073（HVAC/AC/WHEEL_HEAT/ASS/DRIVER_WARM/COLD/PASSENGER 各 SET/GET/SUPPORT/ENABLE）
- 其他：410 版本更新、**420 壁纸**、600 账号、800-802 语音、1101/1102 AVAS、3020-3023 魔法卡片、5010-5015 EasyConn/USB、5002/5003 桌面编辑态、12050 主题
- EventConstantV3（V3 库）：10001 POWER、10003 TRAFFIC_SIGN、10004 ENERGY_MANAGEMENT、10007 UNLOCK_MODE、10009 CAR_WASH_MODE、10012 DRIVER_SEAT_MASSAGE、10015 EPB、10016 ASS、10024 ENERGY_RECOVERY_LEVEL、10035/10036 车灯、10037 FOG_LAMP、10038 DRIVING_SPEED_LOCK、10039 HUD、10040 REAR_DOOR、10041 WIRELESS_POWER、10044 HYBRID_MODE、10045 BATTERY_SOC_TARGET、10053-10066 HVAC 全套、10069 DRIVING_MODE、10077-10084 DISPLAY/温度单位/GEAR/SEAT_MEM

## 3. VehicleV3Manager

- `VehicleV3Manager$Companion`：getSPartNumber()/getPartNumber()/getBrandId()/getCarTypeCode()/getModelId()/getStyleCode()/getVin()/getSN()/getUin()/getVersion()/getHUTVersion()/getHutBrand()/getHutType()/getPropertyCode(I|String)/getActionActor()/getSupportActor()/getV3InfoHandler()/getVCLoadingState()/isV3OrV3E()/isVSGClosed()/closeVSG()/selectActor()
- `VehicleV3Constant`：PART_NUMBER_V3E/V3_APTIV/V3_FORYOUNG；TYPE_B01/B06(B06H/B06HEV/B06R)/P01 系列（哈弗 H6=B06 系）
- `VehiclePropertyInterface` getter：getSpeed/getPowerMode/getGearPosition/getOutsideTemp/getTirePressure*/getTireTemperature*/getHVACDriver/PassengerTemperature/FanSpeed/AC(zone)/座椅加热通风按摩/氛围灯 getAmbientColor/Brightness/getBrightnessCluster/Overall/Info/getDisplayMode/getVRDriverWindowState 等
- `VehicleSupportInterface#isSupportXXX()`（约 60 项能力查询）；`VehicleActionInterface#closeXXX(int)`
- `VehicleV3InfoHandle#getEventID(I)I` property→事件码映射

## 4. smartdataclient / smartdataserver（AIDL com.gwm.smartdata）

- `ISmartAnalyzeRequest#doOnRequest(String reqKey, Bundle, ISmartAnalyzeRequestCallback)`/cancel；回调 onSmartAnalyzeResponse(String,String)/onError
- `ISmartAnalyzeNotification#registerSmartAnalyzedNotification(String, Bundle, callback)`/unRegister；onNotificationReceived(String,String)
- `ISmartAnalyzeCollect#collectData(String, Bundle)`；ISmartDataAnalyze 聚合入口
- 客户端 `SmartDataAnalyzeClientManager#bind(Context)/unbind/getDispatcher(String)/registerConnectChangeListener`
- 数据项 reqKey：smart.request.recently_used_app / recently_used_vehicle / recently_used_vehicle_hvac / del_app / network_info / smart_hud_brightness；collectKey：smart.collect.app_info / common_vehicle / network_info

## 5. com.gwm.android.adapter（GET_DATA/SET_DATA 键值车况通道）

`com.gwm.android.adapter.client.GwmAdapterClient`（单例，v1.0.6）：
- connectServer([String],ServiceStateListener)/disconnectServer；服务 action `com.gwm.intent.action.ADAPTER_SERVICE_START`/`gwm.android.intent.action.START_ADAPTER_SERVICE`
- getData(String)String / getData(String,Bundle) / getData(String,Bundle,IDataChangedListener$Stub) / getData([String])[String]；getDataForcely(...)
- setData(String,String[,Bundle[,RollbackListener]]) / setDataSync(...)→Bundle
- registerDataChangeListener(String|String[], DataChangeListener)→onChanged(key,value,Bundle)；registerServiceStateListener

**线路协议（2026-11-05 自 classes7.dex 反汇编补全，供 GwmAdapterClient 整类移植）：**
- 服务端 AIDL 描述符 `com.gwm.android.adapter.IGwmAdapterService`，事务码=声明序：①`String[] c(RequestData)` 取多值 ②`boolean b(RequestData)` 写多值 ③`boolean a(String key,String[] values,IDataChangedListener)` 带初值订阅 ④`boolean a(String key,IDataChangedListener)` 订阅 ⑤`String a(RequestData)` 取单值 ⑥`Bundle e(RequestData)` Bundle 取值 ⑦`Bundle d(RequestData)` Bundle 取值(强刷)；均 `readException` 后读返回值。
- RequestData（`server/a/b`）Parcel 写序：`writeString(pkg)`→`writeStringArray(ids)`→`writeStringArray(values)`→`writeInt(sync)`→`writeBundle(bundle)`。
- 回调 AIDL 描述符 `com.gwm.android.adapter.IDataChangedListener`，`TRANSACTION_onChanged=1`：`enforceInterface`→`readString key`→`readString value`→`readInt`(0=null 否则 `readBundle`)→`onChanged(key,value,bundle)`→`reply.writeString(DESCRIPTOR)`→true；oneway 魔数 `0x5f4e5446` 走 defaultImpl 分支。
- 服务端点：`serverId` 链 `gwm_adapter`（bind `com.gwm.intent.action.ADAPTER_SERVICE_START`）→`gwm_adapter_sys`（`android.os.ServiceManager.getService` 反射）；`gwm.android.intent.action.START_ADAPTER_SERVICE` 用于 startService 拉活；`adapter_servers_config` 设置键可覆盖；重启广播（extra `serverId`）触发重连；客户端版本 1.0.6。

**数据 key（共 249 个 car.*，核心）**
- 基本：car.basic.vin_code、power_mode(最高频)、vehicle_speed、ivi_vehicle_speed、driving_ready_state、engine_state
- 里程/能耗：total_odometer、accumulated_odometer、remain_odometer、cur_journey_odometer、avg_fuel_hundred_km_consumption、instant_fuel_consumption、remain_fuel_percentage、car.ev_info.cur_battery_power_percentage(SOC)、electric_mode_remain_odometer、fuel_mode_remain_odometer、avg_ev_hundred_km_consumption、energy_consume_info
- 胎压：car.basic.tpms_status(_6)、tire.temp_pressure.status(_6)、tirepress_warning、tiretemp_warning
- 车门/车窗/灯：door_status、window_status、sunroof_status、sunshade_status、gear_status、low_beam_light_status、car.light_setting.*(headlight_switch/rear_fog_lamp/ambient_light.*)
- 温度：outside_temp、car.hvac.driver_temperature(_stepless)、passenger_temperature
- 媒体键：media.base.all_info/current_info/lrc/play/pause/play_next/play_previous/seek/audio_source_list/play_collection
- 天气：weather.forecast.current/future_day/future_hour/sync；系统：sys.tbox.cur_call_info(来电)、sys.basic.sn_code/os_version、sys.other.keyevent_notify、cmd.common.request.data/set

## 6. adayo / vendor.aptiv 接口

- `com.adayo.module.servicecenterproxy.ServiceCenterManager`：connectService()、invokeFunc(String,String,String,long,Bundle)I（cmd.common.request.* 通道）、registerFunctionEntry、notifyResult；AIDL IFunctionAIDL/IFunctionCallbackAIDL
- `com.adayo.mcucommproxy.McuCommManager`：connectMcuCommServer()、registMcuCommCallback(IMcuCommCallback,byte)、mcuCommSendcmd(byte[],char)；McuCommMsg0x830C（speedA/milageA/everageFuelA/timeA 小计行程）、0x830F（drive/oil）— 车况卡 V3 数据源（VehicleInfoManager.calculateOverView/calculate830COverView）
- `aptiv.car.configuration.AptivConfigurationManager`：getConfigProjectCode(Context)/getConfigCarplayEnable/getConfigOmniviewSystem/getConfigFrontSensor
- `aptiv.aptivcommonservice.personalcenter.PersonalCenterManager`：createPersonalCenterManager(Context,ServiceConnection)/getCurrentUserInfo/getCurrentUserBeanId/getPersonalCenterLoginStatus/getVisitorMode/getVisitorAppSwitch

## 7. 蓝牙/电话

- HFP：`com.adayo.fpresenter.bluetooth.listeners.IBluetoothHfpCallbackListener`：onHfpIncomingCallNumber(addr,num)/onHfpOutgoingCallNumber/onHfpCallStateChanged(addr,state,callId)/onHfpCallingTimeChanged/onHfpRemoteDeviceBatteryStatusChanged 等
- PBAP 联系人：IBluetoothPbapCallbackListener#onPbapStateChanged/onPbapDownloadNotify；PhoneContactsPresenter/FavoriteContactsPresenter
- 互联/投屏（自有 AIDL，绑 com.gwm.app.linkcenter.service.LinkCenterService）：`link.remote.LinkRemote`#setOnPhoneStatusChangedCallback/setOnLinkStatusChangedCallback/setOnMirrorStatusChangedCallback/startMirror/stopMirror/isWindowMirror；回调 onPhoneInfoChanged(GwmPhoneInfo)/onLinkTypeChanged(I)/onMirrorStarted(IZ)；blsdkconnectlib.V3MapLinkManager/V3EMapLinkManager/BlLinkManager；HiCar/CarLife 经 com.beantechs.linkfusion（content://com.beantechs.linkfusion/link_info）
- 蓝牙状态：SettingManager#getBTConnectState()/getBtDeviceName()（事件 310）

## 8. VHAL / Car API

- 包内无 android.hardware.automotive.vehicle 直接调用；三层替代：
  - `android.car.Car.createCar(Context,ServiceConnection)`（model.vehicle.GwmVehicleActor/VehicleActor）
  - `android.car.hardware.property.CarPropertyManager#registerListener(listener,propId,rate)`（HyInfoCallback，vendor 扩展 propId 0x17400310-0x17400319、0x11600580 等）
  - `android.car.hardware.setting.GwmCarSettingManager`：getIntProperty/getFloatProperty/getFloatArrayProperty(id,area)/isPropertyAvailable/registerCallback(GwmCarSettingEventCallback)
- 静态配置：persist.vendor.gwm.cfg.*（tpms 等）SystemProperties

## 车况小组件可绑定信号总结

| 数据项 | 取数路径 |
|---|---|
| 车速 | adapter car.basic.vehicle_speed / VehiclePropertyInterface.getSpeed() |
| 续航（油/电/PHEV） | VehicleInfoInterface#getElectricModeRemainOdometer/getFuelRemainOdometer；car.basic.remain_odometer / car.ev_info.*_remain_odometer |
| SOC/能耗 | car.ev_info.cur_battery_power_percentage、energy_consume_info、avg_*_hundred_km_consumption |
| 里程（总/小计） | car.basic.total_odometer / cur_journey_odometer；V3 McuCommMsg0x830C |
| 胎压/胎温 | IVehicleInfoInterface#getTirePressure*/getTireTemperature*（AIDL 回调 onBarValueChange/onTemperatureValueChange）；car.basic.tpms_status |
| 外温/空调温度 | getOutsideTemperature()、car.basic.outside_temp、car.hvac.*_temperature |
| 车门/车窗/档位/灯 | car.basic.door_status/window_status/gear_status/low_beam_light_status（registerDataChangeListener） |
| 电源/行车状态 | car.basic.power_mode、driving_ready_state（事件 2014/2038） |
| 天气 | WeatherManager.getWeatherInfo/Hour/Recent（事件 2016-2018；weather.forecast.*） |
| 蓝牙/电话 | SettingManager.getBTConnectState（310）+ adayo HFP + sys.tbox.cur_call_info |
| 导航 | NaviManager/NaviCallback（66-81），NaviBean/TBTBean/NaviAddressBean |

事件流：外部源（adapter onChanged/AIDL 回调/Car 属性/广播）→ EventCenter.sendEvent(eventId,obj) → 各 Manager parseCmd → CenterManager.onValueChange(type,key,values) → 卡片 ViewModel；主动取数 DynamicInterface.getValue(type,key,default) 反向到 Manager/adapter。
