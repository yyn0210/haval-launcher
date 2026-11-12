# API 提取清单（api-inventory）

> 来源：`com.gwm.dynamiclauncher-2.1.046800.apk`（dexdump -d 全量 14 dex 逆向）+ 4038-usb 刷机包 + 实车验证。
> 原始提取记录见 [sources/extraction-media.md](sources/extraction-media.md)、[extraction-vehicle.md](sources/extraction-vehicle.md)、[extraction-framework.md](sources/extraction-framework.md)、[extraction-features.md](sources/extraction-features.md)、[environment-facts.md](sources/environment-facts.md)。
> 条目编号规则：`域缩写-序号`（MED 媒体 / VEH 车辆数据 / EVT 事件总线 / WP 壁纸与框架 / NAV 导航 / WTH 天气 / CLK 时钟 / VR 语音 / SCN 场景 / CTL 车控入口 / APP 应用列表 / SYS HOME与系统）。
> 可行性分级：**A 直接复用**（原包链路完整，照搬调用即可）｜**B 需适配**（机制在，需新 APK 自行接线/封装）｜**C 外部依赖**（依赖车机其他应用/服务，需运行期探测）｜**D 权限受限**（需 platform 签名，新 APK 已按 platform 签名设计则可满足）。

## 0. 新 APK 总体接入架构

```
┌────────────────────────── 新桌面 APK（platform 签名，sharedUserId 可选 android.uid.system）──────────────────────────┐
│ UI 层：主页网格 / 卡片视图 / Dock / 应用抽屉 / 壁纸层（自绘）                                                             │
│ 卡片框架：CardContainer + ICard 协议（自建，语义对齐原包 ICard/ICardSizeMode）                                            │
│ 数据桥层（自建，对齐原包 CenterManager 语义）：                                                                          │
│   ├─ GwmAdapterClient（复制/移植，连 adapter 服务）─────── car.* 键值 + DataChangeListener                                │
│   ├─ EventCenter（自建进程内总线，事件码沿用原包 EventConstant）                                                          │
│   ├─ 媒体：WidgetMediaManager 语义（type=1，key 见 MED 域）→ MultiMediaManager(APTIV) / PlayManager(华阳) 分品牌路由      │
│   ├─ android.car.Car / CarPropertyManager（车速等高频信号，补充 adapter 低频不足）                                        │
│   └─ 系统：LauncherApps / PackageManager / MediaSession / NotificationListener                                           │
│ 持久化：favorites 风格三表（对齐原包 LauncherProvider 模型）+ 壁纸 Room 表（对齐 thememanager 模型）                       │
└──────────────────────────────────────────────────────────────────────────────────────────────────────────────────────┘
```

服务端点（外部依赖，仅参考，本期不实现）：在线壁纸/卡片商店 `hugdm.gwmcloudcn.com`、OTA `uapp-api.gwm.com.cn`、游戏资源 `lkq-oss.gwm.com.cn`（见 extraction-features.md §8）。

---

## 1. MED 媒体域（音乐/收音机/歌词）

| ID | API | 用途 | 调用方式 | 权限 | 可行性 |
|---|---|---|---|---|---|
| MED-01 | `utils.bean.MediaBean`（Parcelable） | 曲目数据模型：name/singer/album/cover/duration/progress/source/pkg/collected/isSupportLrc/isRadioScan… | 订阅回调获得 | — | A |
| MED-02 | `WidgetMediaManager#onValueChange(type=1,key,values)` | 媒体数据回调入口 | 注册 `DynamicInterface` | — | A |
| MED-03 | 数据回调 key：`20`onMediaChange(MediaBean)、`21`onPlayStateChange、`22`onModeChange、`23`onProgressChange、`26`onMediaSourceListCallback(MediaSourceBean)、`28`onMediaLrcChange(MediaLrcBean) | 卡片刷新数据源 | 订阅 | — | A |
| MED-04 | 控制 setValue(type=1,key)：`5`play、`6`pause、`7`pre、`8`next、`10`setProgress、`12`setPlayMode、`17`setMediaSource(Pair)、`0`startMediaApp、`15/16/playRecommend/playCollect` | 播放控制 | 设置 | — | A |
| MED-05 | 查询 getValue：`(1,1)`getPlayState、`(1,2)`getMediaInfo、`(1,18)`getMediaSourceList、`(1,29)`getLrc(mediaId) | 主动取数 | 查询 | — | A |
| MED-06 | `EventConstant`：520 MEDIA_CARD_KEY_CHANGE_INFO、521 CHANGE_STATE、522 CHANGE_PROGRESS、523 LAUNCHER_SCROLL、2017 EVENT_ID_MEDIA | 进程内事件 | EventCenter.sendEvent | — | A |
| MED-07 | `MediaSourceBean`+`SourceInfo`{mediaType/name/pkg/icon} | 音源列表模型（蓝牙/收音机/USB/QQ音乐/播客…） | 订阅 key=26 | — | A |
| MED-08 | `MediaSourceComponent#requestData()` 语义 | 打开音源弹窗时重新拉列表 | 查询+UI | — | A |
| MED-09 | `MediaSourceManager#getIcon32x32(source,pkg,boolean)/getIcon94x94(mediaType,pkg,boolean)` | 音源图标 | 查询 | — | B（资源移植或自建映射） |
| MED-10 | `MediaSource` 常量：music/bluetooth/radio/radio_fm/radio_am/online_radio/qq_music/audio_book/linkfusion/wecarflow；MediaType 0-9（USB/FM/AM/BT/WECARFLOW/听伴/CARPLAY/IPOD/LINK/网易云） | 音源标识 | 常量 | — | A |
| MED-11 | `com.gwmv3.multimedia.MultiMediaManager`（单例）：play/play(I)/pause/next/previous/seekTo/setPlayMode/getPlaybackState/getPosition/getSourceList/getFavoriteList + addOnSourceChangedListener 等 | APTIV 原生媒体控制面（本车 brand=APTIV 主路径） | Binder 单例 | uses-library aptiv.core | B |
| MED-12 | `com.adayo.v3mediacontroller.manager.PlayManager`（华阳） | partNumber=1 分支（备而不用，本车不走） | Binder | — | C |
| MED-13 | `VehicleV3Manager$Companion.getSPartNumber()` | 媒体 Actor 分品牌选型（0=APTIV MediaV3Actor） | 查询 | — | A |
| MED-14 | `model.media.LyricManager#get3rdLrc(MediaBean,boolean)` + `Media3rdLyricCallBack` | 第三方歌词（酷狗/酷我/QQ/网易云，MediaSession 抓取） | 订阅 | MEDIA_CONTENT_CONTROL | D |
| MED-15 | `MediaLrcBean$Lrc`{text,time(ms)} | 歌词行模型 | 订阅 | — | A |
| MED-16 | `com.gwmv3.multimedia.media.radio.RadioController`：next(换台)/requestTurnPlay/addFavorite/getFavoriteList/getRadioSourceInfo | 收音机精细控制 | Binder | — | C（在 gwmv3 SDK，需打包/反射） |
| MED-17 | `Constant$RadioAction`：START_RADIO/START_USB_AUDIO/START_BTA + MODE_FM="startFM"/MODE_AM="startAM" | 直接拉起收音机/USB 音源 | 广播/Intent | — | A |
| MED-18 | `MediaPlayBean`、`MediaListBean` | 播放态/歌单模型 | 订阅 | — | A |
| MED-19 | `GwmAdapterClient` media.* 键：media.base.all_info/current_info/lrc/play/pause/play_next/play_previous/seek/audio_source_list/play_collection | adapter 通道媒体备份路径 | 键值订阅/设置 | GET_DATA/SET_DATA | D |
| MED-20 | `getValue(9,602)` getAccountLoginState + `com.gwm.app.account.permission.ACCOUNT_SERVICE` | 收藏/推荐功能前置登录态 | 查询 | ACCOUNT_SERVICE | D |

## 2. VEH 车辆数据域

| ID | API | 用途 | 调用方式 | 权限 | 可行性 |
|---|---|---|---|---|---|
| VEH-01 | `com.gwm.android.adapter.client.GwmAdapterClient`（v1.0.6 单例） | 车况键值总线客户端 | connectServer→getData/setData/registerDataChangeListener | com.gwm.android.adapter.permission.GET_DATA/SET_DATA（签名级） | D（platform 签名满足） |
| VEH-02 | adapter 服务 action：`com.gwm.intent.action.ADAPTER_SERVICE_START`、`gwm.android.intent.action.START_ADAPTER_SERVICE` | 绑定服务 | bindService | 同上 | D |
| VEH-03 | `car.basic.vehicle_speed` / `ivi_vehicle_speed` | 车速 | 订阅（低频）＋CarPropertyManager（高频） | GET_DATA | D |
| VEH-04 | `car.basic.remain_odometer`、`car.ev_info.electric_mode_remain_odometer`、`fuel_mode_remain_odometer` | 续航（总/纯电/燃油，PHEV 分列） | 订阅 | GET_DATA | D |
| VEH-05 | `car.ev_info.cur_battery_power_percentage`（SOC） | 电量百分比 | 订阅 | GET_DATA | D |
| VEH-06 | `car.basic.total_odometer`、`cur_journey_odometer`、`accumulated_odometer` | 总里程/小计里程 | 订阅 | GET_DATA | D |
| VEH-07 | `car.basic.avg_fuel_hundred_km_consumption`、`instant_fuel_consumption`、`remain_fuel_percentage`、`avg_ev_hundred_km_consumption`、`energy_consume_info` | 能耗（油耗/瞬时/油量/电耗） | 订阅 | GET_DATA | D |
| VEH-08 | `car.basic.tpms_status`(_6)、`tire.temp_pressure.status`(_6)、`tirepress_warning`、`tiretemp_warning` | 胎压/胎温/告警 | 订阅 | GET_DATA | D |
| VEH-09 | `car.basic.outside_temp`、`car.hvac.driver_temperature(_stepless)`、`passenger_temperature` | 外温/空调温 | 订阅 | GET_DATA | D |
| VEH-10 | `car.basic.door_status`、`window_status`、`sunroof_status`、`gear_status`、`low_beam_light_status`、`car.light_setting.*` | 门窗/天窗/档位/灯 | 订阅 | GET_DATA | D |
| VEH-11 | `car.basic.power_mode`、`driving_ready_state`、`engine_state`、`vin_code` | 电源/行车状态/VIN | 订阅/查询 | GET_DATA | D |
| VEH-12 | `VehicleV3Manager$Companion`：getSPartNumber/getBrandId/getCarTypeCode/getVin/getModelId/getPropertyCode(I|String) | 车型/配置查询（H6=B06 系） | 查询 | — | A |
| VEH-13 | `VehiclePropertyInterface`：getSpeed/getGearPosition/getOutsideTemp/getTirePressure*/getTireTemperature*/getHVACDriverTemperature(zone)/座椅加热通风按摩/氛围灯 getAmbientColor | V3 车辆属性面 | 查询 | — | B |
| VEH-14 | `VehicleSupportInterface#isSupportXXX()`（约 60 项）+ `VehicleActionInterface#closeXXX(int)` | 能力查询/设置动作 | 查询/设置 | — | B |
| VEH-15 | `android.car.Car.createCar` + `CarPropertyManager#registerListener(propId,rate)`（vendor propId 0x17400310-19、0x11600580 等） | 高频信号（车速表盘类） | Car API | android.car 权限 | D |
| VEH-16 | `android.car.hardware.setting.GwmCarSettingManager`：getInt/getFloat/getFloatArrayProperty/isPropertyAvailable/registerCallback | GWM 定制 Car 设置服务 | Car API | 签名级 | D |
| VEH-17 | `VehicleV3InfoHandle#getEventID(I)` | property→事件码映射 | 查询 | — | B |
| VEH-18 | `com.adayo.mcucommproxy.McuCommManager` + `McuCommMsg0x830C/0x830F`（speedA/milageA/everageFuelA/timeA） | MCU 小计行程（V3 车况卡数据源） | 回调 | — | C |
| VEH-19 | `sys.tbox.cur_call_info` | 来电信息（电话小组件备份源） | 订阅 | GET_DATA | D |
| VEH-20 | smartdata AIDL：`ISmartAnalyzeRequest#doOnRequest(reqKey)`（recently_used_app / recently_used_vehicle / recently_used_vehicle_hvac…） | 使用习惯分析数据 | AIDL | — | C |
| VEH-21 | `AptivCarSettingFunction#getVehicleFunctionValue/State`（胎压 160-167、气压 186、海拔 196、驾驶模式 57/261/262、轴扭矩 193/194）+ `CarPropertyManager#getFloatProperty`（发动机净扭矩 0x11600D0F、估算扭矩 0x116002ED、转速 0x11600305） | 越野/胎压真实数据（实车探针 2026-11-05：可读但不主动回调 → 2s 轮询；Pa/℃/hPa 换算与哨兵见 sources/offroad-probe-2026-11-05.md；差速锁 187-198 实车 NOT_EXIST 已移除；扭矩三级来源见 offroad-widget-2026-11-10.md） | 轮询（主线程回调） | android.car.permission.CAR_VENDOR_EXTENSION | D（platform 签名） |

## 3. EVT 事件总线域

| ID | API | 用途 | 调用方式 | 权限 | 可行性 |
|---|---|---|---|---|---|
| EVT-01 | `EventCenter`（单例）：registerReceiver(EventInterface)/unregisterReceiver/sendEvent(I|I,Object|Event) | 进程内事件总线（自建同名同义） | 订阅/发送 | — | A（机制照搬） |
| EVT-02 | `EventInterface#getAcceptIds()[I + onReceive(Event)` | 订阅者协议 | 实现 | — | A |
| EVT-03 | `CenterManager#onValueChange(type,key,values)` type 域：1=Media 2=Navi 3=Weather 4=Vehicle 6=Setting 9=Account | 数据分发中枢语义（自建同义层） | 实现 | — | A |
| EVT-04 | `utils.inter.DynamicInterface#getValue(I,I,Object)/setValue(I,I,Object)/onValueChange(II[Object)` | UI↔数据桥协议 | 实现 | — | A |
| EVT-05 | `FloatCardDataManager#registerDynamicListener(DynamicInterface)` | 卡片数据注册 | 注册 | — | A |
| EVT-06 | 绑定完成事件 `666666` → bindData() | 启动注册时机语义 | 事件 | — | A |
| EVT-07 | `EventCenterV3/EventConstantV3/EventInterfaceV3/EventV3` | V3 库第二套总线（引用其常量即可） | 订阅 | — | B |

## 4. WP 壁纸与桌面框架域

| ID | API | 用途 | 调用方式 | 权限 | 可行性 |
|---|---|---|---|---|---|
| WP-01 | `ball/ball/mini/WallpaperDeskView`(BaseContentView) + `WallpaperAlphaPager` | 桌面自绘壁纸层 + 切换动画（**新桌面壁纸层直接复刻此方案，不用系统 WallpaperManager**） | 视图层移植 | — | A |
| WP-02 | `WallpaperAdaptManager#setWallpaper(ActiveWallpaper)/getWallpapers/requestWallpapers/registerWallpaperDeskStateListener` | 壁纸数据管理 | 单例 | — | A |
| WP-03 | `mini/factory/WallpaperAdaptFactory`→`WallpaperVersionUsb`（监听 USB_DEVICE_ATTACHED/MEDIA_MOUNTED） | U 盘壁纸来源 | 广播 | — | A |
| WP-04 | `thememanager/database`：`WallpaperDatabase` + `Wallpaper`/`ActiveWallpaper` 实体 + Dao | 壁纸持久化（Room） | DB | — | A |
| WP-05 | `thememanager/provider/ActiveWallpaperProvider`（authorities `com.gwm.dynamic.launcher.thememanager.provider`，keys path/previewPath/type/source，displayId 多屏） | 壁纸跨进程查询（如需与原商店共存） | Provider | — | B（新 APK 自建同构 Provider） |
| WP-06 | `WallpaperDeskView#setStatusBarColor(Bitmap)`（Palette 取 0,0,1920,120 主色） | 状态栏取色 | 视图 | — | A |
| WP-07 | `FilePathUtil` 常量：WALLPAPER_BASE(/gwm)/LOCAL(/ballpicture/)/STORE/THIRD + getPreviewFilePath/getStoreFilePath(image|video) | 壁纸文件路径规范 | 文件 | — | A |
| WP-08 | `WallpaperApplyManager#applyWallpaper(WallpaperApply)` + `WallpaperDownloadManager` | 应用/下载流程（状态机） | 协程 | — | B（在线部分本期不做） |
| WP-09 | `StaticWallpaperService`/`DynamicWallpaperService`（WallpaperService 引擎，图片/视频） | 视频/动态壁纸引擎 | Service | SET_WALLPAPER | B |
| WP-10 | uCrop 裁剪（`WallpaperCropActivity`）+ `WallpaperMultipleImagesActivity`（多屏多图）+ `UsbPictureListActivity` | 裁剪/多图/U 盘选图交互参照 | Activity | — | B（自建同义页面） |
| WP-11 | 卡片框架：`ICard#findCardProperty/findLauncherCard/generateView/getCardView` + `ICardProperty#type/parentType/level/initializedCardSize` | 卡片宿主协议（新框架对齐） | 接口 | — | A |
| WP-12 | `card/base/Card(String,I)`/`CardContainer`(mCard+mEditMode+EditAnimation)/`BaseCardView`/`BaseVmCardView` | 卡片基类/宿主/视图基类 | 类移植 | — | A |
| WP-13 | `ICardSizeMode`：SMALL/MEDIUM/LARGE(+CUSTOM) + `Card#CARD_CONTAINER_TYPE_*` | 尺寸档位语义 | 常量 | — | A |
| WP-14 | `LauncherProvider`（authorities `com.gwm.dynamiclauncher.settings`）三表：favorites(_id,title,intent,container,screen,cellX,cellY,spanX,spanY,minSpanX/Y,maxSpanX/Y,itemType,appWidgetId,cardWidgetId,dynamicCardWidgetId,isShortcut,iconType,iconPackage,iconResource,icon BLOB,uri,displayMode,del,profileId)、cardWidgets、dynamicCardWidgets(+shortcut_and_widget_previews) | 布局持久化模型（新 APK 自建同构） | Provider+DB | READ/WRITE_SETTINGS（自定义权限） | A |
| WP-15 | `Workspace`(PagedView)+`CellLayout`(cellX/cellY/spanX/spanY)+`DragController/DragLayer` | 网格/拖拽框架语义 | 视图 | — | A（自建简化版） |
| WP-16 | `WallpaperBitmapLoader/BitmapPool/RecycleViewManager` | 壁纸位图内存管理 | 工具 | — | B |
| WP-17 | 壁纸推送 `BallWallpaperAgent#requestWallpaperUpdate`（RespPushWallpaper）+ 事件 420 | 在线壁纸推送（本期不做） | — | — | C |

## 5. NAV 导航域

| ID | API | 用途 | 调用方式 | 权限 | 可行性 |
|---|---|---|---|---|---|
| NAV-01 | 事件 66 EVENT_NAVI_KEY_SCREEN、70 NAVI_KEY_CHANGE_STATE、72 CHANGE_INFO、76 ALTITUDE、77 CAMERA、78 NAVI_TYPE、80 FORM_STATE、81 LIGHT_STATE、2022 VEHICLE_NAVI、718/719 家/公司地址 | 导航状态订阅 | EventCenter | — | A |
| NAV-02 | `TBTHmiData`：img([B 转向图)/nextRouteName/awayFromCross:Pair/residueDistance:Pair/arriveTime | 导航卡片字段模型 | 订阅 | — | A |
| NAV-03 | `FloatCardDataManager#setValue(2,51/52/53,"")` = 回家/去公司/搜索 | 卡片发起导航指令 | 设置 | — | A |
| NAV-04 | `NaviAddressBean#getHomeAddress/getCompanyAddress` | 家/公司地址 | 查询 | — | A |
| NAV-05 | `com.gwm.map.external.naviagent.NaviAgentManager`：INaviAidlInterface.doRequest(String)+registerNaviAgentCallback（key=123456789、ver=v20220101、enterNavi/exitNavi） | 地图 Agent 通道 | AIDL | — | C |
| NAV-06 | `com.gwm.map.sdk.MapControl#requestAsync(String)/requestAsyncWithExtra(String,Bundle)` | 高德系地图控制 SDK | Binder | — | C |
| NAV-07 | 高德广播：监听 `AUTONAVI_STANDARD_BROADCAST_SEND`（com.autonavi.amapauto，extras JSON protocolId/data）/发送 `AUTONAVI_STANDARD_BROADCAST_RECV` | 高德车机版兼容协议 | 广播 | — | B |
| NAV-08 | NaviActor 协议键 ID_430_*/ID_550_*/ID_650_*（GET_TBT_INFO/GET_NAVI_STATE/OPEN_MAP_PAGE/SET_MAP_SCALE/ELECTRONIC_EYE…） | 多地图协议（Gux/Smart 系列） | Actor | — | B |
| NAV-09 | `com.autonavi.amapauto/.adapter.internal.widget.AutoSimilarWidgetService`：AIDL `IAutoSimilarWidgetViewService`（addSurface/removedSurface/isMapRunning/setWidgetStateControl/dispatchTouchEvent，Surface+int type 0=1×2/1=3×2；`IAutoWidgetStateProvider.onWidgetFirstFrameDrawn`） | 桌面地图大卡真实纹理（原包 blsdkconnectlib/V3MapLinkManager） | AIDL bindService | —（服务 exported，无权限） | A（4038 内置高德 7.1.7.601232 已含该服务，vdex 校验通过） |

## 6. WTH 天气域

| ID | API | 用途 | 调用方式 | 权限 | 可行性 |
|---|---|---|---|---|---|
| WTH-01 | 事件 2016 WEATHER_INFO、2017 WEATHER_HOUR、2018 WEATHER_RECENT | 天气刷新 | EventCenter | — | A |
| WTH-02 | `WeatherBean`：cityName/weather/weatherTxt/currentTmp/maxTmp/minTmp/air/airQuality/wind/warnings | 当前天气模型 | 订阅 | — | A |
| WTH-03 | `WeatherHourBean`/`WeatherRecentBean$RecentBean` | 逐小时/多日模型 | 订阅 | — | A |
| WTH-04 | `adapter` 键 `weather.forecast.current/future_day/future_hour/sync` | adapter 备份数据源 | 订阅 | GET_DATA | D |
| WTH-05 | `SmartRequestWeatherRouter.getWeather():WeatherEntity`（/hubdm/information-api/v3/weathers/comprehensiveness） | 自取天气（联网） | HTTP | INTERNET | B |
| WTH-06 | `WeatherActor`（绑 com.beantechs.weatherservice AIDL） | 平台天气服务 | AIDL | — | C |
| WTH-07 | `com.gwm.v3weathermodel WeatherSource` → `POST https://gw-third-system.beantechyun.com/cpsp/v1/weather/getWeather`（appKey/secret + `GenerateSign` SHA-256；body dayNum/hourlyLimit/location） | V3 平台天气主源（实车无 adapter 时） | HTTP | INTERNET | A（已实现 `V3WeatherClient`，2026-11-06 模拟器验证） |

## 7. CLK 时钟域

| ID | API | 用途 | 调用方式 | 权限 | 可行性 |
|---|---|---|---|---|---|
| CLK-01 | 广播 `android.intent.action.TIME_SET/TIME_TICK/TIMEZONE_CHANGED` | 时间刷新 | 广播 | — | A |
| CLK-02 | `TimeValueChangeController`（Settings 键 `time_12_24` ContentObserver） | 12/24 小时制切换 | Observer | — | A |

## 8. VR 语音/TTS 域

| ID | API | 用途 | 调用方式 | 权限 | 可行性 |
|---|---|---|---|---|---|
| VR-01 | `com.gwm.speech.IVrClientInterface#registerVrCallback(String,IProtocolCallBack)/sendMsgToSpeech` | 对语音服务收发 | AIDL | 签名级 | D |
| VR-02 | 事件 800 EVENT_ID_VR_REFRESH、801 VR_RESULT、802 VR_KEYS_CHANGED | 语音结果刷新 | EventCenter | — | A |
| VR-03 | `ttstools.TTSProxy#send2TTS`（V3_APTIV→com.aptiv.thirdpartytts.TtsAdapter.start；V3_FORYOUNG→iflytek TtsServiceAgent.startSpeak） | TTS 播报 | Binder | — | B |
| VR-04 | `DynamicVRManager`（bind DynamicService，action `com.gwm.dynamiclauncher.DYNAMIC_VR_SERVICE_START`，IVRDynamicCallback.onVRResultCallback） | 语音操控桌面通道 | AIDL | — | B |
| VR-05 | Dock 语音入口 action `com.gwm.voice.action.DOCK_CLICK`（同 com.android.systemui.intent.action.DOCK_CLICK） | Dock 语音按钮 | 广播 | — | A |
| VR-06 | `vrlib.VRManager` 反射探测（performRegisterScene/setVrOperationEnabled/isSupportVrScene）+ VrNestedScrollView/VrRecyclerView | 语音高亮穿透兼容 | 视图 | — | B |

## 9. SCN 场景域

| ID | API | 用途 | 调用方式 | 权限 | 可行性 |
|---|---|---|---|---|---|
| SCN-01 | 事件 700-719 场景开闭（NAP/CHILD/COOL/FOGGY/AVAS/HVAC/HOME/COMPANY/屏保VR）、510-513 SCENE_CHANGE_* | 场景卡状态 | EventCenter | — | A |
| SCN-02 | `BaseSceneCard` + 13 张场景卡（GoHome/Company/Nap/Foggy/Cool/Wash/EV/AVAS/Private/YoungMaster/LightV3V3E/HvacV3V3E/ScreenSaverV3V3E） | 场景卡交互参照 | 视图 | — | A |
| SCN-03 | `SceneManager#goHome/goCompany/openNapMode/closeNapMode/startFoggy`（含模式快照恢复） | 场景执行语义 | 调用 | — | B |
| SCN-04 | 场景常量 `SceneConstant`（SCENEMODE_CHILD/EV/PRIVATE="child_mode_status"…、SP_KEY_HVAC_TEMPERATURE_HOME/COMPANY） | 场景配置持久化键 | SP | — | A |

## 10. CTL 车控/设置入口域

| ID | API | 用途 | 调用方式 | 权限 | 可行性 |
|---|---|---|---|---|---|
| CTL-01 | `VCWindowManager.vcGoSetting`→`ComponentName(com.gwm.app.vehicle.center, …VehicleDesignMainActivity)`，URI `gwm://vehicle/menu?data_id=` | 车辆设置页跳转 | Intent | — | C（目标 App 存在） |
| CTL-02 | 深链 `com.gwmv3.vehicle.enter_vehicle_setting`；空调 `com.gwm.app.hvac` | 设置深链 | Intent | — | C |
| CTL-03 | action `com.gwm.intent.action.CLOSE_CUSTOM_VIEW`/`CLOSE_APP`/`TOGGLE_HVAC_FRONT_CONTROLS`（protected）/`com.gwm.app.hardkey.IHardKeyService` | 桌面关闭/空调面板/硬键联动 | 广播/AIDL | — | B |
| CTL-04 | 车控写入键（SET_DATA）：car.hvac.{power_mode,fan_speed,auto_enable,*_temperature}、car.comfort_setting.driver_seat_ventilation_level、car.light_setting.ambient_light.*、car.fragrance.status、car.basic.window_status、car.drive.setting.outside_view_mirror_fold_state | 快捷开关写入 | setData | SET_DATA | D |
| CTL-05 | `aptiv.camera`（avm/svm/svc/rvc/srvc + AptivAvmCallback） | 360 影像状态 | 回调 | — | C |
| CTL-06 | `SettingManager#getBTConnectState/getWlanConnectState/getHotspotConnectState/getUSBConnectState/get*DeviceName`（type=6，事件 310-313、2030） | 连接状态（蓝牙/WiFi/热点/USB） | 查询+订阅 | — | A |

## 11. APP 应用列表域

| ID | API | 用途 | 调用方式 | 权限 | 可行性 |
|---|---|---|---|---|---|
| APP-01 | `LauncherApps`（全量应用+前台回调）+ `PackageManager` | 应用抽屉数据 | 系统 API | — | A |
| APP-02 | `applist/manager.AppListCacheManager#initialize/notifyAppInfoList`（AppInfo） | 应用缓存参照 | 类移植 | — | A |
| APP-03 | `TopActivityService#updateForegroundAppStateChanged(ComponentName)` | 前台应用监测（最近应用） | LauncherApps callback | — | A |
| APP-04 | `AppRecentUseManager`（含 CarPlay/Carbit/EasyConn 连接态、访客模式过滤） | 最近/常用应用 | 类移植 | — | A |
| APP-05 | 快捷方式 action `com.gwm.dynamiclauncher.action.INSTALL_SHORTCUT/UNINSTALL_SHORTCUT`（extras INTENT/NAME/ICON；兼容 com.android.launcher.action.*） | 第三方向桌面发快捷方式 | 广播 | 自定义权限（dangerous） | A |
| APP-06 | `link.remote.LinkRemote`（bind com.gwm.app.linkcenter.service.LinkCenterService）：startMirror/stopMirror + onPhoneInfoChanged/onLinkTypeChanged/onMirrorStarted | 手机互联/投屏 | AIDL | — | C |
| APP-07 | HiCar/CarLife：`content://com.beantechs.linkfusion/link_info` | 互联状态查询 | Provider | — | C |
| APP-08 | HFP/PBAP：`IBluetoothHfpCallbackListener`（onHfpIncomingCallNumber/onHfpCallStateChanged…）、`IBluetoothPbapCallbackListener` | 蓝牙来电/联系人 | AIDL（adayo） | — | C |

## 12. SYS HOME 与系统域

| ID | API | 用途 | 调用方式 | 权限 | 可行性 |
|---|---|---|---|---|---|
| SYS-01 | HOME 注册：`category.HOME`+`LAUNCHER_APP`（DynamicLauncherActivity 先例） | 新桌面声明 HOME | Manifest | — | A |
| SYS-02 | 广播 `com.gwm.app.gwmscenelauncher.CHANGE_HOME_COMPONENT`（DockReceiver 监听） | HOME 组件切换（互切/回退核心机制） | 广播 | — | A |
| SYS-03 | `DockReceiver` actions：CLOSE_CUSTOM_VIEW/CLOSE_SYSTEM_DIALOGS/PHONE_STATE/NEW_OUTGOING_CALL/CHANGE_HOME_COMPONENT/CLOSE_APP/DOCK_CLICK | 桌面协同广播集（新桌面需监听同集合保持兼容） | 广播 | — | A |
| SYS-04 | `presenter.DynamicService`（persistent，action `com.gwm.app.dynamic.service`）+ `com.gwm.dynamiclauncher.DYNAMIC_VR_SERVICE_START` | 常驻服务先例（新桌面自建常驻数据服务） | Service | — | A |
| SYS-05 | 屏保：`ScreenService`（action `com.gwm.screensaver.SCREEN_SERVICE`）+ STOP_SCREENSAVER_ACT/EXIT 广播 + `com.gwm.screensaver.MEDIA_AND_WEATHER_DATA` + `gwm_hvac_panel_status` | 屏保启停联动 | Service+广播 | — | B |
| SYS-06 | `AlphaPagerDreamService`（DreamService 备用屏保） | 系统屏保 | Service | BIND_DREAM_SERVICE | B |
| SYS-07 | 通知：`NotificationListener`（onNotificationPosted→通知卡） | 通知小组件 | Listener | BIND_NOTIFICATION_LISTENER_SERVICE（签名级） | D |
| SYS-08 | `aptiv.aptivcommonservice.personalcenter.PersonalCenterManager`：getCurrentUserInfo/getPersonalCenterLoginStatus/getVisitorMode/getVisitorAppSwitch | 账户/访客模式 | Binder | — | C |
| SYS-09 | `ScreenUtilKt.hasMultiDisplay()/hasFrontPassengerScreen()/hasTopPassengerScreen()` | 副屏判定（本期仅预留） | 工具 | — | B |
| SYS-10 | `Laptiv/multidisplay/MultiDisplayInterface(.connect)` + `CommonAptivManager#initThreeFlinger` | 三指飞屏/副屏投送（外部依赖，本期不设计） | Binder | — | C |
| SYS-11 | `persist.vendor.gwm.cfg.*`（SystemProperties，tpms 等） | 车型静态配置兜底 | 系统属性 | — | B |
| SYS-12 | 自定义权限族：`com.gwm.dynamiclauncher.permission.{READ_SETTINGS,WRITE_SETTINGS,INSTALL_SHORTCUT,UNINSTALL_SHORTCUT,PRELOAD_WORKSPACE}`；action `com.gwm.dynamiclauncher.action.PRELOAD_WORKSPACE` | 与原桌面生态互操作 | Manifest | — | A |
| SYS-13 | `android.uid.system` sharedUserId + AOSP platform 签名（CN=Android）先例；用户已持 platform.pk8/x509.pem | 签名体系 | 构建 | — | A |
| SYS-14 | uses-library `aptiv.core`、`org.apache.http.legacy` | APTIV SDK 类库依赖 | Manifest | — | B |
| SYS-15 | OTA/在线商店/彩蛋域名（uapp-api.gwm.com.cn、hugdm.gwmcloudcn.com、lkq-oss.gwm.com.cn、r-api.gwm.com.cn） | 外部服务（本期不实现，留接口） | HTTP | — | C |

---

## 附录 A：事件码总表（EventConstant，十进制）

| 域 | 事件码 | 名称/含义 |
|---|---|---|
| 媒体卡 | 520/521/522/523 | MEDIA_CARD_KEY_CHANGE_INFO / CHANGE_STATE / CHANGE_PROGRESS / LAUNCHER_SCROLL |
| 媒体数据 | 20/21/22/23/26/28 | INFO / STATE / MODE / PROGRESS / SOURCELIST / LRC |
| 媒体其他 | 2017、510 | EVENT_ID_MEDIA、SCENE_CHANGE_MEDIA |
| 导航 | 66/70/72/76/77/78/80/81、2022、718/719 | NAVI_KEY_SCREEN / CHANGE_STATE / CHANGE_INFO / ALTITUDE / CAMERA / NAVI_TYPE / FORM_STATE / LIGHT_STATE、VEHICLE_NAVI、家/公司地址 |
| 天气 | 2016/2017/2018 | WEATHER_INFO / WEATHER_HOUR / WEATHER_RECENT |
| 连接 | 310/311/312/313、2030 | BT / WLAN / HOTSPOT / USB、SETTING_CHANGE_STATE |
| 车辆 | 2000-2015、2038 | DRIVE_CONTROL/WINDOW/HUD/MONITORING/DRIVE_SEAT/PASS_SEAT/MIRROR/BASIC_LIGHT/PERSONAL_LIGHT/ATMOSPHERE_LIGHT/WIRELESS_CHARGE/HVAC/CAR_STATE/POWER_STATE/CAR_SPEED、CAR_POWER |
| 里程能耗 | 2031/2032/2036/2037/2040/2041/2042/2045 | SEED_WARING / ENERGY_WARING / CUR_JOURNEY_DRIVETIME / TIRE_TEMP_WARNING / SPEED_SINCE_RESET / ACCUMULATED_ODOMETER / AVG_ENERGY_SINCE_RESET / ACCUMULATED_DRIVETIME |
| 场景 | 510-513、700-719 | SCENE_CHANGE_{MEDIA,VEHICLE,NAVI,NEWS}、场景开闭（NAP/CHILD/COOL/FOGGY/AVAS/HVAC/HOME/COMPANY/屏保VR） |
| VC 车控 | 1000-1073 | HVAC/AC/WHEEL_HEAT/ASS/座椅 各 SET/GET/SUPPORT/ENABLE |
| 语音 | 800/801/802 | EVENT_ID_VR_REFRESH / VR_RESULT / VR_KEYS_CHANGED |
| 系统 | 410、420、600、5002/5003、3020-3023、5010-5015、12050、666666 | 版本更新、壁纸、账号、桌面编辑态、魔法卡片、EasyConn/USB、主题、数据绑定完成 |
| V3 库 | 10001-10084 | POWER/TRAFFIC_SIGN/ENERGY_MANAGEMENT/EPB/ASS/ENERGY_RECOVERY/HVAC 全套(10053-10066)/DRIVING_MODE/GEAR(10080) 等（详见 extraction-vehicle.md §2） |

## 附录 B：car.* 键速查表（小组件常用）

| 用途 | 键 |
|---|---|
| 车速 | car.basic.vehicle_speed / ivi_vehicle_speed |
| 续航 | car.basic.remain_odometer；car.ev_info.electric_mode_remain_odometer；fuel_mode_remain_odometer |
| 电量 SOC | car.ev_info.cur_battery_power_percentage |
| 里程 | car.basic.total_odometer / cur_journey_odometer / accumulated_odometer |
| 能耗 | car.basic.avg_fuel_hundred_km_consumption / instant_fuel_consumption / remain_fuel_percentage；car.ev_info.avg_ev_hundred_km_consumption；energy_consume_info |
| 胎压/胎温 | car.basic.tpms_status(_6)；tire.temp_pressure.status(_6)；tirepress_warning；tiretemp_warning |
| 温度 | car.basic.outside_temp；car.hvac.driver_temperature(_stepless)；passenger_temperature |
| 门窗/档位 | car.basic.door_status / window_status / sunroof_status / gear_status |
| 灯 | car.basic.low_beam_light_status；car.light_setting.headlight_switch / rear_fog_lamp / ambient_light.* |
| 电源/状态 | car.basic.power_mode / driving_ready_state / engine_state / vin_code |
| 来电 | sys.tbox.cur_call_info |
| 天气 | weather.forecast.current / future_day / future_hour / sync |
| 媒体 | media.base.all_info / current_info / lrc / play / pause / play_next / play_previous / seek / audio_source_list / play_collection |
| 系统 | sys.basic.sn_code / os_version；sys.other.keyevent_notify；cmd.common.request.data / set |

## 附录 C：权限需求汇总（新 APK Manifest 草案依据）

| 权限 | 用途 | 级别 |
|---|---|---|
| com.gwm.android.adapter.permission.GET_DATA / SET_DATA | 车况/媒体/天气/车控键值通道 | 签名级（platform 签名满足） |
| android.permission.MEDIA_CONTENT_CONTROL | MediaSession 控制/歌词 | 签名级 |
| android.permission.BIND_NOTIFICATION_LISTENER_SERVICE | 通知小组件 | 签名级 |
| android.permission.QUERY_ALL_PACKAGES / PACKAGE_USAGE_STATS | 应用抽屉/最近应用 | normal / signature |
| android.permission.SET_WALLPAPER / SET_WALLPAPER_HINTS | 壁纸（自绘层备用） | normal |
| android.permission.RECEIVE_BOOT_COMPLETED / FOREGROUND_SERVICE | 常驻数据服务 | normal |
| android.permission.SYSTEM_ALERT_WINDOW | 悬浮能力（可选） | signature |
| 自定义 INSTALL_SHORTCUT / UNINSTALL_SHORTCUT / READ_SETTINGS / WRITE_SETTINGS | 桌面生态互操作 | dangerous/normal |
| com.gwm.permission.SUPPORT_VR_SPEAK、com.tencent.wecarspeech.vframework.SYSTEM_EVENT | 语音联动 | 签名级 |
| android.car.* / INTERACT_ACROSS_USERS(_FULL) | Car API / 跨用户媒体 | 签名级 |
