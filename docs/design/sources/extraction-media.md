# 提取记录：媒体（音乐/收音机）API 面 — 来源 com.gwm.dynamiclauncher-2.1.046800.apk

> 逆向方式：dexdump -d 全量 14 dex（_work/dd/），类/方法/签名/事件码均来自静态反汇编实测。对应 brief Source coverage S2。

## 1. 数据模型（com.gwm.dynamiclauncher.utils.bean，均 Parcelable）
- `MediaBean` 字段：name(标题)/singer/album/cover(封面URL)/icon/duration(ms)/progress(ms)/playState(经MediaPlayBean)/source(音源字符串)/pkg(音源包名)/appName/mediaId/lrc/collected/collectible/havePlaySource/isSupportLrc/isRadioScan/isAidlDecouple/disableNext/disablePrev；另有 `clearData()`
- `MediaLrcBean`#items(List)/mediaId/noDecouplingLrc；内部类 `MediaLrcBean$Lrc`#text(String)/time(int ms)
- `MediaSourceBean`#active(SourceInfo)/displayId/list(ArrayList<SourceInfo>)；`SourceInfo`#mediaType(Integer)/name/pkg/icon
- `MediaPlayBean`#mediaType/mediaSubType/content/position
- `MediaListBean`#title/logoUrl/songList

## 2. 订阅链路与事件码
- `WidgetMediaManager`（floatcard/media/manager，单例 getInstance()）：
  - `onValueChange(II[Object;)V` → values[0] 转 `parseCmd(type,key,value)`
  - `parseCmd(IILjava/lang/Object;)V` 按 key 分发 Integer/MediaBean/MediaLrcBean/MediaSourceBean
  - `registerDynamicInterface(DynamicInterface)` 注册底层通道（CenterManager 为实现者）
  - getValue/setValue 透传 `utils/inter/DynamicInterface#getValue(IILObject;)Object / setValue(IILObject;)V / onValueChange(II[Object;)V`
- **type=1（媒体通道）key 实测映射**：
  - setValue（控制）：`0`=startMediaApp、`5`=play、`6`=pause、`7`=pre、`8`=next、`12`=setPlayMode(mode)、`15`=playRecommend、`16`=playCollect、`17`=setMediaSource(Pair<source,pkg>)、`19`=openCollectOrRecommend(type)、`31`=initMediaService；`10`=setProgress(progress)（经 CenterManager.parseMediaCmd，WidgetMediaManager 未封装 setter）
  - getValue（查询）：`1`=getPlayState、`2`=getMediaInfo、`18`=getMediaSourceList、`29`=getLrc(mediaId)；type=9：`602`=getAccountLoginState
- `EventConstant` 媒体事件码（十进制）：`520`(0x208) MEDIA_CARD_KEY_CHANGE_INFO、`521`(0x209) CHANGE_STATE、`522`(0x20a) CHANGE_PROGRESS、`523` LAUNCHER_SCROLL、`2017` EVENT_ID_MEDIA、`510` EVENT_ID_SCENE_CHANGE_MEDIA
- 数据回调 key（MediaManager→CenterManager.onValueChange，type=1）：`20`=onMediaChange(MediaBean)、`21`=onPlayStateChange(Integer)、`22`=onModeChange、`23`=onProgressChange、`26`=onMediaSourceListCallback(MediaSourceBean)、`28`=onMediaLrcChange/onMedia3rdLyricChange(MediaLrcBean)
- `CenterManager`（presenter/CenterManager）实现 DynamicInterface：`parseMediaCmd(ILjava/lang/Object;)Object`（key→MediaManager 方法：getMediaList/setMode/setProgress/collect/unCollect/isCollected…）、`onReceive(Event)`、`getAcceptIds()[I` = {1,2,3,4,6,9}（type 域）
- `EventCenter`（utils/eventcenter）：`registerReceiver(EventInterface)/unregisterReceiver/sendEvent(I)/sendEvent(I,Object)/sendEvent(Event)`；V3 版 `EventCenterV3/EventConstantV3`
- `basemodel/media/MediaCallback` 8 回调：onMediaChange/onMediaListChange/onMediaLrcChange/onMediaSourceListCallback×2/onModeChange/onPlayStateChange/onProgressChange

## 3. 播放控制 API
- `WidgetMediaManager`#play()/pause()/playOrPause()/next()/pre()/setPlayMode(I)/getPlayState()I/startMediaApp()/startAllMediaApp(Application)/openCollectOrRecommend(I)/playCollect()/playRecommend()
- `presenter.manager.MediaManager`（单例）= MediaCallback 实现+转发：getMediaInfo/getLrc/getMediaList(I)/getMode/getPackName/getPlayState/getSourceList/initMediaService/isCollected/next/prev/play/pause/collect/unCollect/playCollect/playRecommend/setMode(I)/setProgress(I)/setSource(Object)/startMediaApp
- 选型：`VehicleV3Manager$Companion.getSPartNumber()`→0=MediaV3Actor(APTIV 默认)、1=MediaV3HyActor(华阳)、2=MediaV3EActor；构造后 `MediaInterface.registerMediaCallback(MediaManager)`
- `basemodel.media.MediaInterface` = actor 接口全集
- `MediaV3Actor#cmdMediaInfo(String)` 解析 JSON 键：title/artist/album/cover/lrc/duration/position/playbackState/playMode/collectible/collected/mediaType/mediaId/pkg/name/icon/radioscan/disablePrevious/disableNext
- APTIV 控制落点 `com.gwmv3.multimedia.MultiMediaManager`：play()/play(I)/pause()/next()/previous()/seekTo(J)/seekNext/seekPrevious/setPlayMode(I)/addFavorite/removeFavorite/playFavoriteList/playHistoryList/playRecommend/restartPlay/openSourcePage(I)String

## 4. 音源列表与切换
- `MediaSourceComponent`（floatcard/media/view/card）#requestData()→getMediaSourceList("")（getValue(1,18)）；showMediaSourceList()/hideMediaSourceList()/updateMediaSource/setDefaultSourceIcon(MediaBean)/onItemClick(I)
- 回调 key=26 → onMediaSourceListCallback(MediaSourceBean)
- `MediaV3Actor#cmdSourceList(String)`：MultiMediaManager.getSourceList() JSON→MediaSourceBean；切换 setMediaSource(source,pkg)→setValue(1,17,Pair)→MediaManager.setSource→MultiMediaManager.play(I)/openSourcePage(I)
- 音源字符串常量（floatcard/media/constant/MediaSource）：music(USB)/bluetooth/radio/radio_fm/radio_am/online_radio/qq_music/audio_book/linkfusion/wecarflow
- MediaType 常量：MEDIA_TYPE_USB_MUSIC=0/RADIO_FM=1/RADIO_AM=2/BLUETOOTH=3/WECARFLOW=4/YUN_TING=5/CARPLAY=6/IPOD=7/LINK=8/NET_EASE=9；APTIV 包 com.gwmv3.media/radio，ADAYO 包 com.adayo.app.multimedia/radio，QQ音乐 com.tencent.qqmusic
- `MediaSourceManager`（单例）#getIcon32x32(String,String,boolean)/getIcon94x94(Integer,String,boolean)/getSourceIcon/isUSBMusicSource/isBTSource/isRadioSource/isQQMusicSource/isHasLrcSource

## 5. 收音机
- 无独立桌面 RadioActor；经 `com.gwmv3.multimedia.media.radio.RadioController`：attach/detach/next(换台)/requestTurnPlay/addFavorite/cacheFavList/getFavoriteList/getRadioSourceInfo/currentProgramInfoChanged/getLrcInfo/onScanState/onMaxFavorite/getUnit
- `RadioUtil`#BAND_FM/BAND_AM/conversion(I)String/getSwitchBand/setSwitchBand
- `Constant$RadioAction`：START_RADIO/START_USB_AUDIO/START_BTA/START_IPOD_BASE/START_CARPLAY/START_AIQUTING、EXTRA_START_MODE="start_mode"、MODE_FM="startFM"/MODE_AM="startAM"
- 收音机数据仍走 MediaBean（isRadioScan、source="radio_fm/am"）

## 6. 歌词
- `model.media.LyricManager`（单例）：`get3rdLrc(MediaBean,boolean)`、getNetLyric/parseLyricsForKg|Kw|Net/parseTimestampToMillis/cleanLyrics/checkApk/init(Context)/registerMediaCallback(Media3rdLyricCallBack)
- 支持酷狗/酷我/网易云 MediaSession 抓取（activeSessions/mediaSessionManager）
- 视图：`LyricCommonMediaCardView`/`LyricGwmLrcView`/`GwmLrcView`/`Lrc`/`LrcHelper`；`MediaStateManager`：lyricsDisplayState/carPlayConnectionState StateFlow + toggle

## 7. aptiv / gwmv3 桥接
- `com.gwmv3.multimedia.MultiMediaManager`（单例）：initialize(Config)/ready()/release()；查询面 getPlaybackState/getPosition/getPlayMode/getSourceInfo/getSourceList/getLrcInfo/getFavoriteList（JSON 字符串）；监听 addOnSourceChangedListener/addOnSourceListChangedListener/addOnLrcInfoChangedListener/addOnFavoriteListChangedListener(MediaDataWatcher)
- `com.gwmv3.multimedia.media.MultiMediaController`：按焦点分发 UsbMusicController/RadioController/BluetoothMusicController/IPodMediaController/CarplayMediaController/NetEaseController/NaController/AiQuTingController/CarbitMediaController/EDogMediaController；基于 `aptiv.car.sourcemanager.Source`；`CommonAptivManager`+`FocusManager`
- 华阳桥：`com.adayo.v3mediacontroller.manager.PlayManager`：setOnMediaInfoListener{onMediaInfoChanged(String)/onLyricChanged(String)/onMediaListChanged(String)/onAutoplayError(I)}/play/pause/next/pre/seekTo/setPlayMode/getCurrentMediaInfo/getLyric/getMediaList/favor/cancelFavor/playCollect/playRecommend/openMediaPage/autoPlay
- 旧平台兜底：MediaActor/MediaAidlActor/MediaBuxActor/MediaCuxActor/MediaSessionMediaActor/GuxSecondMediaActor（IMediaInterface AIDL）

## 8. 媒体相关权限
- android.permission.MEDIA_CONTENT_CONTROL、FOREGROUND_SERVICE、QUERY_ALL_PACKAGES
- com.gwm.media.permission.SERVER_GET_DATA / SERVER_SET_DATA
- com.gwm.screensaver.permission.MEDIA_AND_WEATHER_DATA、com.gwm.app.account.permission.ACCOUNT_SERVICE（收藏/推荐需 getValue(9,602) 登录态）
- INTERACT_ACROSS_USERS / INTERACT_ACROSS_USERS_FULL

## 媒体小组件可绑定能力总结
- 直接复用：getMediaInfo()→MediaBean（标题/歌手/专辑/封面/时长/进度/收藏态/音源）、getPlayState、getLrc、getMediaSourceList；控制 play/pause/playOrPause/next/pre/setPlayMode/startMediaApp/setMediaSource/playCollect/playRecommend（内部按 partNumber 自动路由）
- 事件：EventCenter 520/521/522/2017；回调 key 20/21/22/23/26/28；歌词 LyricManager.get3rdLrc
- UI 资源：MediaSourceManager 图标 32x32/94x94、MediaSourceListView 弹窗
- 需自实现：进度拖动（setValue(1,10,progress)）、歌词逐行滚动渲染、收音机换台/收藏精细控制（只能切 radio_fm/am 音源）、未登录时收藏/推荐降级 UI
