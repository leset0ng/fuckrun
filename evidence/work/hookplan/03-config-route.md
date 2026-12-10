# 03 · 离线跑「自动生成轨迹」配置来源与数据通路（燃动青春 v1.7.11）

> 源码根：`work/jadx/sources`（下文路径均相对该根；`LocationForegroundService` 的未反编译方法用 `work/jadx_fallback/sources` 兜底）
> 目标：给 LSPosed 模块确定 **假轨迹必须满足的数据格式与数值约束**，并核验 `findings/04-config-offline.md`。
> 结论先行：**模块不需要自己组装 `submit` 请求体，也不需要在网络层做任何事**。只要把伪造的 `AppLocation` 喂给采集链路（或等价地伪造 `TrackRecorder` 的输出），应用会自己算指标、自己冻结、自己在合适的时机 `POST app/run/record/submit`。真正卡人的是**六道本地闸门**（围栏内、开放时段内、配速区间、200 米防作弊、步频/步幅、步数来源），其中最容易被忽略的是**步数完全来自硬件计步传感器，与轨迹无关**。

---

## 0. 三个与任务假设不符、必须先纠正的事实

| # | 任务里的假设 | 代码实际 | 证据 |
|---|---|---|---|
| 0.1 | 轨迹点数由模块写入 SQLite `offline_run_item` | 应用自己写。`state.points` 每次 `store.update` 增量落盘为 `kind='point'`；`hydrate` 时再从 SQLite 读回 | `offline/CampusSqliteRunStore.java:243`（`appendItems(id,"point",...)`）、`:289`（`appendItems` 实现）、`:325-372`（hydrate 读回 point/event/metric）、建表 `offline/OfflineRunSchema.java:13` |
| 0.2 | 假轨迹可以自造 `stepCount` | **不行**。`stepCount` 只来自 `StepSensorManager.getSessionStepCount()`（硬件 STEP_COUNTER），且只在 `distanceCountingEnabledForCurrentRun==true` 时才累加 | `location/LocationForegroundService.java:6041`（`getSessionStepCount`）、`:6042-6051`（credit 条件）、`:6845-6853`（结束时的步数合成）、`:5990-6029`（`setDistanceCountingEnabled`） |
| 0.3 | 打卡点由核心层在定位回调里判定 | 判定链在 **Compose UI 层**：`FenceManager.onLocationReceived` 由 `RunScreen` 的定位 Flow 驱动，`updateCheckpointProgress` / `reportCheckpointPass` 也由 `RunScreen` 的副作用触发。**一旦 `RunScreen` 组合被销毁（退出界面、被系统回收、或用悬浮窗替代）→ 打卡判定与事件都不会进 state**（推断，需真机验证熄屏时组合是否存活） | `ui/screen/RunScreenKt$RunScreen$35$1.java:215-223`（`fenceManager.onLocationReceived$app_release`）、`ui/screen/RunScreenKt$RunScreen$30$1.java:62-85`（`updateCheckpointProgress` / `reportCheckpointPass`）、`location/LocationForegroundService.java:4320`、`:8328` |

> 0.3 是本次最关键的实施风险：`reportCheckpointPass` 只在 `RunScreen` 的 `CheckpointProgress` 副作用里被调用；如果模块只是"伪造定位 + 后台运行"，`checkpointPassCount` 会停在 0。

---

## A. 配置来源（模块进程内读取）

### A.1 缓存文件路径

- 目录：`context.getApplicationContext().getNoBackupFilesDir()` + `"campus-run-config"`
  `com/example/xyp/network/campus/cache/CampusRunConfigCache.java:108-110`
- 文件名：`<scopeFingerprint>.json`（同目录还有 `.bak` / `.tmp`）
  `cache/CampusRunConfigCache.java:233-234`、`:188-190`
- `scopeFingerprint` = `sha256( new JsonArray().add(backend).add(schoolId).add(studentId).toString() )` 的小写 hex，即 `sha256("[\"<backend>\",<schoolId>,<studentId>]")`
  `cache/CampusRunConfigScope.java:102-116`
- 完整路径示例：`/data/user/0/<pkg>/no_backup/campus-run-config/<64hex>.json`

写入链路（说明文件内容是"编码后的配置"而不是裸 `CampusRunConfiguration`）：

- `cache/CampusTypedRunConfigStore.java:30` → `cache.saveValidated(scope, CampusRunConfigurationCodec.encode(config))`
- `cache/CampusRunConfigurationCodec.java:28-40`：`{"payload": <gson(config)>, "digest": "<payload JSON 的 sha256 hex>"}`
- `cache/CampusRunConfigCache.java:160-176`：外层再包一层 `{"formatVersion":1,"scope":"<fingerprint>","savedAtMillis":<ms>,"configuration":<上面的 payload/digest 对象>}`

### A.2 JSON 顶层结构

```
{
  "formatVersion": 1,                       // 必须等于字符串 "1"
  "scope": "<sha256(backend,schoolId,studentId)>",
  "savedAtMillis": 1700000000000,
  "configuration": {                        // ← Codec.encode 的结果
     "payload": { ...CampusRunConfiguration... },
     "digest": "<sha256(payload.toString())>"
  }
}
```

校验规则（写/读都会检查，改文件必须同步改 digest）：

- `read()`：`formatVersion=="1"`、`scope==fingerprint`、`savedAtMillis>0`、`configuration` 顶层对象非空，否则返回 `null`
  `cache/CampusRunConfigCache.java:114-146`（解析在 `:127-135`）
- `decode()`：键集合必须**恰好**是 `{payload, digest}`；`digest` 必须等于 `sha256(payload.toString())`；反序列化后 `scope` 相等、`origin!=null`、`unmappedRequirements!=null`、`storageErrors()` 为空、且**重新序列化后与 payload 逐字节相等**，否则返回 `null`
  `cache/CampusRunConfigurationCodec.java:43-63`

### A.3 `payload` 顶层键（= `CampusRunConfiguration` 的 Gson 字段名）

`cache/CampusRunConfiguration.java:37-47`：

| 键 | 类型 | 说明 |
|---|---|---|
| `scope` | `{backend:String, schoolId:long, studentId:long}` | 账号范围 |
| `revision` | `String?` | 服务端规则版本（不可为空才允许离线开跑） |
| `origin` | `CampusConfigOrigin` | 必须 `MODULES_V17`（`offline/CampusOfflineRuntime.java:609-615`） |
| `semesters` | `CampusRunSemester[]` | |
| `plans` | `CampusConfigurationPlan[]` | 见 A.5 |
| `fences` | `CampusFenceBundle[]` | 见 A.4 |
| `antiCheat` | `CampusAntiCheatPolicy?` | 必须非空 |
| `unmappedRequirements` | `String[]` | 必须为空才允许开跑（`offlinePreparationGaps` 会拼进错误信息） |
| `storageVersion` | `int` | 必须 `1` |
| `fenceOpenings` | `Map<String(fenceId), OfflineOpeningRule>` | 围栏开放时段，`installLocalCreditFence` 强依赖 |
| `stepAntiCheatExempt` | `Boolean?` | 步数防作弊白名单；为 null 时 `buildOfflineRunState` 直接抛异常（`offline/OfflineRunLifecycleKt.java:83-86`） |

### A.4 `fences[]`：`CampusFenceBundle` 与 `coords`

`CampusFenceBundle`（`repository/CampusFenceBundle.java:15-22`）：

```
{ area: CampusFenceArea, checkpoints: CampusCheckpoint[], faceDevices: CampusFaceDevice[],
  checkpointUnordered: Boolean?, openTimes: CampusFenceOpenTime[], openStatus: CampusFenceOpenStatus?,
  configurationWarning: String?, checkpointRequirement: CampusCheckpointRequirement? }
```

`CampusFenceArea`（`repository/CampusFenceArea.java:14-24`）：

```
{ campusId: Long?, checkinRequireCount: int, checkpointCount: int,
  coordinates: [{latitude:Number, longitude:Number}, ...],   // ← 已归一化的对象数组
  faceRecognize: Boolean?, fenceId: String, fenceName: String, intro: String,
  openNow: Boolean?, validEnd: String, validStart: String }
```

**`coords` 原始 JSON 格式（服务端 → 解析）**

`model/CampusGeofenceAreaDto.java:33-34` 里 `coords` 是裸 `JsonElement`。解析在
`repository/CampusGeofenceRepositoryKt.java:323-398`：

- 允许两种形态：① 直接是 JSON 数组；② 是一个"内容为 JSON 数组的字符串"（`:325-343`）。
- 数组每项必须是长度 ≥2 的数组：`element[0]` 当成**经度**（校验 `-180..180`），`element[1]` 当成**纬度**（校验 `-90..90`），随后构造 `CampusGeoPoint(lat=element[1], lng=element[0])`（`:360`、`:371`、`:383`）。
  ⇒ **`coords` 是 `[[lng,lat], ...]`（GeoJSON 顺序），不是 `[lat,lng]`**。
- 至少 3 个有效点，否则 `toPolygonOrNull` 返回 `null` → `toDomain` 返回 `null` → 该围栏整包被丢掉（`:396-398`、`:130-132`）。
- 无效点会被**静默丢弃**（不是整体失败），但只要剩 ≥3 点仍然可用（`:386-393`）。
- 写入缓存后，`coordinates` 变成 `CampusGeoPoint{latitude, longitude}` 对象数组（`repository/CampusGeoPoint.java:11-12,57`）。

**坐标系**

- 应用所有定位都是 **GCJ-02**：系统 GPS 的 WGS-84 坐标在 `location/LocationManager.java:281-283` 经高德 `CoordinateConverter.from(CoordType.GPS).convert()` 转换后才进入 `AppLocation`。
- 围栏/打卡点坐标与 `AppLocation` **直接比较**、中间无任何转换：`location/LocalRunFence.java:33-38`（boundary 直接取 `coordinates`）、`fence/FenceGeometry.java:66-87`（经纬度平面射线法）。
  ⇒ 缓存里的 `coordinates` / `checkpoints[].latitude/longitude` 与模块伪造的轨迹点都必须是 **同一套 GCJ-02**。若模块从 WGS-84 数据源生成轨迹，必须自行做 WGS-84→GCJ-02。

**围栏有效性过滤**（抓包/落盘时常见"围栏列表比接口少"）

- `status == null` 或 `status == "0"` 才是有效围栏（`CampusGeofenceRepositoryKt.java:31-33`）；
- `fenceId` 必须能 `toLongOrNull` 且 `>0`（`:36-44`）；
- 打卡点 `status == null || "0"` 才保留（`:50-60`），`triggerRadius` 必须 `>0` 且有限（`:203-207`）。

### A.5 `checkpoints[]`：字段与坐标系

`repository/CampusCheckpoint.java:20-28`（缓存里的 JSON 就是这些字段名）：

| 字段 | 类型 | 备注 |
|---|---|---|
| `checkpointId` | `String` | **必须是数字字符串**（`submitPayload` 用 `toLongOrNull` 过滤，见 C.2） |
| `fenceId` | `String` | 与所属围栏一致 |
| `name` | `String` | DTO 侧优先取 `checkpointNick`，空则取 `checkpointName`，都空则 `"未命名打卡点"`（`CampusGeofenceRepositoryKt.java:186-193`） |
| `longitude` / `latitude` | `double` | GCJ-02（DTO 里是**字符串**，解析后才是 double：`model/CampusCheckpointDto.java:34-38`） |
| `triggerRadiusMeters` | `double` | DTO 字段名 `triggerRadius`（`CampusCheckpointDto.java:46-47`） |
| `order` | `int` | DTO 字段名 `orderNum`（`:40-41`），缺省 0 |
| `checkpointType` | `String?` | DTO `@SerializedName(value="checkpointType", alternate={"pointType","type"})`（`:28-29`）；判定语义见 B.1 |
| `cameraId` | `String?` | 非空 → `isCamera()` 为真 |

- 缓存内 `fences[].checkpoints` **已按 `order` 升序**排好（`CampusGeofenceRepositoryKt.java:65-71`）。
- `isVirtual()`：`checkpointType.trim().uppercase() ∈ {"1","VIRTUAL","VIRTUAL_CHECKPOINT","虚拟打卡点"}`（`CampusCheckpoint.java:160-172`）
- `isCamera()`：`checkpointType` 命中摄像头/`cameraId` 非空（`CampusCheckpoint.java:178-215`）
- `CampusFenceBundle.checkpointUnordered`：`null` 或 `true` → `CheckpointMode.FREE`；**`false` → `CheckpointMode.ORDERED`**；`checkpoints` 为空 → `NONE`（`fence/CampusFenceMappingKt.java:56-61`）

### A.6 `plans[]`：`CampusRunPlan` 的字段与单位

外层 `cache/CampusConfigurationPlan.java:15-17`：`{ rules: CampusRunPlan, resultMode: CampusResultMode, opening: OfflineOpeningRule }`（`resultMode` 非空，否则不允许开跑）。

| 字段 | 类型 | 单位/含义 | 证据 |
|---|---|---|---|
| `minDistance` | **String** | ≤50 视为 **km**（×1000 变米）；>50 视为米 | `CampusRunValidityKt.java:138-158`（`:151-155` 就是 `<=50 ? *1000`） |
| `maxDistance` | **String** | 同上；用于结算封顶 | `run/CampusRunMaximumDistanceKt.java:17-36` |
| `minPace` | **String** | `"mm:ss"` 或十进制分钟；`paceValuesInMinutes` 或值 ≤30 时 ×60 → **秒/km** | `CampusRunValidityKt.java:164-207` |
| `maxPace` | **String** | 同上 | 同上 |
| `paceValuesInMinutes` | `boolean` | true = 两字段就是分钟；false 时 `toValidityRule` 会**重排**取 min/max | `CampusRunValidityKt.java:76-93` |
| `minDistance/maxDistance/minPace/maxPace` 单位结论 | — | distance = **km（≤50 时）**；pace = **分钟/km** | 由 `parsePlanDistanceMeters` / `parsePlanPaceSeconds` 反推 |
| `faceCheckDistancesByGender` | `CampusPlanFaceCheckDistanceByGender[]` | 必须 `size == faceCheckCount*2`，否则开跑失败 | `offline/OfflineRunLifecycleKt.java:110-118` |
| `faceCheckCount` | `int` | 也用于 payload `checkTimes` | `OfflineSubmitPayloadKt.java:258` |
| `checkinRequireCount` | `Integer?` | 打卡点总数要求（`getCheckpointRequirement.total`） | `CampusCheckpointRequirementKt.java:14` |
| `checkinMatchMode` | `String?` | `"1"` → 虚拟/摄像头分开计数（`separately`） | `CampusCheckpointRequirement.java:133-135` |
| `virtualCheckinRequireCount` | `Integer?` | 虚拟打卡要求数 | `CampusRunPlan.java:47` |
| `cameraCheckinRequireCount` | `Integer?` | 摄像头打卡要求数 | `CampusRunPlan.java:17` |
| `checkpointUnordered` | `Boolean?` | `false` = 顺序打卡；其它 = 无序 | `CampusFenceMappingKt.java:60` |
| `targetValue` | `String` | 目标跑量（展示用，离线判定**不参与**；全仓无业务引用） | `CampusRunPlan.java:44`，全仓 `getTargetValue` 无调用方 |
| `recordCheckpointMode` | `boolean` | 快照模式，透传给 `CampusCheckpointRequirement.recordSnapshotMode` | `CampusRunPlan.java:38`、`CampusCheckpointRequirementKt.java:14` |
| `pauseMinutes` | `Integer?` | 暂停预算（`CampusRunPauseBudget`） | `CampusRunPlan.java:35`、`run/CampusRunPauseBudget.java:14-15` |

`totalRequired` 计算（决定 payload `checkpointRequireCount`）：
`separately ? virtualRequired + cameraRequired : max(checkinRequireCount,0)`
— `repository/CampusCheckpointRequirement.java:133-151`

### A.7 应用内怎么拿到配置

**(1) `offlineConfigurationProvider` 完整签名**

```kotlin
// com/example/xyp/network/campus/run/CampusRunCoreManager.kt
val offlineConfigurationProvider: () -> CampusRunConfiguration?
val offlineHistoryProvider: (Long) -> List<OfflineRunHistoryItem>
```
- JVM 签名：`Function0<CampusRunConfiguration>` / `Function1<Long, List<OfflineRunHistoryItem>>`
  `run/CampusRunCoreManager.java:118-119`
- 构造器（14 参，全参版）`:659-687`；`(Context)` 便捷版 `:745-790` 内部接的是 `CampusOfflineRuntime.get(context)`
- `localRunsOnly` 默认值 = **true**（默认参数掩码 bit 8192，`:736` 行 `(i & 8192) != 0 ? true : z`）
- 供模块读取配置的现成入口（均可直接反射/调用）：
  - `CampusOfflineRuntime.INSTANCE.get(ctx).launchConfiguration()` → `CampusRunConfiguration?`
    （内部还要求 `uploader.available==true` 且 `origin==MODULES_V17`）`offline/CampusOfflineRuntime.java:609-615`
  - `CampusOfflineRuntime.get(ctx).getConfigs().read(scope)` → `CampusRunConfiguration?`（`cache/CampusTypedRunConfigStore.java:20-22`）
  - `LocationForegroundService.offlineRulesForCurrentRun`（字段，`location/LocationForegroundService.java:237`；赋值 `:1233`）
  - `OfflineRunLifecycleKt.offlineConfiguration(state)`（从已开跑 state 的 `offlineConfigPayload` 还原，`offline/OfflineRunLifecycleKt.java:158-176`）

**(2) `prepare` 里怎么用这份配置（决定了 hook 时机）**

```kotlin
// run/CampusRunCoreManager.java:1026-1051
configuration = provider.invoke()
if (command.runType == "1") configuration = null        // 阳光跑不走本地
if (configuration != null) {
   state = OfflineRunLifecycleKt.buildOfflineRunState(config, command, sex, history)
   store.save(state)
   CampusRunNetworkGate.setRunning(true)                 // 关闸
   return Success(config.antiCheat, asOfflineSession(state))
}
```
- `LocationForegroundService` 只在 `runType=="1"` 时才装载离线配置：`:1233-1234`
- 调用的重载是 `prepare$app_release(command, configuration)`：`run/CampusRunCoreManager.java:797`，实际执行体 `:921-1051`

**(3) `loadCreditFence` / `fenceSnapshot`**

- `loadCreditFence()`（离线分支纯本地，不联网）：
  `location/LocationForegroundService.java:6058`，离线分支 `:6076-6095`（`config.fences` 里按 `fenceId` 找出唯一项），在线分支才走 `geofenceRepository.loadRunFence()`（`:6078-6091`）
- `installLocalCreditFence(fence, planId)`：`:6117-6155`
  - 离线：取 `config.fenceOpenings[fenceId]`（缺失 → 返回 false → 记 `"缺少本场电子围栏或开放时段，暂不计程"`，`:6251`）
  - 用 `OfflineOpeningRule.isOpen(now)` 构造 `LocalRunFence`（`:6129-6144`）
- `creditFenceRequired` 判定：`:6219`（离线因 `runType=="1"` → 恒为 true）
- `fenceSnapshot`（= `CampusPersistedRunState.creditFenceSnapshot`）只给**在线跑**存快照：`:6252-6254`（`!isOfflineRun(state)` 才 `saveRecoveryCreditFence`）。离线跑的围栏快照由 `state.offlineConfigPayload` 承担。

---

## B. 打卡点通过判定（纯本地）

### B.1 判定类与方法签名

| 作用 | 类/方法 | 签名 | 证据 |
|---|---|---|---|
| 点是否在打卡半径内 | `com.example.xyp.fence.FenceGeometry.isCheckpointReached` | `boolean isCheckpointReached(CheckpointConfig, FenceCoordinate)` | `fence/FenceGeometry.java:89-92` |
| 球面距离 | `FenceGeometry.distanceMeters` | `double distanceMeters(FenceCoordinate a, FenceCoordinate b)` = haversine，`atan2(√a,√(1-a)) × 1.2742E7`（= 2×6371km） | `:40-45` |
| 多边形判定 | `FenceGeometry.isInsidePolygon` | `boolean isInsidePolygon(FenceCoordinate point, List<FenceCoordinate> polygon)`，`polygon.size()<3 → false`，射线法按 **longitude** 方向 | `:66-87` |
| 围栏 + 时段综合 | `com.example.xyp.location.LocalRunFence.check` | `CampusLocationResult check(double lat, double lng, long timeMillis)`；`contains && isOpen → Inside` 否则 `Outside` | `location/LocalRunFence.java:49-56` |
| 围栏判定 | `LocalRunFence.contains` | `contains(lat,lng) = FenceGeometry.isInsidePolygon(...)` | `:41-43` |
| 时段判定 | `LocalRunFence.isOpen` | `isOpen(long) = isOpenAt(timeMillis)` | `:45-47` |
| 候选打卡点 | `com.example.xyp.fence.CheckpointProgressKt.gpsCheckpointCandidate` | `CheckpointConfig? gpsCheckpointCandidate(StudentFenceConfig, Set<String> passedIds, FenceCoordinate, boolean checkpointTrackingEnabled)` | `fence/CheckpointProgressKt.java:63-78` |
| 候选集合 | `FenceManagerKt.checkpointCandidates` | `List<CheckpointConfig> checkpointCandidates(StudentFenceConfig, Set<String> passedIds)` | `fence/FenceManagerKt.java:224-270` |

**判定公式（精确）**

```
通过 = !checkpoint.isCamera()
      && checkpoint.gpsPassAllowed            // 映射时 = campusCheckpoint.isVirtual()
      && distanceMeters(checkpoint.coord, 当前点) <= checkpoint.triggerRadiusMeters
   （且 checkpointTrackingEnabled == true，且该 checkpointId 未被加入 passedIds）
```
`CheckpointProgressKt.java:70-77`；`gpsPassAllowed` 的赋值在 `fence/CampusFenceMappingKt.java:43`（第 8 个构造参数 = `campusCheckpoint.isVirtual()`）。
⇒ **只有 `isVirtual()==true` 的打卡点能靠 GPS 过；`checkpointType` 非 "1/VIRTUAL/虚拟打卡点" 的点只能靠摄像头/人脸**（这类围栏 `offlinePreparationGaps` 会直接判"所选围栏的虚拟打卡点不足，请选择其他围栏"，`cache/CampusRunConfiguration.java:545-558`）。

### B.2 `order` 语义与 `checkpointUnordered`

- `checkpointUnordered != false`（`true` 或 `null`）→ `CheckpointMode.FREE`：候选 = 所有未通过的打卡点（`FenceManagerKt.java:236-244`）
- `checkpointUnordered == false` → `CheckpointMode.ORDERED`：候选**只含 order 最小的未通过点**（`FenceManagerKt.java:245-268`）
  ⇒ 顺序模式下，模块必须按 `order` 升序依次经过；跳过一个点后，后续点永远不是候选。
- `checkpoints` 为空 → `NONE` → 候选恒空（`:231-234`）

### B.3 通过事件怎么进 `state`（两段）

1. **FenceManager 内部**：`onLocationReceived$app_release` 命中候选 → `passedCheckpointIds.add(id)` + 更新 `FenceState.lastCheckpoint/lastCheckpointId/lastCheckpointOrder/checkpointProgress`
   `fence/FenceManager.java:309`、`:338-348`
2. **跑到 state**（两条并行，缺一不可）：
   - **进度计数**：`RunScreenKt$RunScreen$30$1.java:62-67` → `LocationForegroundService.updateCheckpointProgress`（`:4320-4349`）→ `CampusRunCoreManager.recordCheckpointProgress`（`run/CampusRunCoreManager.java:7630-7680`）
     写入 `localCheckpointPassCount = distinct(virtualIds)+distinct(cameraIds)`、`localVirtualCheckpointIds`、`localCameraCheckpointIds`
   - **CHECKPOINT_PASS 事件**（只有非摄像头点才发）：`RunScreenKt$RunScreen$30$1.java:75-85` → `LocationForegroundService.reportCheckpointPass(name,id,order)`（`:8328-8360`）→ `CampusRunCoreManager.queueVirtualCheckpointPass`（`:7778-7802`）
     ```java
     extra = { checkpointId, runFenceCheckpointId, checkpointName,
                checkpointType:"1", dataSource:"1", passStatus:"1" }   // :7787-7793
     eventType = "CHECKPOINT_PASS"                                        // :7796
     ```
     ⚠️ jadx 在 `:7790` 丢了 `checkpointOrder` 的 `put`（`if (order != null) {}` 空块）；`submitPayload` 会读 `extra["checkpointOrder"]`（`offline/OfflineSubmitPayloadKt.java:344`），读不到时回退 `CampusCheckpoint.order`，所以缺这个键**不影响正确性**。

### B.4 `MISSING_CHECKPOINT` 在什么时候判

没有"实时判缺"逻辑，全部在**结算期一次性判**：

| 场景 | 位置 | 触发条件 |
|---|---|---|
| 离线跑（recordId=0） | `offline/OfflineRunModelsKt.java:135-215`（`freezeOfflineResult`） | 用 `CampusRunValidityKt.evaluate` 得 `invalidReasons`，按内容归类为 `INSUFFICIENT_DISTANCE` / `MISSING_CHECKPOINT` / `PACE_ANOMALY`（`:186-215`），写进 `violations` |
| 在线跑（recordId>0） | `run/CampusRunCoreManagerKt.java:177-215` | `evaluateClientCompletion` → `MISSING_CHECKPOINT` + `INSUFFICIENT_DISTANCE` 两条 evidence；**`recordId<=0` 时整段跳过** |

文案格式：`"打卡点不足：{passed}/{required}"` 或 `"虚拟打卡点不足：x/y"` / `"摄像头打卡点不足：x/y"`（`repository/CampusRunValidityKt.java:46-62`）；里程文案 `"有效里程不足：{x}/{y}"`（`:41-46`，容差 `DISTANCE_TOLERANCE_METERS = 0.5`，`:21`）。

### B.5 `OUTSIDE_FENCE` / `OUTSIDE_VALID_TIME`

- 判定入口：`LocationForegroundService.updateFenceCredit(AppLocation)`，`location/LocationForegroundService.java:6283-6325`
- 每个定位帧都会跑：`localRunFence.check(lat,lng,time)` → `Inside` / `Outside(verdict{inside, openNow})`
  - `setDistanceCountingEnabled(false)`（**积分停止**）并以 `LOCAL_OUTSIDE` / `LOCAL_CLOSED` 记录诊断（`:6295`、`:6299-6306`）
  - 只有在 `backendSessionEnabledForCurrentRun==true` 且 `RunState ∈ {RUNNING,PAUSED}` 时才升级为违规：
    `recordDetectedViolation(OUTSIDE_FENCE 或 OUTSIDE_VALID_TIME, "...", {source:LOCAL_CACHED_RULES}, ...)`
    `:6318-6325`；`run/CampusRunCoreManager.java:7477-7500`（写 `detectedViolationEvidence` + `pendingEvidence`）
  - ⇒ 离线跑（SUNSHINE，`requiresBackendSession=true`）**会**产生这两类 violation。
- 时段判定本体：`offline/OfflineOpeningRule.isOpen(long now)`
  `offline/OfflineOpeningRule.java:174-217`：`firstAt/lastAt` → `firstDay/lastDay`（`offlineRunDay`）→ `forbiddenWindows` 命中即关闭 → `windows` 为空则关闭 → 无窗口命中则关闭。时区固定 `Asia/Shanghai`（`:187`）。
- 开跑前的时段闸门（失败即拒绝开跑）：`OfflineOpeningRuleKt.startRuleError(...)`，`offline/OfflineOpeningRuleKt.java:193`。

---

## C. 结算与上传

### C.1 `submitPayload` 完整签名与输入

```kotlin
// com/example/xyp/network/campus/offline/OfflineSubmitPayloadKt.kt
internal fun submitPayload(historyItem: OfflineRunHistoryItem): JsonObject
```
JVM：`public static final JsonObject submitPayload(OfflineRunHistoryItem)` — `offline/OfflineSubmitPayloadKt.java:60`

输入就是这个 history item（= `offline_run` 的一行 hydrate 结果）：

- `item.result`（`OfflineFrozenResult`）：`clientRunId/planId/fenceId/startedAtMillis/endedAtMillis/configDigest/scopeFingerprint/metrics/resultMode/locallyValid/violations/violationDetails/diagnosticNotes`（`offline/OfflineFrozenResult.java:23-34`）
- `item.state`（`CampusPersistedRunState`）：`planSnapshot`、`points`、`events`、`deviceId`、`cadencePolicy`、`stepAntiCheatExempt`
- `item.upload`（`OfflineUploadTask`）

**`trackPoints` 的确切来源**：`state.points`，按 `sequence` 升序（`OfflineSubmitPayloadKt.java:290-311`）。而 `state.points` 是 `CampusSqliteRunStore.hydrate` 从 `offline_run_item kind='point'` 按 `position` 读回的（`offline/CampusSqliteRunStore.java:325-344`）。写入发生在每次 `store.update` 的尾部增量（`:243`）。
⇒ 结论：**没有中间加工**。SQLite 里的 point 行 = 上报的 `trackPoints[]`。

### C.2 字段清单与来源（行号逐条）

**标量**（`OfflineSubmitPayloadKt.java:231-289`）

| payload 键 | 来源表达式 | 行 |
|---|---|---|
| `appSerialNo` | `result.clientRunId` | 231 |
| `planId` / `fenceId` | `result.planId` / `result.fenceId` | 232/233 |
| `phoneId` | `state.deviceId`（空白则省略） | 234-238 |
| `appVersion` | `BuildConfig.VERSION_NAME` | 239 |
| `startTime` / `endTime` | `yyyy-MM-dd HH:mm:ss`，`Asia/Shanghai` | 240-241、71-72 |
| `distance` | `metrics.distanceMeters`（**米**） | 242 |
| `duration` | `metrics.durationSeconds`（**秒**） | 243 |
| `pauseSeconds` | `sum(completedPauses[].seconds)` | 244-250 |
| `avgPace` | `metrics.averagePaceSecondsPerKm / 60`（**分钟/km**） | 251 |
| `avgSpeed` / `maxSpeed` | `m/s * 3.6`（**km/h**） | 252-253 |
| `calories` | `metrics.calories` | 254 |
| `stepCount` | `metrics.stepCount` | 255 |
| `avgCadence` | `metrics.averageCadence`（**步/分**） | 256 |
| `avgStride` | `metrics.averageStrideMeters`（**米/步**） | 257 |
| `checkTimes` | `planSnapshot.faceCheckCount` | 258 |
| `checkpointPassCount` | `metrics.checkpointPassCount` | 259 |
| `checkpointRequireCount` | `validityRule.requiredCheckpointCount` | 260 |
| `virtualCheckinPassCount` | `metrics.virtualCheckpointPassCount` | 261 |
| `cameraCheckinPassCount` | `metrics.cameraCheckpointPassCount` | 262 |
| `virtualCheckinRequireCount` / `cameraCheckinRequireCount` | `planSnapshot.*` | 263-264 |
| `checkinMatchMode` | `requirement.separately ? "1" : "2"` | 265 |
| `checkinOrder` | `planSnapshot.checkpointUnordered ? "1" : "2"`（null 则省略） | 266-267 |
| `planMinDistance` / `planMaxDistance` | `validityRule.minimumDistanceMeters/1000`、`parsePlanDistanceMeters(maxDistance)/1000`（**km**） | 269-271 |
| `planPaceMin` / `planPaceMax` | `min/maxPaceSecondsPerKm / 60`（**分钟**） | 272-275 |
| `segmentCadence` / `segmentCadenceAbnormalTimes` / `totalCadence` / `segmentStride` / `segmentStrideAbnormalTimes` / `totalStride` | `state.cadencePolicy`（禁用或步数白名单时全为 null） | 276-282 |
| `isWhitelist` | `state.stepAntiCheatExempt` → `"1"/"0"` | 283 |
| `hasViolation` | `violationDetails.isEmpty() && 归类违规列表.isEmpty() ? "0" : "1"` | 284 |
| `remark` | 诊断说明 join("；")，`take(500)` | 285-289 |

**`trackPoints[]`**（`:290-311`）——来自 `CampusPersistedTrackPoint`（`run/CampusPersistedTrackPoint.java:15-25`）：

```
sequence: long, eventType: String(截断 32), latitude, longitude,
speedMps, accuracyMeters, cadenceSpm: int, timestamp: long(epoch ms)
```

**`checkpoints[]`**（`:312-418`）——来自 `state.events` 里 `eventType=="CHECKPOINT_PASS"` 的事件：

- 只保留 `extra["checkpointId"]` 能 `toLongOrNull` 且 `>0` 的（`:83-108`）⇒ **`checkpointId` 必须数字**
- 按 `checkpointId` 去重，保留**第一次**出现（`:109-115`，`passNum` 从 1 递增 `:349`）
- 字段：`fenceCheckpointId`(long)、`checkpointName`(≤100)、`checkpointType`(只允许 `"1"/"2"`，否则回 `"1"`，`:336-346`)、`orderNum`（`extra["checkpointOrder"]` → 回退 `CampusCheckpoint.order`，`:344-352`）、`passNum`、`passTime`、`latitude`、`longitude`、`dataSource`

**`pauses[]`**（`:419-449`）——`completedPauses(events, endedAt)`（`:471-499`）：成对的 `PAUSE`/`RESUME`；未配对的 `PAUSE` 用 `endedAt` 收尾。
字段：`pauseSeq`、`pauseType`(只允许 `"1"/"2"/"3"`)、`pauseStatus`（未恢复=`"2"`，否则 `"1"`）、`pauseTime`、`resumeTime`、`pauseSeconds`、`pauseLongitude/Latitude`、`resumeLongitude/Latitude`

**`violations[]`**（`:450-467`）

- 来自 `result.violationDetails` 的（`toSubmitJson` `:500-...`）：`violationType`(=code)、`violationTime`、`detectResult`(≤100)、`captureUrl`、`fileId`、`latitude`、`longitude`、`clientEvidenceId`、`remark`(≤500)
- 另有"结算摘要"合成的（`:452-466`）：`violationType` 只可能是 `"05"`（打卡点不足）/`"06"`（有效里程不足）/`"07"`（平均配速），`clientEvidenceId = clientRunId + "-summary-" + i`

### C.3 距离/时长/配速/步数/卡路里/步频/步幅在哪算

**离线跑（走本地冻结）**

1. 结束瞬间算一次 `CampusRunSettlementMetrics`：`LocationForegroundService.stopRunAndSettleLocked`，`location/LocationForegroundService.java:6877-6884`（取数）+ `:6914`（构造）；同一段逻辑的第二份复制在 `:7021`
   ```
   distance            = trackState.totalDistance                        // :6877，只累计"计入"的段
   duration(秒)         = trackState.duration / 1000
   avgPaceSecPerKm     = SportsCalculator.calculateAvgPaceSeconds(distance, durationMs)   // :6836 区段
   avgSpeed            = trackState.avgSpeed                                              // :6878
   maxSpeed            = max(this.maximumSpeedMetersPerSecond, avgSpeed)                  // :6879
   calories            = trackState.calories                                              // :6880
   stepCount           = creditedStepCount + (sessionStep - sessionStepAtStart)           // :6853
   avgCadence          = stepCount>0 ? stepCount*60000/durationMs : 0                     // :6859-6863
   avgStride           = stepCount>0 ? distance/stepCount : 0                             // :6864-6868
   checkpointPassCount = checkpointProgressForCurrentRun.getTotal()                      // :6881
   ```
2. 存入 state 后由 `snapshotSettlementMetrics` 复算一遍（离线复算路径，公式等价）：
   `run/CampusRunCoreManagerKt.java:526-556`
   - `:537` `duration = localDurationMillis/1000`（`:532` 取 ms）
   - `:536` `avgSpeed = SportsCalculator.calculateAvgSpeed(distance, ms)`
   - `:538` `avgPace = calculateAvgPaceSeconds(distance, ms)`
   - `:539` `maxSpeed = max(state.maximumSpeedMetersPerSecond, avgSpeed)`
   - `:540` `calories = calculateCalories(distance, 65.0)`
   - `:541` `cadence = steps*60000/durationMs`
   - `:542` `stride = distance/stepCount`
   - `:543` `checkpointPassCount = state.localCheckpointPassCount`
   - `:544` `cheatFlag`；`:549-553` `riskScore`（有 violation 时 `max(60, fiftyMeterRiskScore)`）
3. 冻结成 `frozen_result`（对上一步结果再 clamp 一次 maxDistance）：
   `offline/OfflineRunModelsKt.java:101-160`
   - `:133-134` `distance = min(metrics.distanceMeters, plan.maxDistance)`
   - `:135-137` 重算 pace / speed / maxSpeed
   - `:138-139` `calories = calculateCalories(clamped)`（只有被 clamp 才重算）
   - `:140` `stride = clamped/steps`
   - `:141-143` `CampusRunValidityKt.evaluate(...)` → `invalidReasons`（含配速过快/过慢）
   - `:273-289` `locallyValid`（`bool2`）与 `violations` 落 `OfflineFrozenResult`

**公式本体**
- `SportsCalculator.calculateAvgPaceSeconds(distanceMeters, durationMs) = (ms/1000)/(m/1000)` 秒/km，`distance<1m → 0`（`data/SportsCalculator.java:26-31`）
- `calculateAvgSpeed = m/(ms/1000)`（`:33-38`）
- `distanceMeters(a,b)` = haversine（`:175-183`）

### C.4 calories 公式

```java
calories = (distanceMeters / 1000.0) * weightKg * CALORIES_FACTOR
         = km * 65.0 * 1.036
```
`data/SportsCalculator.java:42`（`CALORIES_FACTOR=1.036` `:19`，`DEFAULT_WEIGHT_KG=65.0` `:20`）。
⇒ 3 km ≈ 201.9 kcal。模块不需要自己填，跟着距离走即可。

### C.5 `dataSource` 与 `checkpointType` 的取值

- `checkpoints[].dataSource`：取 `event.extra["dataSource"]`；只接受 `"1"` / `"2"`，否则（含 null、其它值）回退 **`"1"`**
  `OfflineSubmitPayloadKt.java:358-369`；`queueVirtualCheckpointPass` 写死 `"1"`（`run/CampusRunCoreManager.java:7791`）
- `checkpoints[].checkpointType`：同上，只接受 `"1"` / `"2"`，否则 `"1"`（`:336-346`）
- `checkpoints[]` 只从 `CHECKPOINT_PASS` 事件来；`virtualCheckinPassCount` 来自 `CheckpointProgress.getVirtualCount()`（非摄像头集合大小 `fence/CheckpointProgress.java:86-95`），`cameraCheckinPassCount` 来自照片打卡。

### C.6 提交触发链、闸门、以及"会被 REJECTED 的本地校验"

```
RunScreen 点结束
 → LocationForegroundService.stopRunAndSettle
 → stopRunAndSettleLocked                     (:6646)  // 算 metrics
 → retryFrozenSettlement                      (:7207, jadx 未展开；fallback :11480-11500)
 → finishOfflineRun(frozen)                   (:7005 起 :7046)  // 内部再 queueSettlement(:7106) + retryPendingSettlement(:7115)
 → CampusSqliteRunStore.closeCompleted        (:468-470)  // 写 phase='COMPLETED', ended_at, frozen_result, upload_task
 → CampusRunNetworkGate.setRunning(false)     (:7183)     // ← 先开闸
 → CampusOfflineRuntime.queueFirstUpload(id)  (:7185)     // → offline/CampusOfflineRuntime.java:447-459
 → OfflineUploadCoordinator.submitFirst       (offline/OfflineUploadCoordinator.java:275-277)
 → submit(id, UploadTrigger.FINISH)           (:308 起)   // 前置检查见下
 → CampusOfflineSubmitUploader.upload         (offline/CampusOfflineSubmitUploader.java:113-215)
 → OfflineSubmitPayloadKt.submitPayload       (:60)
 → POST app/run/record/submit                 (service/CampusRunSubmitService.java:19)
```

**闸门（`CampusRunNetworkGate`）何时关/开**

| 时机 | 动作 | 位置 |
|---|---|---|
| 离线开跑 `prepare` 成功 | `setRunning(true)` | `run/CampusRunCoreManager.java:1037`、`:1051`、`:2194`、`:4890`、`:6462` |
| 结束后（先） | `setRunning(false)` | `location/LocationForegroundService.java:7183` |
| 拦截实现 | 唯一 OkHttp client 上挂 `CampusRunNetworkGateInterceptor`，闸门开着就抛 `CampusRunRequestDeferred`（`IOException` 子类） | `offline/CampusRunNetworkGateInterceptor.java:17-20`；挂载点 `network/campus/CampusClientFactory.java:85` |
| 关闸副作用 | 关闭瞬间 `cancelPendingBusinessRequests()` | `offline/CampusRunNetworkGate.java:40-46` |

**提交前的本地前置检查**（`OfflineUploadCoordinator.submit` `:308` 起）：`foreground`（自动重试时）、`store.completed(id)` 非空、`running==false`、`online==true`、`uploader.available==true`、租约（`LEASE_MILLIS=120000`，`:48`）。
⇒ **只要 gate 已关、网络在、账号在，`submit` 一定会发出去，与轨迹"干净"无关。**

**会让 submit 被 `REJECTED`（永久失败、停自动重试）的本地判定**

只有一处：HTTP/业务码 ∈ `{400, 403, 422}`（`400=FontStyle.WEIGHT_NORMAL`、`403=TypedValues.CycleType.TYPE_ALPHA`、`422=TYPE_CUSTOM_WAVE_SHAPE`）
— `offline/CampusOfflineSubmitUploaderKt.java:17-19`，应用点 `CampusOfflineSubmitUploader.java:179`（业务码）、`:211`（HTTP 码）

其它本地"失败"都是**可重试**（保留记录）：
- 回执 `appSerialNo != clientRunId` → `receipt_mismatch`（`:186-190`）
- 回执缺流水号 → `missing_server_receipt`
- 本账号找不到本地记录 → `local_record_not_found` / `本地流水号为空`
- 401 → `Failed(code=401, "请登录本场记录所属账号后继续上传")`（`CampusOfflineSubmitUploader.java:145-147`），由 `OfflineUploadCoordinator` 映射成 `LOGIN_REQUIRED`
- 429 → 按 `Retry-After`（0..86400s）退避

**重要发现**：`freezeOfflineResult` 算出的 `locallyValid`（`OfflineRunModelsKt.java:273-289`）**从未被读取**（全仓 `getLocallyValid` 无调用方）。本地判定失败**不会阻止上传**，只会：① 把文案塞进 `violations[]`/`remark`；② 把 `hasViolation` 置 `"1"`；③ `cheatFlag="1"`、`riskScore>=60`。是否被判无效完全由服务端决定。
⇒ "只要轨迹干净 submit 自然成功"这一半成立：**submit 一定会发出**；但"干净"的判据必须满足 E 节清单，否则服务端侧仍可能判违规。

---

## D. 核验 `findings/04-config-offline.md`

| # | 报告结论 | 判定 | 依据与偏差 |
|---|---|---|---|
| D.1 | 离线配置 **4 接口并发**（cheat/fence/plans/settle） | ✅ | `offline/CampusOfflineConfigDownloader.java:336-339` 四个 `async`；超时 `withTimeoutOrNull(25000L)` `:518` |
| D.2 | 配置缓存是 **noBackupFilesDir 下的 JSON 文件** | ✅（不完整） | `cache/CampusRunConfigCache.java:108-110`。偏差：报告只写到目录，未给**真实文件名 `<sha256(backend,schoolId,studentId)>.json`** 与外层包装 `formatVersion/scope/savedAtMillis/configuration{payload,digest}`（`:233-234`、`:160-176`、`CampusRunConfigurationCodec.java:28-40`）。模块若按"裸 config"解析会失败 |
| D.3 | 离线跑**唯一**上传接口是 `POST app/run/record/submit` | ✅ | `service/CampusRunSubmitService.java:19`；`CampusOfflineSubmitUploader.upload` 只调这一个接口（`:113-215`）。补充：`realtime/batch`/`event`/`finish`/`evidence` 在离线场次仍在代码里，但被闸门 `CampusRunRequestDeferred` 挡掉（`offline/CampusRunNetworkGateInterceptor.java:17-20`） |
| D.4 | 多场次按 `ended_at` 升序串行补传 | ✅ | `offline/CampusSqliteRunStore.java:603` `ORDER BY ended_at`；账号级串行 + 全账号暂停语义在 `offline/OfflineUploadCoordinator.java:206-246`、`OfflineUploadCoordinatorKt.java:84-96` |
| D.5 | 跑步中 `CampusRunNetworkGate` 拦截**全部业务请求** | ✅（有细节偏差） | 拦的是**唯一 OkHttp client 上的所有请求**（含 `submit` 自身），不是"业务请求"白名单：`network/campus/CampusClientFactory.java:85` + `offline/CampusRunNetworkGateInterceptor.java:17-20`。⇒ 因此 `finishOfflineRun` 必须**先** `setRunning(false)` **再** `queueFirstUpload`（`location/LocationForegroundService.java:7183-7186` 顺序不能反）；模块若在闸门未关时手动重试上传，会拿到 `CampusRunRequestDeferred` 而不是 HTTP 错误 |
| D.6 | 结束后关闸 | ✅ | `:7183`；另 `cancelRun` 路径 `:4890`→`setRunning(true)` 是"恢复在线场次"时才置位，勿混淆 |
| D.7 | 打卡判定**纯本地、无围栏校验网络接口** | ✅（有一处易误读） | 判定本体无网络：`fence/FenceGeometry.java:66-92`、`fence/CheckpointProgressKt.java:63-78`、`location/LocalRunFence.java:33-56`。易误读点：`FenceManager.onServerLocationValidation(inside,msg)` 名字含 "server"，但**喂它的是本地 `fenceValidation` Flow**（`location/LocationForegroundService.java:6310` → `ui/screen/RunScreenKt$RunScreen$23$1.java:85-102`），不是服务端接口；`StudentFenceConfig.serverValidated` 在这个映射里恒为 `true`（`fence/CampusFenceMappingKt.java:66` 第 12 参），即"以本地围栏结果为准" |
| D.8 | `app/run/record/current` 只在恢复/进入跑步页时查一次 | ✅ | `service/CampusRunRecordService.java:29`；离线分支 `prepare` 不调用它（`:1026-1051` 无网络调用） |
| D.9 | 报告 §5.2 说 `trackPoints[]` 有 `lat/lng` | ❌ 键名错 | 实际键是 `latitude` / `longitude`（`offline/OfflineSubmitPayloadKt.java:302-303`） |
| D.10 | 报告 §5.2 说 `checkpoints[]` 有 `lat/lng` | ❌ 键名错 | 实际是 `latitude` / `longitude`（`:363-364`、`:403-404`） |
| D.11 | 报告 §5.2 说 `checkpoints[].checkpointType` | ✅ | 但取值只允许 `"1"/"2"`，其它被回退成 `"1"`（`:336-346`） |
| D.12 | 报告 §4.1 引 `runType == "1"` 时 `configuration=null`，注释"阳光跑不走本地" | ⚠️ 自相矛盾 | 该注释与代码一致（`:1027-1029`），但报告 §0 表格又写"离线跑 = runType=='1'"。**以代码为准**：`runType=="1"` 时 `prepare` 里 config 被置 null → 走在线/拒绝分支；离线本地跑依赖 `LocationForegroundService` 用 `offlineRulesForCurrentRun` 走 `prepare$app_release(cmd, config)` 重载（`:1233`、`:1392`）。两份代码路径的 `runType` 语义需按实际抓包确认，否则 hook 点会选错 |
| D.13 | 报告 §1.4 / §7 关于 `app/run/record/list` 分页 100、最多 50 页 | 未复核 | 仅确认调用点 `offline/CampusOfflineConfigDownloader.java:726`、`:811` 传 `pageSize:100`；页数上限未在本轮核验 |

---

## E. 轨迹生成约束汇总（算法必须满足的数值清单）

> 全部以 `AppLocation`（GCJ-02）→ `TrackRecorder.onLocationReceived` 为入口计算。若模块直接伪造 `CampusPersistedTrackPoint`（跳过 TrackRecorder），则第 1/2/3 行可绕过，但 `state.localDistanceMeters`/`localStepCount` 仍需自洽（见行 4/5/12）。

| # | 约束 | 数值 | 来源（文件:行） |
|---|---|---|---|
| 1 | 定位精度上限 | `accuracy > 0` 且 `<= 30.0f`，否则记 `INACCURATE` 拒收（不进 CREDITED） | `location/RunLocationGate.java:16`、`:31-43` |
| 2 | 可信源 | `source==SATELLITE`（gps）且 `!isMock` 且非弱星（`satellitesUsedInFix>=4`），否则 `UNTRUSTED_SOURCE` | `RunLocationGate.java:40-42`；`location/AppLocation.java:13`、`:183-189` |
| 3 | 单段时间间隔 | `<= 12000 ms` 视为普通段；`>12000` 为长间隔，`>30000` 或精度>12m 或速度>5 m/s → 重新基线（该段不计距） | `RunLocationGate.java:21`、`:22`、`:19`、`:44-57` |
| 3b | 单段速度上限 | `distance/elapsed > 8.0 m/s` → `RecordWithoutDistance`（记点但不计距） | `RunLocationGate.java:20`、`:47-49` |
| 3c | 抖动下限 | 单段位移须 `>= clamp(max(accA,accB)*0.35, 2.0, 8.0)` 米，否则 `GPS_JITTER` 丢弃 | `RunLocationGate.java:13`、`:14`、`:60` |
| 4 | 距离只计入"围栏内 + 开放时段内 + RUNNING" | `setDistanceCountingEnabled(inside)`；否则 `RunRouteDistance` 只累 `recordedMeters` 不累 `creditedMeters` | `location/LocationForegroundService.java:6299-6306`、`location/RunRouteDistance.java:58-71`、`location/DistanceAccumulationGate.java:47-59` |
| 5 | 步数来源 | 硬件 `STEP_COUNTER` 的 `sessionStepCount` 差值；只在 `distanceCountingEnabled && RUNNING` 时累加。**不能由轨迹推导** | `LocationForegroundService.java:6041`、`:6042-6051`、`:6845-6853` |
| 6 | 配速区间（总） | `avgPaceSecPerKm ∈ [planPaceMin, planPaceMax]`（`planPaceMin` 小=快、`planPaceMax` 大=慢）；越界 → `"平均配速过快/过慢"` | `repository/CampusRunValidityKt.java:121-135`、`:76-93` |
| 7 | 配速区间（分段） | 每 200 m 一段也要落在同一区间；累计 **2** 段越界 → `forcedStopReason="配速异常：累计2个200米分段超出计划配速范围"` | `util/RunPaceGuard.java:21`、`:19`、`:27-67` |
| 8 | 分段步频/步幅 | 每 200 m：`cadence = steps*60000/durationMs` 须 `<= policy.segmentCadence`；`stride = distance/steps` 须 `<= policy.segmentStride`；异常段数超过 `policy.segmentCadenceAbnormalTimes` / `segmentStrideAbnormalTimes` → 强制结束 | `util/RunCadenceGuard.java:21`、`:47-72`；策略来源 `repository/CampusCadencePolicy.java:13-20` |
| 9 | 200 m 防作弊规则集 | `RULE_SET="two-hundred-meter-two-consecutive-v4"`，窗口 2 段，段长 200 m；命中 6 条启发式（S1 两段均 <32s；S2 两段步数 <40；S3 任一段 <24s；S4 段 28–60s 且步数 ∈(0,40) 且 `200/steps<=1.6` 且 CV<0.08；S5 段 16–36s 且步数 <=20；S6 相邻两段时长差 >50%）→ 写 `fiftyMeterAntiCheatState.forcedStopReason` | `util/FiftyMeterAntiCheatGuard.java:40-41`、`:155-250` |
| 10 | 打卡半径 | `dist(point, checkpoint) <= checkpoint.triggerRadiusMeters`（服务端下发，DTO 键 `triggerRadius`），并且 `checkpoint.isVirtual()` | `fence/FenceGeometry.java:89-92`；`repository/CampusGeofenceRepositoryKt.java:203-207` |
| 11 | 打卡顺序 | `plan.checkpointUnordered==false` → 必须按 `order` 升序逐个经过（候选只含 order 最小的未通过点） | `fence/FenceManagerKt.java:245-268`；`fence/CampusFenceMappingKt.java:60` |
| 12 | 打卡数量 | `checkpointPassCount >= checkpointRequireCount`；`separately` 时还须 `virtual>=virtualReq && camera>=cameraReq` | `repository/CampusRunValidityKt.java:46-62`；`CampusCheckpointRequirement.java:133-151` |
| 13 | 有效里程 | `distance + 0.5m >= planMinDistance`；且 `distance <= planMaxDistance`（冻结时截断） | `CampusRunValidityKt.java:21`、`:41-46`；`run/CampusRunMaximumDistanceKt.java:17-36`；`offline/OfflineRunModelsKt.java:133-134` |
| 14 | 点位时间戳 | 必须**严格递增**（`TrackRecorder` 强制 `timestamp = max(now, last+1)`） | `location/TrackRecorder.java:582-584` |
| 15 | 采样率 | 系统定位请求 1000ms / 0m；跑步中 `recordEveryFix=true`，每帧都入缓冲 | `location/LocationManager.java:231-235`、`:48`；`LocationForegroundService.java:1061` |
| 16 | 点数上限 | `reportIntervalSeconds = Integer.MAX_VALUE`、`maxBatchPoints = 1000`（离线场次无上报批限制） | `offline/OfflineRunLifecycleKt.java:153` |
| 17 | 开跑首点精度 | `0 < initialAccuracyMeters <= 50`，否则 `"请取得有效卫星定位后开跑"` | `offline/OfflineRunLifecycleKt.java:88-91` |
| 18 | 卡路里 | `km * 65.0 * 1.036`（自动算，无需填） | `data/SportsCalculator.java:19-20`、`:42` |
| 19 | 平均步频合法域（展示层） | `80 <= cadence < 161` 才算"正常步频"（仅 UI 判断，非硬闸门） | `data/SportsCalculator.java:45-47` |
| 20 | 距离自洽要求 | `avgStride = distance/stepCount` 应落在 0.6–1.6 m/步（工程经验值，代码无硬阈值，但 200 m 段 `stride<=policy.segmentStride` 是硬闸门） | `run/CampusRunCoreManagerKt.java:542`；`util/RunCadenceGuard.java:64-70` |
| 21 | 提交时间窗 | 结束后**立即**首传（`UploadTrigger.FINISH`）；失败退避 60s / 5min / 15min，10 分钟内最多 3 次自动 + 抖动 0–15000ms | `offline/OfflineUploadCoordinatorKt.java:19-21`、`offline/OfflineUploadCoordinator.java:1166` |
| 22 | 场次结束后不可再补点 | `closeCompleted` 后 state 变 COMPLETED；`store.update` 会校验 `"不能修改已记录轨迹"` | `offline/CampusSqliteRunStore.java:231-235`、`:468-470` |

### E.1 推荐的最小自洽轨迹模板（可直接落地）

给定 `plan` 与 `fence`：

1. **总距离** `D`：取 `clamp(planMinDistance + 300m, planMinDistance + 0.5, planMaxDistance - 100m)`；若 `maxDistance` 缺省则用 `planMinDistance + 500m`。
2. **时长** `T`：先定配速目标 `P`（秒/km）= `(planPaceMin + planPaceMax)/2`（单位换算见 A.6），则 `T = D/1000 * P`。必须校验 `P ∈ [planPaceMin, planPaceMax]`，并留 ≥3% 余量避免 200 m 分段抖动越界。
3. **采样**：`Δt = 1000ms`，`Δd = D / (T/1000)` 米/帧（约 1.5–3 m）；`speed = Δd/1s` 必须 `<= 8 m/s`（E#3b）且逐帧 `accuracy ∈ [3,10] m`（<30 硬闸门，且 `<12m` 才免重基线）、`satellites >= 4`（E#2）。
4. **路径形状**：在围栏多边形内做一条闭合环绕，顶点全部在 `polygon` 内且离边界 ≥30 m（避免抖动出界）；每个 `isVirtual()` 打卡点必须有一次落在其 `triggerRadiusMeters × 0.5` 内（留半径余量）。
5. **顺序**：`checkpointUnordered==false` 时按 `order` 升序串成"打卡点 → 下一打卡点"的路径段。
6. **步数自洽**：`stepCount` 由系统给，模块**必须**另行 hook `StepSensorManager.getSessionStepCount()` 或 `RunCreditAccumulator`，令 `stepCount ≈ D / 1.0m`（即步幅 ~1.0 m），否则 `avgStride` 会离谱、`200 米段 stride` 闸门直接触发。
7. **200 m 分段**：确保每段 `duration ∈ [32s, ∞)` 且（若 `stepRulesEnabled`）`steps >= 40`，避开 S1/S2；段间时长差 `<= 50%`，避开 S6。

---

## F. 模块 hook 点排序建议（基于以上事实）

| 优先级 | hook 点 | 原因 |
|---|---|---|
| 1 | `LocationManager.handlePlatformLocation` 之前 / `recordingLocations` Flow 注入伪造 `AppLocation` | 一处注入即可同时喂 `TrackRecorder`（距离/轨迹点）与 `RunScreen` 的 `FenceManager`（打卡判定），是唯一能一次打通全部下游的点 |
| 2 | `StepSensorManager.getSessionStepCount()` | 步数唯一来源（E#5），必须与第 1 点同步伪造 |
| 3 | `FenceManager.onLocationReceived$app_release` 返回值 / `CheckpointProgressKt.gpsCheckpointCandidate` | 若不想精确走线，可让候选判定直接命中（但 `passTime`/坐标仍取最后定位） |
| 4 | `CampusRunCoreManager.queueVirtualCheckpointPass`（可选） | 兜底补 `CHECKPOINT_PASS` 事件；注意 `checkpointId` 必须数字、且需同步 `recordCheckpointProgress` 才会进 `checkpointPassCount` |

**不推荐**直接改 `offline_run` / `offline_run_item`：`store.update` 会校验 `state.points` 与 SQLite 已存前缀逐项一致（`offline/CampusSqliteRunStore.java:231-235`），且 `snapshot` 与 `frozen_result` 的 `metrics` 必须自洽，否则 `freezeOfflineResult` 与 `submitPayload` 会给出互相矛盾的 `distance`/`violations`。

---

## G. 本轮未能核验 / 需要真机确认的点

1. **`checkpointOrder` 是否真的写进 event extra**（jadx 在 `run/CampusRunCoreManager.java:7790` 丢了 `put`）。影响：`checkpoints[].orderNum` 会回退到 `CampusCheckpoint.order`，通常等价，但**顺序打卡模式下若两者不一致**会影响服务端校验。
2. **`runType == "1"` 的真实语义**（D.12）：`prepare` 里该值会把离线配置置空，但 `LocationForegroundService` 又只在 `runType=="1"` 时装载离线配置并走另一个重载。需要在真机上确认离线开跑时实际命中的分支（决定 hook 应挂 `prepare` 还是 `prepare$app_release`）。
3. **页数上限 50**（D.13）与 `dailyAccounting` 的当日次数基线，未在本轮反编译复核。
4. **服务端对 `hasViolation=1` / `remark` 的处理**：本地看不到任何拦截，`locallyValid` 无人读取，因此"轨迹干净"的最终判据只能靠服务端反馈（`CampusRunSubmitReceipt.isValid`，`offline/CampusOfflineSubmitUploader.java:195-198`）。
