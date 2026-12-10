# 01 · 数据采集链路（GPS/传感器 → 上传队列）

分析对象：`com.gscakids.campusrun.a8fe61b7491164303a149007e9fc17d05` v1.7.11
源码根：`work/jadx/sources`（下文路径均相对此根）

## 0. 链路总览

```
Android LocationManager("gps")
  → LocationManager.handlePlatformLocation()       // WGS-84 → GCJ-02
  → AppLocation (data class)
  → RunLocationBuffer(Channel) → recordingLocations Flow
  → LocationForegroundService.startRuntimeCollectors 收集
  → TrackRecorder.onLocationReceived() → TrackPoint
  → 回调 enqueuePoint() → CampusRunCoreManager
  → CampusPersistedRunState.points (待上报队列)
  → flush* → CampusTrackBatchCommand → CampusTrackBatchRequest
```

以下逐项给出证据。

---

## 1. 使用的 Android 定位 API、requestLocationUpdates 参数、超时/降级

### 1.1 只用了系统 `android.location.LocationManager`，没有 FusedLocationProvider，也没有高德定位 SDK

- 定位组件来自系统服务 `"location"`，并同时构造高德的 `CoordinateConverter`（只用于坐标系转换，不负责采集）：
  `com/example/xyp/location/LocationManager.java:81-83`
```java
Object systemService = applicationContext.getSystemService("location");
this.systemLocationManager = systemService instanceof android.location.LocationManager ? (android.location.LocationManager) systemService : null;
this.coordinateConverter = new CoordinateConverter(applicationContext);
```
- 全仓应用代码中 `AMapLocationClient` / `LocationServices` / `FusedLocationProvider` 均无引用（`grep` 无结果）；`com.amap.api.location.*` 只出现在高德 AAR 内部 `com/autonavi/...`，App 侧未调用。

### 1.2 `requestLocationUpdates` 参数：provider=gps/network，间隔 1000ms，最小距离 0m

`com/example/xyp/location/LocationManager.java:231-235`
```java
locationManager.requestLocationUpdates("gps", 1000L, 0.0f, this.locationListener, Looper.getMainLooper());
if (includeNetworkProvider && locationManager.isProviderEnabled("network")) {
    locationManager.requestLocationUpdates("network", 1000L, 0.0f, this.locationListener, Looper.getMainLooper());
}
locationManager.registerGnssStatusCallback(this.gnssStatusCallback, new Handler(Looper.getMainLooper()));
```
- 固定常量：`LOCATION_INTERVAL_MILLIS = 1000`（`LocationManager.java:48`），最小距离硬编码 `0.0f`，即每个 GPS 回调都收。
- 跑步服务调用时 `includeNetworkProvider=false`，因此**跑步过程中只用 GPS provider**，网络定位不会注册：
  `com/example/xyp/location/LocationForegroundService.java:1061`、`:4864`
```java
boolean z2 = locationManager != null && locationManager.startLocation(null, false, true);
...
locationManager.startLocation(null, false, true);
```
  第三个参数 `recordEveryFix=true`，即每帧都写入记录缓冲区。

### 1.3 前置校验与错误码（降级策略）

`com/example/xyp/location/LocationManager.java:43-52` 定义错误码；`:209-224` 逐项校验并在失败时直接返回 false：
```java
private static final int CLIENT_INITIALIZATION_FAILED = -1002;
private static final int COORDINATE_CONVERSION_FAILED = -1005;
public static final long FIRST_FIX_TIMEOUT_MILLIS = 45000;
public static final int FIRST_FIX_TIMEOUT_SECONDS = 45;
private static final long LOCATION_INTERVAL_MILLIS = 1000;
private static final int MOCK_LOCATION_DETECTED = -1006;
private static final int PRECISE_PERMISSION_MISSING = -1003;
private static final int SATELLITE_PROVIDER_UNAVAILABLE = -1004;
private static final int SYSTEM_LOCATION_DISABLED = -1001;
```
- 系统定位开关关闭 / 缺少精确定位权限 / 没有 gps provider 时直接 `setError` 并返回 false（`LocationManager.java:213-224`）。
- 45 秒首点超时：`FIRST_FIX_TIMEOUT_MILLIS = 45000`（`:46`），超时文案 `firstFixFailureMessage()` 返回「45 秒内没有获得有效定位」（`:266-269`）。
- 超时后不会切换 provider 或降级到网络定位，只提示用户到室外重试；「降级」体现为 UI 侧预热（`AppLocationWarmup`）与 `firstOrNull` 返回 null。
- `onProviderDisabled("gps")` 会把错误置为 `-1004 卫星定位不可用`（`LocationManager.java:115-119`）。
- GNSS 回调注册失败/定位启动异常会捕获并 `setError(-1002, ...)` 后 `stopLocation()`（`LocationManager.java:238-250`）。

---

## 2. 采集了 Location 的哪些字段，如何进入 AppLocation / AppLocationFix

### 2.1 字段映射（Location → AppLocation）

`com/example/xyp/location/LocationManager.java:283-317`（节选）
```java
latLngConvert = this.coordinateConverter.from(CoordinateConverter.CoordType.GPS)
        .coord(new LatLng(location.getLatitude(), location.getLongitude())).convert();
...
long wallMillis = (this.recordEveryFix || location.getTime() <= 0) ? runLocationClockSnapshotCapture.getWallMillis() : location.getTime();
long elapsedRealtimeNanos = location.getElapsedRealtimeNanos();
Float fValueOf = Float.valueOf(location.getSpeed());          // hasSpeed/NaN/Inf/<0 校验
float accuracy = location.getAccuracy();
Float fValueOf2 = Float.valueOf(location.getBearing());       // hasBearing/NaN 校验
AppLocation appLocation = new AppLocation(d, d2, wallMillis, elapsedRealtimeNanos,
        fFloatValue2, accuracy, fFloatValue4, z, appLocationSourceLocationSource,
        LocationCompat.isMock(location),
        appLocationSourceLocationSource == AppLocationSource.SATELLITE ? this.satellitesUsedInFix : null,
        runLocationClockSnapshotCapture);
```

对应关系：

| Android `Location` 字段 | AppLocation 字段 | 说明 |
|---|---|---|
| `getLatitude/getLongitude` | `latitude/longitude` | 先经高德 `CoordinateConverter` WGS-84→GCJ-02 |
| `getTime` | `time` | 跑步中 `recordEveryFix=true`，直接用本地墙钟快照 `wallMillis` |
| `getElapsedRealtimeNanos` | `elapsedRealtimeNanos` | 单调时钟，用于时间轴对齐 |
| `getSpeed` | `speed` | `hasSpeed()`、非 Inf/NaN、≥0 否则置 0 |
| `getAccuracy` | `accuracy` | 必填（`isValidPlatformLocation` 要求 `hasAccuracy()` 且 >0） |
| `getBearing` | `bearing` + `hasBearing` | 有值才保留方向 |
| `provider` | `source` (`AppLocationSource`) | `gps→SATELLITE`, `network→NETWORK`, `passive→PASSIVE`, 其它 `UNKNOWN` |
| `LocationCompat.isMock(location)` | `isMock` | 模拟位置标记 |
| GNSS `usedInFix` 计数 | `satellitesUsedInFix` | 仅 SATELLITE 来源时取当前值 |
| —（本地时钟快照） | `receivedAt` (`RunLocationClockSnapshot`) | 墙钟/单调时钟成对快照 |

- `AppLocation` 是 12 字段 data class：`latitude, longitude, time, elapsedRealtimeNanos, speed, accuracy, bearing, hasBearing, source, isMock, satellitesUsedInFix, receivedAt`（`com/example/xyp/location/AppLocation.java:14-25`，构造器 `:115`）。
- 派生属性：`isSatelliteFix() = source == SATELLITE`，`hasWeakSatelliteSignal() = 卫星定位且 satellitesUsedInFix < 4`（`AppLocation.java:13` `MIN_STRONG_FIX_SATELLITES=4`，`:183-189`）。
- provider→source 映射见 `LocationManager.java:365-383`；枚举定义 `com/example/xyp/location/AppLocationSource.java:12-15`。
- **没有采集海拔**：全仓无 `getAltitude()`/`getVerticalAccuracy()` 调用。
- 合法性过滤：坐标 ±90/±180、精度有限且 >0 才接受（`LocationManager.java:350-363`）。
- 发送频率限制：非 `recordEveryFix` 时用 `location.getTime() + 1000 >= lastEmittedLocationTime` 限制 1Hz（`LocationManager.java:280`）。

### 2.2 AppLocationFix（UI 预热用，不是跑步采集链路）

`com/example/xyp/location/AppLocationWarmup.java:261-274`
```java
private final void onLocation(AppLocation location) {
    if (location.isMock()) { _latestError.setValue(new LocationAttemptError(-1006, "检测到模拟定位")); return; }
    float accuracy = location.getAccuracy();
    ...
    _latestFix.setValue(new AppLocationFix(location.getLatitude(), location.getLongitude(), accuracy, SystemClock.elapsedRealtime()));
}
```
- `AppLocationFix` 只有 4 个字段：`latitude, longitude, accuracyMeters, receivedAtElapsedMillis`（`com/example/xyp/location/AppLocationFix.java:13-16`）。
- 可用性门槛：精度 ≤ `MAX_PRECISE_ACCURACY_METERS = 50.0f`、数据龄 ≤ `MAX_PREWARM_FIX_AGE_MILLIS = 15000`（`AppLocationFix.java:11-12`，判定 `:95-118`）。
- 预热只在跑步页面使用：`com/example/xyp/ui/screen/RunScreenKt.java:1301,1310`；低精度记录保留 45 秒窗口用于提示（`AppLocationWarmup.java:281-290`）。

---

## 3. 起点定位 RunStartLocation：获取方式、精度门槛、超时

- 起点定位来自 `LocationManager.locationFlow`（StateFlow<AppLocation>）的第一个满足条件的卫星点，通过 `Flow.firstOrNull` 等待：
  `com/example/xyp/location/RunStartLocationKt.java:64-77`
```java
Object objWithTimeoutOrNull = TimeoutKt.withTimeoutOrNull(j, runStartLocationKt$awaitRunStartLocation$fix$1, anonymousClass1);
...
return new RunStartLocation((AppLocation) obj, (Float) objectRef.element);
```
- 条件与门槛：必须是卫星定位、非 mock、精度有效且 **`accuracy <= 50.0f` 米**；同时记录等待期间观察到的最优精度 `bestAccuracyMeters`：
  `com/example/xyp/location/RunStartLocationKt$awaitRunStartLocation$fix$1.java:81-87`
```java
if (!appLocation.isSatelliteFix() || appLocation.isMock() || Float.isInfinite(accuracy)
        || Float.isNaN(accuracy) || accuracy <= 0.0f) {
    return Boxing.boxBoolean(false);
}
...
return Boxing.boxBoolean(accuracy <= 50.0f);
```
- 超时：调用方传入 `LocationManager.FIRST_FIX_TIMEOUT_MILLIS`（45 000 ms）：
  `com/example/xyp/location/LocationForegroundService.java:1264`
```java
objAwaitRunStartLocation = RunStartLocationKt.awaitRunStartLocation(locationFlow, LocationManager.FIRST_FIX_TIMEOUT_MILLIS, this);
```
- 结果分类写入诊断：`ready` / `insufficient_accuracy`（拿到了点但精度不足）/ `no_satellite_fix`（完全没点），并记录 `bestAccuracyMeters`、`waitMs`（`LocationForegroundService.java:1282-1292`）。
- 起点定位成功后才创建后台跑步会话（`RunStartLocation.fix` 用于创建会话的 lat/lon）。
- 数据结构：`RunStartLocation(fix: AppLocation?, bestAccuracyMeters: Float?)`（`com/example/xyp/location/RunStartLocation.java:12-13`）。

---

## 4. 上传轨迹点的组装者与字段

### 4.1 采集侧对象：TrackPoint（5 字段）

`com/example/xyp/data/TrackPoint.java:11-15,65`
```java
private final float accuracy;
private final double latitude;
private final double longitude;
private final float speed;
private final long timestamp;
...
public TrackPoint(double d, double d2, long j, float f, float f2) { ... }
```
- 由 `TrackRecorder.onLocationReceived()` 组装，时间戳做单调递增修正（`max(now, lastTs+1)`）：
  `com/example/xyp/location/TrackRecorder.java:560,581-582`
```java
TrackPoint trackPoint = (TrackPoint) CollectionsKt.lastOrNull((List) this.trackPoints);
long jMax = trackPoint != null ? Math.max(lTimestampAt.longValue(), trackPoint.getTimestamp() + 1) : lTimestampAt.longValue();
TrackPoint trackPoint2 = new TrackPoint(location.getLatitude(), location.getLongitude(), jMax, location.getSpeed(), location.getAccuracy());
```
- 每个点都先计入轨迹/距离（`routeDistance.record`），再做质量门判定（`RunLocationGate.qualityDecision`），最后回调 `onPointRecorded`：
  `TrackRecorder.java:584-589,625`
```java
boolean zRecord = this.routeDistance.record(trackPoint2);
...
RunLocationDecision.Reject rejectQualityDecision = RunLocationGate.INSTANCE.qualityDecision(
        location.getAccuracy(), location.isSatelliteFix(), !location.isMock(), location.getHasWeakSatelliteSignal());
...
onPointRecorded.invoke(trackPoint2, Boolean.valueOf(this.distanceAccumulationGate.getIsEnabled()));
```

### 4.2 入队点：`LocationForegroundService` 的 `emit$lambda$...` 调用 `enqueuePoint`

`com/example/xyp/location/LocationForegroundService.java:2969-2980`
```java
public static final Unit emit$lambda$1$lambda$0(LocationForegroundService locationForegroundService, int i, TrackPoint point, boolean z) {
    ...
    if (campusRunCoreManager != null) {
        campusRunCoreManager.enqueuePoint(point.getLatitude(), point.getLongitude(), point.getSpeed(),
            point.getAccuracy(), i /*步频*/, point.getTimestamp(),
            "LOCATION_UPDATE", z /*eligibleForCredit*/,
            locationForegroundService.runtimeSnapshotSessionId,
            value != null ? value.getRecordedDistanceMeters() : null,
            value != null ? Double.valueOf(value.getTotalDistance()) : null);
    }
}
```
- 调用链：`startRuntimeCollectors` 启动 `startRuntimeCollectors$6`，`emit` 里 `trackRecorder.onLocationReceived(appLocation, callback)`（`LocationForegroundService.java:2783`），回调即上面的 `emit$lambda`。
- 只有 `backendSessionEnabledForCurrentRun == true`（后台服务端会话模式）才入队；本地自由跑只持久化快照。
- 采集 Flow 来源：`LocationManager.getRecordingLocations$app_release()` 的 Channel Flow，在 `LocationForegroundService.java:2991-2994` 被 collect：
```java
LocationManager locationManager = LocationForegroundService.this.locationManager;
if (locationManager != null && (recordingLocations$app_release = locationManager.getRecordingLocations$app_release()) != null) {
    recordingLocations$app_release.collect(new AnonymousClass1(LocationForegroundService.this), this);
```

### 4.3 入队后的持久化字段：CampusPersistedTrackPoint

`com/example/xyp/network/campus/run/CampusRunCoreManager.java:7828,7845-7848`
```java
public final boolean enqueuePoint(double latitude, double longitude, double speedMetersPerSecond,
        double accuracyMeters, int cadenceStepsPerMinute, long timestamp, String eventType,
        boolean eligibleForCredit, String expectedClientSessionId,
        Double recordedDistanceMeters, Double creditedDistanceMeters) { ... }

long nextSequence = state.getNextSequence();
CampusPersistedTrackPoint campusPersistedTrackPoint =
    new CampusPersistedTrackPoint(nextSequence, d, d2, d3, d4, i, j, str2, Boolean.valueOf(z));
```
`CampusPersistedTrackPoint` 字段：`sequence, latitude, longitude, speedMetersPerSecond, accuracyMeters, cadenceStepsPerMinute, timestamp, eventType, eligibleForCredit`。
- 会话 ID 不匹配时直接丢弃该点（`CampusRunCoreManager.java:7844-7846`）。
- `eligibleForCredit` 来自 `DistanceAccumulationGate.isEnabled`（`LocationForegroundService.java:2977` 的 `z` 参数）。
- 同时更新 `localDistanceMeters / localRecordedDistanceMeters`，并维护 `points` 队列与 `lastTrackPoint`（`CampusRunCoreManager.java:7849-7870`）。

### 4.4 上传 DTO 的最终字段

`com/example/xyp/network/campus/repository/CampusRunUploadRepositoryKt.java:162`
```java
arrayList.add(new CampusTrackPointDto(campusTrackPoint.getSequence(),
    coordinate(campusTrackPoint.getLatitude()), coordinate(campusTrackPoint.getLongitude()),
    decimal(campusTrackPoint.getSpeedMetersPerSecond()), decimal(campusTrackPoint.getAccuracyMeters()),
    String.valueOf(campusTrackPoint.getCadenceStepsPerMinute()),
    campusTrackPoint.getTimestamp(),
    StringsKt.trim((CharSequence) campusTrackPoint.getEventType()).toString()));
```
- 批次包字段：`sessionId, recordId, batchId, sequenceStart, deviceId, points[]`（`com/example/xyp/network/campus/repository/CampusTrackBatchCommand.java:13-18`）。
- 服务端回执还会下发下一次上报间隔 `nextReportAfterSeconds`（`com/example/xyp/network/campus/model/CampusTrackBatchAckDto.java:22-23`）。
- 上传前校验每个点的经纬度、速度、精度 >0、步频 ≥0、时间戳 >0、eventType 非空（`CampusRunUploadRepositoryKt.java:117-151`）。

---

## 5. 采集频率与上报频率

### 5.1 采集间隔：客户端硬编码 1 秒 / 0 米

- `LocationManager.java:231`（gps）：`requestLocationUpdates("gps", 1000L, 0.0f, ...)`。
- `recordEveryFix=true` 时每帧都写缓冲（`LocationManager.java:328`）：
```java
if (this.recordEveryFix && !this.recordingBuffer.offer(appLocation)) {
    RunDiagnostics.record$default(RunDiagnostics.INSTANCE, "location_buffer_closed", null, null, 6, null);
}
```
- 缓冲区是无界 Channel（`Integer.MAX_VALUE`），`offer` 为非阻塞 `trySend`：
  `com/example/xyp/location/RunLocationBuffer.java:26-38`
```java
Channel<AppLocation> channelChannel$default = ChannelKt.Channel$default(Integer.MAX_VALUE, null, null, 6, null);
this.samples = channelChannel$default;
this.locations = FlowKt.receiveAsFlow(channelChannel$default);
...
return ChannelResult.m9635isSuccessimpl(this.samples.mo9610trySendJP2dKIU(location));
```

### 5.2 上报间隔 / 批量大小：服务端下发，默认 10 秒 / 50 点

服务端字段解析默认值：`com/example/xyp/network/campus/repository/CampusRunSessionRepositoryKt.java:253-277`
```java
Integer reportIntervalSeconds = campusRunSessionDto.getReportIntervalSeconds();
if (reportIntervalSeconds == null) {
    iIntValue = 10;
} else {
    if (reportIntervalSeconds.intValue() <= 0) { reportIntervalSeconds = null; }
    if (reportIntervalSeconds != null) { iIntValue = reportIntervalSeconds.intValue(); } else { iIntValue = 10; }
}
int i = iIntValue;
Integer maxBatchPoints = campusRunSessionDto.getMaxBatchPoints();
if (maxBatchPoints == null) {
    iIntValue2 = 50;
} ...
int i2 = iIntValue2;
```
- 这两个值随后写入 `CampusRunSession`（`com/example/xyp/network/campus/repository/CampusRunSession.java:25,29`），并在恢复会话规则时持久化到 `CampusPersistedRunState`：
  `com/example/xyp/network/campus/run/CampusRunCoreManager.java:5680-5681`
```java
int iCoerceAtLeast = RangesKt.coerceAtLeast(session.getReportIntervalSeconds(), 1);
int iCoerceAtLeast2 = RangesKt.coerceAtLeast(session.getMaxBatchPoints(), 1);
```
- 自动上报入口是 `CampusRunCoreManager.flushAutomatically()`（`CampusRunCoreManager.java:8079`），由 `LocationForegroundService.flushRunAutomatically()` 触发（`LocationForegroundService.java:4350`），触发点包括配速规则观察、50 米规则、检查点打卡、人脸核验完成等（`LocationForegroundService.java:3911,4130,4247,6518,8389`）。
- 失败退避：`nextAutomaticFlushMs = now + failures * 5000`，连续 3 次失败暂停自动同步（`CampusRunCoreManager.java:8121,8130,8162,8191`）。
- 注意：真正按 `reportIntervalSeconds / maxBatchPoints` 切批的 `flushWithDiagnosticsLocked()` 在 JADX 中反编译失败（方法体被跳过）：
  `com/example/xyp/network/campus/run/CampusRunCoreManager.java:9414-9419`
```java
public final java.lang.Object flushWithDiagnosticsLocked(boolean r24, kotlin.coroutines.Continuation<? super com.example.xyp.network.campus.run.CampusRunOperationResult> r25) {
    /*
        Method dump skipped, instruction units count: 925
    */
    throw new UnsupportedOperationException("Method not decompiled: ...");
}
```
  因此「每批最多 N 点、每 N 秒一批」的具体循环只能确认到上述字段持久化与调用入口，精确切批逻辑无法从反编译源直接引用。

---

## 6. 坐标系转换

- 唯一转换点：`LocationManager.handlePlatformLocation()` 内用高德 `CoordinateConverter` 做 **WGS-84 → GCJ-02**：
  `com/example/xyp/location/LocationManager.java:283`
```java
latLngConvert = this.coordinateConverter.from(CoordinateConverter.CoordType.GPS)
        .coord(new LatLng(location.getLatitude(), location.getLongitude())).convert();
```
- 转换失败（返回 null 或非法坐标）置错误 `-1005 定位坐标转换失败` 并丢弃该点：
  `LocationManager.java:288-291`
```java
if (latLngConvert == null || !isValidCoordinate(latLngConvert.latitude, latLngConvert.longitude)) {
    setError(COORDINATE_CONVERSION_FAILED, "定位坐标转换失败");
    return;
}
```
- 转换后的 GCJ-02 坐标进入 `AppLocation`，后续 TrackPoint / 上传 DTO / 地图渲染全部使用 GCJ-02；代码中**没有反向 GCJ-02→WGS-84** 的实现。
- 上传时只做数值格式化（`coordinate()` / `decimal()`），不再做坐标系变换（`CampusRunUploadRepositoryKt.java:162`）。

---

## 7. 定位侧的 mock / 作弊检测（只记定位相关）

### 7.1 mock location 检测

- 来源字段：`LocationCompat.isMock(location)` 写入 `AppLocation.isMock`（`LocationManager.java:317`）。
- 首次发现立即置错误 `-1006 检测到模拟定位`（`LocationManager.java:318-319`）：
```java
if (appLocation.isMock()) {
    setError(MOCK_LOCATION_DETECTED, "检测到模拟定位");
}
```
- 坐标转换前不拦截，mock 点仍会构建成 `AppLocation` 并进入 Flow；服务侧收到后走违规上报而不是计点：

`com/example/xyp/location/LocationForegroundService.java:2626-2633`
```java
if (appLocation.isMock()) {
    RuntimeCheatMonitor runtimeCheatMonitor3 = locationForegroundService.runtimeCheatMonitor;
    if (runtimeCheatMonitor3 != null) { runtimeCheatMonitor3.onLocationReceived(appLocation3); }
    if (locationForegroundService.backendSessionEnabledForCurrentRun) {
        ...
        campusRunCoreManager.recordDetectedViolation(CampusRunViolationType.SOFTWARE_CHEATING,
            "Android系统检测到模拟定位",
            MapsKt.mapOf(TuplesKt.to("detection", "MOCK_LOCATION")), ...);
```
- 起点定位阶段也会直接排除 mock（`RunStartLocationKt$awaitRunStartLocation$fix$1.java:81`）；预热阶段发现 mock 即置错误并停止更新（`AppLocationWarmup.java:262-264`）。

### 7.2 GPS 质量 / 瞬移检测（定位侧防作弊）

- `GpsQualityChecker`：保留最近 20 个点（`HISTORY_SIZE=20`），精度 >50m 判 `POOR`，相邻点速度 >30 m/s 判 `SPOOFED`「GPS瞬移」：
  `com/example/xyp/location/GpsQualityChecker.java:21-22,221-222,255-265`
```java
private static final int HISTORY_SIZE = 20;
private static final double TELEPORT_SPEED_MS = 30.0d;
...
if (location.getAccuracy() > 50.0f) { return new GpsQualityResult(GpsQuality.POOR, "精度超过50m: ...", 30); }
...
if (dCalculateDistance <= TELEPORT_SPEED_MS) { return null; }
return new GpsQualityResult(gpsQuality, "GPS瞬移: " + str + "m/s (" + str2 + "km/h)", 15);
```
- 质量评分按窗口平均精度/标准差分档：≤10m 且 σ≤5 → 100 分；≤20m 且 σ≤10 → 85；≤30m 且 σ≤15 → 65（`GpsQualityChecker.java:284-294`）。
- 结果送入 `RuntimeCheatMonitor`：`POOR→GPS_ACCURACY_DROP`、`SPOOFED→GPS_TELEPORT`，mock 直接 `MOCK_LOCATION(权重10)`：
  `com/example/xyp/util/RuntimeCheatMonitor.java:620-639`
```java
if (location.isMock()) {
    addEvent(new CheatEvent(CheatEventType.MOCK_LOCATION, 10, "系统检测到模拟定位", 0L, 8, null));
    updateSuspicionLevel();
    return;
}
...
if (i == 1) { addEvent(new CheatEvent(CheatEventType.GPS_TELEPORT, 8, gpsQualityResultAssess.getReason(), 0L, 8, null)); }
else if (i == 2) { addEvent(new CheatEvent(CheatEventType.GPS_ACCURACY_DROP, 4, "GPS精度下降: " + gpsQualityResultAssess.getReason(), 0L, 8, null)); }
```
- 注意：`RuntimeCheatMonitor` 内没有 root / VPN 检测逻辑（本文件 grep 无 root/vpn 相关分支）；root/VPN 若存在也在本链路之外，此处不做结论。

### 7.3 距离/配速质量门（定位侧过滤）

- `RunLocationGate`：精度 >30m 直接 `INACCURATE`；非卫星源/不可信源 `UNTRUSTED_SOURCE`；位移小于 `max(精度)*0.35` 且夹在 [2m, 8m] 之间判 `GPS_JITTER`；速度 >8 m/s 判 `IMPLAUSIBLE_SPEED`（只记录不累计距离）；长间隔 >12s 且精度差 >12m 或速度 >5 m/s 则 `Rebaseline`：
  `com/example/xyp/location/RunLocationGate.java:14-22,31-42,44-63`
```java
private static final double BASE_MIN_DISPLACEMENT_METERS = 2.0d;
public static final float MAX_ACCURACY_METERS = 30.0f;
private static final long MAX_SEGMENT_GAP_MILLIS = 12000;
...
if (accuracyMeters > 30.0f) { return new RunLocationDecision.Reject(RunLocationRejectReason.INACCURATE); }
...
if (d > 8.0d) { return new RunLocationDecision.RecordWithoutDistance(RunLocationRejectReason.IMPLAUSIBLE_SPEED); }
...
if (distanceMeters < RangesKt.coerceIn(... * ACCURACY_DISPLACEMENT_RATIO ..., 2.0d, 8.0d)) {
    return new RunLocationDecision.Reject(RunLocationRejectReason.GPS_JITTER);
}
```
- `DistanceAccumulationGate` 控制「是否累计本段距离」：关闭时先消耗一次 `needsInsideBaseline` 基线，下一段才开始累计（`com/example/xyp/location/DistanceAccumulationGate.java:47-56`）；`RunRouteDistance` 同时维护 `recordedMeters`（全部位移）与 `creditedMeters`（仅门开启时累计），这两个值都随点上送（`RunRouteDistance.java:60-72`，`LocationForegroundService.java:2978-2979`）。
- `RunPositionSmoother`（地图平滑，非上传）：精度分档窗口 3/5/9，好点 12m、差点 20m（`com/example/xyp/location/RunPositionSmoother.java:16-22`）。
- GNSS 信号强度：取最强 4 颗卫星 CN0 均值，≥35 STRONG、≥30 GOOD、≥25 MODERATE，否则 WEAK（`com/example/xyp/location/GpsStatusKt.java:38-47`）。
