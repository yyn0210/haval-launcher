# 提取记录：导航/天气/时钟/语音/场景/车控入口/多屏/其他 API 面 — 来源 com.gwm.dynamiclauncher-2.1.046800.apk

> 对应 brief Source coverage S5（功能域部分）。dexdump -d 静态实测。

## 1. 导航 naviwidget

- 类：naviwidget/view/{NaviWidgetView,NaviSmallWidgetView,NaviRouterWidgetView}（继承 floatcard/base/SoundTouchCardView，三态 LifeState）、vm/{EventViewModel,TbtViewModel}、TBTHmiData
- 数据到达：EventViewModel.registerEventMsg(from,int[] ids)→EventCenter.registerReceiver；事件 66 EVENT_NAVI_KEY_SCREEN、70/72 change state/info、76 altitude、78 NAVI_TYPE_CALLBACK、80 FORM_STATE、81 LIGHT_STATE、718/719 家/公司地址、2022 VEHICLE_NAVI
- 外部入口：FloatCardDataManager.onValueChange→parseCmd 把 NaviAddressBean(getHomeAddress/getCompanyAddress)/NaviLightBean/NaviFormStateBean（Parcelable）转事件；VehicleInfoHandle.getEventID(String) 键名→事件号
- 卡片→地图指令：FloatCardDataManager.setValue(2,51/52/53,"") = 回家/去公司/搜索（埋点 ball_map_location 1/2/3）
- Actor：model/navi/*Actor（Navi/Cux650/Gux550/V3/V3E/Smart，实现 basemodel/navi/NaviInterface）；SmartNaviActor/NaviGux550Actor 协议键 ID_430_*/ID_550_*(TBT/CAR_LOCATION/GUIDE_STATUS/MAP_STATUS…)/ID_650_*(GET_TBT_INFO/GET_NAVI_STATE/NAVI_EXIT/OPEN_MAP_PAGE/SET_MAP_SCALE/ELECTRONIC_EYE…)
- `com.gwm.map.external.naviagent.NaviAgentManager`：AIDL INaviAidlInterface.doRequest(String)+registerNaviAgentCallback；请求串 key="123456789"、ver="v20220101"、type="request"（enterNavi/exitNavi）
- `com.gwm.map.sdk.MapControl.requestAsync(String)/requestAsyncWithExtra(String,Bundle)+MapCallback`（高德系 binder）
- 高德广播兼容：NaviV3Actor 监听 AUTONAVI_STANDARD_BROADCAST_SEND（pkg com.autonavi.amapauto，extras JSON protocolId/data）；AutoNaviSendBroadcast 发 AUTONAVI_STANDARD_BROADCAST_RECV
- 卡片字段：TBTHmiData(img:[B 转向图、nextRouteName、awayFromCross:Pair、residueDistance:Pair、arriveTime)；另显 vehicle_speed（car.basic.vehicle_speed）、navi_volume（sys.settings.audio.navi_volume）；naviType "navi650"/navi430

## 2. 天气

- 4 Actor 按平台：WeatherActor（绑 com.beantechs.weatherservice AIDL）、WeatherCuxActor（locationCallBack+getWeatherInfo/Hour/Recent）、WeatherGux2Actor(+Network)（com.gwm.smartrequest.mgr.SmartRequestWeatherRouter.getWeather():WeatherEntity{weatherNow,areaPo,airNow,weatherHours,weatherDays}）、WeatherV3Actor$SmartWeatherController(+TetheringCallback)
- 事件：2016 WEATHER_INFO / 2017 WEATHER_HOUR / 2018 WEATHER_RECENT（2017 与 EVENT_ID_MEDIA 常量复用）
- WeatherBean 字段：cityName、weather、weatherTxt、currentTmp、maxTmp、minTmp、air、airQuality、wind、warnings、emptyDataCode；WeatherHourBean/WeatherRecentBean$RecentBean
- 联网：/hubdm/information-api/v3/weathers/comprehensiveness；选型按 CarPropertiesUtils.projectCode()（B01/P11/B26/B16/B07…）

## 3. 时钟/时间

- 无系统 TimeManager；系统时间 + 广播 android.intent.action.TIME_SET/TIME_TICK/TIMEZONE_CHANGED
- TimeValueChangeController.registerContentObserver：Settings 键 time_12_24（12/24h）；屏保时钟 AlphaPagerDreamService+ScreenSaverV3Activity

## 4. 语音 VR/TTS

- vrlib/VRManager：反射探测 View VR 能力（performRegisterScene/setVrOperationEnabled/splitVrKeywords/isSupportVrScene）=语音穿透/高亮兼容层；VrNestedScrollView/VrRecyclerView
- dynamicvrlib/DynamicVRManager：bind DynamicService，action com.gwm.dynamiclauncher.DYNAMIC_VR_SERVICE_START；AIDL IVRDynamicCallback.onVRResultCallback(resultKey,…)
- 语音服务 AIDL：com.gwm.speech.IVrClientInterface#registerVrCallback(String,IProtocolCallBack)/sendMsgToSpeech(String,String)/unregisterVrCallback；事件 800 EVENT_ID_VR_REFRESH、801 VR_RESULT、802 VR_KEYS_CHANGED
- TTS：ttstools/TTSProxy（单例 init/send2TTS/registerTTSListener/release）；partNumber 分流：V3_APTIV→com.aptiv.thirdpartytts.TtsAdapter.start(String)、V3_FORYOUNG→com.iflytek.adapter.ttsservice.TtsServiceAgent.startSpeak(String)；com.gwm.tts.service.TTSService binder
- 权限 com.gwm.permission.SUPPORT_VR_SPEAK + com.tencent.wecarspeech.vframework.SYSTEM_EVENT；wecarspeech 服务（腾讯 TAI）；语音窗 Dock：com.gwm.voice.action.DOCK_CLICK（同 com.android.systemui.intent.action.DOCK_CLICK）

## 5. 场景模式 scenemode

- 卡片：GoHomeCard、CompanyCard、SceneNapCard、SceneFoggyCard、SceneCoolCard、SceneWashCard、SceneEVCard、SceneAVASCard、ScenePrivateCard、SceneYoungMasterCard、SceneLightCardV3V3E、SceneHvacCardV3V3E、SceneScreenSaverCardV3V3E；基类 BaseSceneCard
- 引擎：SceneManager（goHome/goCompany/openNapMode/closeNapMode/startFoggy/ closeCarWindow/closeScreenSaverActivity→action …screensaver.EXIT；快照恢复 mLastCoolMode*/mLastFoggyMode*）；SceneManagerV3V3E；SceneModeWindowManager；SceneSettingManager；DialogManager
- 车控写入键（adapter）：car.hvac.{power_mode,fan_speed,auto_enable,driver/pass/rear_*_temperature,rear_fan_speed}、car.comfort_setting.driver_seat_ventilation_level(_nine)、car.light_setting.ambient_light.{enable,brightness,breathing_mode_switch,dynamic_mode,music_follow,multicolor_static_config}、car.fragrance.status、car.basic.{window_status,first_row_rest_mode,second_row_*_person}、car.drive.setting.outside_view_mirror_fold_state
- 常量 SceneConstant（SCENEMODE_{CHILD,EV,PRIVATE}="child_mode_status"…、SP_KEY_HVAC_TEMPERATURE_HOME/COMPANY）；事件 700-719 场景开闭、718/719 家/公司地址、510-513 SCENE_CHANGE_*

## 6. 车控/设置入口

- 车辆信号总线：GwmAdapterClient（见 extraction-vehicle.md §5）；服务 action com.gwm.intent.action.ADAPTER_SERVICE_START；权限 GET_DATA/SET_DATA
- watchsetting = "球桌"表盘/时钟样式设置（非车辆设置）：WatchSettingConfig(isSupportCommon/DisplaySet/Game/MsgSetting/ShortCutsFunction/ShowQuality/Tool)、WatchContentType/WatchSizeType/WatchStyleType、WatchSettingDataManager/BallIdleDataManager
- 打开设置/空调/车辆页：VCWindowManager.vcGoSetting→ComponentName(com.gwm.app.vehicle.center, com.gwm.app_vehicle_center.VehicleDesignMainActivity)，URI gwm://vehicle/menu?data_id=；深链 com.gwmv3.vehicle.enter_vehicle_setting；空调 com.gwm.app.hvac + action com.gwm.intent.action.CLOSE_CUSTOM_VIEW（SCENE_CLOSE_AC_PAGE_ACTION）；其他 com.gwm.intent.action.CLOSE_APP、TOGGLE_HVAC_FRONT_CONTROLS、HARDKEY_SERVICE_START；com.gwm.app.hardkey.IHardKeyService/ISceneKeyListener/IHardKeyListener
- 360/环绕：aptiv/camera/{avm AptivAvmCallback,svm,svc,rvc,srvc}+ADAYO_SOURCE_AVM；Vcontrol_AvmAutoSw、VehicleV3ActorAvm/V3E

## 7. 多屏 Aptiv

- Laptiv/* 库（classes.dex）：car(115)/media(254)/support(97,AptivCarClient/AndroidCarClient)/bluetooth/camera/thememanager/aptivcommonservice.personalcenter
- 注：AptivMultiDisplayService.<clinit> propertyId→DataType 映射类不在本 APK（proptable.py 解析的是外部库）；此处仅 Laptiv/multidisplay/MultiDisplayInterface(.connect/getManager) + AptivMultiDisplayManager
- 使用方 CommonAptivManager：initThreeFlinger()/reConnectMultiDisplayInterface()→MultiDisplayInterface(ctx,ConnectionCallback).connect()（三指飞屏/副屏通道）；聚合 mAptivCarClient/mAndroidCarClient/mAptivMultiDisplayManager/mAptivSourceManager/mAptivCarAudioManager/mPersonalCenterManager；focus API addFocusListener/findFocus/hasFocus/setMultiFocusListener
- 副屏判定：com.gwm.app.base.util.ScreenUtilKt.hasMultiDisplay()=hasFrontPassengerScreen()||hasTopPassengerScreen()

## 8. 其他能力

- 通知：presenter/notification/NManager+NotificationListener+NotificationManager（onNotificationPosted→大卡片/通知卡，BIND_NOTIFICATION_LISTENER_SERVICE）
- 游戏：gamelib/{GameInitStack,GameInfoManager,GameShareManager}+SmartGameInitTask；smartgame/JBox2DRedPacketView（红包雨）；GameHomeActivity/GameActivity/EasterEgg*；资源 OSS lkq-oss.gwm.com.cn（bucket light-app-lkq-prd/qa）；彩蛋事件 2046-2061
- 自升级 update：V3UpdateActor（API_GET_APP_VERSIONS/API_GET_APP_DOWNLOAD_PATH、forceUpdate）；HOST https://uapp-api.gwm.com.cn（test-uapp-api…）
- 在线卡片商店/轻应用：ApiConstants HOST hugdm(.sit/-test).gwmcloudcn.com，/crowdfunding/api/v1/applet/{getCardList,saveCardList,getQrcode,saveQRCode,getGuestBook,saveGuestBook,wallpaper}；埋点 r-api.gwm.com.cn；含 API_KEY/APP_KEY 常量
- 其他 AIDL：utils/model/I{VehicleInfo,Applist,VC,Media,Center}Interface+I*Callback（桌面对外）；link/remote/LinkRemote（手机互联）；com.gwm.eco.common.ipc.IServiceHost；IAccountService；ISmartAnalyze*

## 其余功能小组件可行性总结

- 高可行（包内数据/事件可复刻）：导航卡（66-81/2022+TBTHmiData；AUTONAVI_* 协议可仿写）、天气卡（WeatherBean+2016-2018 或 SmartRequestWeatherRouter）、时钟（TIME_* 广播+time_12_24 observer）、场景卡（700-719+car.* 快照，GwmAdapterClient 可写）、游戏/彩蛋
- 中：TTS 播报（TTSProxy 双通道，按 partNumber 判定）、VR 联动（bind DynamicService+IVrClientInterface，协议私有）、设置/空调跳转（ComponentName/gwm:// 深链依赖目标 App）
- 低/外部依赖：多屏副屏投送（aptiv/multidisplay 实现类在外部库）、在线卡片商店（hugdm 域名+签名鉴权）、OTA（uapp-api 私有）
- 受权限约束：SET_DATA 车控需系统权限；NotificationListener、wecarspeech SYSTEM_EVENT 为签名级权限（新 APK 用 platform 签名可满足）
