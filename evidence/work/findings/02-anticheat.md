# 02 · 反作弊与传感器/摄像头采集（燃动青春 v1.7.11 / com.gscakids.campusrun.a8fe61b7491164303a149007e9fc17d05）

> 证据路径均相对于反编译源码根 `work/jadx/sources`，格式 `相对路径:行号`。
> 标注 `✱` 的取自 `work/core_fallback/sources`（JADX 主产物反编译失真时的字节码兜底），**两者冲突时以字节码为准**。

---

## 0. 前提：本版本只有离线跑链路，反作弊的上报出口因此大幅收窄

`CampusRunCoreManager` 的 14 参数构造函数最后一位是 `localRunsOnly`。Context 构造器用默认参数掩码 `9071` 调用合成构造器：

```java
// com/example/xyp/network/campus/run/CampusRunCoreManager.java:766
}, false, 9071, null);
```

掩码第 14 位（`8192`）被置位，而该位对应的默认值就是 `true`：

```java
// com/example/xyp/network/campus/run/CampusRunCoreManager.java:736
} : function3, (i & 8192) != 0 ? true : z);
```

即 `localRunsOnly == true` 是**硬编码默认值**。全仓只有两个构造点（`com/example/xyp/location/LocationForegroundService.java:735`、`com/campus/run/MainActivityKt.java:1054`），都走这个 Context 构造器，无人显式传 `false`。

### 0.1 `prepare()` 的分支

`com/example/xyp/network/campus/run/CampusRunCoreManager.java:1029-1085`（字节码 `✱CampusRunCoreManager.java:5557-5620`）：

```
config = offlineConfigurationProvider.invoke()
if (runType != "1") config = null          // ✱L135: r0 = r15(null)
if (config != null)                        // ← 只有 runType == "1"（阳光跑）会进来
    → buildOfflineRunState(...)            // 本地状态，无服务端场次
    → CampusRunNetworkGate.setRunning(true)
else if (localRunsOnly)                    // ← 恒为 true
    runType != "1" → Failure("该跑步模式暂未开放")
    runType == "1" → Failure("请先恢复或结束已有跑步记录" / "请先同步校园跑配置")
else                                        // ← 不可达
    sessionRepository.create(...)           // POST app/run/record
```

> ⚠️ JADX 主产物把 `:1031` 的条件**反了**（写成 `runType == "1" → config = null`），照抄会得出相反结论。旁证：`com/example/xyp/location/LocationForegroundService.java:1233` 明确只对 `runType == "1"` 加载离线配置，为 null 时报的正是 `"请先同步校园跑配置"`（`:1234`）。

| 模式 | runType | 实际结果 |
|---|---|---|
| 阳光跑 SUNSHINE | `"1"` | 走**离线/本地**链路，联网后 `POST app/run/record/submit` 补传 |
| 自由跑 FREE | `"0"` | `Failure("该跑步模式暂未开放")` |
| 活动跑 ACTIVITY | `"2"` | `Failure("该跑步模式暂未开放")` |

### 0.2 对反作弊的影响

| 影响面 | 说明 |
|---|---|
| 实时证据上报 | `flushEvidenceLocked` 不可达 → `POST app/run/record/evidence` 永不发出 |
| 人脸证据照片 | 同上 → `POST app/files?purpose=FACE` 永不发出（见 4.3 修正） |
| 轨迹/事件上传 | `flushLocked` 首行 `if (localRunsOnly \|\| isOfflineRun(state)) return Success`（`:9330`）→ `realtime/batch`、`realtime/event` 永不发出 |
| 在线结算 | `settleLocked` 首行 `if (localRunsOnly) return Failure("旧版跑步记录无法在本版本结算，运动数据已保留")`（`:8761`） |
| **唯一出口** | 跑完联网后 `POST app/run/record/submit`，违规证据内嵌在 `violations[]` 数组（见 6.5） |

三个守卫点互相印证，与网络层白名单 `CampusRunRecordRouteInterceptor` 只放行 `submit` / `list` / `{recordId}` / `evidence/{recordId}` 完全自洽——这是一次"在线跑 → 离线跑"的架构切换，旧链路代码保留但被双重封死。

`uploadRepository.reportBatch()` / `reportEvent()` 的全部调用点都在 `flushLocked` 内（`✱:3508`/`:3658`/`:3724`），`settlementRepository` 只在 `settleLocked` 内使用（`:8696`/`:8789`/`:9007`/`:9050`）。

---

## 1. 读取了哪些传感器、采样率与数据

| 传感器 | Sensor TYPE | 注册方式 | 代码证据 |
|---|---|---|---|
| 计步器（累计步数） | TYPE_STEP_COUNTER = 19 | `getDefaultSensor(19)`，`registerListener(this, sensor, 3, 0, mainHandler)`（rate=3 → SENSOR_DELAY_NORMAL） | `com/example/xyp/util/StepSensorManager.java:79`、`:135` |
| 步测器（单步事件） | TYPE_STEP_DETECTOR = 18 | 同上，rate=3 | `com/example/xyp/util/StepSensorManager.java:80`、`:135` |
| 陀螺仪 | TYPE_GYROSCOPE = 4 | `getDefaultSensor(4)`，`registerListener(this, sensor, 3)` | `com/example/xyp/util/GyroscopeManager.java:56`、`:345` |

- 陀螺仪读取三轴角速度 `event.values[0..2]`，计算合量 `sqrt(x²+y²+z²)`，超过阈值即计一次"抖动"，并写入 15 秒滑动窗口：
  `com/example/xyp/util/GyroscopeManager.java:398`（`boolean z = fSqrt > calculateThreshold(this.sensitivity)`）、`:33`（`WINDOW_MS = 15000`）、`:424`（窗口裁剪 `j - it.getTimestamp() > 15000`）。
- 抖动阈值 = `32.5f - sensitivity*2.5f`，默认灵敏度 5 → **20 rad/s**：`com/example/xyp/util/GyroscopeManager.java:68`、`:61`。
- 除上述三个传感器外，反编译代码中未发现加速度计、磁力计、旋转矢量（TYPE_ACCELEROMETER / TYPE_MAGNETIC_FIELD / TYPE_ROTATION_VECTOR）的直接读取；`AntiCheatManager` 只用 `getSensorList(-1).size()` 做"传感器数量异常"环境探测：`com/example/xyp/util/AntiCheatManager.java:590`。

---

## 2. 步数统计、步频计算、原始步数是否上报

- 双传感器融合在 `RunStepTracker`（算法版本串 `dual-sensor-v4`）：`com/example/xyp/util/RunStepTracker.java:40-42`，`:306`（`onDetector`）、`:338`（`onCounter`），`StepSensorManager` 按事件 type 分发：`com/example/xyp/util/StepSensorManager.java:352-356`。
- TYPE_STEP_COUNTER 用"累计值差分"累计本段步数（含计数器回绕/重置处理 `counterResets`）：`com/example/xyp/util/RunStepTracker.java:349-379`；TYPE_STEP_DETECTOR 按事件值取整加步：`:306-337`。
- 会话步数 = 恢复步数 + 各有效区间步数：`com/example/xyp/util/RunStepTracker.java:436-441`。
- 步频由 `CadenceEstimator` 计算：默认窗口 8000 ms、最小采样时长 1200 ms、最小步数增量 3、上限 240 spm、平滑系数 0.4：
  `com/example/xyp/util/CadenceEstimator.java:36`；公式 `round(Δsteps*60000/Δtms)` 并夹到 `[0, maximumCadence]`、再做指数平滑：`:118-124`；超上限即产出 `CadenceLimitBreach`：`:127-129`（`:136` 为构造点）。
- 另一套 200 米分段步频/步幅在 `RunCadenceGuard`：每 200 米取样一次，`cadence = 60000*steps/durationMs`，`stride = distance/steps`，超服务端策略阈值计异常次数：
  `com/example/xyp/util/RunCadenceGuard.java:21`（`SEGMENT_METERS = 200.0`）、`:52-58`、`:61-63`。
- 上报内容：
  - 每个轨迹点带 `cadenceSpm`：`com/example/xyp/network/campus/model/CampusTrackPointDto.java:17`；
  - 结算请求带 `stepCount`、`avgCadence`、`avgStride`：`com/example/xyp/network/campus/model/CampusRunSettlementRequest.java:15`、`:24`、`:60`；
  - 步数证据字典（仅用于事件/诊断 details，不是原始计数器值）：`com/example/xyp/util/StepSensorManager.java:391`（`stepSensorTotal`、`stepDetectorCadenceSpm`、`stepCounterCadenceSpm`、`stepUploadCadenceSpm`、`stepCadenceSource`、`stepRejectedEvents`、`stepCounterResets`）。
- 原始 TYPE_STEP_COUNTER 绝对值**不上报**（只上报会话差分 `stepCount` 与步频）。且客户端"总步频"证据在落库前被剔除，总步频由后端按轨迹+步数复核：
  `com/example/xyp/network/campus/run/CampusRunViolationEvidenceKt.java:303`（`withoutClientTotalCadenceEvidence`，键 `run-<recordId>-backend-cadence-total`）、`com/example/xyp/network/campus/run/CampusRunCoreManager.java:9525`。

---

## 3. 作弊检测规则清单（判定条件 → violationType）

### 3.1 服务端违规枚举（全量）

`com/example/xyp/network/campus/run/CampusRunViolationType.java:11-21`：

| 枚举 | code | 含义 | 客户端是否产出 |
|---|---|---|---|
| PROXY_RUNNING | 01 | 代跑 | 是（跑中人脸连续失败 10 次） |
| SUBSTITUTE_RUNNING | 02 | 替跑（他人代跑） | 否（仅后端） |
| TRANSPORT | 03 | 使用交通工具（200 米分段规则命中 S2~S6） | 是 |
| SOFTWARE_CHEATING | 04 | 软件作弊（模拟定位等） | 是 |
| MISSING_CHECKPOINT | 05 | 缺少必经打卡点 | 是（结算无效原因） |
| INSUFFICIENT_DISTANCE | 06 | 里程不足 | 是（结算无效原因） |
| PACE_ANOMALY | 07 | 配速/步频异常 | 是（大量） |
| OUTSIDE_VALID_TIME | 08 | 不在有效时段 | 是 |
| OUTSIDE_FENCE | 09 | 越出电子围栏 | 是 |
| FACE_COMPARISON_FAILED | 10 | 人脸不符 | 否（客户端 0 处引用，单次不符只触发重试，不落该类型） |

### 3.2 运行时监控规则（RuntimeCheatMonitor）

事件类型与判定：
- `MOCK_LOCATION`：系统定位标记为 mock（`AppLocation.isMock`），severity 10，**立即**在 LocationForegroundService 落 SOFTWARE_CHEATING 违规：
  `com/example/xyp/util/RuntimeCheatMonitor.java:624-628`；`com/example/xyp/location/LocationForegroundService.java:2633`。
- `GPS_TELEPORT`：两点间推算速度 > 30 m/s（SPOOFED），severity 8：`com/example/xyp/util/RuntimeCheatMonitor.java:634-637`；`com/example/xyp/location/GpsQualityChecker.java:22`（`TELEPORT_SPEED_MS = 30.0`）、`:258-262`。
- `GPS_ACCURACY_DROP`：精度评分不佳（POOR），severity 4：`com/example/xyp/util/RuntimeCheatMonitor.java:638-639`。
- `SHAKE_DETECTED`：陀螺仪累计超阈值抖动 > 30 次（摇步器），severity 7：`com/example/xyp/util/RuntimeCheatMonitor.java:655-656`、`:41`（`SHAKE_COUNT_THRESHOLD = 30`）。**注意不是 15 秒窗口计数，见 3.2.1**。
- `CADENCE_ANOMALY`：短时步频 > 240 spm（CadenceEstimator 上限），severity 6：`com/example/xyp/util/RuntimeCheatMonitor.java:658-662`。
- `SPEED_ANOMALY`：高速异常（TrackRecorder）→ severity 取自事件：`com/example/xyp/util/RuntimeCheatMonitor.java:645-647`。
- 高速落违规的条件（PACE_ANOMALY）：速度 ≥ 8 m/s、定位精度 ≤ 10 m、3 个点且在 15 秒内、速度波动 ≤ 3 m/s、severity ≥ 7、180 秒去重冷却：
  `com/example/xyp/location/PaceAnomalyReportGate.java:19-27`（`MIN_SPEED=8.0`、`MAX_ACCURACY=10.0`、`CONFIRM_POINTS=3`、`CONFIRM_WINDOW_MS=15000`、`MIN_SEVERITY=7`、`REPORT_COOLDOWN_MS=180000`）、`:55-90`。
- 嫌疑分：每种事件取最大 severity 求和 ×4；同时存在瞬移/模拟定位且存在摇步/步频异常再 ×1.5；事件数 > 10 加 15；夹到 0..100。档位 CLEAN <20、WATCH <40、WARNING <60、FLAGGED ≥60：
  `com/example/xyp/util/RuntimeCheatMonitor.java:919`、`:955`、`:957`、`:711`、`:40-44`。
- FLAGGED 时才生成 `CheatRecordData`（"运行时检测(FLAGGED)"）：`com/example/xyp/util/RuntimeCheatMonitor.java:851-884`。

#### 3.2.1 摇步器检测的三处失真

**① 阈值常量是死的，实际 20 rad/s 不是 15**

```java
// GyroscopeManager.java:30   ← 只声明，全仓零引用
private static final float DEFAULT_SHAKE_THRESHOLD = 15.0f;

// GyroscopeManager.java:68-70   ← 真正生效的公式
private final float calculateThreshold(int sensitivityLevel) {
    return 32.5f - (RangesKt.coerceIn(sensitivityLevel, 1, 10) * 2.5f);
}
```

`DEFAULT_SENSITIVITY = 5`（`:29`），`setSensitivity()` 全仓无调用方 → 阈值恒为 `32.5 - 5*2.5 = 20.0 rad/s`。

**② `shakeCount` 是会话累计值，不是 15 秒窗口计数**

```java
// GyroscopeManager.java:398-400
boolean z = fSqrt > calculateThreshold(this.sensitivity);
if (z) { this.shakeCount++; }        // 只增不减
```

`shakeCount` 只在 `reset()` 里归零（`:374`），而 `reset()` 只被 `start()` 调用（`:336`）。`trimWindow()` 裁剪的是 `dataWindow`（陀螺仪采样列表），**不碰 `shakeCount`**。

后果：`getShakeCount()` 返回"本次跑步累计超过 20 rad/s 的采样次数"。事件文案 `"检测到手机大幅振动: N次/15s（疑似摇步器）"`（`RuntimeCheatMonitor.java:656`）是**误导性的**——N 不是 15 秒内的次数。

**③ 触发靠 UI 的 10 秒轮询**

```java
// RunScreenKt$RunScreen$36$1.java:52-66
if (!monitorState.isMonitoring()) return Unit.INSTANCE;   // 监控停止就退出循环
do {
    foregroundService.checkSensors();                     // → RuntimeCheatMonitor.checkSensors()
    this.label = 1;
} while (DelayKt.delay(10000L, this) != coroutine_suspended);
```

`checkSensors()` 全仓只有这一个调用点（`LocationForegroundService.checkSensors()` 是唯一转发者）。所以：

- 一旦 `shakeCount` 累计越过 30，**每 10 秒**都会再 `addEvent` 一条 `SHAKE_DETECTED`（同一 5 分钟窗口内最多约 30 条）；
- 若 `RunScreen` 组合被销毁（进程被杀、界面彻底退出），摇步器与步频异常事件**不再产生**。

**④ 打分后果**：单靠 `SHAKE_DETECTED`（severity 7）`7*4 = 28` → WATCH；事件数 >10 后 `28+15 = 43` → WARNING。到不了 FLAGGED（60），必须叠加 `MOCK_LOCATION`(10) 或 `SPEED_ANOMALY`(≥7)。

#### 3.2.2 配速门（`PaceAnomalyReportGate`）的两个细节

1. **`eligible` 为 `false` 时直接清空候选**，且若 `event == null` 连 `lastStartedEvent` 也清掉：

```java
// PaceAnomalyReportGate.java:52-58
if (!eligible || !finite(speed) || speed < 8.0 || !finite(acc) || acc < 0 || acc > 10.0) {
    clearCandidate();
    if (event == null) lastStartedEvent = null;
    return false;
}
```

调用方传的 `eligible` 在 `LocationForegroundService.java:2738` 处来自 `backendState` 与 `localRunStarted` 的组合（JADX 把该表达式折叠成恒 `false`，属反编译失真，需以字节码复核）。

2. 常量全部标了 `@Deprecated`，但代码仍直接用字面量 `8.0d` / `10.0d` / `15000` / `3.0d` / `3` / `180000`，**改常量不会生效**。

### 3.3 200 米分段规则（FiftyMeterAntiCheatGuard，规则集 `two-hundred-meter-two-consecutive-v4`）

`com/example/xyp/util/FiftyMeterAntiCheatGuard.java:22-27`；每 200 m 一段，**窗口硬编码为 2 段**（`takeLast(..., 2)`，`:86`），规则定义见 `com/example/xyp/util/FiftyMeterRule.java:56-97`：

| 规则 | 条件 | 归类 | 实际是否实现 |
|---|---|---|---|
| S1 | 连续 2 段各用时 < 32 s | 非跑步（veto） | ✅ |
| S2 | 连续 2 段各步数 < 40 步 | 车轮类（veto） | ✅（白名单时跳过） |
| S3 | 连续 2 段各用时 < 24 s | 汽车/摩托车 | ✅ |
| S4 | 连续 2 段各 16~36 s、步数 ≤20、用时 CV <8% | 电动车/摩托车 | ✅（白名单时跳过） |
| S5 | 连续 2 段各 28~60 s、0<步数<40、步幅 >1.6 m | 自行车 | ✅（白名单时跳过） |
| S6 | 连续 2 段各 48~88 s、步数 <100、相邻用时变化 >50% | 滑板/滑板车 | ✅（白名单时跳过） |
| CAR_FAST | 连续 3 段用时 < 6 s | 汽车 | ❌ 死枚举 |
| ELECTRIC_SPEED | 连续 3 段 4~9 s 且步数 ≤5 | 电动车/摩托车 | ❌ 死枚举 |
| ELECTRIC_CV | 最近 5 段用时 CV <8% 且平均 <9 s | 电动车/摩托车 | ❌ 死枚举 |
| SKATE_STEPS | 段用时 12~22 s 且步数 <25 | 滑板/滑板车 | ❌ 死枚举 |
| SKATE_JUMP | 最近 5 段相邻用时差 >50% 的比例 >30% | 滑板/滑板车 | ❌ 死枚举 |
| BICYCLE_SPEED | 连续 3 段 7~15 s 且步数 <10 | 自行车 | ❌ 死枚举 |
| BICYCLE_CV | 最近 5 段用时 CV 10%~20% 且各段步数 <10 | 自行车 | ❌ 死枚举 |

**7 条交通类规则是死枚举**，全仓除自身定义外零引用：

```
$ sed -n '150,255p' FiftyMeterAntiCheatGuard.java | grep -o "FiftyMeterRule\.[A-Z_0-9]*" | sort | uniq -c
   2 S1   2 S2   2 S3   2 S4   2 S5   2 S6
```

它们声明需要 3 段或 5 段窗口，而 `matches()` 只处理 `window.size() == 2`，结构上不可能触发。类里那个 `private static final int WINDOW = 2`（`:27`）也从未被引用。

**映射到 violationType**：`com/example/xyp/network/campus/run/CampusRunViolationEvidenceMapper.java:49-91`
- 只接受 `veto || countsTowardsStop` 的规则（`:70`）：`veto` = {S1, S2}，`countsTowardsStop` = {S3, S4, S5, S6}（`FiftyMeterRule.java:99-101`）。
- 只命中 S1 → `PACE_ANOMALY("07")`；命中 S2~S6 任一 → `TRANSPORT("03")`。
- 触发 `forcedStopReason`（强停）后由服务层标记违规并结束记录：`com/example/xyp/location/LocationForegroundService.java:4090-4092`、`:4262-4273`。

### 3.4 环境/设备规则（AntiCheatManager + CampusEnvironmentGuard）

类别与证据阈值（`com/example/xyp/util/AntiCheatManager.java:161-167`）：ROOT / MAGISK / EMULATOR（模拟器）/ DUAL_APP（应用多开）/ HOOK（Xposed、Frida）/ VPN / PROXY（系统代理）。
- su 可执行文件：`:425`、`:461`；Magisk 目录：`:430`、`:466`；
- 模拟器特征（`ranchu/goldfish/emulator…`）：`:53-54`、`:518`；
- 双开路径（`/dualapp/`、`/parallel/`、`/user/999/` …）：`:57`、`:461`；
- Hook：Xposed 类/包、Frida 端口 27042、`/proc/self/maps` 特征：`:748-814`；
- VPN：走 `VpnDetectorWrapper` → `DetectionEngine/DetectionScorer`：`com/example/xyp/util/AntiCheatManager.java:835-862`；
- 系统代理 `http_proxy`、默认 `ProxySelector`（本地代理 localhost/127.0.0.1 被排除）：`com/example/xyp/util/AntiCheatManager.java:866-908`。
- 置信度权重 NONE/LOW/MEDIUM/HIGH/CERTAIN = 0/3/8/15/25，总分 ≥21 WATCH、≥41 WARNING、≥61 BLOCKED：`com/example/xyp/util/AntiCheatManager.java:97-103`、`:487-497`。
- 是否拦截由后台 `detect` 策略逐类别开关决定：`com/example/xyp/util/CampusEnvironmentGuard.java:60-106`；只要出现 HIGH(15) 证据、或累计 ≥61 分即返回拦截集合：`:110-140`；仅当后台会话开启时才检查：`com/example/xyp/location/LocationForegroundService.java:3669-3677`。
- VPN 打分：`active_transport_vpn` 100、后台 VPN 70、native 隧道 30、lockdown 30、隧道名 25、TUN 15 等，≥35 → VPN_LIKE；`TRANSPORT_VPN` 即 CONFIRMED：`com/example/xyp/vpndetector/detector/DetectionScorer.java:69-111`。
- 多设备/多账号：客户端只解析后台 `multi` 策略（账号多设备/设备多账号的天数与次数阈值），无本地 violationType，研判与处置在服务端：`com/example/xyp/network/campus/repository/CampusAntiCheatRepositoryKt.java:119-160`；设备指纹字段（deviceId、fingerprintHash、品牌、型号、ABI、内存等）：`com/example/xyp/util/DeviceFingerprintCollector.java:176-215`。

### 3.5 步数白名单（`stepAntiCheatExempt` / `isWhitelist`）关掉了什么

来源：`GET app/runCheatConfig/all` 的 `whitelistApplied`（`com/example/xyp/network/campus/service/CampusRunWhitelistService.java:15`、`CampusCheatBundleDto` 字段 `whitelistApplied`），必须显式存在，否则配置同步失败（`com/example/xyp/network/campus/offline/CampusOfflineConfigDownloaderKt.java:246-248`）。落进 `CampusRunRuleSnapshot.stepAntiCheatExempt` → `CampusPersistedRunState.stepAntiCheatExempt`。

当它为 `true` 时，**所有步数类判定全部关闭**：

| 位置 | 行为 |
|---|---|
| `RuntimeCheatMonitor.onRunStarted(stepAntiCheatEnabled)` | 传 `false` → `CADENCE_ANOMALY` 永不产生（`com/example/xyp/util/RuntimeCheatMonitor.java:659`） |
| `FiftyMeterAntiCheatGuard.matches(window, stepRulesEnabled)` | `S2`/`S4`/`S5`/`S6` 全部跳过（`:168`、`:194`），只剩时间类 `S1`/`S3` |
| `CampusRunCoreManager.recordCadenceEvaluation$lambda$64` | 直接 `return state`，不产生 `RUN_SEGMENT` / `CADENCE_POLICY_VIOLATION` 事件（`com/example/xyp/network/campus/run/CampusRunCoreManager.java:7193`） |
| `CampusRunCoreManager.recordFiftyMeterEvaluation$lambda$72` | `stepRulesEnabled=false` 传给 guard（`:7280`），事件里 `stepRulesEnabled=false`（`:7374`） |
| `OfflineSubmitPayloadKt` | `cadencePolicy` 置 `null`（不写分段步频阈值），`isWhitelist="1"`（`com/example/xyp/network/campus/offline/OfflineSubmitPayloadKt.java:227`、`:282-283`） |

注入点三处：`com/example/xyp/location/LocationForegroundService.java:3555`、`:4825`、`:5867`，都是 `onRunStarted(!(stepAntiCheatExempt == true))`。

---

## 4. 人脸核验：时机、相机、比对模型与阈值、照片去向

### 4.1 时机

1. **开跑前**必过人脸（`PreRunFaceGate`）：同意页 → 相机权限 → 采集 → 本地比对 → 通过才允许开始；`deferUntilFace` 语义见 `com/example/xyp/location/LocationForegroundService.java:1063`、`:4850`。
   页面状态机：`com/campus/run/SunshineRunFeatureKt.java:907`、`:958`（FaceConsent）、`:1000`（`FaceCaptureMode.VERIFY`）。
2. **跑途中按"有效里程窗口"**抽检：`FaceCheckManager` 每 1000 ms 读一次里程，`distance ≥ window.startMeters` 即 REQUESTED；`Policy` 默认 firstDelayMs=180000（3 min）、intervalMs=300000（5 min）、retryCooldown=30000（30 s）、maxRetries=2：
   `com/example/xyp/util/FaceCheckManager.java:35`、`:367-386`、`:295-303`；默认值：`:290`（`PaceAnomalyReportGate.REPORT_COOLDOWN_MS`=180000、`PeriodicWorkRequest.MIN_PERIODIC_FLEX_MILLIS`=300000、`WorkRequest.DEFAULT_BACKOFF_DELAY_MILLIS`=30000、maxRetries=2，常量定义见 `androidx/work/PeriodicWorkRequest.java:8`、`androidx/work/WorkRequest.java:12`）；触发判定 `com/example/xyp/util/FaceCheckManagerKt.java:18-22`。
   窗口由后台计划按性别/目标距离随机生成（250 m 起，每 50 m 一档）：`com/example/xyp/network/campus/repository/RandomFaceCheckDistancesKt.java:24-57`；窗口对（start,end）拼装：`com/example/xyp/location/LocationForegroundService.java:3493-3523`。
   跑中请求会暂停跑步（`pauseRun("FACE_CHECK")`）：`com/example/xyp/location/LocationForegroundService.java:3651`、`:5262`。
3. **结束前**若当前里程仍有未完成的窗口，拦截结束（`face_check_required`）：`com/example/xyp/location/LocationForegroundService.java:6757-6770`。

### 4.2 采集与比对
- 相机：CameraX（`ProcessCameraProvider`、`Preview`、`ImageCapture`、`ImageAnalysis`），人脸检测用 ML Kit（fast performance、landmark、classification、tracking、minFaceSize 0.12）：`com/example/xyp/ui/screen/FaceCaptureScreenKt.java:12-17`、`:676`、`:1184`。
- 稳定性门槛：正脸在引导框内稳定 2000 ms（倒计时 2 s）后连拍 3 张、间隔 330 ms，写入 `cacheDir/face_capture_<ts>_<uuid>.jpg`：
  `com/example/xyp/ui/screen/FaceCaptureScreenKt.java:129-134`、`:9216-9218`、`com/example/xyp/ui/screen/FaceCaptureScreenKt$FaceCaptureScreen$9$1.java:112-151`。
- 质量阈值（默认）：人脸宽度占比 0.28~0.88、中心偏移 ≤0.24/0.28、yaw/pitch ≤16°、roll ≤12°、亮度 42~218、逆光差 ≤85、清晰度方差 ≥32：`com/example/xyp/face/FaceQualityThresholds.java:127`。
- 本机比对模型：TFLite `facenet.tflite`（160×160×3 RGB，输出 128 维 L2 特征，余弦相似度），清单文件 `assets/face_model_manifest.json`：
  `work/jadx/resources/assets/face_model_manifest.json:1-22`；加载/解释器：`com/example/xyp/face/LocalFaceRecognizer.java:67`、`:742`；输入缓冲 307200 字节/输出 128：`:131-137`；模型校验（形状、RGB、128 维、L2）：`com/example/xyp/face/FaceModelMetadata.java:430-445`。
- 相似度阈值：清单 `matchThreshold = 0.72`（`face_model_manifest.json:18`），经 `FaceVectorIndex` 默认阈值生效：`com/example/xyp/face/FaceVectorIndex.java:96-127`；可按后台 `face` 策略覆盖，后台给的是百分数（0~100）再 /100：`com/campus/run/OfflineFaceVerifierKt.java:141-190`。
- 多帧判定：至少 2 帧通过才算通过，判定基于**中位数**相似度：`com/campus/run/OfflineFaceVerifierKt.java:53-82`；`FaceDecisionEngine` 同口径（`minPassedFrames=2`）：`com/example/xyp/face/FaceDecisionEngine.java:41`、`:130-137`。
- 活体：SDK 提供 `FaceLivenessSequenceEngine`（眨眼等），但跑前/跑中核验流程没有调用（仅 `CampusFaceSdk` 暴露）：`com/example/xyp/face/CampusFaceSdk.java:50-57`；同意书也明示"不含专用活体检测"：`work/jadx/sources/com/example/xyp/ui/screen/FaceConsentScreenKt.java`（文案见 `ComposableSingletons$FaceConsentScreenKt.java:95`）。

### 4.3 照片是否上传
- 采集照片先落缓存，核验完删除（`new File(...).delete()`）：`com/campus/run/SunshineRunFeatureKt$RunTrackingFeature$12$13$1$2.java`（失败/结束分支多处 delete）。
- **设计上：代跑证据会保留并上传**。跑中连续失败达 10 次时，把最后一张帧拷贝到 `filesDir/run-face-evidence/<uuid>.jpg` 作为证据：
  `com/example/xyp/network/campus/run/RunFaceEvidenceFiles.java:22-48`；`com/example/xyp/location/LocationForegroundService.java:6379`。
  上传接口：`POST app/files?purpose=FACE&businessId=<recordId>`（multipart，`image/jpeg`）：`com/example/xyp/network/campus/service/CampusRunEvidenceService.java:31-33`；`com/example/xyp/network/campus/repository/CampusRunEvidenceRepository.java:471-476`。
  然后在证据上报里带 `fileId/captureUrl`：`CampusRunEvidenceRepository.java:653`。
- **实际（v1.7.11）**：上传由 `flushEvidenceLocked` 发起，而该函数在 `localRunsOnly` 下不可达（见 §0.2）。照片会被写入 `filesDir/run-face-evidence/` 但**不会发出**，只能随 `submit` 的 `violations[].fileId/captureUrl` 字段（此时为空）留待服务端判断。
- 压缩/裁剪：采集与上传前**没有**再压缩、缩放或裁剪，保留整帧（`preserveFullFrameCapture` 仅做存在性校验）：`com/example/xyp/ui/screen/FaceCaptureFilePolicyKt.java:8-16`；上传用原文件：`CampusRunEvidenceRepository.java:471`。比对时模型输入才缩到 160×160（推理用，不落盘）。
- 注意与同意书文案的冲突：同意书写"现场照片仅在本地、不上传"（`ComposableSingletons$FaceConsentScreenKt.java:91`），但代码在"代跑"证据场景**设计上**会上传最后一张帧照片。

---

## 5. 相机权限与隐私同意：什么条件才允许采集

- 全局隐私同意：`privacy_consent` SharedPreferences，版本号 2，未同意时 `requireAcceptedCurrentVersion()` 抛异常，设备指纹/设备身份采集都先校验：
  `com/example/xyp/privacy/PrivacyConsentManager.java:9-48`；`com/example/xyp/util/DeviceFingerprintCollector.java:314`；`com/example/xyp/network/campus/CampusDeviceIdentity.java:31`。
- 采集前先经过 `FACE_CONSENT` 页（页面枚举定义 `com/campus/run/SunshineRunFeatureKt.java:148`，置位 `:2358`）；运行时权限按需请求 `CAMERA`（仅 `runMode.requiresFaceVerification` 时，`:2311`）；进入跑前 FACE_VERIFY / 人脸注册前再校验相机：`:2364-2366`、`:2384-2390`。
- 人脸同意页是**本次跑前的一次性勾选**（未持久化），拒绝即取消本次已预准备的跑步并提示"未授权人脸核验，本次校园跑不会开始"：
  `com/campus/run/SunshineRunFeatureKt.java:2382-2397`；同意页结构：`com/example/xyp/ui/screen/FaceConsentScreenKt.java:97`（勾选状态 `mutableStateOf(false)`）、`:254`（`Checkbox`）、`:256`（"我已阅读以上说明，并单独同意处理本次核验所需的人脸信息"）；告知文案在 `com/example/xyp/ui/screen/ComposableSingletons$FaceConsentScreenKt.java:88-97`。
- 采集页自身也强制相机权限，否则报"未获得相机权限"并不启动 CameraX：
  `com/example/xyp/ui/screen/FaceCaptureScreenKt$FaceCaptureScreen$6$1.java:130-137`；跑前进入 CAPTURE 前再校验一次：`com/campus/run/SunshineRunFeatureKt.java:1135-1148`、`:2268-2272`（诊断记录 permission_result）。

---

## 6. 违规证据（evidence）上报字段与时机

### 6.1 客户端证据模型
`com/example/xyp/network/campus/run/CampusRunViolationEvidence.java:23-44`：
`clientEvidenceKey`、`recordId`、`violationType`（枚举 code "01"~"10"）、`occurredAtEpochMillis`、`detectResult`、`details: Map<String,String>`、`latitude`/`longitude`、`localPhotoPath`、`photoFileId`、`photoUrl`。

#### 6.1.1 证据键在离线跑里部分塌缩成 `run-0-*`

离线跑的 `CampusPersistedRunState.recordId == 0L`（`com/example/xyp/network/campus/offline/OfflineRunLifecycleKt.java:153`）。凡是把 `recordId` 拼进证据键的地方，都退化成 `run-0-*`：

| 证据 | 键模板 | 离线实际值 | 跨跑单唯一 | 证据位置 |
|---|---|---|---|---|
| `recordDetectedViolation` | `run-<recordId>-violation-<code>` | `run-0-violation-04` | ❌ | `com/example/xyp/network/campus/run/CampusRunCoreManager.java:7493` |
| 配速分段 | `run-<recordId>-pace-segments` | `run-0-pace-segments` | ❌ | `:7135` |
| 后端步频 | `run-<recordId>-backend-cadence-segment` | `run-0-backend-cadence-segment` | ❌ | `CampusRunViolationEvidenceMapper.java:46` |
| 结算缺项（离线冻结） | `run-<clientSessionId>-settlement-<i>` | 唯一 | ✅ | `com/example/xyp/network/campus/offline/OfflineRunModelsKt.java:196` |
| 运行时 | `<clientSessionId>-runtime-<metric>` | 唯一 | ✅ | `CampusRunViolationEvidenceKt.java:72` |
| 分段事件 | `eventId`（UUID） | 唯一 | ✅ | `CampusRunViolationEvidenceMapper.java:90` |

`OfflineSubmitPayloadKt.toSubmitJson` 直接把 `clientEvidenceKey` 截 64 字当 `clientEvidenceId` 上传（`com/example/xyp/network/campus/offline/OfflineSubmitPayloadKt.java:520`）。前三行的键**在不同离线跑单之间完全相同**，服务端无法用它做幂等或跨单去重。

### 6.2 上报请求体
`com/example/xyp/network/campus/model/CampusRunEvidenceRequest.java:16-55`：
`recordId`、`violationType`、`clientEvidenceId`、`captureTime`（`yyyy-MM-dd HH:mm:ss` Asia/Shanghai）、`detectResult`（截断 100 字）、`remark`（details 的 JSON，超长会压缩重试）、`latitude`/`longitude`（BigDecimal 字符串）、`evidenceType`、`ossId`、`fileId`、`captureUrl`、`deviceId`、`similarity`。
接口：`POST app/run/record/evidence`（✗ 本版不可达），查询：`GET app/run/record/evidence/{recordId}`（✅ 白名单放行）：`com/example/xyp/network/campus/service/CampusRunEvidenceService.java:25-29`。

### 6.3 生成与上报时机

#### 6.3.1 客户端"实时软违规"与"证据上报"是两套独立机制

`markAntiCheatViolation(reason)`（`com/example/xyp/location/LocationForegroundService.java:4262-4277`）只做三件事：

1. 记 `this.violationReason`（`completedStopResult != null` 或同值时短路）
2. 刷通知栏 "跑步记录中，已标记异常"
3. 起 IO 协程 `flushRunAutomatically()`

它**不产生 `CampusRunViolationEvidence`**。真正把违规写进 `pendingEvidence` 的只有：

- `recordDetectedViolation(type, ...)` — 目前只有 `PACE_ANOMALY`（配速门，`:2743`）与 `SOFTWARE_CHEATING`（结算阶段）
- `withEventEvidence(...)` — `RUN_SEGMENT` / `CADENCE_POLICY_VIOLATION` / `FACE_CHECK`(代跑) 事件
- `runtimeMetricEvidence(...)` — 仅 speed / cadence
- `withQueuedSettlement(...)` — `MISSING_CHECKPOINT` / `INSUFFICIENT_DISTANCE`（离线跑下不生效，见 6.4.3）

#### 6.3.2 运行时 6 类事件里只有 2 类能变成上报证据

```java
// com/example/xyp/network/campus/run/CampusRunViolationEvidenceKt.java:33-47（WhenMappings 静态表）
$EnumSwitchMapping$0[SPEED_ANOMALY.ordinal()]   = 1;   // → "speed"
$EnumSwitchMapping$0[CADENCE_ANOMALY.ordinal()] = 2;   // → "cadence"
// 其余保持 0 → campusRunViolationEvidence = null → 丢弃
```

| 事件 | severity | 是否变成上报证据 |
|---|---|---|
| `MOCK_LOCATION` | 10 | ❌（另走 `markAntiCheatViolation` 实时软违规，见 6.3.1） |
| `GPS_TELEPORT` | 8 | ❌ |
| `GPS_ACCURACY_DROP` | 4 | ❌ |
| `SHAKE_DETECTED` | 7 | ❌ **摇步器证据永不上报** |
| `SPEED_ANOMALY` | 事件自带 | ✅ → `PACE_ANOMALY("07")`，key `clientSessionId + "-runtime-speed"` |
| `CADENCE_ANOMALY` | 6 | ✅ → `PACE_ANOMALY("07")`，key `clientSessionId + "-runtime-cadence"` |

而 `FLAGGED` 生成的 `CheatRecordData`（`RuntimeCheatMonitor.java:851-884`）只被 **UI 结束流程**写进本地 SQLite `cheat_record` 表（`com/example/xyp/ui/screen/RunScreenKt$RunScreen$finishRunSafely$1.java:662-665` → `RunDatabaseHelper.insertCheatRecord`），**不上传**。上传侧只有 `pendingEvidence`。

#### 6.3.3 其余生成路径

- 跑中一旦命中即落"待上报证据"，但真正 flush 在事件入队/结束结算时（`flushEvidenceLocked`，`recordId` 未就绪时不生成证据）：
  `com/example/xyp/network/campus/run/CampusRunViolationEvidenceMapper.java:27-32`（`recordId<=0 && 离线配置为空` → 空列表）；`com/example/xyp/network/campus/run/CampusRunCoreManager.java:8995`（flush 调用）、`:9514-9519`（`flushEvidenceLocked`，JADX 未能完全反编译，`✱:2627-2890` 为字节码）、`:9536-9553`（未成功则 `withDeferredEvidence` 延迟重试）。
- 跑中 FACE_CHECK 事件化证据：`FACE_CHECK` + `cheatType=PROXY_RUNNING` → `PROXY_RUNNING("01")`，`detectResult` 缺省"跑中连续人脸比对失败10次，标记代跑"：
  `CampusRunViolationEvidenceMapper.java:34-43`；事件生成 `com/example/xyp/network/campus/run/CampusRunCoreManager.java:7043-7072`（`failureThreshold=10`、`cheatFlag=1`、`accountMarkRequested=true`）。
- 后端步频违规事件 `CADENCE_POLICY_VIOLATION` → `PACE_ANOMALY("07")`：`CampusRunViolationEvidenceMapper.java:45-46`；分段事件 `RUN_SEGMENT` → 200 米规则映射：`:49-91`。
- 运行时监控事件 → `PACE_ANOMALY`（details 带 `source=RUNTIME_MONITOR`、metric、severity、riskScore）：`com/example/xyp/network/campus/run/CampusRunViolationEvidenceKt.java:72`。
- 结算/完成阶段的固定证据：SOFTWARE_CHEATING（`run-<id>-violation-04`）：`CampusRunViolationEvidenceKt.java:115`；缺失打卡点/里程不足来自结算有效性：`com/example/xyp/network/campus/run/CampusRunCoreManagerKt.java:187-189`。
- 失败重试：`report` 在照片未上传（`localPhotoPath != null && photoFileId blank`）时直接返回失败"人脸核验证据照片尚未上传，保留待重试"，说明**先上传照片再报证据**：
  `com/example/xyp/network/campus/repository/CampusRunEvidenceRepository.java:608-610`；上传失败/401 也保留待重试：`:439-447`、`:548-550`。
- 证据落地后从 `pendingEvidence` 移除并记录 `evidenceAcknowledgements[clientEvidenceKey]=serverEvidenceId`：`CampusRunCoreManager.java:9562-9600`（lambda `flushEvidenceLocked$lambda$133`）。

### 6.4 结算自检的三个缺口

#### 6.4.1 `evaluateClientCompletion` 只校验虚拟打卡点，摄像头打卡点漏检

```java
// com/example/xyp/network/campus/repository/CampusRunValidityKt.java:118-120
String distanceInvalidReason = evaluateCompletion$default(rule, d, 0, 0, 0, 12, null).getDistanceInvalidReason();
if (rule.getCheckpointRequirement().getSeparately() && num != null && num < rule.getCheckpointRequirement().getVirtualRequired()) {
    listEmptyList = listOf("虚拟打卡点不足：" + ...);
}
```

- 参数 `num` 是**虚拟**打卡数；`cameraPassed` 被硬编码为 0，且只在 `evaluateCompletion` 内部用于生成 `checkpointInvalidReasons`，`evaluateClientCompletion` **只取 `distanceInvalidReason`**，把摄像头那条 reason 丢掉。
- 若 `num == null`（虚拟数未知），打卡点检查**整体跳过**。
- `getSeparately()` 默认就是 `true`：`matchMode == "1"` 即成立，而配置解析在 `matchMode` 非法/缺失时也回落到 `"1"`（`com/example/xyp/network/campus/repository/CampusRunRuleSnapshotKt.java:148-156`）。

即：**客户端不会因为"摄像头打卡点不足"而拒绝完成**，这个判断完全交给服务端。

#### 6.4.2 指标缺失时，结算无效原因被整体丢弃

```java
// com/example/xyp/network/campus/offline/OfflineRunModelsKt.java:170-175
if (!listMissingMetricNotes.isEmpty()) {
    invalidReasons = null;            // ← 连里程/打卡/配速的 reason 一起清空
}
if (invalidReasons == null) { invalidReasons = emptyList(); }
```

只要 `missingMetricNotes(...)` 非空（例如轨迹点数为 0、`rawStepCount` 为空、距离/时长 ≤ 0），`evaluate()` 产出的**全部** `invalidReasons` 都被丢弃，`freezeOfflineResult` 便不再生成 `INSUFFICIENT_DISTANCE` / `MISSING_CHECKPOINT` / `PACE_ANOMALY` 结算证据。

#### 6.4.3 离线跑的在线结算证据分支是死代码

`withQueuedSettlement` 首行守卫 `recordId <= 0` 直接 return（`com/example/xyp/network/campus/run/CampusRunCoreManagerKt.java:178`），离线跑 `recordId` 恒为 0 → 该函数**在离线链路里等于空操作**，两个调用点（`CampusRunCoreManager.java:8329`、`:8419`）都不产生任何证据。

离线跑的实际结算证据来自 `OfflineRunModelsKt.freezeOfflineResult`（`com/example/xyp/network/campus/offline/OfflineRunModelsKt.java:139-196`，由 `CampusSqliteRunStore.closeCompleted` 调用，`:468`）。

### 6.5 结算口径差异：在线 vs 离线 payload

| 字段 | 在线结算 `CampusRunSettlementRequest` | 离线 `submit` payload |
|---|---|---|
| 字段数 | 17 | 114 个键（含轨迹点/暂停/打卡/证据子对象） |
| `cheatFlag` | ✅ | ❌ |
| `riskScore` | ✅ | ❌ |
| `violations[]` | 独立接口 `POST evidence` | ✅ 内嵌数组 |
| `hasViolation` | ❌ | ✅ |
| `isWhitelist` | ❌ | ✅（`"1"`/`"0"`/null） |
| `remark` | — | ✅ 诊断说明，≤500 字 |

离线链路**没有 `riskScore` / `cheatFlag` 字段**，风险分与作弊标记只能靠服务端从 `violations[]`、`isWhitelist`、轨迹重算。

`submit` 里 `violations[]` 的构造（`com/example/xyp/network/campus/offline/OfflineSubmitPayloadKt.java:500-534`）：
`violationType`(code)、`violationTime`、`detectResult`(≤100)、`captureUrl`(仅 http/https 且 ≤500)、`fileId`、`latitude`/`longitude`、`clientEvidenceId`(≤64)、`remark`(details 按 key 排序后 `k=v` 以 `；` 连接，≤500)。
另外还有一组"摘要违规"（`:460-467`）以 `clientEvidenceId = clientRunId + "-summary-" + index` 生成，专门补齐 `有效里程不足`→`06`、`打卡点不足`→`05`、`平均配速`→`07` 这三类文本原因（`:150-172`）。

---

## 7. 值得一提的偏差与风险点

1. **本版本在线跑链路整体不可达**（§0），反作弊证据的唯一出口是 `submit` 的 `violations[]`；实时证据接口、人脸照片上传、在线结算全部是死代码。
2. 同意书称"照片不上传"，但代跑证据在代码设计上会上传最后一张整帧照片（见 4.3）；本版本因上传链路不可达而未实际发生，属"改了架构但没删旧承诺"的遗留风险。
3. `FACE_COMPARISON_FAILED("10")` 在客户端零引用；单次人脸不符只会触发重试/暂停，不会立刻落这个类型；连续 10 次才会转为 `PROXY_RUNNING("01")`（`CampusRunCoreManager.java:7035-7072`）。
4. 客户端"总步频超限"证据在上传前被剔除（`withoutClientTotalCadenceEvidence`），说明总步频结论由服务端计算，客户端只提供分段落证据与逐点 `cadenceSpm`。
5. 摇步器判定是弱信号且有三处失真（见 3.2.1）：阈值常量死代码、计数不清零、依赖 UI 轮询。**且 `SHAKE_DETECTED` 永远不生成上报证据**（见 6.3.2）。
6. 200 米规则集 13 条枚举里 **7 条是死枚举**（见 3.3），实际生效的只有 S1~S6，且 S2/S4/S5/S6 在步数白名单下会被跳过。
7. 运行时 6 类事件只有 2 类能变成上报证据（见 6.3.2），`MOCK_LOCATION`/`GPS_TELEPORT` 这类高严重度事件只进本地嫌疑分和通知栏。
8. 离线跑的证据键部分塌缩成 `run-0-*`（见 6.1.1），跨跑单不可去重。
9. 结算自检有三个缺口（见 6.4）：摄像头打卡点漏检、指标缺失时原因全丢、离线结算证据分支为空操作。

---

## 8. 附：复核用到的关键命令

```bash
# 默认参数掩码 9071 → localRunsOnly=true
python3 -c "print(bin(9071), bool(9071 & 8192))"

# 13 条规则里 matches() 只产出 6 条
sed -n '150,255p' .../FiftyMeterAntiCheatGuard.java \
  | grep -o "FiftyMeterRule\.[A-Z_0-9]*" | sort | uniq -c

# 死常量（全仓仅 1 处声明、0 处引用）
grep -rn "DEFAULT_SHAKE_THRESHOLD" --include=*.java .
grep -c "WINDOW" .../FiftyMeterAntiCheatGuard.java     # → 2（含 Metadata）

# 6 类运行时事件只有 2 类映射成证据
sed -n '33,47p' .../CampusRunViolationEvidenceKt.java   # WhenMappings 静态表

# checkSensors 唯一调用点 = UI 10 秒轮询
grep -rn "\.checkSensors()" --include=*.java .

# JADX 主产物与字节码冲突时以字节码为准
sed -n '5557,5620p' work/core_fallback/sources/.../CampusRunCoreManager.java
```
