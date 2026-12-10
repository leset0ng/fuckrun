# 04 · 启动阶段配置拉取 + 离线模式数据上传（燃动青春 v1.7.11）

> 源码根目录：`work/jadx/sources`，下文路径均相对该目录。
> 结论：**v1.7.11 的"离线跑"本质上不是队列多个接口补传，而是把整场跑步（轨迹/事件/打卡/暂停/违规）冻结进本地 SQLite，联网后只补一个 `POST app/run/record/submit`。**

---

## 0. 速览

| 项 | 结论 |
|---|---|
| 启动期请求 | `app/auth/getInfo` → 配置 4 连发（cheat/fence/plans/settleConfig）→ `app/run/record/list`；公告、学校、版本检查并行或条件触发 |
| 跑步页配置 | 先读本地 JSON 缓存（noBackupFilesDir），缓存缺失或手动刷新才走 4 个配置接口 |
| 跑步中周期请求 | 无固定心跳接口；轨迹/事件按定位回调"自动 flush"，失败按 5s×n 退避，3 次后暂停 |
| 离线启用 | 只要本地有可用的 v1.7 配置，且 `runType != "1"`，开跑即走本地（不发 `app/run/record`） |
| 离线落盘 | `offline_run`（场次+快照+冻结结果+上传任务）+ `offline_run_item`（point/event/metric） |
| 补传顺序 | 单接口 `app/run/record/submit`，多场次按 `ended_at` 升序串行 |
| 重试 | 自动 60s/5min/15min（10min 内最多 3 次）+手动 60s 冷却+429/404 特殊退避 |

---

## 1. 启动阶段发起了哪些请求

### 1.1 Application 阶段：只做初始化，不发 HTTP

`XypApplication.onCreate` 判断隐私同意后进入 `initializeAfterPrivacyConsent`，里面只有 WorkManager、ML Kit、高德 SDK、通知渠道、网络层注入：

- `com/example/xyp/XypApplication.java:38-41`
```java
public void onCreate() {
    super.onCreate();
    if (new PrivacyConsentManager(this).hasAcceptedCurrentVersion()) {
        initializeAfterPrivacyConsent();
```
- `com/example/xyp/XypApplication.java:53-69`
```java
WorkManager.initialize(this, new Configuration.Builder().build());
...
MlKit.initialize(this);
initAmapSdk();
initNetworkLayer();
```
- `com/example/xyp/XypApplication.java:73-88` 只给 `CampusApiClient` 注入 deviceInfo 与 accessToken 提供者，没有请求。

### 1.2 MainActivity：Compose 里 6 个 LaunchedEffect 分工

`com/campus/run/MainActivity.java:120` 起 `setContent` 进入 `MainActivityKt.CampusRunApp`。启动期关键 effect：

| Effect | 触发键 | 行为 | 证据 |
|---|---|---|---|
| #2 | `sessionCheckAttempt` | 本地取活跃离线场次 → 否则 `GET app/auth/getInfo` | `com/campus/run/MainActivityKt.java:1340`；`.../MainActivityKt$CampusRunApp$2$1.java:118,261` |
| #3 | sessionChecked/authenticated/localRunActive/page | 未登录时 `hasUploadsNeedingLogin` → 跳登录页 | `com/campus/run/MainActivityKt.java:1350`；`...$3$1.java:96,143-148` |
| #6 | authenticated/lifecycle | 前台时采集上传队列（网络变化 + 是否在跑） | `.../MainActivityKt.java:1387`；`...$6$1.java:62,109` |
| #7 | authenticated/presentationKey/localRunActive | 首页公告：`GET app/announcements` + `GET app/announcements/unread-count` | `.../MainActivityKt.java:1397`；`...$7$1.java:104-108`；`CampusHomeAnnouncementsKt.java:224` |
| #8 | authenticated/schoolKey | 学校资料：`GET app/school` | `.../MainActivityKt.java:1407`；`...$8$1.java:103-109`；`service/CampusSchoolService.java:14` |
| #9 | authenticated | 配置同步 `synchronize(LOGIN)`，`LOCAL_RUN_ACTIVE` 时跳过 | `.../MainActivityKt.java:1417`；`...$9$1.java:80-93` |

版本检查独立于 effect：# 在 Login 或 Home 且无弹窗时执行 `GET app/appRelease/current`：

- `com/campus/run/MainActivityKt.java:1424`
```java
CampusAppUpdateCheckKt.CampusAppUpdateCheck(lifecycleOwner.getLifecycle(), !CampusRunApp$lambda$6(...),
   (page == Page.Login || (page == Page.Home && !z)) && ... , ...);
```
- `com/example/xyp/network/campus/service/CampusAppReleaseService.java:14` → `@GET("app/appRelease/current")`

### 1.3 登录态恢复细节（决定后续顺序）

1. 先读本地活跃离线场次（纯本地）：`...$2$1.java:118` → `activeOfflineRun$1.java`。
2. 无本地场次且本地有 token → `GET app/auth/getInfo`：`...$2$1.java:261`，服务定义 `service/CampusAuthService.java:34`。
3. `getInfo` 成功 → `resumeUploadsAfterLogin()`（把 LOGIN_REQUIRED 的补传任务改回 PENDING，不立即发请求）：`...$2$1.java:270`；`offline/OfflineUploadCoordinator.java:249-273`。
4. 之后 #9 触发配置同步（见下）。

### 1.4 配置同步：4 个接口并发 + 1 个统计接口

并发发起（`async` 4 路后依次 await）：

- `com/example/xyp/network/campus/offline/CampusOfflineConfigDownloader.java:336-339`
```java
Deferred ... = BuildersKt__Builders_commonKt.async$default(coroutineScope, null, null,
    new CampusOfflineConfigDownloader$download$2$1$fences$1(this.$api, this.$auth, null), 3, null);
... plans$1 ... cheat$1 ... settle$1 ...
```
对应 URL（`com/example/xyp/network/campus/service/CampusOfflineConfigService.java:23-35`）：

| # | Path | 说明 |
|---|---|---|
| 1 | `GET app/runCheatConfig/all` | 防作弊总包（`antiCheat`） |
| 2 | `GET app/run/geofence/activeAreasList` | 有效围栏 + 打卡点 + 人脸设备 |
| 3 | `GET app/run/plans/availableList?runType=…` | 可用跑步计划（按性别解析） |
| 4 | `GET app/run/settleConfig/current` | 结算模式 |
| 5 | `GET app/run/record/list?pageQuery={"pageNum":n,"pageSize":100}` | 当日跑步次数统计，最多 50 页 |

第 5 个接口在配置映射完成后由 `ensureDailyAccounting` 触发（只对带 `dailyAccounting` 的计划）：

- `offline/CampusOfflineConfigDownloader.java:726,811`
```java
campusOfflineConfigService2.records(campusBoundAuth2,
   "{\"pageNum\":" + (i2 + 1) + ",\"pageSize\":100}", c07562);
```
- `offline/CampusOfflineRuntime.java:806`（`ensureDailyAccounting` 用 `dailySync` Mutex 串行化）

同步入口与"跑步中禁止同步"：

- `offline/CampusOfflineRuntime.java:662`（`synchronize`）
- `offline/CampusOfflineRuntime.java:717-718`
```java
if (CampusRunNetworkGate.INSTANCE.getRunning().getValue().booleanValue()) {
    return synchronize$logged(... new CampusConfigSyncResult(CampusConfigSyncState.COOLDOWN, configuration(),
        "跑步期间暂停同步，本场继续使用开始时的规则", 0L, 8, null));
```

### 1.5 启动期完整 URL 清单（本模块相关）

```
GET  app/auth/getInfo                                   // 恢复登录态
GET  app/runCheatConfig/all                             // 并发①
GET  app/run/geofence/activeAreasList                   // 并发②
GET  app/run/plans/availableList?runType=…              // 并发③
GET  app/run/settleConfig/current                       // 并发④
GET  app/run/record/list?pageQuery=…                    // 配置后的当日次数
POST app/run/record/submit                              // 仅当存在待补传场次
GET  app/announcements / app/announcements/unread-count // 首页公告
GET  app/school                                         // 学校资料
GET  app/appRelease/current                             // 版本检查
GET  app/student/face                                   // 进入跑步页触发的人脸基线
```

---

## 2. 进入跑步页（开跑前）拉取的配置

### 2.1 触发逻辑：缓存优先，缺失/手动才联网

`com/campus/run/RunningGuideFeatureKt$RunningGuideFeature$2$1.java:203-221`：

```java
objWithContext = BuildersKt.withContext(Dispatchers.getIO(), new ...$cached$1(this.$offlineRuntime, null), this);
...
if (RunningGuideFeatureKt.RunningGuideFeature$lambda$2(this.$attempt$delegate) > 0 || campusRunConfiguration3 == null) {
    ... synchronize(RunningGuideFeatureKt...$lambda$2(...) > 0 ? MANUAL : LOGIN, this);
```
随后 `ensureDailyAccounting`（同上文件 :150-170 处 await）拿当日已跑次数。

配置持久化位置：JSON 文件，非 SharedPreferences：

- `com/example/xyp/network/campus/cache/CampusRunConfigCache.java:110`
```java
return new CampusRunConfigCache(new File(context.getApplicationContext().getNoBackupFilesDir(), "campus-run-config"), ...);
```
- `cache/CampusRunConfigCache.java:122-127`（读文件 → `JsonParser.parseString(...).getAsJsonObject()`）

### 2.2 四类配置的字段

**(a) 防作弊 `CampusCheatBundleDto` → `CampusAntiCheatPolicy`**

- DTO：`network/campus/model/CampusCheatBundleDto.java:17-35`（`cadence/detect/face/interrupt/multi/schoolId/whitelistApplied`）
- Policy：`repository/CampusAntiCheatPolicy.java:13-17`
```java
private final CampusCadencePolicy cadence;
private final CampusDetectPolicy detect;
private final CampusFacePolicy face;
private final CampusInterruptPolicy interrupt;
private final CampusMultiLoginPolicy multi;
```
- 细分：`repository/CampusDetectPolicy.java:12-20`（root/hook/magisk/multiApp/proxy/emulator/banHours/banType/enabled）、`CampusFacePolicy.java:13-18`（similarity/checkDuration/recognitionType/slots）、`CampusCadencePolicy.java:13-20`、`CampusInterruptPolicy.java:11-12`（resumeTimes）、`CampusMultiLoginPolicy.java:11-16`。
- 白名单状态必须显式存在，否则同步失败：`offline/CampusOfflineConfigDownloaderKt.java:246-248`
```java
Boolean whitelistApplied = cheat.getWhitelistApplied();
if (whitelistApplied == null) {
    throw new ConfigFailure(null, "防作弊配置缺少白名单状态");
```

**(b) 围栏 `CampusGeofenceAreaDto` → `CampusFenceBundle`**

- DTO：`model/CampusGeofenceAreaDto.java:19-67`：`fenceId/fenceName/fenceIntro/coords/openTimes/openNow/validStart/validEnd/status/checkpoints/faceDevices/checkinMachine/faceRecognize/sensorlessRecognize/cheatLevel/checkpointCount/campusId`
- 打包：`repository/CampusFenceBundle.java:15-22`（area/checkpointRequirement/checkpointUnordered/checkpoints/configurationWarning/faceDevices/openStatus/openTimes）
- 打卡点：`repository/CampusCheckpoint.java:20-28`（checkpointId/type/fenceId/lat/lng/order/name/triggerRadiusMeters/cameraId）
- 只保留"当前有效"围栏：`offline/CampusOfflineConfigDownloaderKt.java:277-289`（`isActiveFence` + `toActiveFenceBundle`，无效则 `ConfigFailure("围栏编号、边界、开放时段或打卡点数据无效")`）

**(c) 跑步计划 `CampusRunPlanDto` → `CampusRunPlan` + `OfflineOpeningRule`**

- 计划字段：`repository/CampusRunPlan.java:15-47`（planId/displayName/planType/runScene/semester/startDate/endDate/minDistance/maxDistance/minPace/maxPace/dailyMaxTimes/faceCheckCount/faceCheckDistancesByGender/checkMode/faceEnabled/fenceIds/timeSlots/pauseMinutes/targetValue/virtualCheckinRequireCount/cameraCheckinRequireCount/checkpointUnordered/allowWifi/adaptModel…）
- 有性别规则但学生性别缺失 → 整包失败：`offline/CampusOfflineConfigDownloaderKt.java:296-298`
- 时段规则 `OfflineOpeningRule`：`offline/OfflineOpeningRule.java:24-30`
```java
private final OfflineDailyAccounting dailyAccounting;
private final Long firstAtMillis; private final String firstDay;
private final List<OfflineTimeWindow> forbiddenWindows;
private final Long lastAtMillis;  private final String lastDay;
private final List<OfflineTimeWindow> windows;
```
- 时段解析（`dayType 0/1/2` = 每天/工作日/周末，`isForbid` 决定禁跑窗）：`offline/CampusOfflineConfigDownloaderKt.java:420-520`（`opening()`）
- 每日次数上限 + 基线：`offline/OfflineDailyAccounting.java:16-20`（limit/countCompleted/countsByDay/baselineServerRecordIds/baselineClientRunIds）

**(d) 结算配置 `CampusSettleConfigDto`**

- `model/CampusSettleConfigDto.java:16-19`：仅 `schoolId` + `settleMode`
- 只认 `settleMode == "1"`（自动结算），否则 `ConfigFailure("校园跑结算方式无法识别")`：`offline/CampusOfflineConfigDownloaderKt.java:230-330` 区段（switch 后 `throw new ConfigFailure(null, "校园跑结算方式无法识别")`）

**(e) 组装结果 `CampusRunConfiguration`（本地缓存 + 一致性校验）**

- `cache/CampusRunConfiguration.java:37-47`：scope/revision/origin/semesters/plans/fences/antiCheat/fenceOpenings/stepAntiCheatExempt/storageVersion/unmappedRequirements
- 学校一致性校验：`offline/CampusOfflineConfigDownloaderKt.java:236-243`（cheat.schoolId / settle.schoolId 必须等于 scope.schoolId，否则"校园跑配置与当前学校不一致"）
- 校验失败即整包失败，不会半保存：`offline/CampusOfflineConfigDownloaderKt.java:325-330`（`storageErrors()` 第一条 → ConfigFailure）

**(f) 开跑前人脸基线**

`GET app/student/face`（`service/CampusStudentFaceService.java:18`），跑步页 `PreRunFaceGate` 构造仓库：`com/campus/run/SunshineRunFeatureKt.java:816`。

---

## 3. 跑步过程中的其它请求

### 3.1 没有心跳/围栏校验接口

- 围栏与打卡判定在本地完成（`com/example/xyp/fence/` 包 + `LocalRunFence`），服务端只有 `GET app/run/geofence/activeAreasList` 一个围栏接口（`service/CampusGeofenceService.java:15`），不存在 `checkLocation` 之类路径。
- 服务层没有 heartbeat / ping 接口（`service/CampusRunRecordService.java:23-44` 的 8 个方法与 `CampusRunUploadService.java:18,21` 之外无跑步期接口）。

### 3.2 有，但由定位/事件驱动：轨迹批次与事件

- 自动 flush 入口：`com/example/xyp/location/LocationForegroundService.java:4350`
```java
objFlushAutomatically = campusRunCoreManager.flushAutomatically(c07151);
```
（每次定位回调/事件后都会走到 `flushRunAutomatically()`，见同文件 `:3911, 4130, 4247, 4307, 6518, 8389, 8532` 等调用点）
- 真正的网络调用：`service/CampusRunUploadService.java:18,21`
```java
@POST("app/run/record/realtime/batch")   // 轨迹点批次
@POST("app/run/record/realtime/event")   // 事件（打卡/暂停/违规…）
```
- 节流/退避在 `run/CampusRunCoreManager.java:8079`（`flushAutomatically`）：失败时
```java
this.automaticFlushFailures++;
this.nextAutomaticFlushMs = SystemClock.elapsedRealtime() + (((long) this.automaticFlushFailures) * 5000);
... if (automaticFlushFailures >= 3) { ... "自动同步已暂停，记录已保留，结束时可重试" }
```
（`run/CampusRunCoreManager.java:8104-8130` 区段）
- 结束时 `flush` 再把剩余点/事件推完（`run/CampusRunCoreManager.java:8254`）。

### 3.3 只在"查询当前场次"时发一次：`app/run/record/current`

启动恢复、进入跑步页发现已有场次时调用（非周期）：

- `service/CampusRunRecordService.java:29` → `@GET("app/run/record/current")`
- 调用点：`run/CampusRunCoreManager.java:6480`（`discoverActiveRun`）、`:4905`、`:8770`

### 3.4 跑步期间"其它请求被硬拦截"

`runType != "1"` 且走本地开跑时会把全局闸门打开：

- `run/CampusRunCoreManager.java:1037`（`CampusRunNetworkGate.INSTANCE.setRunning(true)`，离线开跑）
- `offline/CampusRunNetworkGate.java:40-45`
```java
public final void setRunning(boolean value) {
    boolean z = value && !_running.getValue().booleanValue();
    _running.setValue(Boolean.valueOf(value));
    if (z) { CampusApiClient.INSTANCE.cancelPendingBusinessRequests$app_release(); }
```
- `offline/CampusRunNetworkGateInterceptor.java:17-20`
```java
if (CampusRunNetworkGate.INSTANCE.getRunning().getValue().booleanValue()) {
    throw new CampusRunRequestDeferred();
}
```
- 拦截器挂在唯一 OkHttp 客户端上：`network/campus/CampusClientFactory.java:85`

### 3.5 结论：跑步期请求频率

| 请求 | 周期/触发 |
|---|---|
| `POST app/run/record/realtime/batch` | 无固定周期；按轨迹点积压 + 每次定位回调尝试，失败后 5s/10s/15s 递增，3 次后停 |
| `POST app/run/record/realtime/event` | 事件产生时（打卡、暂停/恢复、违规等）随 flush 一起 |
| `POST app/files` / `app/run/record/evidence` | 违规需要照片证据时（非周期），`service/CampusRunEvidenceService.java:31` |
| `GET app/run/record/current` | 恢复/进入跑步页时一次 |
| 心跳/围栏校验 | **不存在**（本地判定） |

补充：`POST app/run/record/paceAnomaly`（`service/CampusRunPaceAnomalyService.java:16`）在 1.7.11 里**没有任何调用方**（`CampusRunPaceAnomalyRepository` 仅被自身/结果类引用），属死代码。

---

## 4. 离线模式：启用条件、SQLite 表、恢复网络后的补传

### 4.1 何时启用"离线（本地）跑"

`run/CampusRunCoreManager.java:1029-1051`（`prepare`）：

```java
CampusRunConfiguration campusRunConfiguration2 = campusRunConfigurationInvoke;
if (Intrinsics.areEqual(command.getRunType(), "1")) {     // 阳光跑不走本地
    campusRunConfigurationInvoke = null;
}
if (campusRunConfiguration != null) {
    if (/* 无已存在场次 */) {
        ... = OfflineRunLifecycleKt.buildOfflineRunState(config, command, studentSex, offlineHistory(day));
        store.save(...);
        CampusRunNetworkGate.INSTANCE.setRunning(true);
        new CampusRunPrepareResult.Success(antiCheat, OfflineRunLifecycleKt.asOfflineSession(...));
```
判定依据是"本地是否有可用 v1.7 配置"：

- `offline/CampusOfflineRuntime.java:609-614`（`launchConfiguration`）
```java
if (config != null && this.uploader.getAvailable() && config.getOrigin() == CampusConfigOrigin.MODULES_V17) return config;
return null;
```
- 本地跑本身不建服务端会话，`CampusRunSession` 由本地状态伪造：`offline/OfflineRunLifecycleKt.java:178`（`asOfflineSession`）

### 4.2 轨迹/结算数据落哪个 SQLite 表

建表语句：`offline/OfflineRunSchema.java:20-24`（整段 `statements`）

```sql
CREATE TABLE IF NOT EXISTS offline_run (
  id TEXT PRIMARY KEY, scope TEXT NOT NULL,
  phase TEXT NOT NULL CHECK(phase IN ('ACTIVE','COMPLETED')),
  started_at INTEGER NOT NULL, ended_at INTEGER,
  snapshot TEXT NOT NULL, revision INTEGER NOT NULL DEFAULT 0,
  frozen_result TEXT, upload_task TEXT)
CREATE UNIQUE INDEX ... offline_run_one_active ON offline_run(scope) WHERE phase='ACTIVE'
CREATE TABLE IF NOT EXISTS offline_run_item (
  run_id TEXT NOT NULL, kind TEXT NOT NULL, item_key TEXT NOT NULL,
  position INTEGER NOT NULL, payload TEXT NOT NULL,
  PRIMARY KEY(run_id,kind,item_key))
CREATE INDEX ... offline_run_scope ON offline_run(scope,started_at)
```

写入路径：

- 场次快照（每步更新 `snapshot` + `revision`）：`offline/CampusSqliteRunStore.java:218,220`
- 轨迹点：`offline/CampusSqliteRunStore.java:243`（`appendItems(id, "point", ...)`）
- 事件：`:257`（`"event"`）
- 指标：`:281`（`"metric"`，`immutable=false` 可覆盖）
- 明细写入：`:300`（`INSERT INTO offline_run_item(run_id,kind,item_key,position,payload)`）
- 结束时冻结：`:469`
```java
sql.execute("UPDATE offline_run SET phase='COMPLETED',ended_at=?,frozen_result=?,upload_task=? WHERE id=? AND scope=?",
   endedAtMillis, gson.toJson(frozenResult), gson.toJson(new OfflineUploadTask(...)), clientSessionId, scopeFingerprint);
```
- 冻结结果字段（结算快照）：`offline/OfflineFrozenResult.java:23-35`（clientRunId/planId/fenceId/startedAtMillis/endedAtMillis/configDigest/scopeFingerprint/metrics/resultMode/locallyValid/violations/violationDetails/diagnosticNotes）
- 上传任务字段：`offline/OfflineUploadTask.java:18-34`（status/leaseToken/leaseUntil/confirmedUnits/automaticRetryCount/automaticRetryTimes/manualAttemptTimes/serverWaitUntil/lastFailureCode/lastMessage/confirmedAppSerialNo/serverRecordId/validityStatus…）

数据库文件：`RunDatabaseHelper`（`offline/CampusOfflineRuntime.java:236-241` 构造 `CampusSqliteRunStore(new AndroidOfflineSql(...))`）。

### 4.3 恢复网络后按什么顺序补传

**只有一个接口**：`POST app/run/record/submit`。

- 服务定义：`service/CampusRunSubmitService.java:19`
- 提交实现：`offline/CampusOfflineSubmitUploader.java:153`
```java
Object objSubmit = campusRunSubmitServiceInvoke.submit(campusBoundAuth, jsonObjectSubmitPayload, diagnosticRunReferenceFromLocalId, c07651);
```

补传触发与顺序：

1. 本地场次结束 → `finishOfflineRun` 落库 → 关闸 → 入队：
   - `location/LocationForegroundService.java:7183-7186`
   ```java
   CampusRunNetworkGate.INSTANCE.setRunning(false);
   if (str != null) { campusOfflineRuntime.queueFirstUpload(str); ... }
   ```
2. 首传（FINISH 触发）：`offline/OfflineUploadCoordinator.java:275-277`（`submitFirst` → `submit(..., UploadTrigger.FINISH, ...)`）
3. 之后由前台队列观察「网络变化 × 是否在跑」自动补：`offline/CampusOfflineRuntime.java:1243`
```java
FlowKt.collectLatest(FlowKt.distinctUntilChanged(FlowKt.combine(networkChanges(), CampusRunNetworkGate.INSTANCE.getRunning(), ...)), ...)
```
4. 排队顺序 = **按 `ended_at` 升序（先结束先传）**：`offline/CampusSqliteRunStore.java:603`
```java
sql.query("SELECT id,ended_at,upload_task FROM offline_run WHERE scope=? AND phase='COMPLETED' ORDER BY ended_at", ...)
```
5. 账号级串行：`offline/OfflineUploadCoordinator.java:206-246`（`nextAutomaticUpload` 取最早 `at`；若任一任务 `LOGIN_REQUIRED` 则返回 `Long.MAX_VALUE` 暂停全账号，见 `OfflineUploadCoordinatorKt.java:91`）
6. 前置条件（在线 & 不在跑 & 前台 & uploader 可用）：
   - `offline/CampusOfflineRuntime.java:1538-1546`
   ```java
   return campusOfflineRuntime.session.isLoggedIn() && campusOfflineRuntime.isOnline();
   ...
   return CampusRunNetworkGate.INSTANCE.getRunning().getValue().booleanValue() ? true
        : (state != null && OfflineRunModelsKt.isOfflineRun(state));
   ```
   （第二个 lambda 是 `running` 谓词：离线跑期间禁止上传）
7. 登录后恢复：`offline/OfflineUploadCoordinator.java:249-273` 把 `LOGIN_REQUIRED` 重新置 `PENDING`。

**结论：不存在"先传轨迹批次再传结算"的多接口顺序**；轨迹/事件/打卡/暂停/违规全部塞进 `submit` 的一个 JSON（见 §5.2）。

---

## 5. 跑步结束的结算流程

### 5.1 在线（有服务端场次）跑

1. `POST app/run/record/finish/{recordId}`：`service/CampusRunRecordService.java:35`
2. 请求体 `CampusRunSettlementRequest` 组装：`repository/CampusRunSettlementRepositoryKt.java:101-118`
```java
return new CampusRunSettlementRequest(string /*clientSubmissionId*/, string2 /*sessionId*/, recordId, lastSequence,
   distance, durationSeconds, avgPace(分), avgSpeed(km/h), maxSpeed, calories, stepCount, avgCadence, avgStride,
   checkpointPassCount, cheatFlag, riskScore);
```
```java
String strDecimal2 = decimal(cmd.getAveragePaceSecondsPerKm() / 60.0d);
String strDecimal3 = decimal(cmd.getAverageSpeedMetersPerSecond() * 3.6d);
```
3. 字段全集：`model/CampusRunSettlementRequest.java:16-61`：`clientSubmissionId/sessionId/recordId/lastSequence/distance/duration/avgPace/avgSpeed/maxSpeed/calories/stepCount/avgCadence/avgStride/checkpointPassCount/cheatFlag/riskScore`（除 `recordId/lastSequence/duration/stepCount/checkpointPassCount` 外都是字符串，服务端按字符串数值解析）
4. 调用点：`repository/CampusRunSettlementRepository.java:540`（`finishRecord(recordId, request, ...)`）
5. 失败重试：`location/LocationForegroundService.java:7215`（`scheduleSettlementRetry`）
6. 违规照片证据另走 `POST app/run/record/evidence` + `POST app/files`（`service/CampusRunEvidenceService.java:28,31`），由证据队列触发，不是结算必经步骤。

### 5.2 离线跑（本地冻结 → 单接口补传）

本地阶段：

- `location/LocationForegroundService.java:7106-7116`：`queueSettlement(metrics)` + `retryPendingSettlement()`（把结算指标写入本地 state）
- 关闭场次并写 `frozen_result`：`offline/CampusSqliteRunStore.java:469`
- 返回结果里带 `localUploadPending = upload.status != SUCCEEDED`：`location/LocationForegroundService.java:7158-7164`

网络阶段：`POST app/run/record/submit`，body 由 `OfflineSubmitPayloadKt.submitPayload` 生成。字段清单（`offline/OfflineSubmitPayloadKt.java`）：

| 分组 | 字段（行号） |
|---|---|
| 标识 | `appSerialNo`=clientRunId(:231)、`planId`(:232)、`fenceId`(:233)、`phoneId`(:238)、`appVersion`(:239) |
| 时间 | `startTime`/`endTime` 格式 `yyyy-MM-dd HH:mm:ss`，`Asia/Shanghai`(:71-72) |
| 里程/时长 | `distance`(米)、`duration`(秒)、`pauseSeconds`、`avgPace`(分钟/km)、`avgSpeed`/`maxSpeed`(km/h)、`calories`(:240-248 区段) |
| 步数 | `stepCount`、`avgCadence`、`avgStride` |
| 人脸次数 | `checkTimes`（=`planSnapshot.faceCheckCount`，:258） |
| 打卡汇总 | `checkpointPassCount`/`checkpointRequireCount`/`virtualCheckinPassCount`/`cameraCheckinPassCount`/`virtualCheckinRequireCount`/`cameraCheckinRequireCount`/`checkinMatchMode`/`checkinOrder` |
| 计划阈值 | `planMinDistance`/`planMaxDistance`（km）、`planPaceMin`/`planPaceMax`（分钟） |
| 步频防作弊 | `segmentCadence`/`segmentCadenceAbnormalTimes`/`totalCadence`/`segmentStride`/`segmentStrideAbnormalTimes`/`totalStride`（仅 cadencePolicy 启用且非步数白名单） |
| 结论 | `isWhitelist`(:283)、`hasViolation`(:284)、`remark`（诊断说明，≤500 字，:289） |
| 数组 | `trackPoints[]`（sequence/eventType/lat/lng/speedMps/accuracyMeters/cadenceSpm/timestamp，:311）、`checkpoints[]`（fenceCheckpointId/checkpointName/checkpointType/orderNum/passNum/passTime/lat/lng/dataSource，:418）、`pauses[]`（pauseSeq/pauseType/pauseStatus/pauseTime/resumeTime/pauseSeconds/经纬度）、`violations[]`（violationType/violationTime/detectResult/captureUrl/fileId/经纬度/clientEvidenceId/remark） |

回执校验与落库：

- 必须回 `appSerialNo == clientRunId`，否则 `receipt_mismatch` 保留重试：`offline/CampusOfflineSubmitUploader.java:183-190`
- 成功 → `OfflineUploadStatus.SUCCEEDED` + `confirmedUnits={RESULT}` + `serverRecordId`/`validityStatus`：`offline/OfflineUploadCoordinator.java:1088-1100`
- `401` → `LOGIN_REQUIRED`（`offline/CampusOfflineSubmitUploader.java:146`；`OfflineUploadCoordinator.java:1160-1162`）
- 永久错误（HTTP/业务码 400/403/422）→ `REJECTED`，停止自动重试：`offline/CampusOfflineSubmitUploaderKt.java:17-19`；`offline/OfflineUploadCoordinator.java:1163`

---

## 6. 重试 / 退避策略汇总

| 场景 | 策略 | 证据 |
|---|---|---|
| 配置下载整体 | 25s 超时，失败 → `CampusConfigDownload.Failed`，不自动重试 | `offline/CampusOfflineConfigDownloader.java:518`；`:530-552`（ConfigFailure/HttpException/其它异常统一转 Failed） |
| 手动刷新配置 | 冷却 5000ms，返回 `COOLDOWN` + `retryAfterMillis` | `cache/CampusConfigSyncCoordinator.java:119`（默认 5000L）、`:240`、`:259-262` |
| 同步串行化 | 同账号 `CompletableDeferred` 合并并发调用；401 后 `authenticationRequired` 直到重新登录 | `cache/CampusConfigSyncCoordinator.java:167` 起 `sync` 逻辑 |
| OkHttp 层 | `retryOnConnectionFailure(false)`，无自动重试；单次 45s callTimeout | `network/campus/CampusClientFactory.java:79-101` |
| 跑步中轨迹/事件 flush | 失败 n 次 → 延后 `n×5000ms`；≥3 次停自动同步（UI 提示"自动同步已暂停"） | `run/CampusRunCoreManager.java:8104-8130` |
| 离线上传自动重试 | 延迟序列 `60s / 5min / 15min`，10 分钟窗口内最多 3 次；命中上限后要求手动 | `offline/OfflineUploadCoordinatorKt.java:18-22,68`；`offline/OfflineUploadCoordinator.java:1166` |
| 抖动 | 每次自动重试额外 `0..15000ms` 随机抖动 | `offline/OfflineUploadCoordinator.java:1166`（`RangesKt.coerceIn(jitter, 0, 15000)`） |
| 手动重试冷却 | 距上次尝试 ≥60s，且不得早于第三次自动重试窗口(10min)与服务端 wait | `offline/OfflineUploadCoordinatorKt.java:60-70` |
| 429 | 用 `Retry-After`（秒，夹到 0..86400），缺失则默认 60s | `offline/CampusOfflineSubmitUploader.java:196-212`（`:208-209`）；`offline/OfflineUploadCoordinator.java:1147-1152` |
| 连续 404 | 第二次 404 → 等 15 分钟（`REPEATED_NOT_FOUND_WAIT=900000`） | `offline/OfflineUploadCoordinator.java:1153-1158`；`OfflineUploadCoordinatorKt.java:19` |
| 401 | 置 `LOGIN_REQUIRED`，全账号自动上传暂停；登录后 `resumeAfterLogin` 重置 PENDING | `offline/OfflineUploadCoordinator.java:1160-1162`；`OfflineUploadCoordinatorKt.java:84-92`；`OfflineUploadCoordinator.java:249-273` |
| 并发保护 | 上传租约 `LEASE_MILLIS=120000`；租约内重复提交返回 `in_progress` | `offline/OfflineUploadCoordinator.java:48`；`offline/OfflineUploadTask.java:272`（`hasActiveLease`）；`offline/OfflineUploadCoordinator.java:1018` |
| 在线结算 | 失败后 `scheduleSettlementRetry` 定时重试；自动收尾另有限次（`reserveAutomaticClosureRetry`） | `location/LocationForegroundService.java:7215`；`run/CampusRunCoreManager.java:8079` 元数据（`reserveAutomaticClosureRetry`） |

---

## 附录 A · 本模块涉及的全部 URL

```
# 配置（离线包）
GET  app/runCheatConfig/all
GET  app/run/geofence/activeAreasList
GET  app/run/plans/availableList
GET  app/run/plans/option/{planId}          // 服务已定义，1.7.11 未调用
GET  app/run/settleConfig/current
GET  app/run/record/list
# 跑步期
POST app/run/record                        // 在线开跑（非离线分支）
GET  app/run/record/current
POST app/run/record/pause/{recordId}
POST app/run/record/resume/{recordId}
POST app/run/record/cancel/{recordId}
POST app/run/record/finish/{recordId}
POST app/run/record/realtime/batch
POST app/run/record/realtime/event
POST app/run/record/evidence
POST app/run/record/paceAnomaly            // 定义存在，无调用方
POST app/run/record/submit                 // 离线补传唯一入口
POST app/files
# 启动期其它
GET  app/auth/getInfo
GET  app/announcements
GET  app/announcements/unread-count
GET  app/announcements/{announceId}
GET  app/school
GET  app/appRelease/current
GET  app/student/face
```

## 附录 B · 关键文件

- `com/example/xyp/network/campus/offline/`：`CampusOfflineRuntime` `CampusOfflineConfigDownloader(+Kt)` `OfflineUploadCoordinator(+Kt)` `CampusOfflineSubmitUploader` `OfflineSubmitPayloadKt` `CampusSqliteRunStore` `OfflineRunSchema` `OfflineUploadTask` `OfflineRunLifecycleKt` `OfflineOpeningRule(+Kt)` `CampusRunNetworkGate(+Interceptor)`
- `com/example/xyp/network/campus/cache/`：`CampusConfigSyncCoordinator` `CampusRunConfigCache` `CampusRunConfiguration` `CampusRunConfigurationCodec`
- `com/example/xyp/network/campus/service/CampusOfflineConfigService.java`
- `com/example/xyp/network/campus/repository/`：`CampusAntiCheatRepository` `CampusGeofenceRepository` `CampusRunPlanRepository` `CampusRunSettlementRepository(+Kt)`
- `com/example/xyp/XypApplication.java`、`com/campus/run/MainActivity.java`、`com/campus/run/MainActivityKt.java`
- `com/example/xyp/fence/`（本地围栏/打卡判定，无网络）
