# 燃动青春（Campus Run）v1.7.11 数据采集与上传分析报告

> **分析对象**：`base.apk`（353 MB）
> **包名**：`com.gscakids.campusrun.a8fe61b7491164303a149007e9fc18d05`
> **应用名**：燃动青春
> **版本**：versionCode 21 / versionName **1.7.11**（`com/campus/run/BuildConfig.java`）
> **后端**：`https://xyp.gscakids.com/prod-api/`，clientId `428a8310cd442757ae699df5d894f051`
> **分析范围**：打开应用 → 开始跑步 → 跑步途中 → 结束跑步，全过程的**数据采集、采集接口、上传时机、上传 API**

---

## 0. 阅读指引

本报告每一条技术结论后面都跟一个形如 `[证据:xxx]` 的标记，指向 `snippets/xxx.md`，里面是**反编译源码的原始片段 + 精确的 `文件:行号`**。

- 证据索引：[`snippets/INDEX.md`](work/snippets/INDEX.md)（98 条）
- 反编译源码：`jadx/sources/`（jadx 1.5.7 主流程）
- 大方法兜底反编译：`jadx_fallback/sources/`（jadx 主流程拒绝反编译的 `flushLocked` / `flushWithDiagnosticsLocked` 等）
- 原始资源：`jadx/resources/`
- 分模块详细笔记：`findings/01-location.md`、`findings/02-anticheat.md`、`findings/03-network-auth.md`、`findings/04-config-offline.md`

一个必须先讲清的前提：代码里保留着**两套跑步链路**，但 v1.7.11 只启用了其中一套。

| 链路 | 代码里的触发条件 | 本版本是否可达 | 数据去向 |
|---|---|---|---|
| **在线跑**（建服务端场次 + 实时上传） | `localRunsOnly == false` | ❌ **不可达** | —（代码存在但被封死） |
| **离线跑**（阳光跑走 v1.7 本地配置） | `runType == "1"` 且本地有 v1.7 配置 | ✅ | 全部写本地 SQLite，联网后一次性 `submit` |
| 自由跑 `"0"` / 活动跑 `"2"` | — | ❌ 入口直接拒绝 | `Failure("该跑步模式暂未开放")` |

关键点：`CampusRunCoreManager` 的 Context 构造器用默认参数掩码 `9071`，第 14 位 `8192` 对应 `localRunsOnly` 的默认值 `true`，且全仓无人显式传 `false`。因此 `POST app/run/record`（建场次）、`realtime/batch`、`realtime/event`、`finish`、`pause`、`resume`、`cancel`、`current`、`evidence` 均为死接口。

证据：[`offline_launch`](work/snippets/offline_launch.md)、[`prepare_chain`](work/snippets/prepare_chain.md)、[`offline_schema`](work/snippets/offline_schema.md)、`work/findings/02-anticheat.md` §0

---

## 1. 全景时序图

```
┌─ 阶段 A：打开应用 ────────────────────────────────────────────────┐
│ Application.onCreate                                                        │
│   └─ 隐私未同意 → 什么都不做（网络层不初始化）          [privacy]            │
│   └─ 已同意 → MLKit / 高德 / WorkManager / 网络层注入    [privacy_network]    │
│                                                                              │
│ MainActivity → CampusRunApp                                                 │
│   ├─ 读本地活跃离线场次（纯本地）                                            │
│   ├─ GET  app/auth/getInfo              恢复登录态      [record_service]     │
│   ├─ 配置同步（4 个接口并发）                          [offline_4async]     │
│   │    GET app/runCheatConfig/all             反作弊总包                     │
│   │    GET app/run/geofence/activeAreasList   围栏+打卡点+人脸设备           │
│   │    GET app/run/plans/availableList        跑步计划                       │
│   │    GET app/run/settleConfig/current       结算模式                       │
│   ├─ GET  app/run/record/list?pageQuery=…     当日已跑次数                   │
│   ├─ GET  app/announcements + unread-count    首页公告                       │
│   ├─ GET  app/school                          学校资料                       │
│   └─ GET  app/appRelease/current              版本检查（免鉴权）             │
└──────────────────────────────────────────────────────────────────────────────┘
                                  ↓ 用户点「开始跑步」
┌─ 阶段 B：开始跑步 ──────────────────────────────────────────────────────────┐
│ RunScreen 倒计时结束                                                        │
│   └─ startForegroundService(ACTION_START) + 12 个 Extra  [startintent]      │
│                                                                              │
│ LocationForegroundService.startForegroundLocation                          │
│   ├─ startForeground(通知"正在记录…")                                       │
│   ├─ locationManager.startLocation(gps, 1000ms, 0m)     [locationmanager_start]│
│   ├─ awaitRunStartLocation(超时 45s, 精度 ≤50m)          [runstartloc]      │
│   ├─ loadCreditFence()  取电子围栏                                          │
│   └─ 组装 CampusRunPrepareCommand                        [prepare_call]     │
│        clientSessionId(UUID) / runType / planId / activityId / fenceId /     │
│        deviceId(ANDROID_ID) / deviceModel(MANUFACTURER+MODEL) / appVersion / │
│        startedAt(ISO8601) / initialLat-Lng-Accuracy / 人脸校验里程窗口        │
│                                                                              │
│  ├─ 在线跑（✗ 本版不可达，仅存于代码）：                                      │
│  │    ├─ GET app/runCheatConfig/all           反作弊策略  [prepare_chain]    │
│  │    └─ POST app/run/record                  创建场次    [createsession_req]│
│  │         返回 sessionId / recordId / reportIntervalSeconds(默认10)         │
│  │              / maxBatchPoints(默认50) / facePolicy      [session_dto]     │
│  └─ 离线跑（✓ 本版唯一可用）：buildOfflineRunState → 写 SQLite，不发请求     │
│       （阳光跑 runType="1" 走这条；自由跑/活动跑入口直接拒绝）  [offline_schema]│
└──────────────────────────────────────────────────────────────────────────────┘
                                  ↓
┌─ 阶段 C：跑步途中 ──────────────────────────────────────────────────────────┐
│ GPS 1Hz ─→ handlePlatformLocation()                                         │
│              ├─ WGS84 → GCJ02（高德 CoordinateConverter）[locationmanager_convert]│
│              ├─ 采集 12 个字段 → AppLocation            [applocation]       │
│              └─ isMock 检测                              [mock_location_mgr] │
│                                                                              │
│ AppLocation ─→ TrackRecorder ─→ TrackPoint(5 字段)                          │
│              ├─ RunLocationGate 质量门（精度>30m 丢弃 / 速度>8m/s 不计距离）│
│              └─ 回调 enqueuePoint(...)                   [enqueuepoint_call] │
│                                                                              │
│ 同时并行采集：                                                              │
│   • 计步 TYPE_STEP_COUNTER(19) + TYPE_STEP_DETECTOR(18)  [step_sensor]      │
│   • 陀螺仪 TYPE_GYROSCOPE(4)，15s 窗口                   [gyro_window]      │
│   • 每 1s 读一次里程，判断是否触发人脸抽检              [facecheck_policy]  │
│   • 反作弊事件（mock/瞬移/精度/摇步/步频/配速/200m 分段）[cheat_events]     │
│                                                                              │
│ 上传（仅在线跑，本版不可达）：                                              │
│   flushLocked()                                                             │
│     ├─ ① POST app/run/record/realtime/event   事件优先 [flush_event_call]   │
│     └─ ② POST app/run/record/realtime/batch   轨迹批次 [flush_batch_call]   │
│           每批 ≤ maxBatchPoints，batchId = sessionId-seqStart-seqEnd         │
│           服务端 ack.acceptedThroughSequence 决定本地队列裁剪 [flush_ack]   │
│           失败 → 退避 n×5s，3 次后暂停自动同步            [autosync]         │
│ 上传（本版实际）：无。轨迹与事件全部落本地 SQLite，网络闸门全局拦截          │
└──────────────────────────────────────────────────────────────────────────────┘
                                  ↓ 用户点「结束」
┌─ 阶段 D：结束跑步 ──────────────────────────────────────────────────────────┐
│ RunScreen.finishRunSafely                          [finish_ui]              │
│   └─ 汇总 cheatFlag / riskScore / 违规原因 / 陀螺仪快照 [finish_gyro]        │
│                                                                              │
│ 在线跑（✗ 本版不可达）：                                                     │
│   ├─ flush 剩余轨迹与事件                                                   │
│   ├─ POST app/run/record/finish/{recordId}          [settle_req][settle_repo]│
│   │    clientSubmissionId / sessionId / distance / duration / avgPace /      │
│   │    avgSpeed / maxSpeed / calories / stepCount / avgCadence / avgStride /  │
│   │    checkpointPassCount / cheatFlag / riskScore                           │
│   └─ 若有违规证据：                                                          │
│        POST app/files?purpose=FACE&businessId={recordId}  人脸照片 [evidence_upload]│
│        POST app/run/record/evidence                       证据记录 [evidence_req]│
│                                                                              │
│ 离线跑（✓ 本版唯一可用）：                                                    │
│   ├─ 冻结到 offline_run.frozen_result               [offline_freeze]        │
│   └─ 联网后 POST app/run/record/submit（唯一补传接口）[offline_payload]      │
└──────────────────────────────────────────────────────────────────────────────┘
```

---

## 2. 打开应用：收集了什么、调了什么接口

### 2.1 隐私同意是第一道闸门

`Application.onCreate` 先检查隐私同意版本，**未同意则整个网络层不初始化**，`deviceInfoProvider` / `tokenProvider` 保持返回 null 的默认实现，任何业务请求都无法构造。

- [`privacy`](work/snippets/privacy.md)：`com/example/xyp/XypApplication.java:38-41`
- [`privacy_network`](work/snippets/privacy_network.md)：`XypApplication.java:73-88`

`CampusDeviceIdentity.current()` 第一行也强制校验同意状态，未同意直接抛异常。

### 2.2 启动期请求清单

| 时机 | 接口 | 用途 | 证据 |
|---|---|---|---|
| 登录（首次/换号） | `POST app/auth/login` | 密码登录，带设备指纹 | [`login_req`](work/snippets/login_req.md)、[`logindata`](work/snippets/logindata.md) |
| 恢复登录态 | `GET app/auth/getInfo` | 校验 token、拿学生信息 | [`record_service`](work/snippets/record_service.md) |
| 配置同步① | `GET app/runCheatConfig/all` | 反作弊策略总包 | [`offline_service`](work/snippets/offline_service.md) |
| 配置同步② | `GET app/run/geofence/activeAreasList` | 围栏 + 打卡点 + 人脸设备 | 同上 |
| 配置同步③ | `GET app/run/plans/availableList?runType=…` | 跑步计划 | 同上 |
| 配置同步④ | `GET app/run/settleConfig/current` | 结算模式 | 同上 |
| 配置后 | `GET app/run/record/list?pageQuery=…` | 当日已跑次数统计 | 同上 |
| 首页 | `GET app/announcements`、`/unread-count` | 公告 | `CampusAnnouncementService.java` |
| 首页 | `GET app/school` | 学校资料 | `CampusSchoolService.java:14` |
| 版本检查 | `GET app/appRelease/current` | 强更/热更（**免鉴权**） | [`authinterceptor`](work/snippets/authinterceptor.md) |
| 人脸底库 | `GET/POST app/student/face` | 查询/上传人脸底库照片 | [`studentface`](work/snippets/studentface.md) |

配置同步有 5 秒手动刷新冷却，防止首页反复触发：

```java
// CampusConfigSyncCoordinator.java:116-123
if (now - lastManualSyncAt < 5000L) { return "cooldown"; }
```

证据：[`sync_cooldown`](work/snippets/sync_cooldown.md)

前 4 个配置接口是**并发**发起的：

```java
// CampusOfflineConfigDownloader.java:335-339
async(..., new ...$fences$1(api, auth, null), ...);
async(..., new ...$plans$1 (api, auth, null), ...);
async(..., new ...$cheat$1 (api, auth, null), ...);
async(..., new ...$settle$1(api, auth, null), ...);
```

证据：[`offline_4async`](work/snippets/offline_4async.md)

### 2.3 这一阶段收集的数据

| 数据 | 来源 | 是否上传 |
|---|---|---|
| deviceId（`ANDROID_ID`，异常值则回退持久化 UUID） | `Settings.Secure.ANDROID_ID` | 是（登录 + `submit` 的 `phoneId` 字段） |
| deviceModel（`MANUFACTURER + " " + MODEL`） | `Build` | 是 |
| appVersion | `BuildConfig.VERSION_NAME` | 是 |
| 账号信息 | 登录响应 | — |

APK 声明的敏感权限（`AndroidManifest.xml`）：定位（精细/粗略/后台）、`ACTIVITY_RECOGNITION`、`CAMERA`、`FOREGROUND_SERVICE_LOCATION`、网络、存储。运行前有权限门槛检查：

```java
// MainActivityKt.java:119060-119067  定位 / 活动识别权限门槛
```

证据：[`permission_gate`](work/snippets/permission_gate.md)、[`manifest_permissions`](work/snippets/manifest_permissions.md)

- [`deviceidentity`](work/snippets/deviceidentity.md)：`CampusDeviceIdentity.java:29-49`
- [`deviceid_blacklist`](work/snippets/deviceid_blacklist.md)：`unknown` / `android-unknown` / `9774d56d682e549c` 视为无效

> **值得注意**：登录请求里只有 `deviceId` / `deviceModel` / `appVersion` 三项设备信息，**没有** IMEI、MAC、序列号、手机号以外的身份信息。

---

## 3. 开始跑步：收集了什么、用什么接口

### 3.1 UI → 前台服务

用户点开始后，`RunScreen` 起一个前台定位服务，通过 Intent 传 12 个参数：

```java
// RunScreenKt.java:1529
intent.setAction(LocationForegroundService.ACTION_START);
intent.putExtra(EXTRA_FACE_VERIFICATION, runMode.getRequiresFaceVerification());
intent.putExtra(EXTRA_DEFER_UNTIL_FACE, ...);
intent.putExtra(EXTRA_RUN_TYPE, runMode.getRunType());
intent.putExtra(EXTRA_BACKEND_SESSION_ENABLED, runMode.getRequiresBackendSession());
intent.putExtra(EXTRA_PLAN_ID / EXTRA_ACTIVITY_ID / EXTRA_FENCE_ID / EXTRA_TARGET_DISTANCE_METERS / ...);
ContextCompat.startForegroundService(context, intent);
```

证据：[`startintent`](work/snippets/startintent.md)

三种跑法在 `RunMode` 枚举里写死，但 v1.7.11 实际只接受阳光跑：

| 枚举 | runType | 用围栏 | 要人脸 | 要服务端场次 | 本版实际结果 |
|---|---|---|---|---|---|
| FREE（自由跑） | `"0"` | ✗ | ✗ | ✗ | `Failure("该跑步模式暂未开放")` |
| SUNSHINE（阳光跑） | `"1"` | ✓ | ✓ | ✓ | ✅ 走**离线/本地**链路 |
| ACTIVITY（活动跑） | `"2"` | ✗ | ✓ | ✓ | `Failure("该跑步模式暂未开放")` |

`com/example/xyp/data/RunMode.java`

> 注意 `requiresBackendSession` 虽然对 SUNSHINE/ACTIVITY 为 `true`，但 `CampusRunCoreManager.localRunsOnly` 才是真正决定是否发请求的开关（见 §8.8）。

### 3.2 起点定位：45 秒超时、50 米精度门槛

```java
// RunStartLocationKt$awaitRunStartLocation$fix$1.java:81-87
if (!appLocation.isSatelliteFix() || appLocation.isMock()
        || Float.isInfinite(accuracy) || Float.isNaN(accuracy) || accuracy <= 0.0f) {
    return false;
}
return accuracy <= 50.0f;   // 起点精度门槛 50 米
```

超时 45 秒（`LocationManager.FIRST_FIX_TIMEOUT_MILLIS = 45000`）。

- [`runstartloc`](work/snippets/runstartloc.md)
- [`runstartloc_timeout`](work/snippets/runstartloc_timeout.md)

### 3.3 组装开跑命令（真正的"采集"）

> 这个 `CampusRunPrepareCommand` 在 v1.7.11 里**不会变成网络请求**，只作为 `buildOfflineRunState()` 的入参写进本地 SQLite。

```java
// LocationForegroundService.java:1356-1388
String deviceId = CampusDeviceIdentity.INSTANCE.current(this).getDeviceId();
String clientSessionId = UUID.randomUUID().toString();
String deviceModel = trim(Build.MANUFACTURER + " " + Build.MODEL);
String appVersion = getPackageManager().getPackageInfo(...).versionName;
String startedAt = toIso8601Utc(now);
double latitude  = fix.getLatitude();      // 已转 GCJ-02
double longitude = fix.getLongitude();
double accuracy  = fix.getAccuracy();
new CampusRunPrepareCommand(clientSessionId, runType, planId, activityId, fenceId,
    deviceId, deviceModel, appVersion, startedAt, now, lat, lng, accuracy,
    runLabel, faceVerificationEnabled, faceCheckDistanceWindows, targetDistance, fenceSnapshot);
```

证据：[`prepare_call`](work/snippets/prepare_call.md)

### 3.4 在线跑：先拉反作弊策略，再建场次（✗ 本版不可达）

> 这一节描述的是 `localRunsOnly == false` 分支。v1.7.11 该分支不可达（见 §8.8），下列接口均不会实际发出。保留描述是因为 `prepare_chain` 证据仍成立，且服务端契约仍可参考。

```java
// CampusRunCoreManager.java:1127-1151
objLoadPolicy = campusAntiCheatRepository.loadPolicy(false, ...);   // GET app/runCheatConfig/all
...
objCreate = campusRunSessionRepository.create(sessionCommand, ...); // POST app/run/record
```

证据：[`prepare_chain`](work/snippets/prepare_chain.md)

建场次/查询/取消都挂在同一个 service 上：

```java
// CampusRunSessionService.java:19-27
@POST("app/run/record")            create
@GET ("app/run/record/current")    current
@POST("app/run/record/cancel/{id}") cancel
```

证据：[`session_service`](work/snippets/session_service.md)

**建场次请求体**（`POST app/run/record`，本版不发出）：

| 字段 | 说明 |
|---|---|
| `clientSessionId` | 客户端生成的 UUID，幂等键 |
| `runType` | `"1"` 阳光跑 / `"2"` 活动跑 |
| `planId` / `activityId` / `fenceId` | 计划、活动、围栏 |
| `deviceId` / `deviceModel` / `appVersion` | 设备指纹 |
| `startedAt` | ISO8601 UTC |
| `initialLatitude` / `initialLongitude` / `initialAccuracyMeters` | **起点坐标**（GCJ-02） |
| `initialLocation` | 嵌套的初始位置对象 |

证据：[`createsession_req`](work/snippets/createsession_req.md)

**服务端下发**（`CampusRunSessionDto`）：`sessionId`、`recordId`、`reportIntervalSeconds`（缺省 **10 秒**）、`maxBatchPoints`（缺省 **50**）、`facePolicy`、`planMinDistance/planMaxDistance`、`planPaceMin/planPaceMax`、`checkTimes`、`checkpoints`、`ruleSnapshotVersion` 等 60+ 字段。

> **实测修正**：`reportIntervalSeconds` 被完整解析并存入 `CampusRunSession` / `CampusPersistedRunState`，但**全仓搜不到任何以它为周期的定时器**（`CampusRunCoreManager` 里没有 `delay(reportInterval)`，`LocationForegroundService` 里只有 1000ms / 50ms / 250ms 三个硬编码周期）。真正触发上传的是**定位回调**（每个轨迹点入队后调 `flushRunAutomatically()`）。也就是说 `reportIntervalSeconds` 是一个**服务端下发但客户端未实际执行的字段**。

证据：[`report_interval_unused`](work/snippets/report_interval_unused.md)

- [`session_dto`](work/snippets/session_dto.md)
- [`report_interval_default`](work/snippets/report_interval_default.md)
- [`batch_default`](work/snippets/batch_default.md)

### 3.5 离线跑：不发请求，直接写 SQLite（本版唯一可用路径）

`runType == "1"`（阳光跑）且本地有 v1.7 配置时，`prepare()` 走 `buildOfflineRunState` 分支，**不创建服务端场次**，并把全局网络闸门打开：

```java
// CampusRunCoreManager.java:1029-1051（以 core_fallback 字节码为准）
config = offlineConfigurationProvider.invoke();
if (runType != "1") config = null;        // 非阳光跑不走本地配置
if (config != null) {                      // ← 只有 runType == "1" 会进来
    state = OfflineRunLifecycleKt.buildOfflineRunState(config, command, sex, history);
    store.save(state);
    CampusRunNetworkGate.INSTANCE.setRunning(true);   // 之后所有业务请求被拦截
} else if (localRunsOnly) {                // ← v1.7.11 恒为 true
    // runType != "1" → Failure("该跑步模式暂未开放")
    // runType == "1" → Failure("请先恢复或结束已有跑步记录" / "请先同步校园跑配置")
}
// else 分支（建场次）不可达
```

> ⚠️ JADX 主产物 `:1031` 把这个条件反了（写成 `runType == "1" → config = null`），直接照抄会得出“阳光跑走在线、其它走离线”的**相反结论**。旁证：`LocationForegroundService.java:1233-1234` 只对 `runType == "1"` 加载离线配置，为 null 时报的正是 `"请先同步校园跑配置"`。

证据：[`offline_launch`](work/snippets/offline_launch.md)、[`offline_gate`](work/snippets/offline_gate.md)、`work/findings/02-anticheat.md` §0.1

---

## 4. 跑步途中：采集细节

### 4.1 定位：系统 LocationManager，1Hz，无网络定位

```java
// LocationManager.java:231-235
locationManager.requestLocationUpdates("gps", 1000L, 0.0f, this.locationListener, Looper.getMainLooper());
if (includeNetworkProvider && locationManager.isProviderEnabled("network")) {
    locationManager.requestLocationUpdates("network", 1000L, 0.0f, ...);
}
locationManager.registerGnssStatusCallback(this.gnssStatusCallback, new Handler(...));
```

跑步服务调用时 `includeNetworkProvider = false`，即**只用 GPS**。

- [`locationmanager_start`](work/snippets/locationmanager_start.md)

### 4.2 采集的字段（12 个）

| Android `Location` | AppLocation | 说明 |
|---|---|---|
| `getLatitude/getLongitude` | `latitude` / `longitude` | **WGS-84 → GCJ-02**（高德 `CoordinateConverter`） |
| `getTime` | `time` | 跑步中直接用本地墙钟 |
| `getElapsedRealtimeNanos` | `elapsedRealtimeNanos` | 单调时钟，防篡改 |
| `getSpeed` | `speed` | 校验 Inf/NaN/负值 |
| `getAccuracy` | `accuracy` | 必填且 >0 |
| `getBearing` | `bearing` + `hasBearing` | 有值才保留 |
| `provider` | `source` | gps→SATELLITE, network→NETWORK, passive→PASSIVE |
| `LocationCompat.isMock()` | `isMock` | **模拟定位检测** |
| GNSS `usedInFix` 计数 | `satellitesUsedInFix` | 仅卫星源 |
| — | `receivedAt` | 墙钟/单调时钟快照 |

- [`applocation`](work/snippets/applocation.md)：`AppLocation.java`
- [`locationmanager_fields`](work/snippets/locationmanager_fields.md)：`LocationManager.java:280-340`
- [`locationmanager_convert`](work/snippets/locationmanager_convert.md)：坐标系转换

**没有采集海拔**（全仓无 `getAltitude()` 调用）。

### 4.3 定位质量门（决定哪些点算进距离）

| 阈值 | 值 | 后果 |
|---|---|---|
| 最大精度 | 30 m | 超过直接丢弃 `INACCURATE` |
| 最大跑步速度 | 8 m/s | 超过只记录不计距离 `IMPLAUSIBLE_SPEED` |
| 抖动阈值 | `max(精度)×0.35`，夹在 [2, 8] m | 位移太小判 `GPS_JITTER` |
| 长间隔 | 12 s | 超过则重设基线 |
| 恢复精度 | 12 m | 长间隔恢复需 ≤12 m |

- [`locgate`](work/snippets/locgate.md)
- [`locgate_decision`](work/snippets/locgate_decision.md)

### 4.4 传感器

| 传感器 | TYPE | 采样率 | 用途 | 证据 |
|---|---|---|---|---|
| 计步器 | `TYPE_STEP_COUNTER` = 19 | `SENSOR_DELAY_UI`(3) | 累计步数差分 | [`step_sensor`](work/snippets/step_sensor.md) |
| 步测器 | `TYPE_STEP_DETECTOR` = 18 | 同上 | 单步事件 | [`step_sensor_reg`](work/snippets/step_sensor_reg.md) |
| 陀螺仪 | `TYPE_GYROSCOPE` = 4 | `SENSOR_DELAY_UI`(3) | 摇步器检测（15s 窗口） | [`gyro`](work/snippets/gyro.md)、[`gyro_reg`](work/snippets/gyro_reg.md)、[`gyro_window`](work/snippets/gyro_window.md) |

**没有读取加速度计、磁力计、旋转矢量。**

步数上传形态：每个轨迹点带 `cadenceSpm`；结算带 `stepCount` / `avgCadence` / `avgStride`。**原始计数器绝对值不上报**。

### 4.5 上传：轨迹点如何入队

每个通过质量门的点都会入队：

```java
// LocationForegroundService.java:2974-2979
campusRunCoreManager.enqueuePoint(
    point.getLatitude(), point.getLongitude(), point.getSpeed(), point.getAccuracy(),
    cadenceStepsPerMinute, point.getTimestamp(), "LOCATION_UPDATE",
    eligibleForCredit, runtimeSnapshotSessionId,
    recordedDistanceMeters, creditedDistanceMeters);
```

入队后成为 `CampusPersistedTrackPoint`（9 字段，含 `sequence` 自增序号），持久化到本地 SQLite（离线跑）或 `SharedPreferences("campus_run_core_state_v1")`（旧版）：

```java
// CampusSqliteRunStore.java:135-139  isOfflineRun(state) 为 true 时走 SQLite，否则回退 legacy
if (!OfflineRunModelsKt.isOfflineRun(state)) { this.legacy.save(state); return; }
```

v1.7.11 阳光跑走离线链路，所以**实际落 `offline_run` / `offline_run_item` 表**；`SharedPreferencesCampusRunStateStore`（`PREFS_NAME = "campus_run_core_state_v1"`，`:32`）只作为 legacy 兼容保留。

```java
// CampusRunCoreManager.java:7845-7857  序号自增
long sequence = state.getNextSequence();
state.setNextSequence(sequence + 1);
```

- [`enqueuepoint_call`](work/snippets/enqueuepoint_call.md)
- [`enqueuepoint_seq`](work/snippets/enqueuepoint_seq.md)
- [`persist_state`](work/snippets/persist_state.md)

进入跑步页时还会先查一次当前场次，用于崩溃/杀进程后恢复：

```java
// CampusRunRecordService.java:29-31
@GET("app/run/record/current")
```

> ✗ 本版不可达：`localRunsOnly` 为 `true` 时 `prepare()` / `recover()` 直接查本地 `store.load()`，不调这个接口（`CampusRunCoreManager.java:4897`、`:6466`）。

证据：[`run_current`](work/snippets/run_current.md)

### 4.6 上传接口与频率（✗ 本版整节不可达）

> v1.7.11 `flushLocked` 首行就 `if (localRunsOnly || isOfflineRun(state)) return Success`（`CampusRunCoreManager.java:9330`），所以下面描述的上传机制**在本版不会发生**。轨迹与事件只落本地 SQLite。

**没有心跳接口**。上传由定位回调驱动：每个轨迹点入队后立刻触发一次 `flushRunAutomatically()` → `flushAutomatically()` → `flushLocked()`。

```java
// LocationForegroundService$startRuntimeCollectors$6$1$1$2.java:39-49
this.label = 1;
if (this.this$0.flushRunAutomatically(this) == coroutine_suspended) { ... }
```

它由 6 个环节发起（均在定位回调链路上，全仓无任何定时器调用它）：

| 触发点 | 时机 |
|---|---|
| `observePaceRules$2$4` | 每次配速规则评估后 |
| `observeFiftyMeterRules$3` | 每 200 米分段评估后 |
| `startCadenceGuard$1$4` | 每 200 米步频分段评估后 |
| `markAntiCheatViolation$1` | 任一作弊事件标记时 |
| `handleFaceVerificationResult$1` | 人脸核验结果回报时 |
| `reportCheckpointPass$1` | 打卡点通过时 |

也就是说**上传节奏跟随“有东西要上报”，而不是固定时间间隔**。

证据：[`flush_trigger`](work/snippets/flush_trigger.md)

两个接口：

```java
// CampusRunUploadService.java:18,21
@POST("app/run/record/realtime/batch")   // 轨迹批次
@POST("app/run/record/realtime/event")   // 事件
```

- [`upload_service`](work/snippets/upload_service.md)

flush 状态机同时维护事件队列与轨迹队列，两条队列各有独立游标：

```java
// CampusRunCoreManager.java:3345-3348 (fallback)
```

证据：[`flush_event`](work/snippets/flush_event.md)

**flush 顺序：先事件，后轨迹批次**

```java
// flushWithDiagnosticsLocked (fallback 反编译)
CampusRunEventCommand r1 = r13.toCommand$app_release(...);
r14.reportEvent(r1, ...);          // ① 实时事件
...
CampusTrackBatchCommand r1 = new CampusTrackBatchCommand(...);
r7.reportBatch(r1, ...);           // ② 轨迹批次
```

- [`flush_event_call`](work/snippets/flush_event_call.md)
- [`flush_batch_call`](work/snippets/flush_batch_call.md)

**批次切分与 ack**

```java
int max = max(1, state.getMaxBatchPoints());
List<CampusPersistedTrackPoint> batch = take(points, max);
String batchId = sessionId + "-" + first.sequence + "-" + last.sequence;
```

服务端返回 `acceptedThroughSequence`，本地据此裁剪队列；若 ack 序号小于首个点，直接报错停止（防死循环）：

```java
// "后台没有确认任何轨迹点，已停止重试以避免死循环"
```

- [`flush_batch_limit`](work/snippets/flush_batch_limit.md)
- [`flush_ack`](work/snippets/flush_ack.md)

**轨迹点上传字段**（`CampusTrackPointDto`）：

| 字段 | 类型 | 说明 |
|---|---|---|
| `sequence` | long | 连续递增 |
| `latitude` / `longitude` | String | GCJ-02，字符串保留精度 |
| `speedMps` | String | 米/秒 |
| `accuracyMeters` | String | 定位精度 |
| `cadenceSpm` | String | **该点瞬时步频** |
| `timestamp` | long | 毫秒 |
| `eventType` | String | `LOCATION_UPDATE` / `PAUSE` / `RESUME` 等 |

- [`trackpoint_dto`](work/snippets/trackpoint_dto.md)
- [`batch_req`](work/snippets/batch_req.md)

**事件上传字段**（`CampusRunEventRequest`）：`eventId`(UUID)、`sessionId`、`recordId`、`eventType`、`timestamp`、`latitude`、`longitude`、`extra`(Map)。

事件类型包括：`PAUSE`、`RESUME`、`CHECKPOINT_PASS`、`FACE_CHECK`、`RUN_SEGMENT`、`CADENCE_POLICY_VIOLATION`、`APP_INTERRUPTED`。

- [`event_req`](work/snippets/event_req.md)

**失败退避**：第 n 次失败后延后 `n × 5 秒`，连续 3 次后暂停自动同步（"自动同步已暂停，记录已保留，结束时可重试"）。

- [`autosync`](work/snippets/autosync.md)
- [`autosync_limit`](work/snippets/autosync_limit.md)

### 4.7 反作弊：跑步途中判定的规则

#### 违规类型枚举（10 种）

| code | 枚举 | 客户端是否产出 |
|---|---|---|
| 01 | `PROXY_RUNNING` 代跑 | ✓ 跑中人脸连续失败 10 次 |
| 02 | `SUBSTITUTE_RUNNING` 替跑 | ✗ 仅后端 |
| 03 | `TRANSPORT` 交通工具 | ✓ 200 米分段规则命中 |
| 04 | `SOFTWARE_CHEATING` 软件作弊 | ✓ 模拟定位 |
| 05 | `MISSING_CHECKPOINT` 缺打卡点 | ✓ 结算时 |
| 06 | `INSUFFICIENT_DISTANCE` 里程不足 | ✓ 结算时 |
| 07 | `PACE_ANOMALY` 配速异常 | ✓ 多路触发 |
| 08 | `OUTSIDE_VALID_TIME` 非有效时段 | ✓ |
| 09 | `OUTSIDE_FENCE` 越界 | ✓ |
| 10 | `FACE_COMPARISON_FAILED` 人脸不符 | ✗ 客户端零引用 |

证据：[`violation_type`](work/snippets/violation_type.md)

#### 运行时事件

| 事件 | 条件 | severity | 证据 |
|---|---|---|---|
| `MOCK_LOCATION` | `AppLocation.isMock` | 10 | [`mock_location`](work/snippets/mock_location.md)、[`mock_location_mgr`](work/snippets/mock_location_mgr.md) |
| `GPS_TELEPORT` | 相邻点推算速度 > 30 m/s | 8 | [`gps_teleport`](work/snippets/gps_teleport.md) |
| `GPS_ACCURACY_DROP` | 精度评分 POOR | 4 | — |
| `SHAKE_DETECTED` | 15s 内超阈值抖动 > 30 次 | 7 | [`shake_threshold`](work/snippets/shake_threshold.md) |
| `CADENCE_ANOMALY` | 短时步频 > 240 spm | 6 | — |
| `SPEED_ANOMALY` | 高速异常 | 事件自带 | [`cheat_events`](work/snippets/cheat_events.md) |

#### 配速异常上报门槛（`PaceAnomalyReportGate`）

```
速度 ≥ 8 m/s  且  精度 ≤ 10 m  且  连续 3 个点  且  15 秒窗口内
且 速度波动 ≤ 3 m/s  且  severity ≥ 7  且  180 秒冷却
```

证据：[`pace_gate`](work/snippets/pace_gate.md)、[`pace_report`](work/snippets/pace_report.md)

#### 200 米分段规则集 `two-hundred-meter-two-consecutive-v4`

连续 2 段判定（窗口硬编码 `takeLast(..., 2)`）。`FiftyMeterRule` 枚举了 13 条，但 `matches()` **只实现 S1~S6**，7 条交通类规则（`CAR_FAST` / `ELECTRIC_SPEED` / `ELECTRIC_CV` / `SKATE_STEPS` / `SKATE_JUMP` / `BICYCLE_SPEED` / `BICYCLE_CV`）是死枚举——它们要求 3 段或 5 段窗口，结构上不可能触发。

映射：`veto`={S1,S2}、`countsTowardsStop`={S3,S4,S5,S6}。只命中 S1 → `PACE_ANOMALY`；命中 S2~S6 任一 → `TRANSPORT`。

> 详见 `work/findings/02-anticheat.md` §3.3。

- [`fifty_meter`](work/snippets/fifty_meter.md)
- [`fifty_rule_set`](work/snippets/fifty_rule_set.md)

#### 步频分段校验

每 200 米取样一次，`cadence = 60000×steps/durationMs`，`stride = distance/steps`，超阈值计异常次数。

- [`cadence_segment`](work/snippets/cadence_segment.md)
- [`cadence_guard`](work/snippets/cadence_guard.md)

#### 环境检测（Root / Magisk / 模拟器 / 多开 / Hook / VPN / 代理）

7 类检测，置信度权重 NONE/LOW/MEDIUM/HIGH/CERTAIN = 0/3/8/15/25，总分 ≥21 WATCH、≥41 WARNING、≥61 BLOCKED。是否拦截由服务端 `detect` 策略逐类别开关决定。

- [`anticheat_env`](work/snippets/anticheat_env.md)
- [`anticheat_indicators`](work/snippets/anticheat_indicators.md)

### 4.8 人脸核验（跑中抽检）

| 项 | 值 | 证据 |
|---|---|---|
| 触发方式 | 每 1000ms 读里程，`distance ≥ window.startMeters` 触发 | [`facecheck_policy`](work/snippets/facecheck_policy.md) |
| 首次延迟 | 180 s | [`face_policy_defaults`](work/snippets/face_policy_defaults.md) |
| 间隔 | 300 s | 同上 |
| 重试冷却 | 30 s，最多 2 次 | 同上 |
| 里程窗口 | 由后台按性别/目标距离随机生成，250m 起每 50m 一档 | `RandomFaceCheckDistancesKt.java` |
| 相机 | CameraX（Preview + ImageCapture + ImageAnalysis） | [`camera_capture`](work/snippets/camera_capture.md) |
| 稳定性要求 | 正脸在框内稳定 2 秒 → 连拍 3 张，间隔 330ms | 同上 |
| 质量阈值 | 宽度占比 0.28~0.88、yaw/pitch ≤16°、roll ≤12°、亮度 42~218 | [`face_quality`](work/snippets/face_quality.md) |
| 比对模型 | `facenet.tflite`，160×160×3 RGB，输出 128 维 L2 | [`face_manifest`](work/snippets/face_manifest.md) |
| 相似度阈值 | **余弦 0.72** | 同上 |
| 多帧判定 | 至少 2 帧通过，取中位数相似度 | `OfflineFaceVerifierKt.java` |
| 活体检测 | **流程中未调用**（SDK 有但不用） | — |

跑中触发会**暂停跑步**（`pauseRun("FACE_CHECK")`）。

核验结果本应作为实时事件上报（`FACE_CHECK`），`extra` 里带相似度、帧数、失败原因；本版因上传链路不可达，这些事件只留在本地 `state.events`：

```java
// CampusRunCoreManager.java:7059-7075   人脸核验事件的 extra 字段
```

证据：[`face_event`](work/snippets/face_event.md)

**连续失败 10 次 → 判定代跑**：

```java
// CampusRunCoreManager.java:7041-7056
if (consecutiveFailures >= 10) { markProxyRunning("FACE_CHECK_FAILED"); }
```

证据：[`face_proxy`](work/snippets/face_proxy.md)

---

## 5. 结束跑步：收集了什么、调什么接口

### 5.1 结束入口与互斥

```java
// LocationForegroundService.java:6532-6544   结束跑步入口（带互斥锁，防重复结算）
```

证据：[`stop_settle`](work/snippets/stop_settle.md)

### 5.2 UI 侧汇总

```java
// RunScreenKt.java:1203-1287
String cheatFlag = z ? "CADENCE_POLICY_VIOLATION" : null;
int riskScore = (z || proxyRunningReason != null)
    ? Math.max(60, runtimeCheatState.getSuspicionScore())
    : runtimeCheatState.getSuspicionScore();
String gyroDataJson = CheatDataMappingKt.toGyroDataJson(gyroManager.getWindowSamples());
```

即结束时会抓一份**陀螺仪窗口快照**一起上报。

- [`finish_ui`](work/snippets/finish_ui.md)
- [`finish_gyro`](work/snippets/finish_gyro.md)

### 5.3 在线跑：结算（✗ 本版不可达）

`settleLocked` 首行就 `if (localRunsOnly) return Failure("旧版跑步记录无法在本版本结算，运动数据已保留")`（`CampusRunCoreManager.java:8761`），下面的请求不会发出。

```java
// CampusRunSettlementRepository.java:540
campusRunRecordService.finishRecord(recordId, request, ...);
// → POST app/run/record/finish/{recordId}
```

**结算请求体**（`CampusRunSettlementRequest`）：

| 字段 | 单位/说明 |
|---|---|
| `clientSubmissionId` | 幂等键 |
| `sessionId` / `recordId` | 场次 |
| `lastSequence` | 已上传的最大轨迹序号 |
| `distance` | 米 |
| `duration` | 秒 |
| `avgPace` | **分钟/公里**（内部是秒/公里 ÷ 60） |
| `avgSpeed` / `maxSpeed` | **km/h**（内部 m/s × 3.6） |
| `calories` | 卡 |
| `stepCount` | 步 |
| `avgCadence` | 步/分 |
| `avgStride` | 米 |
| `checkpointPassCount` | 打卡点通过数 |
| `cheatFlag` | 作弊标记 |
| `riskScore` | 风险分 |

- [`settle_req`](work/snippets/settle_req.md)
- [`settle_payload`](work/snippets/settle_payload.md)
- [`settle_repo`](work/snippets/settle_repo.md)
- [`settle_cmd`](work/snippets/settle_cmd.md)

### 5.4 在线跑：违规证据上传（两段式，✗ 本版不可达）

`flushEvidenceLocked` 只在 `flushLocked` / `settleLocked` 内被调用，两者均被 `localRunsOnly` 守卫拦住。离线跑的违规证据不单独上传，而是内嵌在 `submit` 的 `violations[]` 数组里。

```
① POST app/files?purpose=FACE&businessId={recordId}    multipart image/jpeg
   ↓ 拿到 fileId / url
② POST app/run/record/evidence
   recordId / violationType / clientEvidenceId / captureTime / detectResult /
   remark(JSON) / latitude / longitude / evidenceType / ossId / fileId /
   captureUrl / deviceId / similarity
```

顺序是**强制**的：照片未上传时，证据上报直接失败并保留重试（"人脸核验证据照片尚未上传，保留待重试"）。

- [`evidence_upload`](work/snippets/evidence_upload.md)
- [`evidence_req`](work/snippets/evidence_req.md)
- [`evidence_service`](work/snippets/evidence_service.md)

### 5.5 离线跑：冻结 + 单接口补传（本版唯一结束路径）

离线跑的结束不走 `finish`，直接在服务内走本地结算分支：

```java
// LocationForegroundService.java:7046-7056
```

证据：[`finish_offline`](work/snippets/finish_offline.md)

结束即冻结：

```sql
UPDATE offline_run SET phase='COMPLETED', ended_at=?, frozen_result=?, upload_task=?
WHERE id=? AND scope=?
```

联网后按 `ended_at` **升序**串行补传，**只有一个接口**：`POST app/run/record/submit`。

- [`offline_freeze`](work/snippets/offline_freeze.md)
- [`offline_queue`](work/snippets/offline_queue.md)
- [`offline_payload`](work/snippets/offline_payload.md)
- [`submit_service`](work/snippets/submit_service.md)
- [`offline_uploader`](work/snippets/offline_uploader.md)

**submit payload 字段**（`OfflineSubmitPayloadKt`）：

| 分组 | 字段 |
|---|---|
| 标识 | `appSerialNo`、`planId`、`fenceId`、`phoneId`、`appVersion` |
| 时间 | `startTime`、`endTime`（`yyyy-MM-dd HH:mm:ss`，Asia/Shanghai） |
| 里程 | `distance`(m)、`duration`(s)、`pauseSeconds`、`avgPace`(min/km)、`avgSpeed`/`maxSpeed`(km/h)、`calories` |
| 步数 | `stepCount`、`avgCadence`、`avgStride` |
| 人脸 | `checkTimes` |
| 打卡 | `checkpointPassCount`、`checkpointRequireCount`、`virtualCheckinPassCount`、`cameraCheckinPassCount`、`virtualCheckinRequireCount`、`cameraCheckinRequireCount`、`checkinMatchMode`、`checkinOrder` |
| 计划阈值 | `planMinDistance`/`planMaxDistance`(km)、`planPaceMin`/`planPaceMax`(min) |
| 步频防作弊 | `segmentCadence`、`segmentCadenceAbnormalTimes`、`totalCadence`、`segmentStride`、`segmentStrideAbnormalTimes`、`totalStride` |
| 结论 | `isWhitelist`、`hasViolation`、`remark` |
| 数组 | `trackPoints[]`、`checkpoints[]`、`pauses[]`、`violations[]` |

**离线 SQLite 表结构**：

```sql
CREATE TABLE offline_run (
  id TEXT PRIMARY KEY, scope TEXT NOT NULL,
  phase TEXT CHECK(phase IN ('ACTIVE','COMPLETED')),
  started_at INTEGER NOT NULL, ended_at INTEGER,
  snapshot TEXT NOT NULL, revision INTEGER NOT NULL DEFAULT 0,
  frozen_result TEXT, upload_task TEXT);

CREATE UNIQUE INDEX offline_run_one_active ON offline_run(scope) WHERE phase='ACTIVE';

CREATE TABLE offline_run_item (
  run_id TEXT NOT NULL, kind TEXT NOT NULL, item_key TEXT NOT NULL,
  position INTEGER NOT NULL, payload TEXT NOT NULL,
  PRIMARY KEY(run_id, kind, item_key));
```

`kind` 取值：`point`（轨迹点）、`event`（事件）、`metric`（指标）。

证据：[`offline_schema`](work/snippets/offline_schema.md)

**补传重试策略**：延迟序列 `60s / 5min / 15min`，10 分钟窗口内最多 3 次，额外 0~15s 随机抖动；401 置 `LOGIN_REQUIRED` 并暂停全账号自动上传；429 用 `Retry-After`；连续两次 404 等 15 分钟。

- [`offline_backoff`](work/snippets/offline_backoff.md)

---

## 6. 完整接口清单（按阶段归类）

### 打开应用
```
GET  app/auth/getInfo
GET  app/runCheatConfig/all
GET  app/run/geofence/activeAreasList
GET  app/run/plans/availableList?runType=…
GET  app/run/settleConfig/current
GET  app/run/record/list?pageQuery=…
GET  app/announcements
GET  app/announcements/unread-count
GET  app/announcements/{announceId}
GET  app/school
GET  app/appRelease/current
GET  app/student/face
```

### 开始跑步
```
GET  app/run/record/current                      （恢复/发现活跃场次）⚠ 不可达
POST app/run/record                              （在线跑建场次）    ⚠ 不可达
```

> 本版开跑不产生任何网络请求（`localRunsOnly == true`，见 §8.8）。

### 跑步途中
```
POST app/run/record/realtime/batch               （轨迹批次）⚠ 不可达
POST app/run/record/realtime/event               （事件）    ⚠ 不可达
```

### 结束跑步
```
POST app/run/record/finish/{recordId}            （在线结算）⚠ 不可达
POST app/files?purpose=FACE&businessId=…         （人脸证据照片）⚠ 不可达
POST app/run/record/evidence                     （违规证据）⚠ 不可达
POST app/run/record/submit                       （离线补传）✅ 唯一可用
```

### 其它（暂停/取消/申诉等）
```
POST app/run/record/pause/{recordId}             ⚠ 不可达
POST app/run/record/resume/{recordId}            ⚠ 不可达
POST app/run/record/cancel/{recordId}            ⚠ 不可达
GET  app/run/record/{recordId}                   ✅ 列表/详情查询仍可用（白名单放行）
GET  app/run/record/evidence/{recordId}          ✅ 查询仍可用（白名单放行）
POST app/run/record/paceAnomaly                  ⚠ 无调用方 = 死代码
POST app/files/multipart/{init,part,complete,abort}  （大文件分片）
```

---

## 7. 网络层公共机制

| 项 | 值 | 证据 |
|---|---|---|
| baseUrl | `https://xyp.gscakids.com/prod-api/` | [`buildconfig`](work/snippets/buildconfig.md) |
| clientId | `428a8310cd442757ae699df5d894f051` | [`apiconfig`](work/snippets/apiconfig.md) |
| 超时 | call 45s / connect 15s / read 30s / write 30s | 同上 |
| 重试 | `retryOnConnectionFailure(false)`，不跟随重定向 | [`clientfactory`](work/snippets/clientfactory.md) |
| 鉴权 | header `clientId` + `Authorization: Bearer <token>` | [`authinterceptor`](work/snippets/authinterceptor.md) |
| 免鉴权路径 | `/app/appRelease/current`、`/app/auth/{login,loginByAccount,register}` | 同上 |
| token 存储 | `SharedPreferences("campus_api_session")`，AndroidKeyStore AES/GCM 加密 | `CampusSessionStore.java` |
| token 过期 | 按服务端 `expire_in` 本地判定，过期即清；**无静默续签** | 同上 |
| 401 处理 | 清会话 + 提示重新登录 | 同上 |

**拦截器链（顺序）**：

1. `CampusRunRecordRouteInterceptor` — 跑单接口白名单，其余 `app/run/record/**` 一律抛 `IOException("跑步记录接口已停用")`
2. `CampusRunNetworkGateInterceptor` — 本地跑进行中抛 `CampusRunRequestDeferred`（[`offline_gate`](work/snippets/offline_gate.md)）
3. `CampusAuthInterceptor` — 注入 clientId / Bearer
4. `RunDiagnosticInterceptor` — 诊断埋点
5. 匿名拦截器 — 打 `CampusExchangeBudget` tag
6. network 拦截器 — CAS 去重，防 OkHttp 内部重试导致重复提交

---

## 8. 值得关注的点（风险 / 偏差 / 可疑设计）

### 8.1 隐私声明与代码行为存在冲突 ⚠️

人脸同意书原文：

> 「现场照片仅在手机本地检测和比对，**不上传**」

但代码在"代跑"场景会**保留最后一张整帧照片并上传**：

```java
// RunFaceEvidenceFiles.retainLastFrame
File file3 = new File(new File(filesDir, "run-face-evidence"), UUID.randomUUID() + ".jpg");
FilesKt.copyTo$default(file, file3, false, 0, 6, null);   // 原样拷贝，不压缩不裁剪

// CampusRunEvidenceRepository.java:476
campusRunEvidenceService.uploadPhoto("FACE", String.valueOf(recordId), part);
```

触发条件：跑中人脸连续失败 10 次 → 标记 `PROXY_RUNNING` → 照片作为证据上传。

- [`consent_text`](work/snippets/consent_text.md)
- [`face_evidence_retain`](work/snippets/face_evidence_retain.md)
- [`evidence_upload`](work/snippets/evidence_upload.md)

**这是本次分析中最重要的发现**：同意书说"不上传"，实际在特定反作弊场景会上传完整人脸照片。

### 8.2 定位精度门槛宽松于反作弊门槛

- 起点定位：允许 ≤50 m 精度
- 定位质量门：允许 ≤30 m 精度
- 但配速异常上报要求：精度 ≤10 m

意味着低精度环境下轨迹照收，只是配速异常判定会静默失效。

### 8.3 本地跑模式下所有业务请求被硬拦截

```java
if (CampusRunNetworkGate.INSTANCE.getRunning().getValue()) {
    throw new CampusRunRequestDeferred();
}
```

开跑时会 `cancelPendingBusinessRequests()` 取消所有在途请求。由于 v1.7.11 **只有本地跑链路可用**（见 8.8），实际上等于：**跑步期间任何网络请求都被拒**（公告、排行榜、资料、乃至跑单上传）。

### 8.4 死代码清单

| 项 | 原因 |
|---|---|
| `POST app/run/record/paceAnomaly` | 接口已定义，`CampusRunPaceAnomalyRepository` 仅被自身引用，零调用方 |
| `POST app/run/record`（建场次） | `localRunsOnly` 恒 `true`（见 8.8） |
| `POST app/run/record/realtime/{batch,event}` | 同上；`flushLocked` 首行即 return |
| `POST app/run/record/finish/{id}` | 同上；`settleLocked` 首行即 return Failure |
| `POST app/run/record/{pause,resume,cancel}/{id}` | 同上 |
| `GET app/run/record/current` | 同上 |
| `POST app/run/record/evidence` | 同上；`flushEvidenceLocked` 不可达 |
| `FiftyMeterRule` 的 7 条交通类规则 | `matches()` 只实现 S1~S6（见 4.7） |
| `GyroscopeManager.DEFAULT_SHAKE_THRESHOLD` | 零引用死常量（见 8.7） |
| `FiftyMeterAntiCheatGuard.WINDOW` | 零引用，窗口硬编码为 2（见 4.7） |
| `CampusRunValidityRule` 的 `cameraPassed` 路径 | `evaluateClientCompletion` 只传虚拟数（见 findings/02 §6.4.1） |

### 8.5 客户端不裁决"总步频超限"

`withoutClientTotalCadenceEvidence()` 在上传前剔除客户端生成的总步频证据，只上报分段落证据与逐点 `cadenceSpm`。总步频结论由服务端计算。

### 8.6 人脸核验不含活体检测

`FaceLivenessSequenceEngine` 存在但跑前/跑中核验流程**未调用**，同意书也明示"当前不含专用活体检测"。照片防伪依赖的是质量阈值 + 多帧一致性 + 与底库的余弦相似度。

### 8.7 摇步器检测是弱信号，且事件永不上报

陀螺仪单阈值（**20.0 rad/s**，`calculateThreshold(5) = 32.5 - 5×2.5`）+ 累计 30 次触发。三个问题叠加：

1. `DEFAULT_SHAKE_THRESHOLD = 15.0f` 是**零引用的死常量**，`setSensitivity()` 也无人调用，阈值恒为 20.0。
2. `shakeCount` **只增不减**，`reset()` 仅在 `start()` 里调用；`trimWindow()` 裁剪的是采样列表而非计数。事件文案里的 "N次/15s" 是错的，N 是整场累计。
3. 检测靠 `RunScreen` 的 10 秒轮询协程（`RunScreenKt$RunScreen$36$1`），界面组合销毁后**不再产生事件**。

更关键的是 `runtimeMetricEvidence()` 的 `when` 只映射 `SPEED_ANOMALY` 与 `CADENCE_ANOMALY`（`CampusRunViolationEvidenceKt.java:33-47`），`SHAKE_DETECTED` **永远不生成上报证据**，只进本地嫌疑分。

---

### 8.8 ⚠️ 在线跑链路在本版本整体不可达

`CampusRunCoreManager` 的 Context 构造器用默认参数掩码 `9071`（`:766`），其中第 14 位 `8192` 对应 `localRunsOnly` 的默认值 `true`（`:736`）。全仓两个构造点都走这个构造器，无人显式传 `false`。

后果（`prepare()` 分支，`CampusRunCoreManager.java:1029-1085`）：

| 模式 | 结果 |
|---|---|
| 阳光跑 `"1"` | 走**离线/本地**链路，联网后 `POST app/run/record/submit` 补传 |
| 自由跑 `"0"` / 活动跑 `"2"` | `Failure("该跑步模式暂未开放")` |

因此 `POST app/run/record`（建场次）、`realtime/batch`、`realtime/event`、`finish`、`pause`、`resume`、`cancel`、`current`、`evidence` **全部是死接口**——与 `CampusRunRecordRouteInterceptor` 只放行 `submit`/`list`/`{recordId}`/`evidence/{recordId}` 完全自洽。

> ⚠️ JADX 主产物把 `:1031` 的条件反了（写成 `runType == "1" → config = null`）。以 `work/core_fallback/sources` 的字节码为准，旁证是 `LocationForegroundService.java:1233-1234`。
> 详见 `work/findings/02-anticheat.md` §0。

---

## 9. 数据流向总结（一句话版）

| 阶段 | 采集 | 上传（v1.7.11 实际路径） |
|---|---|---|
| **打开应用** | deviceId(ANDROID_ID)、机型、版本、token | 登录时随请求体上传；配置拉取是**下行** |
| **开始跑步** | 起点经纬度+精度、runType/planId/fenceId、UUID 会话号 | 无网络请求，全部写本地 SQLite |
| **跑步途中** | 每秒 1 个定位点（经纬度/速度/精度/步频/时间戳）、步数、陀螺仪、人脸抽检照片 | 无网络请求（`CampusRunNetworkGate` 全局拦截） |
| **结束跑步** | 汇总里程/时长/配速/步数/卡路里/打卡数、陀螺仪快照、违规证据 | `POST app/run/record/submit` 一次性补传（含 114 个键） |

---

## 10. 附：分析方法与可复现性

```bash
# 1. 反编译（jadx 1.5.7）
jadx -d work/jadx -j 8 --show-bad-code base.apk

# 2. 大方法兜底（jadx 主流程拒绝反编译时）
jadx -d work/jadx_fallback --single-class <FQCN> -m fallback --show-bad-code base.apk

# 3. 生成证据切片（锚点定位，输出真实 file:line）
python3 work/make_snippets.py
```

- `work/make_snippets.py` — 95 条证据的锚点定义，每条用正则定位到唯一一行再取上下文窗口
- `work/snippets/` — 生成的证据片段
- `work/findings/` — 四份分模块详细笔记（共 1393 行）
- `work/jadx/sources/` — 反编译源码（15 080 个类，344 个类反编译失败）

**已知局限**：
1. jadx 对 3 个巨型 Kotlin 协程方法（`flushWithDiagnosticsLocked` 925 指令、`flushLocked`、`flushEvidenceLocked` 515 指令）拒绝反编译，已用 fallback 模式（GOTO 形式字节码）补齐，行号标注为 ✱。
2. Kotlin `data class` 的 `copy$default` 位掩码调用在反编译后极难阅读，部分字段映射是通过 `@SerializedName` 与构造函数签名交叉验证得出的。
3. 服务端行为（如 `acceptedThroughSequence` 的具体算法、`riskScore` 如何影响判定）不在本次分析范围内。
