# 提取记录：壁纸/主题 + 桌面框架 + 应用列表 API 面 — 来源 com.gwm.dynamiclauncher-2.1.046800.apk

> 对应 brief Source coverage S4（壁纸）与 S5（桌面框架部分）。dexdump -d 静态实测。

## 1. 壁纸能力

**结论：本包无华阳式 CardDesktopWallpaperBridge。壁纸 = 内嵌主题商店 com.gwm.app.thememanager（data_track 名 GwmWallpaperStore）+ ball 桌面自绘壁纸层 + Live-WallpaperService。系统 android.app.WallpaperManager 仅 4 处 Launcher3 遗留调用（classes6）。**

- `ball/ball/WallpaperChooserDialogFragment`、`UserInitializeReceiver` — WallpaperManager.setResource(I)（旧路径静态系统壁纸）；`Workspace`/`ShortcutAndWidgetContainer` — sendWallpaperCommand/setWallpaperOffsets 壁纸视差滚动
- 数据层（Room）：`thememanager/database/WallpaperDatabase` + `Wallpaper`/`ActiveWallpaper` 实体 + `WallpaperDao/ActiveWallpaperDao`；`DatabaseManager#getAllWallpapers/getActiveWallpapers/updateCurrentWallpaper/insertActiveWallpaper`；跨进程回调 IWallpapersCallback/IActiveWallpapersCallback/IWallpapersDownloadCallback（DatabaseService 暴露）
- 下载：`thememanager/download/WallpaperDownloadManager#pause/cancel/cancelAll(url)+deleteFileWhenCancelOrFailTask`（线程池）；应用 `thememanager/ui/shared/WallpaperApplyManager#applyWallpaper(WallpaperApply,Function0)`（url 去重、协程 IO、状态机 WallpaperRequestState）
- 生效：`thememanager/util/WallpaperUtil#setWallpaper(type,displayId)` → 启动 `com.gwm.app.thememanager.service.StaticWallpaperService`/`DynamicWallpaperService`（WallpaperService#onCreateEngine，图片/视频动态壁纸引擎）；WallpaperApplyUpdateUtils 回写 DB
- 跨进程查询：`thememanager/provider/ActiveWallpaperProvider`（authorities=`com.gwm.dynamic.launcher.thememanager.provider`，exported，:service 进程）insert/query，keys=path,previewPath,type,source；displayId 常量 IVI_PASSENGER/FRONT_PASSENGER/TOP_PASSENGER_DISPLAY_ID（多屏壁纸）
- **桌面渲染（核心可复用）**：`ball/ball/mini/WallpaperDeskView`(extends BaseContentView) + `WallpaperAlphaPager`（切图动画）+ `WallpaperAdaptManager#setWallpaper(ActiveWallpaper)/getWallpapers/requestWallpapers/registerWallpaperDeskStateListener`；工厂 `mini/factory/WallpaperAdaptFactory`→WallpaperGetInterface（实现 WallpaperVersionUsb：监听 USB_DEVICE_ATTACHED/MEDIA_MOUNTED）；WallpaperBitmapLoader/WallpaperBitmapPool/WallpaperRecycleViewManager；`WallpaperDeskView#setStatusBarColor(Bitmap)`（Palette 取 0,0,1920,120 区域主色调刷状态栏）
- 文件路径：`com/gwm/app/base/util/FilePathUtil` 常量 WALLPAPER_BASE/STORE/LOCAL/THIRD/TRIPARTITE_PATH（基目录 /gwm，本地 /ballpicture/，getPreviewFilePath/getStoreFilePath 分 image|video）；旧管理器 `update/model/WallpaperManager#requestWallpaper(Z)/requestShareWallpaper/scanLocalPicture`（预置+USB+分享）
- 推送：`ball/data/BallWallpaperAgent#requestWallpaperUpdate/startWallpaperUpdateTab`（RespPushWallpaper+WallpaperPushCheckManager）；入口 action `android.intent.action.dynamic.wallpaper.main` → thememanager/ui/home/HomeActivity；权限 SET_WALLPAPER/SET_WALLPAPER_HINTS

## 2. 主题/卡片画廊

- `ball/cardgallery/CardGalleryView`(TabLayout+ViewPager+CardPageFragmentAdapter) + CardPageFragment/Adapter/Holder — 内置卡片添加画廊；getCardTypeShowName：media/navi/weather/setting/vehicle_head_seat/vehicle_co_seat/vehicle_hud/vehicle_window/vehicle_rear_view_mirror/vehicle_atmosphere_light/vehicle_personal_light/applet_wechat
- `ball/dynamiccardgallery/DynamicCardGalleryView/DynamicCardPageFragment*` — 动态（插件化）卡片画廊，DB 表 dynamicCardWidgets
- 皮肤：`floatcard/skin/SkinSettingManager#getBallSkinState/setBallSkinState`（SP key ball_skin）
- 主题商店 UI（内嵌）：HomeActivity、WallpaperCropActivity(uCrop 裁剪)、WallpaperMultipleImagesActivity(多屏多图)、WallpaperDetailsGalleryActivity、WallpapersManagerEditActivity(排序/删除，MHoverGridLayoutManager)、WallpaperPreviewActivity、UsbPictureListActivity；屏保商店 ScreenSaverDetailsGalleryActivity；网络实体 WallpaperList(WallpaperDetails/WallpaperConfig)

## 3. 桌面框架（Launcher3 改造 + 灵控球状态机）

- **DynamicLauncherActivity**（HOME，singleTask，taskAffinity .dynamic，clearTaskOnLaunch）：onCreate→setupViews（DragLayer.setup(DragController)、Workspace.setup）；initWallPaperDesk/initPlugin/initDynamicEvent/initCardDataObserver/initCommonMsgView；bindItems/bindAllApplications/bindAppsAdded/bindFolders/bindCardWidget/bindDynamicCardWidget；createCellContainerView/createCardWidgetView/createDynamicCardWidgetView/createAppWidgetView；Dock onClickAllAppsButton/onClickAppMarketButton/onClickVoiceButton；编辑态 onDynamicCardSizeChange
- **Workspace**(extends SmoothPagedView→PagedView, implements DropTarget) + CellLayout/PagedViewCellLayout/CellContainerView — 网格多屏（cellX/cellY/spanX/spanY）；拖拽 DragController/DragLayer/DragView/DropTarget/ButtonDropTarget/DeleteDropTarget；LauncherModel(异步加载)+IconCache+LauncherAppWidgetHostView+Folder/FolderIcon
- 灵控球层：**BallManager**（mDeskAgent/mMediaAgent/mNaviAgent/mSettingAgent/mScreenSaverAgent/mTaskChangeAgent/mWallpaperAgent，ball_msg_thread，changeBallState(ZZZ)/parseCmd/handleMsg）；BallStateMachine + BallIdleState/BallHideState/BallLargeCardState/BallEditState/BallCommonState；BallViewContainer(VR)/BallViewPager/BaseContentView；内容页 content/idle/BallIdleContainer(速度/气压/温度/罗盘)、content/common/BallCommon*（Media/Navi/SettingConnect/WallpaperUpdate/HomeCompany）、content/watch/BallIWatchContainer
- **卡片框架（可复用）**：接口 `card/listener/ICard#findCardProperty/findLauncherCard/generateView(Context)/getCardView` + `ICardProperty#type/parentType/level/initializedCardSize`；基类 `card/base/Card(String,I)#getCardView/getCardSizeType/setCardSizeType`；宿主 `card/base/CardContainer`(FrameLayout，mCard+mEditMode+EditAnimation)；视图基类 BaseCardView/BaseVmCardView + floatcard/base/BaseItemCardView；尺寸 `card/annotation/ICardSizeMode`(SMALL/MEDIUM/LARGE/CUSTOM)+Card 常量 CARD_CONTAINER_TYPE_SMALL/MEDIUM/LARGE；分发代理 ILauncherCardDistributeMessageProxy
- 数据总线：`floatcard/manager/FloatCardDataManager#parseCmd(I,I,Object)/getValue/setValue/onValueChange/registerDynamicListener(DynamicInterface)`（权限 GET_DATA/SET_DATA）

## 4. 卡片清单

- 注册表：`card/CardRegisterFormWrapper`（cardViewCacheList:Class[]，前缀 com.gwm.dynamiclauncher.card.card.）
- 内置业务卡 card/card/*：MediaCard、NaviCard、WeatherCard、SettingCard、IQiYiCard、HUDLargeCard/HUDContentMediumCard/HUDSwitchSmallCard/HUDSnowSmallCard、RearMediumCard/RearSmallCard、SteeringAssistCard/SteeringHotCard、SunshadeCard、TakeMeHomeCard、SubscribeCard、WelcomeCard/MainWelSmallCard、MassageCard、AtmosphereLightCard、WindowControlCard、DSTCard（Manager：CardManager/CardInfoManager/SmartVehicleCacheManager）
- floatcard/*：media(169类)：MediaLargeCardView/MediaLargeCardView2x2/MediaMiddleCardView/MediaMiniCardView/CommonMediaCardView/MediaCollectRecommendCardView+LyricCommonMediaCardView/GwmLrcView（Manager MediaStateManager/WidgetMediaManager/MediaSourceManager）；navi：NaviGroup1x2/2x2WidgetView/NaviV3View/NaviWidgetV3View/NaviLiteMinCardView/MapTextureView；weather：WeatherLarge/Small/MiniCardView+WeatherRecyclerView；vehicle：VehicleInfoCardView/MiniVehicleInfoCardView/CarRangeView/TemperatureTirePressure4View/CurrentMileageInfoView+VehicleInfoManager；vc：VCMiniCardView+VCCard{Car,DriverSeat,CopilotSeat,Ambient,BaseLight,Custom}View/EnergyManagementView+VCMiniCardWindowManager；setting：MiniSettingView/LargeSettingView/MessagePushSettingView；applist：见 §5；scene：SceneCard/MiniSceneCard+MiniSceneCardWindowManager；crosscountry：MiniCrossCountry{Info,AngleInfo,LocationInfo}CardView+CrossCountryManager/AltitudeManager；crowdfunding：Middle/MiniCrowdfundingCard；magic：MagicCardView/MagicMiniCardView/MagicWindowManager；wallpaper：WallpaperCommonCardView/WallpaperMiniCardView+WallpaperCardUtils；feedback：FeedbackView/FeedbackMiniView/VoiceBarView+AudioRecordManager
- 场景卡 scenemode/card/*：GoHomeCard、CompanyCard、SceneNapCard、SceneFoggyCard、SceneCoolCard、SceneWashCard、SceneEVCard、SceneAVASCard、ScenePrivateCard、SceneYoungMasterCard、SceneLightCardV3V3E、SceneHvacCardV3V3E、SceneScreenSaverCardV3V3E（基类 BaseSceneCard；SceneManager(V3V3E)/SceneModeWindowManager/SceneSettingManager）

## 5. 应用列表 / Dock

- `floatcard/applist/service/TopActivityService`（manifest service，directBootAware）：updateForegroundAppStateChanged(ComponentName)（LauncherApps callback），识别 com.beantechs.linkfusion HiCar/ICCOA，供最近应用
- `applist/manager/AppListCacheManager#initialize/notifyAppInfoList`（全量应用缓存，AppInfo）；`AppRecentUseManager`（最近/常用，CarPlay/Carbit/EasyConn 连接态，访客模式 broadcast adayo…visitor_mode）；adapter LargeCardAdapter/LargeRecentCardAdapter/LargeVehicleCustomAdapter/EditAdapter/MiniMoreAppAdapter；view LargeCardAppListView/SmallCardAppListView/LargeRecentUseView/MiniRecentCardView/AppListScrollView；receivers CarplayReceiver/EasyConnReceiver/GuestChangeReceiver；largeapplist/ApplistShowManager/EasterEggManager
- `ball/DockReceiver`（exported，priority 999）：actions com.gwm.intent.action.CLOSE_CUSTOM_VIEW / android.intent.action.CLOSE_SYSTEM_DIALOGS / PHONE_STATE / NEW_OUTGOING_CALL / **com.gwm.app.gwmscenelauncher.CHANGE_HOME_COMPONENT** / com.gwm.intent.action.CLOSE_APP / com.gwm.voice.action.DOCK_CLICK；handlePhoneState→BallStateMachine.notifyPhoneCallShowing
- 快捷方式：自定义权限 INSTALL_SHORTCUT/UNINSTALL_SHORTCUT；action com.gwm.dynamiclauncher.action.INSTALL_SHORTCUT/UNINSTALL_SHORTCUT（兼容 com.android.launcher.action.*）；InstallShortcutReceiver（SP 队列+JSON，keys INTENT/NAME/ICON）/UninstallShortcutReceiver（SQL title=? 删 favorites）

## 6. LauncherProvider（布局持久化）

- authorities=com.gwm.dynamiclauncher.settings，exported=false，URI：content://…/favorites、…/appWidgetReset
- DB 表：favorites(_id,title,intent,container,screen,cellX,cellY,spanX,spanY,minSpanX,minSpanY,maxSpanX,maxSpanY,itemType,appWidgetId,cardWidgetId,dynamicCardWidgetId,isShortcut,iconType,iconPackage,iconResource,icon BLOB,uri,displayMode,del,profileId)；cardWidgets(_id,spanX,spanY,label,packageName,className,cardCategory,preImageRes,preImage BLOB)；dynamicCardWidgets(+viewName,min/maxSpan,del)+shortcut_and_widget_previews
- 方法：generateNewId/generateCardWidgetId/getMaxScreen/loadDefaultFavoritesIfNecessary/bulkInsert/dbInsertAndCheck/deleteId/deleteDatabase；app restriction key com.gwm.dynamiclauncher.workspace.configuration.layout.name，默认布局 DEFAULT_WORKSPACE_RESOURCE_ID

## 7. screensaver

- `screensaver/service/ScreenService`（persistent）：getHvacPanelState（gwm_hvac_panel_status），ContentObserver+receiver 决定启停；action com.gwm.screensaver.SCREEN_SERVICE
- 展示：ScreenSaverV3Activity（时钟/天气/座椅记忆/倒计时/氛围灯）与 ScreenSaverActivity；SettingActivity/PreviewActivity/USB 相册 6 Activity+USBReceiver；Dream 备用 AlphaPagerDreamService（BIND_DREAM_SERVICE）
- 广播（protected）：com.gwm.dynamiclauncher.screensaver.STOP_SCREENSAVER_ACT、…screensaver.EXIT（perm …permission.EXIT/STOP_FRONT_PROCESSES）、数据 com.gwm.screensaver.MEDIA_AND_WEATHER_DATA、按键 com.gwm.app.screensaver.KEY_EVENT

## 8. Manifest 组件清单（★=桌面核心）

- Activity ★ball.ball.DynamicLauncherActivity(MAIN/HOME/LAUNCHER_APP)；thememanager：HomeActivity(action android.intent.action.dynamic.wallpaper.main)、WallpaperCropActivity(exported)、WallpaperMultipleImagesActivity、WallpaperDetailsGalleryActivity(exported)、ScreenSaverDetailsGalleryActivity(exported)、WallpapersManagerEditActivity、WallpaperPreviewActivity、UsbPictureListActivity；screensaver：ScreenSaverV3Activity(exported,singleTask)、ScreenSaverActivity、SettingActivity、PreviewActivity、USB×6；game：GameHomeActivity/GameActivity/EasterEgg*/ShareRank（不导出）；update：SettingDialogActivity/PrePictureActivity；barcodescanner.CaptureActivity
- Service ★presenter.DynamicService(persistent, action com.gwm.app.dynamic.service)；★TopActivityService；★ScreenService(persistent)；AlphaPagerDreamService；DatabaseChangeService；UpdateService；MagicStickerService；TwilightService；SmartDataAnalyzeJobService(:smart_service, action com.dynameic.smartsdk)；GwmBusService；FusionSdkService；IPCRouterService；netease NotificationListener(BIND_NOTIFICATION_LISTENER)；androidx.work 系列
- Provider ★LauncherProvider(settings)；ActiveWallpaperProvider(exported)；EasyFloatInitializer；FileProvider；InitializationProvider
- Receiver ★DockReceiver(7 actions)；BootReceiver(BOOT_COMPLETED/ACTION_SHUTDOWN)；androidx.work 内部
- 其他：sharedUserId=android.uid.system；protected-broadcast android.car.intent.action.TOGGLE_HVAC_CONTROLS；uses-library aptiv.core、org.apache.http.legacy

## 新桌面可复用框架能力总结

1. 卡片框架：ICard/ICardProperty/Card/CardContainer/BaseCardView + ICardSizeMode 三档尺寸 + CardManager 注册/编辑/排序 — 可移植为卡片宿主协议
2. 布局持久化：LauncherProvider 三表模型（favorites 通用格 + cardWidgets/dynamicCardWidgets + previews），spanX/spanY 网格语义
3. 壁纸链路：Room(ActiveWallpaper 多屏 displayId) + ActiveWallpaperProvider + WallpaperAdaptManager/WallpaperDeskView（自绘、AlphaPager、Palette 状态栏取色）+ Static/DynamicWallpaperService — 替换 HOME 后无需系统 WallpaperManager 即可自绘壁纸
4. 数据总线：DynamicInterface + FloatCardDataManager#parseCmd 统一分发
5. 应用列表/最近应用：AppListCacheManager(LauncherApps 全量) + TopActivityService(前台监测) + AppRecentUseManager
6. HOME 切换/Dock 控制：CHANGE_HOME_COMPONENT 广播 + DockReceiver 关闭语义 + INSTALL/UNINSTALL_SHORTCUT
7. 屏保：ScreenService 启停协议可独立复用
8. 状态机：BallStateMachine(Idle/Hide/LargeCard/Edit/Common) + BallManager agent 分层（Desk/Media/Navi/Setting/ScreenSaver/Wallpaper/TaskChange）
