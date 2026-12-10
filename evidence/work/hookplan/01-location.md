# HOOK-01 · 定位 / 传感器 精确 hook 点清单

目标：`com.gscakids.campusrun.a8fe61b7491164303a149007e9fc18d05` v1.7.11
源码根：`work/jadx/sources`（路径均相对此根；字节码交叉验证用 `build-tools/35.0.0/dexdump` 对 `base.apk` 的 5 个 dex）
边界约定：**JADX 与字节码冲突时以字节码为准**，下文冲突处均标注 `[字节码]`。

---

## 0. 结论速览（三个必 hook 点）

| 优先级 | 类#方法 | 作用 |
|---|---|---|
| P0 | `com.example.xyp.location.LocationManager#handlePlatformLocation(Landroid/location/Location;)` | 唯一的平台定位入口，一次性覆盖 WGS84→GCJ02 转换、12 字段组装、isMock 判定、_locationFlow/recordingBuffer 分发。**在这里换入伪造 Location 即可让整条采集管线认可** |
| P0 | `com.example.xyp.util.StepSensorManager#getSessionStepCount()J` / `#getCurrentCadence()I` / `#hasReliableStepData()Z` / `#getStepEvidence()Ljava/util/Map;` | 步数与步频离开传感器层的**全部出口**（已按全仓调用点核对），hook 这四个 getter 即可注入假步数/步频，且与 200 米防作弊自洽 |
| P1 | `com.example.xyp.util.GyroscopeManager#onSensorChanged(Landroid/hardware/SensorEvent;)V`（改成 no-op）或 `#getShakeCount()I`（返回 0） | 唯一的震动检测数据源，避免 `SHAKE_DETECTED` 误报 |
| P1（风险） | `com.example.xyp.util.AntiCheatManager#performFullCheck()` / `#checkHookConfidence(Ljava/util/List;)Lcom/example/xyp/util/AntiCheatManager$DetectionConfidence;` | LSPosed 环境检测（`Class.forName("de.robv.android.xposed.XposedHelpers")`），会阻断跑步 |

---

## 1. `com.example.xyp.location.LocationManager`（应用自己的定位包装类）

### 1.1 类与方法签名

- 完整类名：`com.example.xyp.location.LocationManager`（final class，`LocationManager.java:42`）
- 构造：`public LocationManager(Context)`（`:77`），内部取系统服务与高德转换器：
```java
// LocationManager.java:81-83
Object systemService = applicationContext.getSystemService("location");
this.systemLocationManager = systemService instanceof android.location.LocationManager ? (android.location.LocationManager) systemService : null;
this.coordinateConverter = new CoordinateConverter(applicationContext);
```

- **启动入口**（唯一）：`public final synchronized boolean startLocation(AMap aMap, boolean includeNetworkProvider, boolean recordEveryFix)`（`:200`）
  - Kotlin 默认参桥接：`startLocation$default(LocationManager, AMap, boolean, boolean, int, Object)`（`:186-198`），默认值 `aMap=null / includeNetworkProvider=true / recordEveryFix=false`。
- 校验顺序（任一失败 `setError` 并返回 false）：系统定位开关 `SYSTEM_LOCATION_DISABLED(-1001)` → 精确权限 `PRECISE_PERMISSION_MISSING(-1003)` → gps provider `SATELLITE_PROVIDER_UNAVAILABLE(-1004)`（`:213-224`）；启动异常 `CLIENT_INITIALIZATION_FAILED(-1002)`（`:243-249`）。
- `public final boolean isSystemLocationEnabled()`（`:258`）
- `public final String firstFixFailureMessage()`（`:266`），缺省文案「45 秒内没有获得有效定位，请到室外开阔位置重试」（`:269`）
- **核心入口**：`private final void handlePlatformLocation(android.location.Location)`
  - JADX 显示为 `public final void handlePlatformLocation(Location)`（`LocationManager.java:274`，附注 *Access modifiers changed from: private*）
  - `[字节码]` `access: 0x0012 (PRIVATE FINAL)`，dex 另生成 public synthetic 桥 `LocationManager.access$handlePlatformLocation(LocationManager, Location)V`（classes3.dex `0x405e0c`）。**hook 时用 `XposedHelpers.findAndHookMethod` 指向私有方法本体即可，不必依赖 bridge。**
- 其它：`isValidPlatformLocation(Location)`（`:351`）、`isValidCoordinate(double,double)`（`:359`）、`locationSource(String)`（`:365`）、`hasFineLocationPermission()`（`:387`）、`moveCameraToLocation(AMap, AppLocation)`（`:391`）、`stopLocation()`（`:395`）、`destroy()`（`:418`）、`setError(int, String)`（`:423`）。

### 1.2 内部 LocationListener 接口/回调方法

应用用的是**系统接口** `android.location.LocationListener` 的匿名实现，JADX 内联进构造器；`[字节码]` 真实类型为 `com.example.xyp.location.LocationManager$locationListener$1`（classes3.dex 内存在该类）。

```java
// LocationManager.java:104-122（构造器内）
this.locationListener = new LocationListener() {
    @Override public void onProviderEnabled(String provider) { ... }          // :105-107
    @Override @Deprecated public void onStatusChanged(String provider, int status, Bundle extras) { } // :108
    @Override public void onLocationChanged(Location location) {             // :109-112
        Intrinsics.checkNotNullParameter(location, "location");
        this.this$0.handlePlatformLocation(location);                        // :111  ← 最终汇聚点
    }
    @Override public void onProviderDisabled(String provider) {              // :115-121
        if (Intrinsics.areEqual(provider, "gps")) {
            this.this$0._gpsStatus.setValue(new GpsStatus(null, null, null, null, 15, null));
            this.this$0._locationErrorFlow.setValue(new LocationAttemptError(-1004, "卫星定位不可用"));
        }
    }
};
```

**回调链**：系统 `LocationListener.onLocationChanged(Location)` → `LocationManager.handlePlatformLocation(Location)`（`:111`）→ 转换 + 组装 `AppLocation` → `_locationFlow.setValue` + `recordingBuffer.offer`（`:317-333`）。

### 1.3 GNSS 状态回调类与 `satellitesUsedInFix` 来源

`[字节码]` 真实类型 `com.example.xyp.location.LocationManager$gnssStatusCallback$1 extends android.location.GnssStatus.Callback`（`LocationManager.java:124-166` 匿名实现）：

| 方法 | 行号 | 语义 |
|---|---|---|
| `onStarted()` | `:125-127` | `satellitesUsedInFix = null` |
| `onStopped()` | `:129-134` | `satellitesUsedInFix = null` + `GpsStatus` 复位 |
| `onSatelliteStatusChanged(GnssStatus status)` | `:136-165` | 计数 `status.usedInFix(i)` 为真者 → `this.satellitesUsedInFix = Integer.valueOf(i)`（`:154`）；并把全部 `status.getCn0DbHz(i)` 交给 `GpsStatusKt.gpsSignalStrength`（`:160`）算出 `GpsSignalStrength`，连同样本时间写入 `_gpsStatus`（`:161-164`） |

- `isSatelliteFix` **不是**来自 GNSS 状态，而是 `AppLocation.source == AppLocationSource.SATELLITE`（`AppLocation.java:183-185`）；`source` 由 provider 字符串映射：`gps→SATELLITE / network→NETWORK / passive→PASSIVE / 其它→UNKNOWN`（`LocationManager.java:365-383`）。
- `satellitesUsedInFix` 只在 `source == SATELLITE` 时写入 `AppLocation`，否则为 `null`（`:317` 末段三元）。
- 派生：`getHasWeakSatelliteSignal() = isSatelliteFix() && satellitesUsedInFix != null && satellitesUsedInFix < 4`（`AppLocation.java:187-190`，常量 `MIN_STRONG_FIX_SATELLITES = 4`（`:13`））。
- 信号强度分档（取最强 4 颗 CN0 均值）：≥35 STRONG / ≥30 GOOD / ≥25 MODERATE / 否则 WEAK（`GpsStatusKt.java:38-47`）。

### 1.4 `requestLocationUpdates` 调用细节

```java
// LocationManager.java:231-235（仅此处两处注册）
locationManager.requestLocationUpdates("gps", 1000L, 0.0f, this.locationListener, Looper.getMainLooper());
if (includeNetworkProvider && locationManager.isProviderEnabled("network")) {
    locationManager.requestLocationUpdates("network", 1000L, 0.0f, this.locationListener, Looper.getMainLooper());
}
locationManager.registerGnssStatusCallback(this.gnssStatusCallback, new Handler(Looper.getMainLooper()));
```

| 项 | 值 | 证据 |
|---|---|---|
| provider（跑步） | 仅 `"gps"` | `LocationForegroundService.java:1061`（`startLocation(null, false, true)`）、`:4864`（恢复会话同参） |
| `includeNetworkProvider` | `false` | 同上两个调用点 |
| `recordEveryFix` | `true` | 同上（第三参） |
| 采样间隔 | `1000L` ms（硬编码，非常量引用） | `LocationManager.java:231` |
| 最小距离 | `0.0f` | `:231` |
| Looper | 主线程 | `:231` |
| 频率二次限制 | `recordEveryFix=true` 时完全旁路；否则 `location.getTime() + 1000 >= lastEmittedLocationTime` 才继续 | `:280` |
| 预热期（非跑步） | `AppLocationWarmup` 复用同一包装类：`startLocation$default(manager, null, false, false, 7, null)`，即 `includeNetworkProvider=false, recordEveryFix=false` | `AppLocationWarmup.java:83, 98` |
| GNSS 回调 | `registerGnssStatusCallback(callback, Handler(mainLooper))` | `:235` |

`[字节码]` 系统方法签名（hook 用）：`android.location.LocationManager.requestLocationUpdates(Ljava/lang/String;JFLandroid/location/LocationListener;Landroid/os/Looper;)V`。

---

## 2. `com.example.xyp.location.AppLocation`

### 2.1 完整构造签名

```java
// AppLocation.java:115（主构造器，JADX 参数被重命名）
public AppLocation(double latitude, double longitude, long time, long elapsedRealtimeNanos,
                   float speed, float accuracy, float bearing, boolean hasBearing,
                   AppLocationSource source, boolean isMock,
                   Integer satellitesUsedInFix, RunLocationClockSnapshot receivedAt)
// 描述符： (DDJJFFFZLcom/example/xyp/location/AppLocationSource;ZLjava/lang/Integer;Lcom/example/xyp/location/RunLocationClockSnapshot;)V
```
- 默认参桥接（`receivedAt` 可省）：`AppLocation(double,double,long,long,float,float,float,boolean,AppLocationSource,boolean,Integer,RunLocationClockSnapshot,int,DefaultConstructorMarker)`（`:133-135`）。
- `copy(...)`（`:93`）、`equals/hashCode/toString`（`:99-113`）。

### 2.2 全部字段（12 个，与 `@Metadata` 顺序一致）

| # | 字段 | 类型 | 声明行 |
|---|---|---|---|
| 1 | `latitude` | `double` | `AppLocation.java:19` |
| 2 | `longitude` | `double` | `:20` |
| 3 | `time` | `long`（墙钟 ms） | `:25` |
| 4 | `elapsedRealtimeNanos` | `long`（单调时钟 ns） | `:16` |
| 5 | `speed` | `float` | `:24` |
| 6 | `accuracy` | `float` | `:14` |
| 7 | `bearing` | `float` | `:15` |
| 8 | `hasBearing` | `boolean` | `:17` |
| 9 | `source` | `AppLocationSource`（enum：`SATELLITE / NETWORK / PASSIVE / UNKNOWN`） | `:23`；enum 定义 `AppLocationSource.java:11-14` |
| 10 | `isMock` | `boolean` | `:18` |
| 11 | `satellitesUsedInFix` | `Integer`（可空） | `:22` |
| 12 | `receivedAt` | `RunLocationClockSnapshot`（可空，`elapsedNanos`+`wallMillis` 成对） | `:21`；类型 `RunLocationClockSnapshot.java:15-17` |

**无海拔、无垂直精度、无 provider 原始字符串、无 extras**（全仓 `grep getAltitude|getVerticalAccuracy|hasAltitude` 于 `com/example/xyp` 零命中）。

### 2.3 `isMock` 字段来源

- 唯一赋值点：`LocationManager.java:317`，取值为 `LocationCompat.isMock(location)`。
- `LocationCompat` 完整类名：`androidx.core.location.LocationCompat`，方法 `public static boolean isMock(Location location)`（`androidx/core/location/LocationCompat.java:231`）：
```java
// LocationCompat.java:231-236
public static boolean isMock(Location location) {
    if (Build.VERSION.SDK_INT >= 31) return Api31Impl.isMock(location); // → location.isMock()  (LocationCompat.java:644-646)
    return location.isFromMockProvider();
}
```
- 消费点（共 8 处，全部列在 §7.3），其中 `AppLocation.java:171` 是 getter。

### 2.4 时间戳：上传用的是哪个字段

| 字段 | 谁用 | 证据 |
|---|---|---|
| `receivedAt.elapsedNanos` | **上传时间轴的唯一基准**。`TrackRecorder.onLocationReceived` 只用 `location.getReceivedAt().getElapsedNanos()`，再经 `RunLocationTimestamp.timestampAt()` 折算成 `TrackPoint.timestamp`（墙钟 ms = `epochAtStart + (receivedAt - startedAt)/1e6`，且强制 `max(now, lastTs+1)` 单调递增） | `TrackRecorder.java:566-570, 581-582`；`RunLocationTimestamp.java:21, 33-39` |
| `time`（墙钟 ms） | ① 围栏开放时段判定 `localRunFence.check(lat, lon, appLocation.getTime())`；② 围栏违规上报；③ `lastEmittedLocationTime` 去重。**不用于上传** | `LocationForegroundService.java:6298, 6321`；`LocationManager.java:326`；`RunFenceViolationPolicy.java:25` |
| `elapsedRealtimeNanos`（平台单调时钟） | 采集侧只赋值、**下游无人读取**（全仓仅 `LocationManager.java:293` 赋值、`AppLocation.java:58/147` 两个 getter） | grep 结果 |

> 结论：注入时 `receivedAt` 才是上传时间戳的来源。若走 `handlePlatformLocation` 注入，`recordEveryFix=true` 时 `receivedAt = RunLocationClockSnapshot.capture()`（`LocationManager.java:280, 292`），即**真实系统时钟**，无法伪造历史时间——需要回放历史轨迹时必须额外 hook `RunLocationClockSnapshot$Companion#capture()` 或 `TrackRecorder#onLocationReceived`。

---

## 3. WGS84→GCJ02 转换

| 项 | 值 | 证据 |
|---|---|---|
| 转换类完整名 | `com.amap.api.maps.CoordinateConverter`（高德地图 SDK，非定位 SDK） | `LocationManager.java:19, 59, 83` |
| 唯一转换点 | `LocationManager.handlePlatformLocation()`，即**应用定位包装层**，不在 `LocationForegroundService` | `LocationManager.java:283` |
| 调用代码 | `synchronized (this.coordinateConverter) { latLngConvert = this.coordinateConverter.from(CoordinateConverter.CoordType.GPS).coord(new LatLng(lat, lon)).convert(); }` | `:282-284` |
| 输入坐标系 | 入参是系统 `Location`（WGS-84） | `:283` |
| 输出坐标系 | GCJ-02；失败置 `-1005 定位坐标转换失败` 并丢弃该点 | `:286-290`，日志 `:344` |
| 反向转换 | 全仓无 GCJ02→WGS84 实现 | grep `CoordType` 仅命中 `:283` |
| 上传时再转换 | 无，仅数值格式化 | `CampusRunUploadRepositoryKt.java:162` |

### 围栏 / 打卡点坐标系判定

- 围栏由服务端下发为 `CampusGeoPoint(latitude, longitude)` 列表（`CampusGeoPoint.java:9-12`），`LocalRunFence` 直接用这些点构造 `FenceCoordinate` 多边形，**不做任何坐标变换**（`LocalRunFence.java:37-45`）。
- 判定时直接把 `AppLocation.getLatitude()/getLongitude()`（已转成 GCJ-02）传入同一个多边形（`LocationForegroundService.java:6298` → `LocalRunFence.check(double,double,long)` `LocalRunFence.java:52-54`）。
- ⇒ **围栏/打卡点与 AppLocation 同处 GCJ-02 空间**（服务端按高德底图坐标下发）。
- 旁证：轨迹回放解析器把 `gcjLatitude / gcjLongitude` 与 `latitude / lng` 视为等价键（`CampusRunTrackPayloadParserKt.java:30-31`）。

> Hook 影响：若在 `handlePlatformLocation` 之前（系统 `LocationListener.onLocationChanged`）注入，必须给 **WGS-84** 数值，让应用自己转成 GCJ-02；若在 `handlePlatformLocation` 之后（`AppLocation` 构造 / `_locationFlow`）注入，则必须直接给 **GCJ-02**，否则会偏远约 300–700 m。

---

## 4. `com.example.xyp.location.LocationForegroundService`

### 4.1 `handlePlatformLocation` 的归属修正

`handlePlatformLocation` **不在** `LocationForegroundService`，而在 `com.example.xyp.location.LocationManager`：
- 签名（`[字节码]`）：`private final void handlePlatformLocation(Landroid/location/Location;)V`
- 出处：`LocationManager.java:274`；dex 桥 `LocationManager.access$handlePlatformLocation`（classes3.dex `0x405e0c`）

服务侧的定位消费入口是 Flow 收集器 `LocationForegroundService$startRuntimeCollectors$6$1#emit(AppLocation, Continuation)`（`LocationForegroundService.java:2578-2615`，注册于 `:2991-2994`）。完整顺序（`:2615-2800`）：
1. `appLocation == null` 直接返回；
2. **mock 分支**：`runtimeCheatMonitor.onLocationReceived`，且 `backendSessionEnabledForCurrentRun && state==RUNNING` 时 `recordDetectedViolation(SOFTWARE_CHEATING, "Android系统检测到模拟定位", {"detection":"MOCK_LOCATION"})`（`:2626-2640`）；
3. 非 mock：若 `RunState ∈ {RUNNING, PAUSED}` → `updateFenceCredit(appLocation)`（`:2649`）；
4. `runtimeCheatMonitor.onLocationReceived(appLocation)`（`:2656`）；
5. `currentCadence = stepSensorManager.getCurrentCadence()`（`:2780`）；
6. `trackRecorder.onLocationReceived(appLocation, callback)`（`:2783`）→ 回调 `emit$lambda$1$lambda$0` → `enqueuePoint`（`:2969-2978`）。

> `[JADX 反编译缺陷提示]` `:2777` 与 `:2783` 的条件被 JADX 写反（`if (runtimeCheatMonitor2 != null || ...)` / `if (trackRecorder == null && trackRecorder.onLocationReceived(...))`）。`[字节码]` 实为 `if (monitor != null && monitor.getStepSensorManager() != null)`（classes3.dex `0x3fb276: if-eqz v2 → 跳 0x3fb292`）与 `if (trackRecorder != null && trackRecorder.onLocationReceived(...))`（`0x3fb29c: if-eqz v2 → 跳 0x3fb2ba`）。以字节码为准。

### 4.2 `startForegroundLocation` 完整签名（12 参）

```java
// LocationForegroundService.java:991
private final void startForegroundLocation(boolean enableFaceVerification, String runLabel, String runType,
        boolean backendSessionEnabled, Long planId, Long activityId, Long fenceId,
        boolean distanceCountingEnabled, boolean deferUntilFace,
        FaceCheckManager.Policy facePolicy, List<Double> faceCheckDistanceWindowsMeters,
        Double selectedTargetDistanceMeters)
```

定位启动顺序：
1. `startForeground(1001, buildNotification(...))`（`:1059`）
2. `locationManager.startLocation(null, false, true)`（`:1061`，返回值 `z2` 传入后台协程）
3. 若 `!backendSessionEnabled`（本地自由跑）：`beginLocalTracking(...)` → `startRuntimeCollectors()` → return（`:1062-1068`）
   - `beginLocalTracking` 内 `trackRecorder.startRun()`（`:3538`）、`runtimeCheatMonitor.startMonitoring()` + `onRunStarted(...)`（`:3550-3555`）
4. 否则：`launch(Dispatchers.IO) { C07381(...) }`（`:1071`，内含 `awaitRunStartLocation` → `prepare$app_release` → …）
5. `startRuntimeCollectors()`（`:1073`，7 个协程：PauseBudget / locationErrorFlow / track+cadence combine / monitorState / speedAnomaly / recordingLocations / ticker）

服务 `onCreate` 中对象创建顺序：`new LocationManager(this)`（`:723`）→ `new TrackRecorder(this)`（`:724`）→ `new RuntimeCheatMonitor(this)`（`:726`）→ `runtimeCheatMonitor.getStepSensorManager().start()`（`:730-732`）→ `new CampusRunCoreManager(this)`（`:734`）。**注意 StepSensorManager 在服务创建时就注册传感器，早于 any run。**

### 4.3 `awaitRunStartLocation` 逻辑（50 m 精度门槛 + 45 s 超时）

```java
// LocationForegroundService.java:1264
objAwaitRunStartLocation = RunStartLocationKt.awaitRunStartLocation(locationFlow, LocationManager.FIRST_FIX_TIMEOUT_MILLIS, this);
```
- 实现：`RunStartLocationKt.awaitRunStartLocation(Flow<AppLocation>, long timeoutMillis, Continuation)`（`RunStartLocationKt.java:42`），语义 = `withTimeoutOrNull(timeout) { flow.filterNotNull().first { 谓词 } }`（`:64-77`）。
- 谓词（`RunStartLocationKt$awaitRunStartLocation$fix$1.java:81-87`）：
```java
if (!appLocation.isSatelliteFix() || appLocation.isMock() || Float.isInfinite(accuracy)
        || Float.isNaN(accuracy) || accuracy <= 0.0f) return false;   // :81
bestAccuracy = min(bestAccuracy, accuracy);                            // :86
return accuracy <= 50.0f;                                              // :87 ← 50 m 门槛
```
- 超时值：`LocationManager.FIRST_FIX_TIMEOUT_MILLIS = 45000`（`LocationManager.java:46`），同时存在 `FIRST_FIX_TIMEOUT_SECONDS = 45`（`:47`）。
- 结果三分类 + 诊断（`LocationForegroundService.java:1282-1296`）：`fix != null → "ready"`、`bestAccuracy != null → "insufficient_accuracy"`、否则 `"no_satellite_fix"`；附 `waitMs`、`bestAccuracyMeters`。
- 失败文案（`:1297-1320`）：「45 秒内卫星定位精度不足，最佳约 N 米…」/ `firstFixFailureMessage()`；失败即 `failRunStart(...)`，后台会话不创建。
- 数据结构：`RunStartLocation(fix: AppLocation?, bestAccuracyMeters: Float?)`（`RunStartLocation.java:10-13`）；`fix` 的 lat/lon/accuracy 直接进入 `CampusRunPrepareCommand`（`LocationForegroundService.java:1380-1388`）。
- 预热期同族逻辑：`AppLocationFix` 门槛 `accuracy ≤ MAX_PRECISE_ACCURACY_METERS = 50.0f`、数据龄 `≤ 15000 ms`（`AppLocationFix.java:11-12`）。

> Hook 要点：`locationFlow` 是 `StateFlow`。只要在服务 `startLocation()` 之后、`awaitRunStartLocation` 收集之前把一条 `source=SATELLITE && !isMock && accuracy<=50` 的 `AppLocation` 塞进 `_locationFlow`，`StateFlow` 会立刻回放该值 ⇒ **起点定位 0 等待立即就绪**。

### 4.4 12 个（实为 19 个）EXTRA 常量与 4 个 ACTION

`[字节码/源码]` 常量全部声明于 `LocationForegroundService.java:172-194`（`public static final String`）：

| 常量 | 字符串值 | 读取类型（唯一读取点） |
|---|---|---|
| `ACTION_CONFIRM_PRE_RUN_FACE` | `com.example.xyp.action.CONFIRM_PRE_RUN_FACE` | —（`onStartCommand` case `:2087078420`） |
| `ACTION_FACE_RESULT` | `com.example.xyp.action.FACE_RESULT` | —（case `:627766871`） |
| **`ACTION_START`** | `com.example.xyp.action.START_LOCATION_FOREGROUND` | —（case `:138231976`，`:796`） |
| `ACTION_STOP` | `com.example.xyp.action.STOP_LOCATION_FOREGROUND` | —（`onStartCommand` `:779`） |
| `EXTRA_ACTIVITY_ID` | `extra_activity_id` | `Long` via `longExtraOrNull`（`:822`） |
| `EXTRA_BACKEND_SESSION_ENABLED` | `extra_backend_session_enabled` | `boolean`，默认 `true`（`:820`） |
| `EXTRA_DEFER_UNTIL_FACE` | `extra_defer_until_face` | `boolean`，默认 `false`（`:824`） |
| `EXTRA_DISTANCE_COUNTING_ENABLED` | `extra_distance_counting_enabled` | `boolean`，默认 `(fenceId == null)`（`:823`） |
| **`EXTRA_FACE_CHECK_DISTANCE_WINDOWS_METERS`** | `extra_face_check_distance_windows_meters` | `double[]`（`:827`） |
| `EXTRA_FACE_COMPARISON_COMPLETED` | `extra_face_comparison_completed` | `boolean`，默认 `false`（`:868`） |
| `EXTRA_FACE_EVIDENCE_PHOTO_PATH` | `extra_face_evidence_photo_path` | `String`（`:868`） |
| `EXTRA_FACE_FIRST_DELAY_MS` | `extra_face_first_delay_ms` | `long`（`:826`） |
| `EXTRA_FACE_INTERVAL_MS` | `extra_face_interval_ms` | `long`（`:826`） |
| `EXTRA_FACE_MAX_RETRIES` | `extra_face_max_retries` | `int`，默认 `2`（`:826`） |
| `EXTRA_FACE_POLICY_ENABLED` | `extra_face_policy_enabled` | `boolean`，默认 `true`（`:826`） |
| `EXTRA_FACE_RESULT_PASSED` | `extra_face_result_passed` | `boolean`，默认 `false`（`:868`） |
| `EXTRA_FACE_RETRY_COOLDOWN_MS` | `extra_face_retry_cooldown_ms` | `long`（`:826`） |
| `EXTRA_FACE_VERIFICATION` | `extra_face_verification` | `boolean`，默认 `true`（`:800`） |
| `EXTRA_FENCE_ID` | `extra_fence_id` | `Long` via `longExtraOrNull`（`:799`） |
| **`EXTRA_PLAN_ID`** | `extra_plan_id` | `Long` via `longExtraOrNull`（`:821`） |
| `EXTRA_RUN_LABEL` | `extra_run_label` | `String`（`:801`） |
| `EXTRA_RUN_TYPE` | `extra_run_type` | `String`（`:811`） |
| **`EXTRA_TARGET_DISTANCE_METERS`** | `extra_target_distance_meters` | `double`，NaN/≤0 视为 null（`:844-847`） |

`longExtraOrNull(Intent, String)`：`getLongExtra(str, -1)`，`> 0` 才返回，否则 `null`（`LocationForegroundServiceKt.java:17-23`）。

发布侧参照（可直接照抄入参）：`RunScreenKt.java:1529-1553`。

---

## 5. TrackRecorder 与质量门（RunLocationGate）

### 5.1 `TrackRecorder`（`com.example.xyp.location.TrackRecorder`）

| 项 | 签名 / 位置 |
|---|---|
| 类 | `public final class TrackRecorder`（`TrackRecorder.java:62`），`public TrackRecorder(Context)`（`:130`） |
| **入口方法** | `public final synchronized boolean onLocationReceived(AppLocation location, Function2<? super TrackPoint, ? super Boolean, Unit> onPointRecorded)`（`:560`） |
| 默认参桥 | `onLocationReceived$default(TrackRecorder, AppLocation, Function2, int, Object)`（`:551-556`） |
| 生成 TrackPoint | `new TrackPoint(location.getLatitude(), location.getLongitude(), max(now, lastTs+1), location.getSpeed(), location.getAccuracy())`（`:581-582`） |
| **距离累计** | `this.routeDistance.record(trackPoint2)`（`:584`）；实现在 `RunRouteDistance.record(TrackPoint)`（`RunRouteDistance.java:58-72`）：`recordedMeters += d`，且 `if (creditGate.shouldAccumulateNextSegment()) creditedMeters += d` |
| 距离门 | `DistanceAccumulationGate`（`DistanceAccumulationGate.java:47-56`）：`isEnabled=false` 恒 false；首次 `needsInsideBaseline=true` 时消耗一次，返回 false，之后 true |
| 质量判定 | `RunLocationGate.qualityDecision(accuracy, isSatelliteFix(), !isMock(), hasWeakSatelliteSignal())`（`TrackRecorder.java:589`）——**只看结果决定 metrics 标签与是否 `checkSpeedAnomaly`，不拒绝点、不回退距离**（`:589-601`） |
| metrics 标签 | `BASELINE / CREDIT_DISABLED / CREDITED_LOW_ACCURACY / CREDITED`（`:593-600`） |
| 回调 | `onPointRecorded.invoke(trackPoint2, Boolean.valueOf(distanceAccumulationGate.getIsEnabled()))`（`:625`） |
| 速度跳变 | `SPEED_JUMP_THRESHOLD = 8.0d`；`|speed - 近 10 点均值| > 8 且均值 > 0.5` 才产生 `SpeedAnomalyEvent`（`TrackRecorder.java:64, 755-777`） |
| 其他 | `startRun()`（`:253`）、`restoreRun(...)`（`:358`）、`pauseRun/resumeRun`（`:471/486`）、`setDistanceCountingEnabled(boolean)`（`:505`）、`stopRun()`（`:528`） |

### 5.2 `RunLocationGate`（`com.example.xyp.location.RunLocationGate`，`object`/单例）

`RunLocationGate.java:15-22` 定义 8 个阈值；两个方法：

```java
// RunLocationGate.java:31-42
public final RunLocationDecision.Reject qualityDecision(float accuracyMeters, boolean sourceAccepted, boolean trusted, boolean weakGps) {
    if (!finite || accuracyMeters <= 0) return new Reject(INVALID_ACCURACY);
    if (accuracyMeters > 30.0f)        return new Reject(INACCURATE);      // 30 m
    if (sourceAccepted && trusted)     return null;
    return new Reject(UNTRUSTED_SOURCE);
}
// 注意：第 4 参 weakGps 在函数体内从未使用。

// RunLocationGate.java:44-63
public final RunLocationDecision segmentDecision(double distanceMeters, long elapsedMillis,
        float currentAccuracyMeters, float previousAccuracyMeters) {
    if (elapsed <= 0 || !finite || distance < 0) return Reject(INVALID_TIME);
    if (d > 8.0d)  return RecordWithoutDistance(IMPLAUSIBLE_SPEED);        // 8 m/s
    if (isLongGap(elapsed) && (elapsed > 30000 || 精度非法 || 当前/上一点 > 12 m || d > 5 m/s)) return Rebaseline;
    if (distance < coerceIn(max(精度)*0.35, 2.0, 8.0)) return Reject(GPS_JITTER);
    return Accumulate;
}
```

**`[字节码]` `segmentDecision`（及其默认参桥 `segmentDecision$default`）在 5 个 dex 中零调用点**：
```
for f in classes*.dex: dexdump -d $f | grep -c 'RunLocationGate;.segmentDecision' → 只有 classes3.dex:1（该命中是 segmentDecision$default 内部对 segmentDecision 的自调用）
grep -c 'segmentDecision$default' → classes3.dex:2（声明 + 内部调用），其余 dex:0；无任何 invoke 指向 $default
grep 'RunLocationGate;.isLongGap' → classes3.dex:1（segmentDecision 内部）
```
⇒ **v1.7.11 中「速度 >8 m/s 不计距离」与「抖动阈值」这套逻辑是死代码**，实际距离累计在 `RunRouteDistance.record` 内**无条件**执行（只受 `creditGate` 的围栏开关影响）。详见 §8 的核对表。

---

## 6. 传感器注入点

### 6.1 `com.example.xyp.util.StepSensorManager`

| 项 | 值 | 证据 |
|---|---|---|
| 类 | `public final class StepSensorManager implements SensorEventListener2` | `StepSensorManager.java:45` |
| SensorManager 来源 | `context.getApplicationContext().getSystemService("sensor")`（**应用 context 的系统服务**） | `:76` |
| 注册的传感器 | `TYPE_STEP_COUNTER = 19`（`getDefaultSensor(19)`，`:79`）与 `TYPE_STEP_DETECTOR = 18`（`getDefaultSensor(18)`，`:80`） | `:79-80` |
| 注册调用 | `sensorManager.registerListener(this, sensor, 3, 0, this.mainHandler)`（samplingPeriodUs=3=SENSOR_DELAY_NORMAL、maxReportLatencyUs=0、主线程 Handler）；返回值 false 时只 log | `:129-143`，关键行 `:135` |
| start/stop | `public final synchronized void start()`（`:116`，注册 + `reset()`）、`stop()`（`:145`，`unregisterListener(this)`） | `:116-176` |
| **onSensorChanged** | `public synchronized void onSensorChanged(SensorEvent event)` | `:331` |
| 事件→tracker 分发 | `timeMs = event.timestamp / 1_000_000`（`<=0` 时 -1）；`value = event.values[0]`；`receivedAtMs = SystemClock.elapsedRealtime()`；`type==18 → tracker.onDetector(timeMs, value, receivedAtMs)`（`:349`）；`type==19 → tracker.onCounter(timeMs, value, receivedAtMs)`（`:351`）；随后 `publishSnapshot()` | `:331-356` |
| 快照 | `publishSnapshot()`（`:358-374`，另见 `LocationForegroundService` 侧的 combine `:2329`）→ `_cadenceFlow.setValue(snapshot.cadence.stepsPerMinute)`（`:362`）、`cadenceLimitBreach`、`_cadenceAnomalyFlow` |
| **出口 getter** | `getSessionStepCount():long`（`:376`）→ `tracker.snapshot(now).steps`；`hasReliableStepData():boolean`（`:380`）= `isListening && isRunActive && sensorRegistered && sensorResponded`；`getCurrentCadence():int`（`:384`）；`getStepEvidence():Map<String,String>`（`:388`，`stepAlgorithmVersion = "dual-sensor-v4"` 等 14 个字段） |
| 附带 | `onFlushCompleted(Sensor)`（`:319`）、`flushPendingEvents()`（`:313`，`sensorManager.flush(this)` + 1500 ms 超时） |

**`RunStepTracker` 分发方法签名**（`com.example.xyp.util.RunStepTracker`）：
```java
public final synchronized void onDetector(long timeMs, float value, long receivedAtMs)   // RunStepTracker.java:306
public final synchronized void onCounter (long timeMs, float value, long receivedAtMs)   // :338
public final synchronized RunStepSnapshot snapshot(long nowMs)                            // :398
private final boolean validTime(long timeMs, long receivedAtMs) { return timeMs >= 0 && timeMs <= receivedAtMs; } // :45
```
- 计数器校验：`value` 必须为非负有限数、能无损转 `long`、且 `timeMs >= lastCounterEventMs`，步数不得回退（否则 `counterResets++` 并重置基线）；检测器要求 `|value - round(value)| <= 0.001`（`:482-492`）。
- `staleAfterMs`：有 detector 时 3000 ms，否则 `COUNTER_STALE_AFTER_MS = 12000`（`:21, 264-269`）。
- 步频合成：`snapshot()`（`:398-478`）优先用 counter 通道（若 counter 新鲜且与 detector 相差 ≤20%），否则 detector 通道；来源标记 `step_counter / step_detector / unavailable`（`:465-472`）。
- `CadenceEstimator`：窗口 8000 ms、最小跨度 1200 ms、最小步数差 3、最大 240 spm、平滑权重 0.4（`CadenceEstimator.java:38-39`），`addSample(timestampMs, totalSteps)`（`:106-138`）→ `stepsPerMinute = round(totalSteps*60000/duration)` 并夹到 `[0, 240]`。

### 6.2 `com.example.xyp.util.GyroscopeManager`

| 项 | 值 | 证据 |
|---|---|---|
| 类 | `public final class GyroscopeManager implements SensorEventListener` | `GyroscopeManager.java:28` |
| SensorManager 来源 | `context.getApplicationContext().getSystemService("sensor")`（同上，应用 context） | `:53` |
| 注册传感器 | `TYPE_GYROSCOPE = 4`（`getDefaultSensor(4)`） | `:56` |
| 注册调用 | `sensorManager.registerListener(this, sensor, 3)`（3 参重载，默认主线程） | `:345` |
| start/stop | `start()`（`:331`）、`stop()`（`:354`）、`reset()`（`:369`） | — |
| **onSensorChanged** | `public void onSensorChanged(SensorEvent event)`，仅处理 `event.sensor.getType()==4` | `:391` |
| 计算 | `values[0..2]` → `magnitude = sqrt(x²+y²+z²)`；`isShaking = magnitude > calculateThreshold(sensitivity)`，`shakeCount++`；写入 `_gyroDataFlow`（`GyroData`）并 `dataWindow.add(GyroSample)` | `:392-410` |
| 窗口结构 | `private final List<GyroSample> dataWindow`（`:36`），`GyroSample(x,y,z,magnitude,timestamp)`（`:220-226`），`WINDOW_MS = 15000`（`:33`），`trimWindow(now)` 移除 `now - ts > 15000` 的样本（`:420-428`）；`getWindowSamples()`（`:378`）返回快照 |
| 阈值 | `calculateThreshold(level) = 32.5f - coerceIn(level,1,10)*2.5f`，默认 `sensitivity=5` → **20.0**（`:68-70, 61`）；`getCurrentThreshold()`（`:82`） |
| 出口 | `getGyroDataFlow():StateFlow<GyroData>`（`:64`）、`getShakeCount():int`（`:386`）、`isSupported()`（`:327`） |

### 6.3 两者使用的 SensorManager

均为**应用进程的系统 SensorManager**（`getApplicationContext().getSystemService("sensor")`），非高德/自研服务：
- `StepSensorManager.java:76`
- `GyroscopeManager.java:53`

所有者与生命周期：`RuntimeCheatMonitor` 构造时创建两者（`RuntimeCheatMonitor.java:110-111`，字段 `:50, :56`），`startMonitoring()` 中同时 `gyroscopeManager.start()` + `stepSensorManager.start()`（`:580-581`）；服务 `onCreate` 额外提前 `stepSensorManager.start()`（`LocationForegroundService.java:730-732`）。

### 6.4 `cadenceSpm` 从 CadenceEstimator 到 `enqueuePoint` 的完整传递链

```
SensorEvent(type=19, values[0]=累计步数)
  → StepSensorManager.onSensorChanged(SensorEvent)                            StepSensorManager.java:331
    → timeMs = event.timestamp/1e6, receivedAtMs = SystemClock.elapsedRealtime()   :340-347
    → RunStepTracker.onCounter(timeMs, value, receivedAtMs)                   :351  (RunStepTracker.java:338)
      → CadenceEstimator.addSample(timeMs, counterCadenceSteps)               RunStepTracker.java:376 (CadenceEstimator.java:106)
    → StepSensorManager.publishSnapshot()                                     :356, 358
      → _cadenceFlow.setValue(snapshot.cadence.stepsPerMinute)                :362
      → getCurrentCadence() = tracker.snapshot(now).cadence.stepsPerMinute     :384
  → LocationForegroundService$startRuntimeCollectors$6$1.emit(AppLocation)    LocationForegroundService.java:2615
    → currentCadence = stepSensorManager.getCurrentCadence()                  :2780
    → TrackRecorder.onLocationReceived(appLocation, callback)                 :2783
      → callback.invoke(point, eligibleForCredit)                             TrackRecorder.java:625
        → emit$lambda$1$lambda$0(service, cadence, point, eligible)           LocationForegroundService.java:2969
          → CampusRunCoreManager.enqueuePoint(...)                            :2977
```

**`enqueuePoint` 完整签名**（`com.example.xyp.network.campus.run.CampusRunCoreManager`）：
```java
// CampusRunCoreManager.java:7828
public final boolean enqueuePoint(final double latitude, final double longitude,
        final double speedMetersPerSecond, final double accuracyMeters,
        final int cadenceStepsPerMinute, final long timestamp, final String eventType,
        final boolean eligibleForCredit, final String expectedClientSessionId,
        final Double recordedDistanceMeters, final Double creditedDistanceMeters)
// 描述符：(DDDDIJLjava/lang/String;ZLjava/lang/String;Ljava/lang/Double;Ljava/lang/Double;)Z
```
- 实际入队（`enqueuePoint$lambda$92`，`:7839-7872`）：`new CampusPersistedTrackPoint(nextSequence, lat, lon, speed, accuracy, cadenceSpm, timestamp, eventType, Boolean(eligibleForCredit))`（`:7845-7846`）；会话 id 不匹配则整点丢弃（`:7844-7846`）；`localDistanceMeters = max(credited, state.localDistanceMeters)`、`localRecordedDistanceMeters = max(recorded, …)`（`:7849-7860`）。
- 调用侧常量：`eventType = "LOCATION_UPDATE"`、`eligibleForCredit = distanceAccumulationGate.isEnabled`（`LocationForegroundService.java:2977`）。

---

## 7. 推荐 hook 方案

### 7.1 假 Location 注入：三种层次对比

| 方案 | hook 目标 | 优点 | 缺点 / 风险 |
|---|---|---|---|
| **A（推荐）** | `com.example.xyp.location.LocationManager#handlePlatformLocation(android.location.Location)` — 替换入参 | 一次覆盖全部 12 字段组装、WGS84→GCJ02、`source=SATELLITE`、`isMock=false`、`_locationFlow`+`recordingBuffer` 分发；`recordEveryFix=true` 时时间戳自动取真实系统时钟；应用完全「自己算出」轨迹 | 必须是 **WGS-84** 输入；`receivedAt` 不可伪造（需回放历史时间时另行 hook）；`running` 必须为 true（`startLocation` 之后） |
| B | `com.example.xyp.location.LocationManager$locationListener$1#onLocationChanged(Landroid/location/Location;)` | 比 A 更上游，等价效果 | 依赖内部类名（`$locationListener$1` 由 Kotlin/混淆决定，虽然当前稳定）；仍需 `isValidPlatformLocation` 通过 |
| C | `android.location.LocationManager#requestLocationUpdates(String,long,float,LocationListener,Looper)` — 捕获 listener 并**不注册**，自行 1 Hz 调 `listener.onLocationChanged(fakeLocation)` | 完全离线，不受真实 GPS 影响；`isMock` 自然为 false（自建 `new Location("gps")` 未调 `setMock`） | 影响进程内所有监听者；仍要过 A/B 之后的 `running`、`isValidPlatformLocation`；`RecordEveryFix` 判断照旧 |
| D（不推荐） | 直接 hook `AppLocation` 构造器 / `_locationFlow.setValue` | 坐标完全可控 | 必须自己产 GCJ-02；`recordingBuffer`、`GpsStatus`、`isMock` 都要自己补；且 `AppLocationWarmup` 与 `TrackRecorder` 之外的消费者（`updateFenceCredit` 等）依赖同一对象，容易漏 |
| E（**禁用**） | `LocationManager.addTestProvider/setTestProviderLocation` | 简单 | **会触发 `Location.isMock()=true`** → `AppLocation.isMock=true` → 直接判 SOFTWARE_CHEATING 并阻止起点定位 |

**推荐组合**：A + 在 `startLocation` 返回后立即 push 首帧（见 7.2）。

### 7.2 让 `awaitRunStartLocation` 立即拿到 ≤50 m 的 fix

1. hook `LocationManager#startLocation(AMap, boolean, boolean)`（公开方法，`:200`），在 after 阶段（`running=true` 已设，`:230`）把我们的首帧 `Location` 直接喂给 `handlePlatformLocation`（等价于内部 `onLocationChanged`）。
   - **驱动源**：真实 GPS 回调只是「天然 1 Hz 触发器」，室内可能完全不来回调，因此必须自建 1 Hz 主线程 ticker 反复调用 `handlePlatformLocation(fakeLocation)`；同时对真实回调做同一套替换（或直接吞掉），保证轨迹点只来自我们的模型，否则真假点混排会立刻拉高 `GpsQualityChecker.checkTeleport`（`GpsQualityChecker.java:243-266`）的速度。
   - 首帧要求：`provider="gps"`（→ `SATELLITE`）、`accuracy ≤ 50f`（建议 5–8 m，同时满足 `qualityDecision` 的 30 m）、`hasAccuracy()=true`（`:351-357`）、坐标合法（`:359-363`）、`speed ≥ 0` 且有限、`time > 0`、`elapsedRealtimeNanos` 合理。
2. 因为 `locationFlow` 是 `StateFlow`（`LocationManager.java:84-86`），`awaitRunStartLocation` 的 `filterNotNull().first{}` 会立刻拿到该值 ⇒ 起点定位 0 延迟；同时 `bestAccuracy` 会被记为我们的精度（用于诊断字段）。
3. `satellitesUsedInFix`：注入帧若走 A，该字段取自**真实 GNSS 回调**（`LocationManager.java:317`）。室内可能为 `null` → `hasWeakSatelliteSignal()=false`（`AppLocation.java:187-190`），且 `qualityDecision` 第 4 参 `weakGps` 根本没用到（`RunLocationGate.java:31-42`）⇒ 不影响任何门。若要 `GpsStatus` 界面好看，额外 hook `LocationManager$gnssStatusCallback$1#onSatelliteStatusChanged` 或 `_gpsStatus` 即可（非必需）。
4. 若担心 `startLocation` 因「系统定位开关 / 精确权限 / gps provider」返回 false（`-1001/-1003/-1004`），额外 hook `LocationManager#startLocation` 直接返回 true（或 hook `LocationManagerCompat.isLocationEnabled` / `hasFineLocationPermission`）。

### 7.3 `isMock` 检测到底在哪一层

**只有一层：平台 `Location.isMock()`**，在应用包装层读取一次后，全下游只看这个布尔值。

| 环节 | 位置 | 行为 |
|---|---|---|
| 读取 | `LocationManager.java:317` → `LocationCompat.isMock(location)`（`androidx/core/location/LocationCompat.java:231-236` → API31+ `Location.isMock()`，低版本 `isFromMockProvider()`） | 唯一的真伪判定 |
| 采集层报错 | `LocationManager.java:318-320` → `setError(-1006, "检测到模拟定位")`（不阻断，仅置 error flow） | 影响 `firstFixFailureMessage()` 文案 |
| 起点定位过滤 | `RunStartLocationKt$awaitRunStartLocation$fix$1.java:81`（`appLocation.isMock()` → 谓词 false） | **mock 点永远无法作为起点** |
| 预热过滤 | `AppLocationWarmup.java:262-264`（mock 直接置 `-1006` 并 return） | UI 提示 |
| 服务主流程 | `LocationForegroundService.java:2626-2640` | `recordDetectedViolation(SOFTWARE_CHEATING, "Android系统检测到模拟定位")`，且**不进入** `trackRecorder.onLocationReceived` ⇒ 不计点、不累计距离 |
| 防作弊监控 | `RuntimeCheatMonitor.java:623-626` | `CheatEvent(MOCK_LOCATION, severity 10)` 并 `updateSuspicionLevel()` |
| 质量门信任位 | `TrackRecorder.java:589`（`trusted = !isMock`）、`RunFenceViolationPolicy.java:41` | `qualityDecision` 返回 `UNTRUSTED_SOURCE` |
| `AppLocationWarmup` 之外的判据 | 无 root/VPN/模拟器检测挂在定位链路上（`RuntimeCheatMonitor` 内无 root/vpn 分支） | — |

**注入方式是否会触发 `isMock` 检测**：
- ✅ 方案 A/B/C：自建 `new Location("gps")` 且**从不调用** `setMock(true)`/不通过 test provider → `Location.isMock()` 默认 false → 全链路视为真实定位。
- ❌ 方案 E（`addTestProvider` + `setTestProviderLocation`）：系统会把该 `Location` 标记为 mock（API 31+ `Location.isMock()==true`；低版本 `isFromMockProvider()==true`）→ 必然在上表 5 处被拦。
- ⚠️ 若在 `handlePlatformLocation` **之后**注入（方案 D），则 `isMock` 由我们自己写死 false，连读取点都不经过——但会跳过 `_locationErrorFlow` 的清理（`:331-333`），无实际影响。

### 7.4 喂 TYPE_STEP_COUNTER / TYPE_STEP_DETECTOR 假事件

| 方案 | 做法 | 评估 |
|---|---|---|
| **S1（推荐）** | hook `StepSensorManager#getSessionStepCount()J`、`#getCurrentCadence()I`、`#hasReliableStepData()Z`、`#getStepEvidence()Ljava/util/Map;` | 只需 4 个纯 getter，无锁无副作用；返回一条随时间线性增长的步数 + 与配速自洽的 cadence；`getStepEvidence()` 里 `stepCounterRegistered/stepDetectorRegistered/stepDataReliable` 一并给 true/合适的值。**注意**：`_cadenceFlow`（UI 用）不会同步，需要时再 hook `StepSensorManager#getCadenceFlow()` 或 `_cadenceFlow.setValue` |
| S2 | hook `RunStepTracker#onCounter(JFJ)V` / `#onDetector(JFJ)V`，由自己的 1 Hz timer 调用真实 tracker 实例 | 仿真度最高（内部 `intervals`、`counterResets`、CV 都自洽，200 米规则的 `stepEvidence` 全对）。**前提**：`hasCounter/hasDetector` 为 true（`RunStepTracker.java:25-30`，由 `StepSensorManager.reset()` 按 `registeredTypes` 构造，`:180`）。设备无计步传感器时必须同时把自己的 tracker 实例字段改写，或 hook `reset()`。时间参数必须 `0 <= timeMs <= receivedAtMs`（`:45`），且步数单调不减、为整数 |
| S3 | hook `android.hardware.SensorManager#registerListener` 换 listener | 最 Hack，`SensorEvent` 在 API 21+ 私有构造、字段 final，需要反射/Unsafe 构造；且 `registerListener` 有 5 个重载。不推荐 |
| S4（禁用） | hook `SensorManager` 的 `getDefaultSensor` 返回 null | 会让 `isSupported()=false`，`hasReliableStepData()=false`，反而更容易被 200 米规则判异常 |

**假步数与 200 米防作弊的自洽要求**（`FiftyMeterAntiCheatGuard.java`，每段 200 m，连续 2 段窗口）：
- S1 `连续2段各用时 <32 秒` → veto（`FiftyMeterRule.java:34`）
- S2 `连续2段各步数 <40 步` → veto（`:35`）
- S3 `<24 秒`（`:36`）、S4 `16–36 秒且步数 ≤20 且用时 CV <8%`（`:85`）、S5 `28–60 秒且 0<步数<40 且步幅 >1.6 m`（`:89`）、S6 `48–88 秒且步数 <100 且相邻用时变化 >50%`（`:90`）
- ⇒ 推荐节奏：**每 200 m 用时 45–75 s、步数 45–90**（约 3.2–4.5 m/s、1.2–1.4 m/步），并把 `cadenceSpm` 保持在 150–180。
- 相关的 `FiftyMeterObservationGate`：`usableAccuracy(acc) = 0<acc<=30`（`FiftyMeterObservationGate.java:18-20`）、`continuous`：`1<=Δt<12001 ms && 0≤d≤100 m && d/Δt ≤ 60 m/s`（`:22-24`）——**伪造轨迹的逐点间隔与位移必须满足该门，否则 200 m 段连续性被重置**。

### 7.5 其它必须同步处理的反作弊面（避免注入后被判）

| 检测 | 位置 | 触发条件 | 应对 |
|---|---|---|---|
| `SPEED_ANOMALY` | `TrackRecorder.java:755-777` | `|v - 近10点均值| > 8` 且均值 > 0.5 m/s | 速度曲线平滑，不要瞬变 >8 m/s |
| `GPS_TELEPORT` | `GpsQualityChecker.java:243-266`（`TELEPORT_SPEED_MS = 30.0`，`:22`） | 相邻点折算速度 > `30 m/s`（且精度 ≤50 m 才走到该分支） | 每点间隔 1 s、位移 ≤ 30 m |
| `GPS_ACCURACY_DROP` | `GpsQualityChecker.java:221-222` | `accuracy > 50 m` | 精度恒定给 5–8 m |
| `SHAKE_DETECTED` | `RuntimeCheatMonitor.java:654-657`（阈值常量 `SHAKE_COUNT_THRESHOLD = 30`，`:41`） | `gyro.shakeCount > 30`（累计，非 15 s 窗口计数） | §0 P1：hook `GyroscopeManager#onSensorChanged` 为 no-op 或 `getShakeCount():int` → 0 |
| `CADENCE_ANOMALY` | `RuntimeCheatMonitor.java:658-663` | `cadenceLimitBreach != null`（短时步频 > 240 spm，`CadenceEstimator.java:130-138`） | 步频 ≤ 240（建议 150–180） |
| `SPEED_ANOMALY` 落违规 | `PaceAnomalyReportGate.java:53` | 速度 ≥ 8 m/s **且** 精度 ≤ 10 m 且 3 点 / 15 s 内且波动 ≤3 m/s，180 s 冷却 | 速度 < 8 m/s |
| **`HOOK`（Xposed）** | `AntiCheatManager.java:745-762`：`Class.forName("de.robv.android.xposed.XposedHelpers")` / `"de.robv.android.xposed.XposedBridge"`，命中即 HIGH(15) | 由 `LocationForegroundService$startEnvironmentGuard$1#invokeSuspend` 调 `AntiCheatManager.performFullCheck()`（`[字节码]` classes3.dex `0x3f90aa`），随后 `CampusEnvironmentGuard.blockingDetails(policy, details)`（`:3f9126`），HIGH 权重项直接阻断（`CampusEnvironmentGuard.java:101-113`）。仅在 `backendSessionEnabled && detectPolicy.enabled` 时执行（`LocationForegroundService.java:3669-3678`） | **必须** hook `AntiCheatManager#checkHookConfidence(List)` 返回 `DetectionConfidence.NONE`，或 hook `performFullCheck()` 返回一个干净的 `CheatCheckResult`（`AntiCheatManager.java:419`）。LSPosed 隐藏 API 通常已屏蔽这两个 Class.forName，但不可依赖 |
| `ROOT/MAGISK/EMULATOR/DUAL_APP/VPN/PROXY` | `AntiCheatManager.java:425-517`、`checkEmulatorConfidence :518`、`checkDualAppConfidence :617`、`checkVpnConfidence :835`、`checkProxyConfidence :866` | 文件/su/Magisk 目录存在等 | 同上：整体 hook `performFullCheck()` 最省事 |

---

## 8. 对现有报告结论的核对（✅ / ❌ / 偏差）

| # | 报告结论 | 判定 | 依据 |
|---|---|---|---|
| 1 | 定位采集 12 字段、无海拔 | ✅ | `AppLocation` 恰为 12 字段（`AppLocation.java:14-25`）；`com/example/xyp` 内 `getAltitude / getVerticalAccuracy / hasAltitude` 零命中；上传 DTO 也只有 8 字段（`CampusRunUploadRepositoryKt.java:162`）。补充两点报告未写：① 12 字段里有 `receivedAt`（`RunLocationClockSnapshot`），② 平台 `elapsedRealtimeNanos` 赋值后**无人读取** |
| 2 | GPS 1Hz、`includeNetworkProvider=false` | ✅ | `requestLocationUpdates("gps", 1000L, 0.0f, listener, mainLooper)`（`LocationManager.java:231`）；跑步两个调用点均传 `false`（`LocationForegroundService.java:1061, 4864`）。**偏差补充**：`recordEveryFix=true` 使 `LocationManager.java:280` 的 1 Hz 去重完全旁路，实际频率 = 系统 GPS 回调频率；1 Hz 只是 `requestLocationUpdates` 的**期望**间隔，不是硬保证 |
| 3 | 质量门：精度 >30 m 丢弃 / 速度 >8 m/s 不计距离 / 抖动阈值 `max(精度)×0.35` 夹 `[2,8]` | ❌ 三条均不成立（代码存在但语义被误读） | ① `qualityDecision`（30 m）**确实被调用**（`TrackRecorder.java:589`），但**不丢弃点、不阻断距离**：`routeDistance.record(trackPoint2)` 与 `trackPoints.add` 都在它之前无条件执行（`:584, 587`），质量结果只决定 metrics 标签与是否调 `checkSpeedAnomaly`（`:589-601`）。② `segmentDecision`（8 m/s 与 `max(精度)×0.35` 抖动门）在全部 5 个 dex 中**零调用点**（见 §5.2 的 dexdump 统计），是死代码。③ 真实的距离门只有「围栏内外」：`DistanceAccumulationGate.isEnabled` ← `setDistanceCountingEnabled` ← `updateFenceCredit`（`LocationForegroundService.java:6298-6309`）。④ 真实生效的 30 m 门槛在 `FiftyMeterObservationGate.usableAccuracy`（`FiftyMeterObservationGate.java:18-20`），只影响 200 米段连续性，不影响单点入库。⑤ 报告表格中「最大跑步速度 8 m/s 超过只记录不计距离 `IMPLAUSIBLE_SPEED`」在 v1.7.11 不成立，见 ② |
| 4 | 起点定位 45 s 超时 / 50 m 精度门槛 | ✅ | 超时 `FIRST_FIX_TIMEOUT_MILLIS = 45000`（`LocationManager.java:46`）传入 `awaitRunStartLocation`（`LocationForegroundService.java:1264`）；门槛 `accuracy <= 50.0f`（`RunStartLocationKt$awaitRunStartLocation$fix$1.java:87`），并先要求 `isSatelliteFix && !isMock && 0 < accuracy < ∞`（`:81`）。补充：失败分三态 `ready / insufficient_accuracy / no_satellite_fix`，均写 RunDiagnostics（`LocationForegroundService.java:1282-1296`）；`AppLocationWarmup` 侧另有 50 m + 15 s 数据龄门槛（`AppLocationFix.java:11-12`） |

### 8.1 顺带发现的报告未覆盖点（与 hook 直接相关）

1. **`LocationForegroundService` 的 4 个 JADX 反编译缺陷**（`Work/jadx/sources` 中 `Method dump skipped`）：`C07371.invokeSuspend`（环境检测，`:3725`）、`C07361.invokeSuspend`（步频守卫，`:4208`）、`retryFrozenSettlement`（`:7207`）、`C07x.invokeSuspend`（`:7282`）。已用 `work/locfb`（同一 APK 的线性兜底反编译）核对 `startEnvironmentGuard` 逻辑，确认含 `AntiCheatManager.performFullCheck()`。
2. **JADX 条件反转**：`LocationForegroundService.java:2777` 与 `:2783` 两处 `if` 极性写反（见 §4.1），如果按 JADX 源码理解会误以为「trackRecorder 为 null 时才入队」；`[字节码]` 是正常非空判断。
3. **`RunFenceViolationPolicy.shouldReport` 也是死代码**（5 dex 中零调用），因此 `RunFenceViolationPolicy.java:41` 里对 `qualityDecision` 的另一次调用不生效；围栏违规实际上由 `updateFenceCredit` 自己 `recordDetectedViolation`（`LocationForegroundService.java:6321`）。
4. **`StepSensorManager.start()` 在服务 onCreate 即调用**（`LocationForegroundService.java:730-732`），早于 `startMonitoring()`（`:3550`）；`isRunActive` 由 `RuntimeCheatMonitor.onRunStarted()` → `setRunActive(true)`（`RuntimeCheatMonitor.java:597-600`）打开，因此 `hasReliableStepData()` 需要「已注册 + 已收到过事件 + run active」三者，硬造假步数时这三个内部布尔都要满足。
