# H6 原车语音 PlatformService 评估：拆独立 App 能否解决空实现

- 日期：2026-11-20
- 关联变更：`ai-voice-realcar`
- 结论性质：离线反编译分析（system.img / APK / vdex），部分执行链需实车探针确认
- 车机：GWM-V3，Android 9（API 28），1920×720

## 0. 结论摘要

**不能。**

把语音助手拆成独立 App，无法解决 `PlatformService.onNLPResult` 对外部应用返回空串的问题。根因不是 UID、包名或权限，而是：

> `com.aptiv.sdsservice` 里的 `PlatformService` 只是一个 AIDL 桥。`onNLPResult(String)` 的实现完全忽略传入的语义 JSON，直接调用 `PlatformService.yb.fI()`；`yb` 背后的 `PlatformHelp.platformClient` 在全系统没有任何代码调用 `setPlatformClient` 注册过，因此 `fI()` 落到默认空实现，返回 `null`。

当前 launcher 已经是 `android.uid.system`（uid 1000），调用仍返回空串，这本身就能否定“只对原车 SpeechHMI UID 生效”的猜测。

想真正修好 `PlatformService`，只有两条路：

1. 修改/替换 `com.aptiv.sdsservice`，在它进程内调用 `PlatformHelp.setPlatformClient(adapter)`；
2. 修改 AIDL，增加注册 `PlatformClientListener` 的 Binder 方法，并同时改服务端。

两者都属于“改 OEM 服务”，不是“拆语音 App”。

---

## 1. 反编译证据链

### 1.1 AIDL 契约

`AptivSds.apk` 内自带 AIDL 源码与 Javadoc：

```aidl
package com.iflytek.platform.aidl;

interface PlatformAidlService {
   void setPlatformCallback(in PlatformCallback callback);
   String onNLPResult(in String result);
   String onDoAction(in String actionJson);
   int onGetState(in int state);
   String onGetLocation();
   int onRequestAudioFocus(in int streamType, in int durationHint, in int requestCode);
   void onAbandonAudioFocus();
   int onRequestUIFocus(int requestCode);
   void onAbandonUIFocus();
   int changePhoneState(int state);
   String onGetCarNumbersInfo();
   boolean searchPlayList(in String paramsJson);
   String onGetContacts(in String paramsJson);
}
```

事务号（按 AIDL 源码顺序）：

| code | method |
|---|---|
| 1 | `setPlatformCallback` |
| 2 | `onNLPResult` |
| 3 | `onDoAction` |
| 4 | `onGetState` |
| 5 | `onGetLocation` |
| 6 | `onRequestAudioFocus` |
| 7 | `onAbandonAudioFocus` |
| 8 | `onRequestUIFocus` |
| 9 | `onAbandonUIFocus` |
| 10 | `changePhoneState` |
| 11 | `onGetCarNumbersInfo` |
| 12 | `searchPlayList` |
| 13 | `onGetContacts` |

### 1.2 `onNLPResult` 的真实实现

服务端 Stub 实现位于 `com.iflytek.platformservice.c`（AptivSds.vdex）。`c.aC(String)` 对应 `onNLPResult`，反汇编关键片段：

```smali
# c.aC(String)  ← AIDL onNLPResult
const-string v2, "onNLPResult"
# 只把入参拼进日志
sget-object v4, Lcom/iflytek/platformservice/PlatformService;->yb:Lcom/iflytek/b/a;
invoke-interface {v4}, Lcom/iflytek/b/a;->fI:()Ljava/lang/String;
move-result-object v4
return-object v4
```

注意：

- `fI()` **没有参数**，传进来的 JSON 从未进入执行层；
- `yb` 是 `PlatformHelp` 单例；
- 这个实现没有任何 caller 校验。

### 1.3 默认空实现

`PlatformHelp.getPlatformClient()`（SpeechHMI 内同名 SDK 类，AptivSds 内为混淆后的 `com.iflytek.b.a`）：

```smali
sget-object v0, PlatformHelp;->platformClient
if-eqz v0, ...                 # 有值则返回
const-string v1, "error The callback interface implemented by the client is empty"
new-instance v0, Lcom/iflytek/platformservice/PlatformHelp$1;  # 默认空实现
```

默认空实现 `com.iflytek.platformservice.b`：

```smali
# b.fI() / fJ() / fK() / fM() / fN()
const/4 v0, #int 0
return-object v0        # 全部返回 null
```

### 1.4 没有 UID / 包名 / 权限门禁

对 `AptivSds.vdex` 做全量字符串检索，以下方法名均未出现：

- `getCallingUid`
- `getCallingPid`
- `getCallingOrSelfPermission`
- `checkCallingOrSelfPermission`
- `checkCallingPermission`
- `enforceCallingPermission`
- `getPackagesForUid`
- `getNameForUid`
- `getPackageUid`
- `Process.myUid`

`AptivSds.apk` 的 manifest 中，`com.iflytek.platformservice.PlatformService`：

```xml
<service android:name="com.iflytek.platformservice.PlatformService"
         android:enabled="true"
         android:exported="true">
    <intent-filter>
        <action android:name="com.iflytek.platformservice.PlatformService"/>
    </intent-filter>
</service>
```

没有 `android:permission`。

### 1.5 `setPlatformClient` 没有调用者

对全系统 vdex 检索 `setPlatformClient`：

- 只有 `SpeechHMI.vdex` 出现该符号；
- 该符号是 `PlatformHelp` 自身的方法定义；
- 没有任何调用点。

因此 `PlatformHelp.platformClient` 在 `com.aptiv.sdsservice` 进程内始终为 `null`，`onNLPResult` / `searchPlayList` 必然落到默认空实现。

---

## 2. 原车语音的真实架构

### 2.1 应用清单（语音相关）

| 应用 / 包名 | 角色 | 关键证据 |
|---|---|---|
| `SpeechHMI` / `com.iflytek.cutefly.speechclient.hmi` | 讯飞语音助手：唤醒、ASR、NLU、TTS、UI、技能 | `assets/cfg/localSematic.cfg`；`PlatformListenerHelper`；`NaviRequestAIDL`；`DynamicVRManager` |
| `AptivSds` / `com.aptiv.sdsservice` | OEM 平台适配层：PlatformService、SdsAdapterService、广播、Tencent TAES、AptivMedia | `PlatformService`；`SdsAdapterService`；`SdsBroadcastReceiver` |
| `DynamicLauncher` / `com.gwm.dynamiclauncher` | 原车桌面，同时是 VR 执行引擎 | `DynamicService`（persistent/exported）；`DynamicService$VRImpl extends IDynamicVRInterface$Stub` |
| `GwmTaiAdapter` / `com.tencent.tai.pal.platform.app` | 腾讯 TAI PAL 平台服务（插件化内容语音） | `PALCoreService`，exported，action `com.tencent.tai.pal.PALCore` |
| `AudioRecognition` / `com.aptiv.audiorecognitionservice` | 音频识别服务 | 独立 system app |
| `TsMicphonService_J` / `com.audio.MicphoneService` | 麦克风服务 | 独立 priv-app |
| `AutoMap` / `com.autonavi.amapauto` | 导航执行目标 | `JsonProtocolService`，已实车验证 |
| `cn.kuwo.kwmusiccar` / `com.tencent.wecarflow` 等 | 媒体执行目标 | MediaSession / MediaBrowser |

### 2.2 导航链路

`SpeechHMI.vdex` 内直接包含：

- `com.autonavi.amapauto.protocol.*` 高德协议类；
- `com.iflytek.auto.speechclient.sdk.naviadapter.handle.NaviRequestAIDL`，方法包括 `navigation`、`startNaviRoute`、`requestKeywordSearch` 等。

结论：原车语音的导航直接走高德 JSON 协议，不经过 PlatformService。我们已实车验证的 `destPoiList + directNavi:1` 正是同一条通道。

### 2.3 音乐链路现状

`PlatformListenerHelper extends PlatformCallback$Stub`，是语音助手注册给平台服务的回调：

- `handleMedia(String, MusicAnswerData)` 把平台返回的歌单转给 `PlatformClient.onSearchPlayListResult(...)`；
- `onSearchPlayListResult` 是“平台 → 助手”的回调，不是助手去搜索音乐；
- 全 Java 层没有 `cn.kuwo` / `kwmusic` / `MediaBrowser` / `playFromSearch` 的直接调用；
- `ISdsAdapterService` 在 SpeechHMI 里只找到 `startSpeechRecognizer`、`cancelSpeechRecognizer`、`getString`、`putString`、`reportPowerStatus`、`activeInteractionTest` 的调用点，没有 `sendDataToVendor` / `registerSemanticListener` 的 Java 调用点。

点歌的原车路径目前尚未 100% 定论，候选：

1. 原车桌面 `DynamicService` 的 VR 执行引擎（`IDynamicVRInterface.onVRResultCallback`，事务 1）；
2. AptivSds 的 `SdsAdapterService` / `SdsBroadcastReceiver`；
3. 腾讯 PAL / WeCar 的内容语音；
4. native / 插件代码发起的调用（Java 层看不到）。

### 2.4 可用外部通道（无 UID / 权限门禁）

#### A. 原车桌面 VR 服务

manifest：

```xml
<service android:name="com.gwm.dynamiclauncher.presenter.DynamicService"
         android:persistent="true"
         android:enabled="true"
         android:exported="true">
    <intent-filter>
        <action android:name="com.gwm.app.dynamic.service"/>
    </intent-filter>
</service>
```

AIDL：

```java
// descriptor: com.gwm.dynamiclauncher.interfaces.IDynamicVRInterface
boolean onVRResultCallback(int code, String json);   // transaction 1
void registerVRCallback(IVRDynamicCallback cb);       // transaction 2
void unRegisterVRCallback(IVRDynamicCallback cb);     // transaction 3

// IVRDynamicCallback descriptor: com.gwm.dynamiclauncher.interfaces.IVRDynamicCallback
void onRegisterKeyList(List list);                    // transaction 1
```

#### B. SdsBroadcastReceiver

manifest：`exported=true`，无权限。

```java
Intent b = new Intent("com.iflytek.autofly.handMessage");
b.setPackage("com.aptiv.sdsservice");
b.putExtra("value", json);
sendBroadcast(b);
```

要求：`SdsAdapterService.jr()` 为 true（服务已创建），否则接收器直接忽略。

#### C. SdsAdapterService

manifest：`exported=true`，无权限。

```java
Intent i = new Intent("com.aptiv.sdsservice.action.SDS_ADAPTER_SERVICE");
i.setComponent(new ComponentName(
    "com.aptiv.sdsservice",
    "com.aptiv.sdsservice.SdsAdapterService"));
bindService(i, conn, BIND_AUTO_CREATE);
```

AIDL transaction：

| code | method |
|---|---|
| 1 | `startSpeechRecognizer()` |
| 2 | `cancelSpeechRecognizer()` |
| 3 | `activeInteractionTest(int)` |
| 4 | `sendDataToVendor(String)` |
| 5 | `registerSemanticListener(ISdsSemanticListener, int)` |
| 6 | `unregisterSemanticListener(int)` |
| 7 | `reportMediaStatus(...)` |
| 8 | `reportPowerStatus(boolean)` |
| 9 | `registerSemanticListenerWithID(listener, int, int)` |
| 10 | `unregisterSemanticListenerWithID(int, int)` |
| 11 | `reportMediaStatusWithID(...)` |
| 12 | `putString(String, String)` |
| 13 | `getString(String): String` |

`ISdsSemanticListener` descriptor：`com.aptiv.sdsservice.ISdsSemanticListener`，事务 1 = `onSemanticReceived(String, int)`。

---

## 3. 为什么拆成独立 App 不解决

1. **不是 UID 门禁**：当前包已经是 system uid，仍然返回空；拆出去如果还是 system uid，结果一样；如果换成普通 uid，只会更差。
2. **PlatformClientListener 没有 Binder 注册入口**：`setPlatformClient` 只是同进程 Java 方法，任何外部 App 都无法调用。拆 App 不会改变 `com.aptiv.sdsservice` 进程内的 `platformClient == null`。
3. **同包名 / 同 UID 伪装也无效**：
   - SpeechHMI 没有声明 `sharedUserId`，无法通过 `sharedUserId` 共享它的 UID；
   - 要拿到它的 UID 只能替换 SpeechHMI 包本身，这不是“拆分”，而是“接管原车语音”，会破坏原车唤醒/TTS/设置，而且仍然没有平台适配器。
4. **原车语音自己也不用这个 API 执行地图/音乐**：它走的是高德协议、SdsAdapterService/广播、桌面 VR 服务、腾讯 PAL 等通道。即使我们的 App 拥有和 SpeechHMI 完全相同的身份，也拿不到一个“它自己都不用的执行器”。

拆分能带来的只是工程收益（独立发版、UI 崩溃隔离、减小 launcher 体积），不会带来新的系统能力。

---

## 4. 可实施方案

### Phase 0：实车通道确认（半天）

目标：用最小探针确认“点歌”到底走哪条通道。

建议写一个 system-uid 的 `VoiceChannelProbe`（可复用现有 `sdsprobe`），同时做四件事。

#### A. 原车桌面 VR 服务

```java
Intent i = new Intent("com.gwm.app.dynamic.service");
i.setComponent(new ComponentName(
    "com.gwm.dynamiclauncher",
    "com.gwm.dynamiclauncher.presenter.DynamicService"));
bindService(i, conn, BIND_AUTO_CREATE);

// onServiceConnected:
Parcel d = Parcel.obtain(), r = Parcel.obtain();
d.writeInterfaceToken("com.gwm.dynamiclauncher.interfaces.IDynamicVRInterface");
d.writeInt(code);
d.writeString(json);
binder.transact(1, d, r, 0);   // onVRResultCallback
boolean ok = r.readBoolean();
```

- 先注册回调（事务 2，`registerVRCallback`，callback descriptor `com.gwm.dynamiclauncher.interfaces.IVRDynamicCallback`，回调事务 1 `onRegisterKeyList(List)`）。
- `code/json` 的取值：实车用原车语音说“播放刘若英的歌”，抓 logcat：

```bash
adb logcat -s IDynamicVRInterface DynamicService SdsAdapterService SdsBroadcastReceiver
```

`DynamicService$VRImpl.onVRResultCallback` 里有日志 `"onVRResultCallback: "`，会打印 code 和 JSON。

#### B. AptivSds 广播

```java
Intent b = new Intent("com.iflytek.autofly.handMessage");
b.setPackage("com.aptiv.sdsservice");
b.putExtra("value", json);
sendBroadcast(b);
```

先确保 `SdsAdapterService` 已创建（先 bind 一次 `com.aptiv.sdsservice/.SdsAdapterService`）。

候选 JSON（按优先级）：

```json
{"needResponse":"YES","semantic":{"service":"musicX","operation":"PLAY","slots":{"artist":"刘若英"}}}
{"service":"musicX","operation":"PLAY","slots":{"artist":"刘若英"}}
{"needResponse":"YES","semantic":{"service":"app","operation":"launch","name":"酷我","query":"刘若英"}}
{"focus":"musicX","operation":"PLAY","slots":{"artist":"刘若英"}}
```

#### C. SdsAdapterService AIDL

```java
// bind: new Intent("com.aptiv.sdsservice.action.SDS_ADAPTER_SERVICE")
//        .setComponent(new ComponentName("com.aptiv.sdsservice",
//              "com.aptiv.sdsservice.SdsAdapterService"))
Parcel d = Parcel.obtain(), r = Parcel.obtain();
d.writeInterfaceToken("com.aptiv.sdsservice.ISdsAdapterService");
d.writeString(json);
binder.transact(4, d, r, 0);   // sendDataToVendor
```

同时用事务 5 注册 `ISdsSemanticListener`（descriptor `com.aptiv.sdsservice.ISdsSemanticListener`，回调事务 1 `onSemanticReceived(String,int)`），观察 AptivSds 是否会主动下发语义。

#### D. 抓原车语音的实际调用

在不让自研语音抢占的前提下，按方向盘按键/说“你好哈弗”，同时抓：

```bash
adb logcat -s IDynamicVRInterface DynamicService SdsAdapterService SdsBroadcastReceiver SdsSystemDataHandler PlatformService
adb shell dumpsys media_session
adb shell dumpsys activity services com.aptiv.sdsservice
```

判定标准：**酷我实际开始播放目标歌手的歌，且 MediaSession 的 title/artist 匹配**。哪个通道做到，就接哪个。

#### E. 实车结论（2026-11-20 已验证）

探针 APK（`_work/voiceprobe`，system-uid，platform 签名）四通道实测结论：

1. **SDS 语义广播能把语义送到执行层，但不会触发播放（仅作诊断通道）**

   ```java
   // 前提：先 bind com.aptiv.sdsservice/.SdsAdapterService，
   // 让 SdsAdapterService.jr() 为 true；否则 SdsBroadcastReceiver 直接丢弃广播。
   Intent i = new Intent("com.iflytek.autofly.speech.setting");
   i.setPackage("com.aptiv.sdsservice");
   i.putExtra("value",
       "{\"focus\":\"music\",\"semantic\":{\"operation\":\"play\",\"slots\":{\"artist\":\"刘若英\"}}}");
   sendBroadcast(i);
   ```

   实车日志（2026-11-20 12:16 / 12:20）：

   ```
   I/SdsBroadcastReceiver: onReceive - com.iflytek.autofly.speech.setting
   I/SdsBroadcastReceiver: onReceive - enqueueWork: SdsDataHandlerService
   I/SdsDataHandlerService: onHandleWork - receive the json from iflytek jsonString:{...}
   I/SdsMusicDataHandler: execute - getSdsControlSourceMediaStatus(audio): mSourceType: online_music, ...
   I/SdsMusicDataHandler: getForegroundJsonForAiquting => ret: {...,"foreground":true}
   I/SdsAdapterService: send message to listener(..., listener=com.tencent.wecarflow ... action: {...})
   I/SdsAdapterService: onAudioFocusGrant, requestResult: 1
   ```

   注意 JSON 结构：顶层是 **`focus`**（不是 `service`，也不是 `musicX`），执行参数在 **`semantic`** 子对象里；`operation` 用小写 `play`，`slots` 用 `artist/song/album`。仓库里 `SemanticBuilder` 原来输出的是 `focus=musicX + 顶层 operation/slots`，这条通道不会命中。

   **但实测到此为止**：语义派发到爱趣听 `IflytekSpeechManager` 监听器、音频焦点也授予了，爱趣听不执行播放。后续补全完整 iFlytek 信封、前台/后台都试过，仍不播放，因此这条通道只保留为诊断用途；点歌执行改用第 5 条的 SDK。

2. **执行端是爱趣听（`com.tencent.wecarflow`），不是酷我**

   `focus=music` 由 `SdsMusicDataHandler` 处理，最终把语义派发给爱趣听注册的 `ISdsSemanticListener`。爱趣听必须处于运行状态（进程存活并已注册监听）；冷启动时需要先拉起一次。

3. **账号绑定前后对比：SDS 回调都不是执行点**

   绑定前拉起爱趣听会弹「绑定QQ音乐 / 同意协议」，日志
   `onAccountCookieChanged errorCode=-10008`、`refresh fails from LOGIN_QQ_MUSIC`；
   绑定后用同样的 SDS 广播（含完整信封、前台/后台）仍不播放，而 SDK 0x3f4 立即播放。
   说明账号是必要前提，但 SDS 回调本身不负责发起播放。

4. **其它候选通道均非点歌主通道**

   | 通道 | 实测/反编译结论 |
   |---|---|
   | `DynamicService.onVRResultCallback`（事务 1） | 仅日志 + EventCenter 事件，无实际媒体执行 |
   | `handMessage` 广播 | 走 `com.aptiv.sdslib.a.o`，处理 `operationApp`（按中文名启动应用），不是音乐搜索 |
   | `SdsAdapterService.sendDataToVendor` | 反向上报通道，不触发播放 |
   | `PlatformService.onNLPResult` | 死桥，保持排除 |

5. **点歌最终可行路径：爱趣听控制 SDK（2026-11-20 实车验证通过）**

   原车桌面内置 `com.tencent.wecarflow.controlsdk`，通过 Messenger 绑定
   `com.tencent.wecarflow/.launcherwidget.UpdateWidgetService`（action
   `com.tencent.wecarflow.service_init`），发送 `Message.what=0x3f4` + Bundle
   (`where=1`,`taskId="0"`,`from`,`semantic`,`play_foreground=true`,`key_enable_tts=false`)
   即 semanticSearch。

   `semantic` 不能只写 `focus/slots.artist`，必须用爱趣听 vdex 内自带的 iFlytek 语义信封：

   ```json
   {"focus":"music","service":"music","operation":"play",
    "semantic":{"domain":"music","intent":"play","query":"播放刘若英的歌",
      "session_complete":true,
      "slots":[{"name":"singer","slot_struct":1,"type":"sys.music.singer",
        "values":[{"entity_source":0,"original_text":"刘若英","text":"刘若英"}]}]},
    "semantic_json":{"candidate_semantic":[],"semantic":{...同上...},
      "semantic_logs":null,"status":{"code":0,"msg":"offline"}},
    "answer":"","bCloudResult":false,"bVoice2Semantic":true,
    "common_card":null,"content_type":0,"data":null,"noscreen_answer":"",
    "speak_tips":"","template":null,"text":"","tips":""}
   ```

   实车结果：
   - 发送“刘若英”→ 爱趣听播放《当爱在靠近》；
   - 发送“周杰伦”→ 爱趣听播放《发如雪》，进度正常推进；
   - 爱趣听自动前台，`play_foreground=true` 生效。

   注意：SDS 广播（`focus/semantic`）也能把语义送达爱趣听的
   `IflytekSpeechManager` 监听器，但实车不会触发播放（即使补全上述信封、前台/后台都试过），
   所以**点歌执行以 SDK 0x3f4 为准**，SDS 广播仅保留为诊断通道。

6. **导航旁路同步复验（2026-11-20）**

   `VOICE_TEXT "导航去沈阳北站"` → `NavigationSkills.openAmap` 的
   `destPoiList + directNavi=1` JSON → 高德进入导航态（转向箭头、车速、巡航播报）。
   `AmapJsonClient` 返回 `sent=true`，实车界面确认已发起导航。

### Phase 1：导航（已可用）

保持现有 `AmapJsonClient`：

```json
{"needResponse":true,"protocolId":0,"requestAuthor":"ball","messageType":"request",
 "data":{"destPoiList":[{"poiName":"天安门","poiAddress":"","poiType":"endLoc"}],"directNavi":1}}
```

实车已验证能触发高德导航，不需要 PlatformService。

### Phase 2：音乐（按 Phase 0 结果二选一）

**方案 A（实车已验证，首选）：爱趣听控制 SDK（Messenger 0x3f4）**

在语音模块内新增 `AiQutingClient`：

1. `bindService` 到
   `com.tencent.wecarflow/.launcherwidget.UpdateWidgetService`
   （action `com.tencent.wecarflow.service_init`）；
2. 连接后发送：

   ```java
   Message msg = Message.obtain(null, 0x3f4);   // semanticSearch
   Bundle b = new Bundle();
   b.putInt("where", 1);
   b.putString("taskId", "0");
   b.putString("from", "com.gwm.dynamiclauncher");
   b.putString("semantic", iFlytekEnvelopeJson); // 见 Phase 0E 第 5 条
   b.putBoolean("play_foreground", true);
   b.putBoolean("key_enable_tts", false);
   msg.setData(b);
   new Messenger(binder).send(msg);
   ```

3. 2~5 秒后读 MediaSession：只认 `com.tencent.wecarflow` 且 `playing`，
   返回实际歌名/歌手；确认不到就如实提示「请先完成QQ音乐绑定/登录」，**不要谎报已播放**。

- 优点：实车已验实际出声（刘若英、周杰伦）；爱趣听自动前台；不需要 MEDIA_CONTENT_CONTROL、
  不需要注入 AptivSds、不需要逆 Kuwo；
- 前置条件：爱趣听已安装并完成 QQ 音乐/微信账号绑定；
- 语义必须是 iFlytek 信封（`service/operation/semantic{domain,intent,query,slots[]}`），
  只给 `focus + slots.artist` 不会播放；
- SDS 广播通道（`com.iflytek.autofly.speech.setting`）实车只能把语义送到爱趣听监听器、
  不触发播放，降级为诊断/备选通道。

**方案 A（不采用）：DynamicService**

`onVRResultCallback` 经实测仅写日志/事件，没有媒体执行，因此不接。

**兜底方案 C（保留）**

SDS 通道不可用时，才回落到 `playFromSearch` / 打开爱趣听搜索页，并明确提示用户，不假装已播放。

**明确排除**

不要再走 `PlatformService.searchPlayList/onNLPResult`。它是死桥，任何 App 都拿不到结果。

### Phase 3：是否拆分 App（可选，不解决本问题）

如果产品确实需要独立 App，建议这样拆：

```
┌─────────────────────────────┐
│ VoiceAssistant App (UI)      │  普通 app / platform 签名均可
│ 胶囊、对话卡、LLM、ASR 采集   │  不需要 system uid
└──────────────┬──────────────┘
               │ Binder / AIDL
┌──────────────▼──────────────┐
│ VoiceBridge (system uid)     │  放在 launcher 或独立系统 app
│ 唤醒通道、CarInput、Aptiv SSM │
│ TTS adapter、Amap JSON        │
│ SdsAdapter/DynamicVR 客户端   │
└─────────────────────────────┘
```

关键点：

- `VoiceBridge` 必须是 platform 签名 + `sharedUserId=android.uid.system`（或放在 `/system/priv-app`），否则 CarInput / Aptiv 绑定会失败；
- UI App 只通过 Binder 发“开始聆听/停止/导航/点歌”等命令，不直接碰系统服务；
- 唤醒通道只能有一个 owner（Bridge），否则 SSM VR 监听会互相抢；
- 数据迁移：API key 只存设备、日志脱敏；备份/恢复沿用现有 tar 方案；
- 拆分后 PlatformService 仍然返回空——不要把它作为拆分理由。

**建议**：本变更（`ai-voice-realcar`）继续留在 launcher 内完成 A5/A6/A7；拆分作为后续独立变更，等音乐通道稳定后再做。

---

## 5. 风险与验收

| 风险 | 处理 |
|---|---|
| `DynamicService` 在非默认 HOME 下不可用 | Phase 0A 先验证；不可用则走 AptivSds |
| `SdsAdapterService` 需要会话/初始化 | 先 bind/start，再发广播；检查 `jr()` 日志 |
| JSON schema 不匹配 | 以 `localSematic.cfg` 的 `service/operation/slots` 为准，外层包 `needResponse/semantic` 做变体 |
| 原车语音与自研语音抢唤醒/焦点 | 保持现有 `suppress_stock` 与焦点策略；探针阶段临时关闭自研唤醒 |
| 拆分后 system uid 安装/数据丢失 | 沿用已验证的备份/恢复流程；UI 与 Bridge 分开升级 |
| 误以为 PlatformService 可用 | 代码层已证明死桥；验收项中明确“不依赖 PlatformService” |

验收标准（音乐）：

1. 说“播放刘若英的歌”后，酷我实际播放刘若英的歌曲；
2. MediaSession `title/artist` 与请求匹配；
3. 连续第二次点歌能切换，不是只续播当前歌；
4. 不依赖 `com.aptiv.sdsservice` 的 `onNLPResult/searchPlayList`；
5. 失败时有明确兜底（打开酷我搜索页/提示），不假装已播放。

---

## 6. 附录：反编译产物与复现

### 6.1 本轮产物

| 文件 | 内容 |
|---|---|
| `_work/re_voice/aptivsds_dexdump.txt` | AptivSds 全量反汇编（PlatformService、SdsAdapterService、SdsBroadcastReceiver、sdslib） |
| `_work/re_voice/speech_dexdump.txt` | SpeechHMI cdex1 反汇编 |
| `_work/re_voice/speech2_dexdump.txt` | SpeechHMI cdex2 反汇编 |
| `_work/re_voice/dl_dex4.txt` | DynamicLauncher `DynamicService$VRImpl` 所在 cdex 反汇编 |
| `_work/re_voice/tai/tai_classes.txt` | 腾讯 PAL `GwmTaiAdapter` 类结构 |
| `_work/re_voice/AptivSds.apk` | 从 system.img 提取的 AptivSds APK（含 AIDL/Javadoc） |

### 6.2 复现步骤

```bash
# 1. WSL 以 root 挂载 system.img
wsl -u root -e bash -lc '
  mkdir -p /mnt/h6sys
  mount -o loop,ro "/mnt/d/工作文件/00. 简洛/哈弗H6/车机/4038-usb/system/system.img" /mnt/h6sys
'

# 2. 复制目标 vdex
cp /mnt/h6sys/system/app/AptivSds/oat/arm64/AptivSds.vdex .
cp /mnt/h6sys/system/app/SpeechHMI/oat/arm64/SpeechHMI.vdex .
cp /mnt/h6sys/system/app/DynamicLauncher/oat/arm64/DynamicLauncher.vdex .

# 3. 从 vdex 中切出 CompactDex（从 cdex001 magic 开始，到文件末尾）
python - <<'EOF'
b = open('AptivSds.vdex','rb').read()
i = b.find(b'cdex001')
open('AptivSds_full.cdex','wb').write(b[i:])
EOF

# 4. dexdump（build-tools 35 可直接解析 cdex + 共享数据）
"D:/Android/Sdk/build-tools/35.0.0/dexdump.exe" -d AptivSds_full.cdex > aptivsds_dexdump.txt
```

注意：

- `dexdump` 对 quickened 指令会打印 `unused-xx`，个别方法控制流可能不完整；关键结论均以字符串表、类结构、方法签名和可读指令交叉验证。
- 多 dex 应用（SpeechHMI、DynamicLauncher）需要按 `cdex001` 偏移分别切片、分别 dexdump。
- 工厂 `system.img` 中系统 APK 的 classes.dex 被 dexpreopt 剥离，代码在 `oat/arm64/*.vdex` 的 CompactDex 中；直接反编译 APK 看不到实现。

### 6.3 关键类/方法索引

| 结论 | 类/方法 |
|---|---|
| PlatformService 空实现 | `com.iflytek.platformservice.c.aC(String)`（AptivSds.vdex） |
| 默认空 listener | `com.iflytek.platformservice.b.fI()`（返回 null） |
| 未注册 client | `com.iflytek.platformservice.PlatformHelp.setPlatformClient`（全系统无调用者） |
| 原车导航 | `com.iflytek.auto.speechclient.sdk.naviadapter.handle.NaviRequestAIDL`；`com.autonavi.amapauto.protocol.*` |
| 平台回调 | `com.iflytek.auto.speechclient.sdk.platformadapter.PlatformListenerHelper` |
| 原车桌面 VR | `com.gwm.dynamiclauncher.presenter.DynamicService$VRImpl.onVRResultCallback` |
| OEM 语义适配 | `com.aptiv.sdsservice.SdsAdapterService` / `com.aptiv.sdsservice.v.sendDataToVendor` |
| OEM 广播入口 | `com.aptiv.sdsservice.SdsBroadcastReceiver.onReceive` |
| 腾讯内容语音 | `com.tencent.tai.pal.service.PALCoreService` |
