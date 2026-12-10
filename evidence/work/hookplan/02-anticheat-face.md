# HOOK-02 · 反作弊 / 环境检测 / 人脸核验 精确 hook 点清单

目标：`com.gscakids.campusrun.a8fe61b7491164303a149007e9fc18d05` v1.7.11（离线跑模式，无服务端场次）
源码根：`work/jadx/sources`（下文路径均相对此根）
字节码交叉验证：`work/core_fallback`、`work/jadx_fallback`，以及用 `jadx -m fallback --single-class` 从 `evidence/base.apk` 现取的兜底产物（标注 `[字节码]`）。**冲突时以字节码为准。**

---

## 0. 结论速览（按功能给最优单点）

| 功能 | 最优 hook 点（类#方法） | 签名 | 说明 |
|---|---|---|---|
| ① 环境检测 | `com.example.xyp.util.CampusEnvironmentGuard#blockingDetails` | `(Lcom/example/xyp/network/campus/repository/CampusDetectPolicy;Ljava/util/List;)Ljava/util/List;` | 返回 `emptyList()` 一处同时覆盖**跑前 gate**与**跑中 guard**；`blockingDetails` 内部自己调 `enabledDetails`，所以只改它即可 |
| ① 环境检测（叠加/更稳） | `com.example.xyp.util.AntiCheatManager#performFullCheck` | `()Lcom/example/xyp/util/AntiCheatManager$CheatCheckResult;` | 返回 `CheatCheckResult(CLEAN, 0, emptyList(), false,false,false,false,false,false)`；可绕开 ROOT/MAGISK（内联在方法体内，无独立 check* 可 hook）与 Xposed/Frida 自曝 |
| ② 运行时反作弊 | `com.example.xyp.util.RuntimeCheatMonitor#addEvent`（私有） | `(Lcom/example/xyp/util/RuntimeCheatMonitor$CheatEvent;)V` | no-op 即可让 6 类事件全部消失；`markAntiCheatViolation` 另行 no-op 兜底 |
| ② 证据落库 | `com.example.xyp.network.campus.run.CampusRunCoreManager#recordDetectedViolation` | `(Lcom/.../CampusRunViolationType;Ljava/lang/String;Ljava/util/Map;JLjava/lang/Double;Ljava/lang/Double;)Z` | 恒 `false`：不写 `detectedViolationEvidence` / `pendingEvidence`，`violations[]` 源头清空 |
| ③ 跑中人脸抽检 | `com.example.xyp.util.FaceCheckManagerKt#shouldTriggerFaceCheck` | `(DLcom/example/xyp/util/FaceCheckManager$CheckDistanceWindow;Ljava/lang/Double;)Z` | 恒 `false`：同时封死 1s ticker 与结束前拦截，且不产生 `FAILED`（不会误触暂停） |
| ③ 跑前/跑中人脸比对 | `com.campus.run.OfflineFaceVerifierKt#decideOfflineIdentity` | `(Ljava/util/List;)Lcom/campus/run/OfflineIdentityDecision;` | 恒返回 `OfflineIdentityDecision(true, 1.0f, 3, 3)`；跑前门与跑中结果共用同一判定 |
| ④ 模拟定位 | `com.example.xyp.location.AppLocation#isMock`（或 `#getIsMock`） | `()Z` | 恒 `false`，一次性切断 `MOCK_LOCATION` + `SOFTWARE_CHEATING("04")` + 跑中定位被丢弃 |
| ④ 200m 规则 | `com.example.xyp.util.FiftyMeterAntiCheatGuard#evaluate` | `(Lcom/.../FiftyMeterAntiCheatState;Lcom/.../FiftyMeterSample;ZZ)Lcom/.../FiftyMeterEvaluation;` | 返回 `new FiftyMeterEvaluation(state, emptyList(), emptyList(), emptyList())`（4 参，`segments/newRules/hits` 全空） |
| ④ 分段步频 | `com.example.xyp.util.RunCadenceGuard#evaluate` | `(Lcom/.../CampusCadencePolicy;Lcom/.../RunCadenceGuardState;Lcom/.../RunCadenceSample;Z)Lcom/.../RunCadenceEvaluation;` | 返回 `new RunCadenceEvaluation(state, sample, null)` |
| ④ 配速门 | `com.example.xyp.location.PaceAnomalyReportGate#observe` | `(Lcom/.../TrackRecorder$SpeedAnomalyEvent;DDZJ)Z` | 恒 `false` |
| ④ 围栏 | `com.example.xyp.location.LocalRunFence#check` | `(DDJ)Lcom/.../CampusLocationResult;` | 恒返回 `Inside(fence, CampusLocationVerdict(fenceId,true,true,"","",null))`；**不要**直接空返回 `updateFenceCredit`（会把里程开关锁死在 false） |
| ④ 结算冻结（兜底） | `com.example.xyp.network.campus.offline.OfflineRunModelsKt#freezeOfflineResult` | `(Lcom/.../CampusPersistedRunState;J)Lcom/.../OfflineFrozenResult;` | 只在"前面全漏了"时用：重建 violations/violationDetails 为空、cheatFlag="0" 的结果 |
| ④ 提交体（最终闸门） | `com.example.xyp.network.campus.offline.OfflineSubmitPayloadKt#submitPayload` | `(Lcom/.../OfflineRunHistoryItem;)Lcom/google/gson/JsonObject;` | 后置改 `hasViolation="0"`、`violations=[]`、`isWhitelist` 可控；**最保险的一层** |

> 只允许一个 hook 时：`CampusEnvironmentGuard#blockingDetails` + `OfflineFaceVerifierKt#decideOfflineIdentity` + `FaceCheckManagerKt#shouldTriggerFaceCheck` + `OfflineSubmitPayloadKt#submitPayload` 四个点即可覆盖 ①②③④ 的对外可见结果。

---

## A. 环境检测（`com.example.xyp.util.AntiCheatManager` / `CampusEnvironmentGuard`）

### A.1 数据模型与打分（全部返回类型已核对）

| 成员 | 签名 | 位置 |
|---|---|---|
| 单例 | `public final AntiCheatManager getInstance(Context)` | `AntiCheatManager.java:78` |
| 置信度枚举 | `DetectionConfidence`：`NONE(0,"无") LOW(3,"低") MEDIUM(8,"中") HIGH(15,"高") CERTAIN(25,"确定")`；`getWeight():int` `getLabel():String` | `:99-127`（枚举常量 `:100-104`，`getWeight` `:123`） |
| 档位枚举 | `SuspicionLevel`：`CLEAN[0,20] WATCH[21,40] WARNING[41,60] BLOCKED[61,100]`；`getScoreRange():IntRange` | `:130-157`（常量 `:131-134`，`getScoreRange` `:153`） |
| 类别枚举 | `CheatCategory`：`ROOT MAGISK EMULATOR DUAL_APP HOOK VPN PROXY`；`getDisplayName():String` | `:160-184`（常量 `:161-167`） |
| 证据项 | `DetectionDetail(CheatCategory, DetectionConfidence, String)`；`getCategory()/getConfidence()/getDescription()` | `:187-268` |
| 汇总结果 | `CheatCheckResult(SuspicionLevel, int cheatScore, List<DetectionDetail>, boolean isEmulator, isRooted, isDualApp, isHooked, isVpnActive, isProxyActive)`；`getShouldBlock():Z`（==BLOCKED）`:410`；`getHasRisk():Z`（!=CLEAN）`:414` | `:271-417` |
| **总入口** | `public final CheatCheckResult performFullCheck()` | `:419-509` |

总分与档位（`performFullCheck` 尾部）：

```java
// AntiCheatManager.java:489-499
int iCoerceIn = RangesKt.coerceIn(weight, 0, 100);
if (iCoerceIn >= 61) { suspicionLevel = SuspicionLevel.BLOCKED; }
else if (iCoerceIn >= 41) { suspicionLevel = SuspicionLevel.WARNING; }
else if (iCoerceIn >= 21) { suspicionLevel = SuspicionLevel.WATCH; }
else { suspicionLevel = SuspicionLevel.CLEAN; }
```

### A.2 各类证据的产生方法（完整签名 + 返回类型）

| 证据类别 | 方法（私有） | 返回类型 | 位置 |
|---|---|---|---|
| ROOT | **无独立方法**，内联在 `performFullCheck()`：`/system/bin/su`、`/system/xbin/su`、`/sbin/su`、`/su/bin/su` 存在且 `canExecute()` → `DetectionDetail(ROOT, HIGH, "发现可执行的 su 文件")`（+15） | — | 路径表 `:425`，命中 `:459-462` |
| MAGISK | **无独立方法**，内联：`/sbin/.magisk`、`/data/adb/magisk`、`/debug_ramdisk/.magisk` → `DetectionDetail(MAGISK, HIGH, "发现 Magisk 运行目录")`（+15） | — | 路径表 `:443`，命中 `:466-469` |
| EMULATOR | `private final DetectionConfidence checkEmulatorConfidence(List<DetectionDetail> details)` | `DetectionConfidence` | `:518-611` |
| DUAL_APP | `private final DetectionConfidence checkDualAppConfidence(List<DetectionDetail> details)` | `DetectionConfidence` | `:617-742` |
| HOOK | `private final DetectionConfidence checkHookConfidence(List<DetectionDetail> details)` | `DetectionConfidence` | `:745-833` |
| VPN | `private final DetectionConfidence checkVpnConfidence(List<DetectionDetail> details)` | `DetectionConfidence` | `:835-864` |
| PROXY | `private final DetectionConfidence checkProxyConfidence(List<DetectionDetail> details)` | `DetectionConfidence` | `:866-903` |

各类内部的判据与分值（供 hook 后自查日志是否还会打印）：

- **EMULATOR**（`:518-611`）：Build 9 字段命中硬特征 `ranchu/vbox86p/goldfish/emulator/simulator` → +15 `:53,:543-552`；软特征 `generic/unknown/google_sdk/sdk/sdk_x86` ≥2 个 → +5 `:54,:554-570`；`Build.HARDWARE` 含 goldfish/ranchu → +15 `:574-586`；`/proc/cpuinfo` 含 hypervisor/vmware/virtualbox/qemu → +15 `:588-597`；`getSensorList(-1).size()` <3 → +10、<5 → +3 `:590-598`；阈值 ≥20 CERTAIN / ≥12 HIGH / ≥8 MEDIUM / ≥3 LOW `:601-611`。
- **DUAL_APP**（`:617-742`）：`dataDir` 命中 `/dualapp/ /parallel/ /pp/ /apace/ /parallelapp/ /multi/ /clone/ /user/999/ /user/10/ /user/11/` → 8 `:57,:619-631`；`sourceDir` 含 parallel/dual/clone → +8 `:634-641`；`getInstalledPackages(128)` 同包名 >1 → +5 `:648-661`；`Process.myUid()>100000` → +10 `:663-671`；filesDir/dataDir 含 `/999/` 或 `/user/999` → +8 `:673-697`；路径点计数异常 → +6 `:699-733`；≥10 MEDIUM / ≥5 LOW `:738-741`。
- **HOOK**（`:745-833`）：`Class.forName("de.robv.android.xposed.XposedHelpers")` → +15 `:748-754`；`...XposedBridge` → +15 `:757-763`；已装 `de.robv.android.xposed.installer` 等 → +8 `:55,:765-777`；`127.0.0.1:27042` 可连 → +8 `:779-790`；`/proc/self/maps` 含 `frida-server/frida-gadget/frida-agent` → +15 `:56,:794-807`；栈帧含 xposed/frida → +5 `:808-822`；≥20 CERTAIN / ≥12 HIGH / ≥5 MEDIUM `:823-833`。**LSPosed 下这 4 条会真命中，必须压制。**
- **VPN**（`:835-864`）：`VpnDetectorWrapper(context).detect()` → `getDetected()`，按 `assessmentLabel`（CERTAIN/HIGH→HIGH，MEDIUM→MEDIUM，其余 LOW）`VpnDetectorWrapper.java` 转发到 `DetectionEngine/DetectionScorer`。
- **PROXY**（`:866-903`）：`Settings.Secure "http_proxy"` 非空/非 `:0` 且非 localhost/127.0.0.1 → +5 `:869-888`；`ProxySelector.getDefault().select(URI("https://www.example.com"))` 出现非 DIRECT → +5 `:891-901`；≥5 LOW。

### A.3 `CampusEnvironmentGuard` 入口与返回类型

```java
// CampusEnvironmentGuard.java:62
public final List<AntiCheatManager.DetectionDetail> enabledDetails(CampusDetectPolicy policy, List<AntiCheatManager.DetectionDetail> details)
// CampusEnvironmentGuard.java:101
public final List<AntiCheatManager.DetectionDetail> blockingDetails(CampusDetectPolicy policy, List<AntiCheatManager.DetectionDetail> details)
```

- `:66-68`：`if (!policy.getEnabled()) return emptyList();` ← **后台 `detect.enabled` 关闭时两类都返回空**
- `:70-99`：按 `CheatCategory` 逐类取开关 —— ROOT→`androidRoot`、MAGISK→`androidMagisk`、EMULATOR→`androidEmulator`、DUAL_APP→`androidMultiApp`、HOOK→`androidHook`、VPN/PROXY→`androidProxy`（`WhenMappings` `:24-56`）。即 **"是否拦截由后台 detect 策略逐类别开关决定"成立**。
- `:103-116`：`enabledDetails` 结果里**任一** detail 权重 `>= HIGH(15)` 即整集合返回为"拦截集合"。
- `:117-124`：否则累加权重，`< 61` → 返回 `emptyList()`，`>= 61` → 返回该集合。
- 策略字段定义：`CampusDetectPolicy(boolean enabled, androidRoot, androidEmulator, androidMultiApp, androidHook, androidMagisk, androidProxy, String banType, int banHours)`，`CampusDetectPolicy.java:12-24`；解析 `CampusAntiCheatRepositoryKt.java:226-252`（`enabled` 缺失 → 返回 null → 上游回落 `new CampusDetectPolicy(false,…)`，`:85/:92`）。

> 注意 `enabledDetails` 与 `blockingDetails` **相互独立**：`blockingDetails` 内部会再调一次 `enabledDetails`（`:104`），所以两者返回的是同一集合的不同副本。跑前 gate 用 `enabledDetails` 求和算 `SuspicionLevel`（`9$1:103-118`），用 `blockingDetails` 判是否 BLOCKED。

### A.4 调用点（全仓仅 2 处，登录/启动均不调用）

**① 跑前 gate（`SunshineRunPage.SECURITY_CHECK`）**

- 初始页：`SunshineRunFeatureKt.java:2279-2281` — `hasLocationPermission ? (runMode.getRequiresSecurityCheck() ? SECURITY_CHECK : RUN) : PERMISSION`；`RunMode.SUNSHINE("1","阳光跑",true,true,true,true)`（`RunMode.java:14`，`requiresSecurityCheck=true`）→ 阳光跑必经 `SECURITY_CHECK`。
- `LaunchedEffect` 注册：`SunshineRunFeatureKt.java:924`；协程体 `SunshineRunFeatureKt$RunTrackingFeature$9$1.invokeSuspend`：
  - `:103` `enabledDetails(policy.getDetect(), result.getDetails())`
  - `:104` `blockingDetails(policy.getDetect(), result.getDetails())`
  - `:106-112` 用 `enabledDetails` 求和 → `RangesKt.coerceIn(0,100)` → 命中 `SuspicionLevel` 区间（无命中回落 BLOCKED）
  - 判定分支（**以字节码为准**，`[字节码] /tmp/rt9` `SunshineRunFeatureKt$RunTrackingFeature$9$1.java:225-248`）：`blockingDetails.isEmpty()` 为**真 → 放行**（`GEOFENCE_CHECK`/`RUN`）；为**假 → BLOCKED**（`blockedReason = joinToString("\n")`）；放行且 `suspicionLevel == WARNING` 时 Toast「检测到可疑环境，本次记录将进入审核」。
  - ⚠️ **JADX 主产物把该条件写反**：`SunshineRunFeatureKt$RunTrackingFeature$9$1.java:123` 写成 `if (!listBlockingDetails.isEmpty()) { …放行… } else { …BLOCKED… }`，即"检测到拦截项才放行"。字节码为 `isEmpty()` 为真走放行（`L14c`）、非空走 BLOCKED，**与 JADX 恰好相反**。
- 策略来源：`SunshineRunFeatureKt$RunTrackingFeature$9$1$policyResult$1.java:66-74` — 优先取 `offlineConfig.getAntiCheat()`，为空且 `RunMode.SUNSHINE` → `Failure("请先同步校园跑配置")`。

**② 跑中 guard（`LocationForegroundService.startEnvironmentGuard`）**

```java
// LocationForegroundService.java:3669-3678
private final void startEnvironmentGuard() {
    if (!this.backendSessionEnabledForCurrentRun
        || (campusRunCoreManager = this.runCoreManager) == null
        || (campusPersistedRunStateCurrentState = campusRunCoreManager.currentState()) == null
        || (detectPolicy = campusPersistedRunStateCurrentState.getDetectPolicy()) == null
        || !detectPolicy.getEnabled()
        || (coroutineScope = this.serviceScope) == null) {
        return;
    }
    launch(IO) { ... }   // :3683 起的 C07371
}
```

- 唯一调用点：`LocationForegroundService.java:3578`（`beginLocalTracking` 末尾，`startPaceGuard/startCadenceGuard/startFiftyMeterGuard/startEnvironmentGuard/startStepDebug` 顺序调用）。
- 协程体（JADX 未能反编译，`[字节码] work/jadx_fallback/sources/.../LocationForegroundService.java`）：
  - `:3961-3963` `while (isRunning)`；`:3968-3969` `AntiCheatManager.getInstance(ctx).performFullCheck()`
  - 失败 → `Log.w("LocationFgService","运行环境检测未完成，将重试")` + 15s 后重试（`:3930` `r3 = 15000`，`:4086` `delay(r3)`）
  - `:4001` `CampusEnvironmentGuard.blockingDetails(policy, details)`
  - 非空 → `:4021-4064` `recordDetectedViolation(SOFTWARE_CHEATING, "后台环境防作弊：" + join("；"), {source="BACKEND_ENVIRONMENT_POLICY", categories=join(",")})`；成功 → `:4081` 区域 `withContext(Main){ markAntiCheatViolation(reason) }`（`LocationForegroundService$startEnvironmentGuard$1$2`，`LocationForegroundService.java:3771`）
  - 空 → 仅 `delay(15000)` 循环，**不产生任何违规**。

**"离线跑是否完全不检查？"——不是。**

| 前置 | 值（阳光跑离线） | 证据 |
|---|---|---|
| `backendSessionEnabledForCurrentRun` | `true` | `RunMode.SUNSHINE.requiresBackendSession=true`（`RunMode.java:14`）→ `EXTRA_BACKEND_SESSION_ENABLED`（`RunScreenKt.java:1534`）→ `startForegroundLocation` 形参 `:991` → 赋值 `:1041` |
| `detectPolicy` | 来自离线配置快照 | `OfflineRunLifecycleKt.java:147` `CampusDetectPolicy detect = antiCheat.getDetect()` → 构造 `:155` |
| `detectPolicy.enabled` | 由后台 `detect.enabled` 决定；缺失/非法 → `false` | `CampusAntiCheatRepositoryKt.java:85/:92/:229-231` |

⇒ 结论：离线跑**照样会**跑环境检测，只是当 `detect.enabled=false`（或整块 `detect` 缺失）时两条链都在入口 `return`。报告里"仅当后台会话开启时才检查"漏了 `detectPolicy.enabled` 这一半条件。

**`AntiCheatManager` 结果的其他消费者**：无。全仓 `performFullCheck|AntiCheatManager|CampusEnvironmentGuard` 命中文件仅 5 个（`AntiCheatManager.java`、`CampusEnvironmentGuard.java`、`LocationForegroundService.java`、`SunshineRunFeatureKt$RunTrackingFeature$9$1{,$rawResult$1}.java`）。`CheatCheckResult.getIsRooted/getIsHooked/.../getShouldBlock/getHasRisk` 全仓 **0 处引用**，登录、启动、`MainActivity` 均不调用。

### A.5 推荐 hook 层面（结论：Guard 为主 + performFullCheck 兜底，不要只 hook 私有 check*）

| 方案 | 覆盖 | 评价 |
|---|---|---|
| **hook `CampusEnvironmentGuard#blockingDetails` → `emptyList()`** | 跑前 gate（`9$1:104`）+ 跑中 guard（`jadx_fallback:4001`） | ✅ **首选**。一处两点全覆盖；不触碰检测逻辑，日志里仍会出现"防作弊检测结果"但无拦截 |
| **hook `AntiCheatManager#performFullCheck` → 干净 `CheatCheckResult`** | 上述两点 + 彻底消除 Xposed/Frida 自曝与 `Log.i("防作弊检测结果…")` | ✅ 推荐叠加。`Class.forName("de.robv...XposedHelpers")`（`:748`）、`27042` 端口（`:780`）、`/proc/self/maps`（`:795`）、栈帧扫描（`:808`）在 LSPosed 下都会真命中 |
| 只 hook 5 个 `check*Confidence` | ROOT / MAGISK **漏**（内联在 `performFullCheck` `:419-469`，没有独立方法） | ❌ 不完整 |
| 只 hook `detectPolicy.getEnabled()` | 需改 `CampusDetectPolicy`（data class，`final` 字段） | ⚠️ 可行但脆弱（构造点多、离线快照反序列化每次新建） |

```java
// 建议的 hook 伪码（LSPosed）
XposedHelpers.findAndHookMethod("com.example.xyp.util.CampusEnvironmentGuard", lpparam.classLoader,
    "blockingDetails",
    "com.example.xyp.network.campus.repository.CampusDetectPolicy", java.util.List.class,
    new XC_MethodReplacement() {
        @Override protected Object replaceHookedMethod(MethodHookParam p) {
            return java.util.Collections.emptyList();
        }
    });

XposedHelpers.findAndHookMethod("com.example.xyp.util.AntiCheatManager", lpparam.classLoader,
    "performFullCheck", new XC_MethodReplacement() {
        @Override protected Object replaceHookedMethod(MethodHookParam p) throws Throwable {
            Class<?> lvl = XposedHelpers.findClass(
                "com.example.xyp.util.AntiCheatManager$SuspicionLevel", lpparam.classLoader);
            Object clean = XposedHelpers.getStaticObjectField(lvl, "CLEAN");
            return XposedHelpers.newInstance(
                XposedHelpers.findClass("com.example.xyp.util.AntiCheatManager$CheatCheckResult", lpparam.classLoader),
                clean, 0, java.util.Collections.emptyList(),
                false, false, false, false, false, false);
        }
    });
```

---

## B. 运行时反作弊（`com.example.xyp.util.RuntimeCheatMonitor`）

### B.1 完整签名（返回类型已核对）

| 方法 | 签名 | 位置 |
|---|---|---|
| 启动 | `public final void startMonitoring()` | `:571` |
| 跑步开始 | `public final void onRunStarted(boolean stepAntiCheatEnabled)`（`$default` 掩码 1 → `true`，`:592`） | `:597` |
| 暂停 | `public final void onRunPaused()` | `:605` |
| 停止 | `public final void stopMonitoring()` | `:609` |
| 定位回调 | `public final void onLocationReceived(AppLocation location)` | `:620` |
| 速度异常 | `public final void onSpeedAnomaly(TrackRecorder$SpeedAnomalyEvent event)` | `:644` |
| 传感器轮询 | `public final void checkSensors()` | `:652` |
| 200m 结果回灌 | `public final void onFiftyMeterEvaluation(FiftyMeterAntiCheatState state)` | `:668` |
| 加事件 | `private final void addEvent(CheatEvent event)` | `:674` |
| 窗口裁剪 | `private final void trimEventWindow(long now)`（`EVENT_WINDOW_MS=300000`，`:38`；判定 `:686-689`） | `:680` |
| 重算嫌疑 | `private final void updateSuspicionLevel()` | `:701` |
| 打分 | `private final int calculateSuspicionScore()` | `:888` |
| 取作弊记录 | `public final CheatRecordData consumePendingCheatRecord()` | `:963` |
| 文案汇总 | `public final String getCheatReasonSummary()` | `:969` |
| 事件对象 | `CheatEvent(CheatEventType type, int severity, String message, long timestamp)`；`getType()/getSeverity()/getMessage()/getTimestamp()` | `:368-467`（构造 `:436`） |

事件生成点（全部 `addEvent` 调用）：

```java
// RuntimeCheatMonitor.java:624  MOCK_LOCATION      severity 10
// RuntimeCheatMonitor.java:634  GPS_TELEPORT       severity 8
// RuntimeCheatMonitor.java:636  GPS_ACCURACY_DROP  severity 4
// RuntimeCheatMonitor.java:647  SPEED_ANOMALY      severity 来自事件
// RuntimeCheatMonitor.java:656  SHAKE_DETECTED     severity 7（shakeCount > 30）
// RuntimeCheatMonitor.java:662  CADENCE_ANOMALY    severity 6
```

打分规则：`sumOfInt(每类最大 severity) * 4`（`:919`）→ 同时含 `GPS_TELEPORT|MOCK_LOCATION` 且含 `SHAKE_DETECTED|CADENCE_ANOMALY` 则 `*1.5`（`:951-956`）→ `eventWindow.size() > 10` 加 15（`:957-959`）→ `coerceIn(0,100)`（`:960`）。档位 `:710-715`：`>=60 FLAGGED`、`>=40 WARNING`、`<20 且无 200m 命中规则 → CLEAN`、否则 `WATCH`。`FLAGGED` 才生成 `CheatRecordData`（`:851-884`）。

### B.2 `markAntiCheatViolation` 与 `recordDetectedViolation`

```java
// com.example.xyp.location.LocationForegroundService.java:4262
public final void markAntiCheatViolation(String reason)
```
- 仅三件事：`:4263-4266` 去重短路（`violationReason` 相同或 `completedStopResult != null`）；`:4267-4270` 写 `_backendState.violationReason`；`:4272-4275` 刷通知栏「跑步记录中，已标记异常」；`:4276-4277` 起 IO 协程 `flushRunAutomatically()`。**不产生任何 `CampusRunViolationEvidence`**。

```java
// com.example.xyp.network.campus.run.CampusRunCoreManager.java:7419
public final boolean recordDetectedViolation(
        CampusRunViolationType type, String description,
        Map<String, String> details, long timestamp,
        Double latitude, Double longitude)
```
- Kotlin 默认参数（`$default` 掩码，`[字节码] work/core_fallback/.../CampusRunCoreManager.java:7338`）：`bit 4 → details = emptyMap()`、`bit 8 → timestamp = System.currentTimeMillis()`、`bit 16 → latitude = null`、`bit 32 → longitude = null`。
- 参数校验：`description` 非空白且 `timestamp > 0`；`latitude/longitude` 同时为 null 或同时合法（`-90..90 / -180..180`），否则 `false`（`:7422-7470`）。
- 落库 lambda（`:7472-7505`）：要求 `state.localRunStarted` 且 `(recordId > 0 || isOfflineRun(state))`；`OUTSIDE_FENCE` 在 `requiresFinalization/pendingCancellation` 时跳过；证据键 `run-<recordId>-violation-<code>`（`:7480`）；`SOFTWARE_CHEATING` 额外写 `softwareViolationReason`（`:7502-7504`）；返回 `pendingEvidence` 是否增长（`:7497`）。

### B.3 推荐 hook

| 目的 | hook 点 |
|---|---|
| 让 6 类事件彻底不存在（连本地嫌疑分/UI 徽标一起干净） | `RuntimeCheatMonitor#addEvent(CheatEvent)` → no-op（私有，`findAndHookMethod` 可命中） |
| 只压实时软违规（通知栏/自动 flush） | `LocationForegroundService#markAntiCheatViolation(String)` → no-op |
| 只压证据落库（`violations[]` 源头） | `CampusRunCoreManager#recordDetectedViolation(...)` → 恒 `false` |
| 只压摇步器/步频事件 | `RuntimeCheatMonitor#checkSensors()` → no-op（唯一调用者是 UI 10s 轮询 `RunScreenKt$RunScreen$36$1.java:62`，`delay 10000` 在 `:65`） |

---

## C. 人脸核验

### C.1 跑中抽检：`com.example.xyp.util.FaceCheckManager`

| 成员 | 签名 | 位置 |
|---|---|---|
| 轮询周期 | `DISTANCE_TICK_MS = 1000` | `:44` |
| 启动 | `public final void start()`（`:315-320` 重置 `retryCount/windowIndex`、`_event=IDLE`；仅 `policy.enabled && windows 非空 && windowIndex < windows.size` 才 `startDistanceTicker()` `:318-320`） | `:310-321` |
| ticker 协程 | `private final void startDistanceTicker()` / 内部 `C08391.invokeSuspend` | `:393-399`（`C08391` `:327-390`） |
| 1s 读里程 | `distanceMeters.invoke()`（`Function0<Double>`，实参为 `LocationForegroundService#currentRunDistanceMeters()`，`:3484`；方法引用包装 `beginLocalTracking$4` `:3584-3595`） | `:367-372` |
| 触发判定 | `FaceCheckManagerKt.shouldTriggerFaceCheck(double, CheckDistanceWindow, Double)` | `:374` |
| 触发动作 | `_event.setValue(FaceCheckEvent.REQUESTED)` | `:379` |
| 结束前补检 | `public final boolean requestDueCheckNow(double currentDistanceMeters)` | `:500-508`（`isBlockingRun()` 直接 `true` `:501`） |
| 结果回收 | `public final boolean onVerified(boolean success)` | `:511-549`（成功 → `windowIndex++` `:518`、`PASSED`；失败 → `retryCount < maxRetries` 则 `scheduleRetry` `:539`，否则 `FAILED`） |
| 阻塞判定 | `public final boolean isBlockingRun()`（`REQUESTED/VERIFYING/FAILED`） | `:574` |
| 恢复 | `public final void restorePendingCheck()` → `requestCheck()`（`_event=REQUESTED`） | `:467-469`、`:484-489` |
| Policy 默认值 | `firstDelayMs=180000`（`PaceAnomalyReportGate.REPORT_COOLDOWN_MS`）、`intervalMs=300000`（`PeriodicWorkRequest.MIN_PERIODIC_FLEX_MILLIS`）、`retryCooldownMs=30000`（`WorkRequest.DEFAULT_BACKOFF_DELAY_MILLIS`）、`maxRetries=2`、`checkDistanceWindows=emptyList()` | `:290` |

**触发判定函数（真正决定"是否抽检"的地方）**

```java
// com/example/xyp/util/FaceCheckManagerKt.java:21-25
public static final boolean shouldTriggerFaceCheck(double d, FaceCheckManager.CheckDistanceWindow window, Double d2) {
    Intrinsics.checkNotNullParameter(window, "window");
    double startMeters = window.getStartMeters();
    return (Double.isInfinite(d) || Double.isNaN(d)
         || Double.isInfinite(startMeters) || Double.isNaN(startMeters)
         || startMeters <= 0.0 || d < startMeters
         || (d2 != null && d >= d2.doubleValue())) ? false : true;
}
```

`resolvePlanDistanceFacePolicy(boolean faceVerificationEnabled, List<CheckDistanceWindow> planWindows, Policy sessionPolicy)`（`:27-30`）：`planWindows` 为空 → `policy.enabled = false`。

**怎么让它永不触发（三种，按推荐度）**

1. ✅ **最优**：hook `FaceCheckManagerKt#shouldTriggerFaceCheck` 恒 `false`。
   - 同时封死 ticker（`FaceCheckManager.java:374` 直调）与结束前拦截（`:504` 经 `shouldTriggerFaceCheck$default` `:14-19` 转发到同一方法）——**hook 非 `$default` 的 `shouldTriggerFaceCheck` 即可覆盖两处**；
   - 因为 `_event` 永远停在 `IDLE`，`isBlockingRun()` 恒 `false`，**不会**触发 `pauseRun("FACE_CHECK")`，也不会产生 `FAILED`/`retryCount`；
   - `start()`（`:310-321`）仍会启动 ticker（前提 `policy.getEnabled() && windows 非空`，`:318`），但 ticker 每 1s 只是空转，`onVerified` 不会被调用，`windowIndex` 不推进——`markFaceChecksCompleted` 只在上报路径里用，无副作用。
2. 次优：hook `FaceCheckManager#start()` no-op。**覆盖不全**：`restorePendingCheck()`（`:467`）→ `requestCheck()` 仍会把事件置 `REQUESTED`（`LocationForegroundService.java:4854`、`:8452` 在恢复/`onTaskRemoved` 时调用）。
3. 让窗口列表为空：`FaceCheckManagerKt#resolvePlanDistanceFacePolicy` 返回 `policy.copy(enabled=false, checkDistanceWindows=emptyList())`；但 `beginLocalTracking` 的 `if (facePolicy.getEnabled())`（`:3563`）会直接不创建 `FaceCheckManager`（`:3572-3573` 置 `null` 并把事件设为 `IDLE`），等价于彻底关闭——也可用，但会改变 `_faceCheckEvent` 初值路径。

**触发后的连带行为（必须知道）**

- `LocationForegroundService.beginLocalTracking.6.1.emit`（`:3633-3656`）：`REQUESTED` → `runCoreManager.markFaceVerificationPending(true)`（`:3643`）→ `FaceCheckAttentionAlertKt.requiresAttentionAlert` 提醒（`:3645`）→ 若 `RunState.RUNNING` 则 `pauseRun("FACE_CHECK")`（`:3651`）。
- 恢复跑（`:5254-5262`）：同一逻辑（`pauseRun("FACE_CHECK")` 在 `:5262`）。
- 结束前：`requestDueCheckNow(totalDistance)` 为 `true` → 记 `run_finish_blocked/face_check_required` → `pauseRun("FACE_CHECK_BEFORE_FINISH")`（`:6763`），并返回 `CampusRunStopResult(..., finishBlocked=true, ...)`。

### C.2 跑前人脸门：`PreRunFaceGate` 完整流程

```
SunshineRunFeature (页面 SECURITY_CHECK) 
  └─ PreRunFaceGate  (:737 起；调用点 :458)
       ├─ CONSENT      FaceConsentScreenKt.FaceConsentScreen  (:1000 分支 → :1001)
       │                └─ 同意 lambda  PreRunFaceGate$lambda$44$lambda$43  (:1133-1140)
       │                    ├─ 无 CAMERA 权限 → launcher.launch(CAMERA)
       │                    └─ 有 → page = PREPARING
       ├─ PREPARING    LaunchedEffect → SunshineRunFeatureKt$PreRunFaceGate$2$1  (:911-924)
       │                └─ PreRunFaceBaselineKt.preparePreRunFaceBaseline(personId, isLoggedIn, sync)  (:88)
       │                    Ready            → page = CAPTURE  (:1187)
       │                    EnrollmentRequired → BLOCKED「尚未录入人脸…」 (:1181-1184)
       │                    FeatureExtractionFailed → onBaselineFeatureExtractionFailed（允许继续开跑） (:1168-1173)
       │                    Unavailable      → BLOCKED「暂时无法读取人脸底图…」 (:1176-1179)
       ├─ CAPTURE      FaceCaptureScreen(FaceCaptureMode.VERIFY)  (:1000)
       │                └─ onCaptured(imagePaths) → PreRunFaceGate$lambda$53$lambda$49$lambda$48  (:1127-1139)
       │                    └─ 协程 SunshineRunFeatureKt$PreRunFaceGate$5$1$1$2
       │                        └─ identityResult 协程 $5$1$1$2$identityResult$1$1
       │                            ├─ offlineIdentityStore.currentForVerification()
       │                            ├─ offlineFaceLibrary.contains(personId)
       │                            ├─ OfflineFaceVerifierKt.verifyOfflineIdentity$default(library, personId, imagePaths, null)
       │                            ├─ faceVerificationFailureTracker.recordComparison(personId, decision.getPassed())
       │                            └─ decision.getPassed() → return personId
       │                               !passed → throw IllegalStateException("现场人脸与当前账号的人脸底图不匹配" + scoreSummary + 提醒)
       └─ 通过         onVerified(personId)  (:100-104)
                        └─ SunshineRunFeatureKt$RunTrackingFeature$12$10$1$1:114
                             RunTrackingFeature$confirmPreparedRunAfterFace(context)  (:2217-2233)
                             → ACTION_CONFIRM_PRE_RUN_FACE
                             → LocationForegroundService.confirmPreparedRunAfterFace()  (:4416-4427)
                             → beginLocalTracking(...)  ← 跑步才真正开始
```

> ⚠️ **JADX 主产物把"通过"判断写反**：`SunshineRunFeatureKt$PreRunFaceGate$5$1$1$2$identityResult$1$1.java:70` 与 `:100` 显示 `if (offlineIdentityDecision.getPassed()) { throw ... }`。字节码（`[字节码] /tmp/pfg` 同名文件 `:125-130`）为 `if (getPassed()) return personId;` 否则 throw。**以字节码为准。**

**比对结果在哪产生（方法签名全）**

| 方法 | 签名 | 位置 |
|---|---|---|
| 离线比对总入口 | `public static final Object verifyOfflineIdentity(LocalFaceLibrary library, String expectedPersonId, List<String> imagePaths, Float threshold, Continuation)`（`$default` 掩码 8 → `threshold=null`） | `com/campus/run/OfflineFaceVerifierKt.java:126`（`[字节码] /tmp/ofv` `:270-413`） |
| 单帧匹配结果 | `OfflineFrameMatch(float similarity, boolean passed)` | `com/campus/run/OfflineFrameMatch.java:11-12` |
| **多帧判定** | `public static final OfflineIdentityDecision decideOfflineIdentity(List<OfflineFrameMatch> matches)` | `com/campus/run/OfflineFaceVerifierKt.java:53-83` |
| 判定结果 | `OfflineIdentityDecision(boolean passed, float medianSimilarity, int passedFrames, int totalFrames)`；`scoreSummary():String` `:100` | `com/campus/run/OfflineIdentityDecision.java:11-16` |
| 单帧取最优 | `public static final OfflineFrameMatch bestExpectedFaceMatch(List<OfflineFrameMatch>)` | `OfflineFaceVerifierKt.java:85-116` |
| 阈值（后台覆盖） | `public static final Float similarityThreshold(CampusFacePolicy, long at)`（百分数 /100） | `OfflineFaceVerifierKt.java:141-190` |
| 特征库检索 | `public final Object searchAllFaces(FaceImage, int topK, Float threshold, Continuation)` | `com/example/xyp/face/LocalFaceLibrary.java:589` |
| 向量索引 | `public final synchronized List<FaceSearchMatch> search(float[] candidate, int topK, Float threshold)`；`defaultThreshold` 来自 `FaceVectorIndex(FaceFeatureVersion, float)` `:28`；`passed` 判定在 `search$lambda$5` `:125-129`（`fCosine >= f`，`:128`） | `com/example/xyp/face/FaceVectorIndex.java:96-122`（`:96` 签名，`:104` 取默认阈值） |
| 决策引擎 | `public final MultiFrameFaceDecision verify(float[] reference, List<float[]> candidates)`；`public final float[] fuseRegistrationEmbeddings(List<float[]>)`；构造 `FaceDecisionEngine(float matchThreshold, int minPassedFrames, float weakMatchMargin, float minRegistrationConsistency)` | `com/example/xyp/face/FaceDecisionEngine.java:100-138`、`:44-98`、`:24-41` |
| 引擎构造（阈值来源） | `new FaceDecisionEngine(metadata.getComparison().getMatchThreshold(), 0, 0.0f, 0.0f, 14, null)` → `minPassedFrames` 默认 2（`:41`） | `com/example/xyp/face/LocalFaceRecognizer.java:183` |
| 模型清单 | `assets/face_model_manifest.json` `matchThreshold = 0.72`、160×160×3 RGB、128 维 L2 | `work/jadx/resources/assets/face_model_manifest.json` |

`decideOfflineIdentity` 关键实现（`:53-83`）：帧数 <2 直接 `IllegalArgumentException`；相似度排序取**中位数**（偶数帧取中间两帧均值）；`passedFrames = count(passed)`；返回 `new OfflineIdentityDecision(i >= 2, median, i, matches.size())`（`:82`）——**"至少 2 帧通过"硬编码为常量 2，与 `FaceDecisionEngine.minPassedFrames` 各自独立**。

**最省事的绕过点**

| 方案 | 操作 | 评价 |
|---|---|---|
| ✅ **首选** | hook `OfflineFaceVerifierKt#decideOfflineIdentity(List)` → 恒 `new OfflineIdentityDecision(true, 1.0f, 3, 3)` | 单点覆盖**跑前门**（`identityResult$1$1:69-70`）与**跑中**（`RunTrackingFeature$12$13$1$2:296` 用 `decision.getPassed()`）；不碰相机/TFLite，不改状态机，`confirmPreparedRunAfterFace` 链路完整 |
| 次选 | hook `LocalFaceLibrary#searchAllFaces` → 每帧返回含目标 `personId` 的 `FaceSearchMatch(similarity=1.0f, passed=true)` | 需构造 `DetectedFaceMatches/FaceSearchMatch`，且 `FaceVectorIndex.search` 的 `passed` 由 `cosine >= threshold` 决定（`:118`），仍要一并伪造 |
| 次选 | hook `FaceVectorIndex#search(float[],int,Float)` → 返回 `FaceSearchMatch(personId, 1.0f, true, version)` | 只影响"底库检索"；`passed` 由 `cosine >= threshold` 在 `search$lambda$5` 决定（`FaceVectorIndex.java:128`）；跑前 `offlineFaceLibrary.contains()`（`identityResult:83-89`）仍需底库有该 personId |
| ❌ 不推荐 | hook 状态机让 `FACE_VERIFY`/`PreRunFaceGatePage.CAPTURE` 直接通过 | 会跳过 `onVerified(personId)` → `confirmPreparedRunAfterFace` 不被调用 → `ACTION_CONFIRM_PRE_RUN_FACE` 不发 → `awaitingPreRunFace` 永真，跑步**根本不会启动**（`LocationForegroundService.java:4418-4421` 的守卫） |
| 附带 | hook `FaceVerificationFailureTracker#recordComparison` 恒返回"成功" | 只影响提示文案，不能替代判定 |

**跑中结果回流（签名全）**

```java
// com.example.xyp.location.LocationForegroundService.java:6374
private final void onFaceVerificationResult(boolean passed, boolean comparisonCompleted, String photoPath) throws IOException
// com.example.xyp.location.LocationForegroundService.java:6432
private final void handleFaceVerificationResult(boolean passed, boolean comparisonCompleted, String photoPath)
```
- 入口：`onStartCommand` 收 `ACTION_FACE_RESULT` → `:868`（`EXTRA_FACE_RESULT_PASSED` / `EXTRA_FACE_COMPARISON_COMPLETED` / `EXTRA_FACE_EVIDENCE_PHOTO_PATH`，常量 `:172-183`）。
- `:6378-6410` 照片 `RunFaceEvidenceFiles.ownedPhoto(filesDir, photoPath)`；无 `pendingEvidence` 引用则 `delete()`。
- `handleFaceVerificationResult`：`:6437-6439` `faceCheckManager == null → return`；`:6440` `onVerified(passed)` 为 `false` → `Log.w("忽略不属于当前跑中核验的迟到人脸结果")`；`:6444-6448` `backendSessionEnabledForCurrentRun` 才 `recordInRunFaceComparison(...)`；`:6451-6456` 连续失败达阈值 → Toast「跑中人脸连续核验失败 10 次…」+ `markAntiCheatViolation(proxyRunningReason)`。

```java
// com.example.xyp.network.campus.run.CampusRunCoreManager.java:7012
public final boolean recordInRunFaceComparison(boolean passed, boolean comparisonCompleted,
                                               long timestamp, Integer completedCheckCount,
                                               String evidencePhotoPath)
// 默认参数：$default(..., int mask, Object) :7005（bit 4 → timestamp=0，bit 8 → count=null，bit 16 → photoPath=null）
```
- lambda `:7022-7075`：`i = coerceAtLeast(consecutiveInRunFaceFailures,0)`；`!z(comparisonCompleted)` → 不变；`z2(passed)` → 归零；否则 `i++`；`:7042` `z3 = z && !z2 && i >= 10`；`:7047` `proxyRunningReason = "代跑：跑中连续人脸识别失败 10 次"`；事件 `FACE_CHECK`（`:7072`）的 extra 含 `passed/comparisonCompleted/verificationStage=running/consecutiveFailures/failureThreshold=10`，代跑时追加 `cheatType=PROXY_RUNNING/remark=代跑/failReason/cheatFlag=1/accountMarkRequested=true`（`:7063-7070`）。

### C.3 活体检测

`FaceLivenessSequenceEngine` 只由 `CampusFaceSdk.createLivenessChallenge()`（`com/example/xyp/face/CampusFaceSdk.java:50-57`）构造，全仓无调用方（`FaceLivenessSequenceEngine|FaceLivenessEngine|CampusFaceSdk` 的其它命中均为 `CampusFaceSdk.create/openFaceLibrary`）。**跑前/跑中核验流程不含活体**，与报告一致。

---

## D. 其他需要压制的点

### D.1 `MOCK_LOCATION`（`LocationForegroundService.java:2633` 附近）

判定产生处：`com/example/xyp/location/LocationManager.java:317`

```java
// LocationManager.java:317-320
AppLocation appLocation = new AppLocation(..., LocationCompat.isMock(location), ...);
if (appLocation.isMock()) {
    setError(MOCK_LOCATION_DETECTED, "检测到模拟定位");   // -1006，:49
}
```

`AppLocation.isMock == true` 时的完整行为链（`LocationForegroundService$startRuntimeCollectors$6$1.emit`）：

```
:2626  if (appLocation.isMock())
:2627-2630   runtimeCheatMonitor.onLocationReceived(location)
             → RuntimeCheatMonitor:620-628  addEvent(MOCK_LOCATION, 10, "系统检测到模拟定位") + updateSuspicionLevel()
:2631-2641   if (backendSessionEnabledForCurrentRun)
               && trackRecorder.state == RUNNING
               && runCoreManager != null
:2633            recordDetectedViolation(SOFTWARE_CHEATING("04"),
                     "Android系统检测到模拟定位", {detection=MOCK_LOCATION}, now, null, null)
:2634-2639       成功 → withContext(Main) { LocationForegroundService$startRuntimeCollectors$6$1$1$1 }
:45                  markAntiCheatViolation("Android系统检测到模拟定位")
:2642  else  ← 非 mock 才走正常链路
:2643-2649   updateFenceCredit(location)（仅在 RUNNING/PAUSED）
:2655-2660   runtimeCheatMonitor.onLocationReceived(location)
:2663+       trackRecorder.onLocationReceived(...) → 记账/轨迹
```

⇒ **mock 定位会被完全排除在轨迹/里程之外**（正常记账分支在 `else` 里），只产生两件事：本地 `MOCK_LOCATION` 事件（severity 10，可把嫌疑分推到 WARNING/FLAGGED）与 `SOFTWARE_CHEATING("04")` 证据（`run-<recordId>-violation-04`，同时写 `softwareViolationReason`）。

**hook**：`AppLocation#isMock()Z` 恒 `false`（`AppLocation.java:171`；同义 `getIsMock()Z` `:33`）。同时需 `LocationManager#handlePlatformLocation` 不再 `setError(-1006)`——它只看 `appLocation.isMock()`，hook 后自然消失。若只 hook `recordDetectedViolation`，`MOCK_LOCATION` 事件与"定位被丢弃"仍在。

### D.2 `FiftyMeterAntiCheatGuard#matches` 与调用点

```java
// com/example/xyp/util/FiftyMeterAntiCheatGuard.java:150
private final List<FiftyMeterRule> matches(List<FiftyMeterSegment> window, boolean stepRulesEnabled)
// 评估入口 :52
public final FiftyMeterEvaluation evaluate(FiftyMeterAntiCheatState state, FiftyMeterSample sample,
                                          boolean stepsKnown, boolean stepRulesEnabled)
// 断连续性 :41
public final FiftyMeterAntiCheatState breakContinuity(FiftyMeterAntiCheatState state, FiftyMeterSample sample)
```
- 常量：`RULE_SET="two-hundred-meter-two-consecutive-v4"`（`:25`）、`PREVIOUS_RULE_SET="two-hundred-meter-weight-10-v3"`（`:24`）、`SEGMENT_METERS=200.0`（`:26`）、`WINDOW=2`（`:27`，**全类 0 引用**）。
- `matches` 内部只处理 `window.size() == 2`（`:153`），只产出 S1（`:160/:165`）、S2（`:173/:178`，`stepRulesEnabled` 门 `:168`）、S3（`:186/:191`）、S5（`:200/:210`，门 `:194`）、S4（`:232/:236`，门 `:194`）、S6（`:246/:249`，门 `:194`）。**7 条交通类规则（`CAR_FAST/ELECTRIC_SPEED/ELECTRIC_CV/SKATE_STEPS/SKATE_JUMP/BICYCLE_SPEED/BICYCLE_CV`）在 `matches` 内 0 引用**（`sed -n '150,254p' | grep -o 'FiftyMeterRule\.[A-Z_0-9]*'` 结果仅 S1~S6 各 2 次）。
- 唯一调用点：`FiftyMeterAntiCheatGuard.java:87`（`evaluate` 内部）；`evaluate` 唯一外部调用点：`LocationForegroundService.java:4046`（`observeFiftyMeterRules`，方法体 `:4004-4096`）。
  - 前置门：`:4020-4038` `FiftyMeterObservationGate.usableAccuracy` + `continuous(distance, elapsed)`，不满足 → `breakFiftyMeterContinuity()` 并跳过。
  - 结果落库：`:4048-4052` `runCoreManager.recordFiftyMeterEvaluation(evaluation, ts, lat, lng, stepEvidence+observationPolicy, creditEligible)`。
  - 回灌嫌疑分：`:4084-4087` `runtimeCheatMonitor.onFiftyMeterEvaluation(state)`。
  - 强停：`:4090-4092` `forcedStopReason != null → markAntiCheatViolation(forcedStopReason)`。
- 规则命中 → 事件/证据映射：`CampusRunViolationEvidenceMapper.java:49-91`（只接受 `veto || countsTowardsStop`，`:70`；`veto={S1,S2}`、`countsTowardsStop={S3,S4,S5,S6}`，`FiftyMeterRule.java:99-105`）；只命中 S1 → `PACE_ANOMALY("07")`，其余 → `TRANSPORT("03")`（`:88-90`）。

**hook**：`evaluate(...)` → `new FiftyMeterEvaluation(state, emptyList(), emptyList(), emptyList())`。
注意构造是 **4 参**（`FiftyMeterEvaluation.java:82`：`(FiftyMeterAntiCheatState state, List<FiftyMeterSegment> segments, List<? extends FiftyMeterRule> newRules, List<FiftyMeterRuleHit> hits)`），`segments/newRules/hits` 均 `checkNotNull` 不可传 null；合成构造（`:97-99`）的默认值就是三个 `emptyList()`，掩码 `14`。

### D.3 `RunCadenceGuard` 评估方法签名

```java
// com/example/xyp/util/RunCadenceGuard.java:23
public final boolean needsStepFlush(RunCadenceGuardState state, RunCadenceSample sample)
// com/example/xyp/util/RunCadenceGuard.java:37
public final RunCadenceEvaluation evaluate(CampusCadencePolicy policy, RunCadenceGuardState state,
                                          RunCadenceSample sample, boolean stepsKnown)
// com/example/xyp/util/RunCadenceGuard.java:18
public static final double SEGMENT_METERS = 200.0d;
```
- 公式（`:52-58`）：`cadence = 60000 * Δsteps / Δms`；`stride = Δdistance / Δsteps`（仅 `steps > 0`）。
- 计数（`:61-63`）：`cadenceAbnormalCount += (cadence > policy.segmentCadence ? 1 : 0)`；`strideAbnormalCount += (stride > policy.segmentStride ? 1 : 0)`。
- 强停（`:66-72`）：`cadenceAbnormalCount > policy.segmentCadenceAbnormalTimes` 或 `strideAbnormalCount > policy.segmentStrideAbnormalTimes` → 写 `forcedStopReason`（"分段步频异常 N 次，超过后台上限 M 次" / "分段步幅异常…"）。
- 调用点：`LocationForegroundService.startCadenceGuard`（`:4143-4160` 前置门：`backendSessionEnabledForCurrentRun && !stepAntiCheatExempt && cadencePolicy != null`）→ 协程 `C07361`（JADX 未能反编译；`[字节码] work/jadx_fallback/.../LocationForegroundService.java:3660-3730`：`needsStepFlush` `:3670` → `evaluate` `:3711` → `recordCadenceEvaluation` `:3722` → `forcedStopReason` → `markAntiCheatViolation` `:3730+`）。

**hook**：`evaluate(...)` → `new RunCadenceEvaluation(state, sample, null)`（`RunCadenceEvaluation.java:72-77`，三参构造第三参可空）。

### D.4 `PaceAnomalyReportGate` 入口

```java
// com/example/xyp/location/PaceAnomalyReportGate.java:52
public final boolean observe(TrackRecorder$SpeedAnomalyEvent event, double speedMetersPerSecond,
                             double accuracyMeters, boolean eligible, long nowMillis)
// :43
public final void reset()
```
- 常量全部 `@Deprecated` 但代码用字面量（`:14-32`）：`MIN_SPEED=8.0`、`MAX_ACCURACY=10.0`、`CONFIRM_POINTS=3`、`CONFIRM_WINDOW_MS=15000`、`MAX_SPEED_DELTA=3.0`、`MIN_SEVERITY=7`、`REPORT_COOLDOWN_MS=180000`。
- 入口短路（`:53-59`）：`!eligible || NaN/Inf || speed<8.0 || NaN/Inf(acc) || acc<0 || acc>10.0` → `clearCandidate()`（`event==null` 时连 `lastStartedEvent` 一起清）→ `false`。
- `eligible` 的真实表达式（JADX 主产物折叠成恒 `false`，**以字节码为准**，`[字节码] work/jadx_fallback/.../LocationForegroundService.java:6060-6093`）：
  `localRunStarted && recordId != null && (recordId > 0 || offlineRulesForCurrentRun != null) && distanceCountingEnabledForCurrentRun && state == RUNNING && duration >= 60000 && totalDistance >= 200.0`
- 调用点：`LocationForegroundService.java:2738`（主链路）、`:2861`、`:2927`（另一条 mock/非 mock 分支），命中 → `recordDetectedViolation(PACE_ANOMALY("07"), "连续高精度定位点检测到异常高速：…")`（`:2746/:2869/:2935`）。

**hook**：`observe(...)` 恒 `false`。

### D.5 结算冻结：`freezeOfflineResult` / `OfflineRunModelsKt`

调用链：`CampusSqliteRunStore.closeCompleted(state)`（`:448-457`）→ `closeCompleted$lambda$32`（`:459-470`）→ `OfflineRunModelsKt.freezeOfflineResult(state, endedAt)`（`OfflineRunModelsKt.java:101-289`）。

**`violations` 怎么进 frozen_result**

| 步骤 | 代码 | 位置 |
|---|---|---|
| 1 | `metrics` 取 `pendingSettlement.metrics`，距离/时长非法则抛 `IllegalArgumentException` | `:118-129` |
| 2 | 距离按 `CampusRunMaximumDistanceKt.getMaximumDistanceMeters(planSnapshot)` 夹紧，重算配速/速度/卡路里/步幅，`stepCount=0`、`averageCadence=0` | `:130-136` |
| 3 | `listMissingMetricNotes = missingMetricNotes(metrics, points.size, rawStepCount)` | `:137`（定义 `:66-91`：距离 ≤0 或时长 ≤0 各一条） |
| 4 | `evaluate(validityRule, distance, durationMs, total, virtual, camera)` + `evaluateCompletion(...)` | `:138-139`（`CampusRunValidityKt.java:94`/`:27`） |
| 5 | **证据四源合并**：`detectedViolationEvidence`（`:140`）+ `pendingEvidence`（`:145`）+ `finalRequirementEvidence`（`:150`）+ `metrics.runtimeEvidence`（`:155`）→ 按 `clientEvidenceKey` 去重（`:161-165`） | `:140-165` |
| 6 | `invalidReasons = validity.invalidReasons`；**若 `missingMetricNotes` 非空 → `invalidReasons = null`**（原因整体丢弃） | `:169-175` |
| 7 | 对每条 `invalidReason` 生成 `CampusRunViolationEvidence("run-<clientSessionId>-settlement-<i>", 0L, type, endedAt, reason, details+{source=OFFLINE_SETTLEMENT})`；type 判定：等于 `distanceInvalidReason`→`INSUFFICIENT_DISTANCE("06")`，属于 `checkpointInvalidReasons`→`MISSING_CHECKPOINT("05")`，否则 `PACE_ANOMALY("07")` | `:177-230`（键 `:197`/`:224`） |
| 8 | `listDistinct = distinct(violationDetails.map { detectResult })` | `:234-240` |
| 9 | `list5 = listOfNotNull(confirmedViolationReason(state), state.proxyRunningReason)` | `:241`（`confirmedViolationReason` 定义 `CampusRunCoreManagerKt.java:484-513`：softwareViolationReason → paceGuard.forcedStopReason → cadenceGuard.forcedStopReason → fiftyMeter.forcedStopReason → `detectedViolationEvidence.firstOrNull()?.detectResult`） |
| 10 | 诊断文案：`missingMetricNotes` + `list5` + `runtimeObservations`（经 `withoutIgnoredGpsGradeNotes`）→ 过滤空白与已含文本 → `listDistinct2` | `:242-265` |
| 11 | `z = (listDistinct.isEmpty() && list5.isEmpty()) ? false : true`；`cheatFlag = z ? "1" : "0"` | `:266-267` |
| 12 | `locallyValid`：`z==false` → `true`（并要求 `missingMetricNotes` 空，否则 `null`）；`z==true` 且（`listDistinct` 空 或 `resultMode==TEACHER`）→ `null`；否则 `false` | `:268-286` |
| 13 | `return new OfflineFrozenResult(clientSessionId, planId, fenceId, digest, start, end, scopeFingerprint, metrics, resultMode, locallyValid, violations=listDistinct, violationDetails=listBuild, diagnosticNotes=listDistinct2)` | `:289`（构造 `OfflineFrozenResult.java:137-157`：`violations` `:155`、`violationDetails` `:156`、`diagnosticNotes` `:157`） |

**`isWhitelist` 怎么来**

`OfflineRunLifecycleKt.java:84-87` 要求离线配置 `config.stepAntiCheatExempt` 非空（否则 `IllegalArgumentException("步数防作弊白名单状态尚未映射")`）→ 构造 `CampusPersistedRunState` 时作为 `stepAntiCheatExempt` 传入（`OfflineRunLifecycleKt.java:153` 的 `Boolean.valueOf(zBooleanValue)`，对应 `CampusPersistedRunState.copy(...)` 第 **69** 个参数 `Boolean stepAntiCheatExempt`，`CampusPersistedRunState.java:584`；掩码位 `i11 & 4`）→ 提交时：

```java
// OfflineSubmitPayloadKt.java:282-284
Boolean stepAntiCheatExempt = offlineRunHistoryItem.getState().getStepAntiCheatExempt();
put(jsonObject2, "isWhitelist", stepAntiCheatExempt != null ? (stepAntiCheatExempt ? "1" : "0") : null);
put(jsonObject2, "hasViolation", (arrayList7.isEmpty() && arrayList13.isEmpty()) ? "0" : "1");
```

- `arrayList7` = `result.getViolationDetails()` 按 `clientEvidenceKey` 去重后的列表（`:113-120`）。
- `arrayList13` = "摘要违规" 三元组，只由 `violations` 文本里以 `有效里程不足`→`"06"`、含 `打卡点不足`→`"05"`、以 `平均配速`→`"07"` 开头的条目生成（`:150-186`），再剔除已由 `violationDetails.detectResult` 覆盖的文本（`:188-195`）。
- `violations[]` 组装：`violationDetails` 逐条 `toSubmitJson`（`:451-454`，`jsonObject2.add("violations", jsonArray4)` `:467`），再追加摘要三元组（`:455-465`）。`toSubmitJson` 字段见 `:500-534`（`clientEvidenceId` ≤64、`detectResult` ≤100、`remark` 为 details 排序后 `k=v` 以 `；` 连接 ≤500、`captureUrl` 仅 http/https）。
- ⇒ **`hasViolation` 只由 `violationDetails` + 三类文本摘要决定，不看 `diagnosticNotes`**。要 `hasViolation="0"` 必须让 `violationDetails` 为空，且 `violations` 里不含上述三类前缀文本。

**hook**：`freezeOfflineResult` 后置替换为 `new OfflineFrozenResult(clientRunId, planId, fenceId, configDigest, startedAtMillis, endedAtMillis, scopeFingerprint, metrics.copy(cheatFlag="0", riskScore=0.0), resultMode, true, emptyList(), emptyList(), null)`；或更稳：`submitPayload` 返回前 `jsonObject2.add("violations", new JsonArray())`、`put("hasViolation","0")`。

### D.6 `OUTSIDE_FENCE` / `OUTSIDE_VALID_TIME`（离线跑是否生效）

```java
// com.example.xyp.location.LocationForegroundService.java:6284
public final Object updateFenceCredit(AppLocation appLocation, Continuation<? super Unit> continuation)
```
- 门 1 `:6290-6292`：`if (!this.creditFenceRequired) return`；`creditFenceRequired = (fenceId != null || planId != null)`（`startForegroundLocation` `:1043-1044`；恢复路径 `:6219`）。
- 门 2 `:6293-6297`：`localCreditFence == null` → `setDistanceCountingEnabled(false, "LOCAL_RULES_UNAVAILABLE")` 并 return（围栏来自 `loadCreditFence()` `:1329/:1856` + `installLocalCreditFence()` `:1340/:1467/:1867`）。
- 判定 `:6298-6309`：`LocalRunFence#check(lat, lng, time)`（`LocalRunFence.java:49`）→ `Outside(verdict)`；`setDistanceCountingEnabled(inside, "LOCAL_INSIDE/LOCAL_OUTSIDE/LOCAL_CLOSED")`。
- 门 3 `:6315-6317`：`!backendSessionEnabledForCurrentRun || inside || state ∉ {RUNNING, PAUSED} || (!outside && state != RUNNING)` → return。
- 违规 `:6318-6326`：`recordDetectedViolation(outside ? OUTSIDE_FENCE("09") : OUTSIDE_VALID_TIME("08"), "跑步期间定位确认超出学校电子围栏" / "跑步期间已超出开放时间", {source=LOCAL_CACHED_RULES}, time, lat, lng)` → 成功则主线程 `markAntiCheatViolation(reason)`（`C07512`，`:6360`）。
- 额外豁免：`recordDetectedViolation$lambda$76` 对 `OUTSIDE_FENCE` 且 `requiresFinalization || pendingCancellation` 时直接跳过（`:7478-7480`）。
- **离线跑是否生效：生效。** 阳光跑必带 `fenceId`/`planId`（`RunScreenKt.java:1547-1550` 放 `EXTRA_FENCE_ID`；`EXTRA_PLAN_ID` 在 `:1538-1540`），`backendSessionEnabledForCurrentRun=true`，因此 `creditFenceRequired=true` 且门 3 通过；只要离线配置里有本场围栏/开放时段（`OfflineRunLifecycleKt.java:59-61` 缺围栏直接抛"本地跑步缺少围栏"），出围栏/超时段就会落 `09`/`08`。
- **hook**：
  - ⚠️ **陷阱**：`updateFenceCredit` 是围栏跑里**唯一**能把 `distanceCountingEnabledForCurrentRun` 打开的地方（`:1045` 初值 `distanceCountingEnabled && !creditFenceRequired` 对围栏跑恒为 **false**；能传 `true` 的 `setDistanceCountingEnabled` 调用全仓仅 `:6309` 一处，其实参 `z2 = campusLocationResultCheck instanceof CampusLocationResult.Inside`）。**直接把 `updateFenceCredit` hook 成空返回会让离线阳光跑里程恒为 0。**
  - ✅ **首选**：hook `LocationForegroundService#updateFenceCredit(AppLocation, Continuation)` → 先 `XposedHelpers.callMethod(p.thisObject, "setDistanceCountingEnabled", true, "LOCAL_INSIDE")`，再返回 `Unit.INSTANCE`。一处同时消掉 `09`/`08` 与 `markAntiCheatViolation`，且保住里程。
  - ✅ **次选（更干净）**：hook `LocalRunFence#check(double,double,long)` → `new CampusLocationResult.Inside(XposedHelpers.getObjectField(p.thisObject, "fence"), verdict)`，`verdict = new CampusLocationVerdict(fence.getArea().getFenceId(), true, true, "", "", null)`（`CampusLocationVerdict.java:106`，6 参；`nearestCheckpointId/Name` 为 `checkNotNull` 必须传非 null 空串）。原逻辑 `z2==true` 自然 `setDistanceCountingEnabled(true)` 且门 3 直接 return。
  - 兜底 `CampusRunCoreManager#recordDetectedViolation(...)` → `false`（不动里程，只断证据）。

---

## E. 报告 `02-anticheat.md` 结论核验

| # | 报告结论 | 判定 | 证据 / 修正 |
|---|---|---|---|
| 1 | 环境检测权重 0/3/8/15/25，≥21 WATCH / ≥41 WARNING / ≥61 BLOCKED；是否拦截由后台 `detect` 策略逐类别开关决定 | ✅（2 处偏差） | 权重 `AntiCheatManager.java:100-104`；档位 `:131-134` + `:489-499`；逐类开关 `CampusEnvironmentGuard.java:70-99` + `CampusDetectPolicy.java:12-24`。**偏差 a**：实际拦截条件是"**任一**启用类别证据权重 ≥ HIGH(15) 即拦截"，≥61 只是兜底累加路径（`CampusEnvironmentGuard.java:103-124`），不是"总分 ≥61 才拦"。**偏差 b**："仅当后台会话开启时才检查"不完整——还需 `detectPolicy.enabled == true`（`LocationForegroundService.java:3674`、`CampusEnvironmentGuard.java:66`），否则跑前跑中都不检查；离线跑同样受该开关约束，不是"离线完全不检查" |
| 2 | 摇步器阈值恒 20 rad/s、`shakeCount` 只增不减、靠 UI 10s 轮询、`SHAKE_DETECTED` 永不生成上报证据 | ✅ | 阈值公式 `GyroscopeManager.java:68-70`（`32.5 - 5*2.5 = 20`），`DEFAULT_SHAKE_THRESHOLD=15.0f` 死常量 `:30`（全仓 1 处声明 0 引用），`setSensitivity` 仅定义 `:72` 无调用；`shakeCount++` 只增 `:398-400`，仅 `reset()` 归零 `:374`（`start()` `:336` 调用）；UI 轮询 `RunScreenKt$RunScreen$36$1.java:62`（`checkSensors()`）+ `:65`（`delay(10000L)`），`checkSensors` 全仓仅此 1 个调用点；事件映射表只有 SPEED/CADENCE `CampusRunViolationEvidenceKt.java:33-47` |
| 3 | 200m 规则集只有 S1~S6 生效、7 条交通类死枚举 | ✅（补 1 点） | `matches` 只处理 `window.size()==2`（`FiftyMeterAntiCheatGuard.java:153`）且只 add S1~S6（`:160/:165/:173/:178/:186/:191/:200/:210/:232/:236/:246/:249`）；7 条规则全仓除自身定义零引用；`WINDOW=2`（`:27`）零引用。**补充**：S2/S4/S5/S6 受 `stepRulesEnabled` 门控（`:168`、`:194`），步数白名单下只剩 S1/S3 |
| 4 | 人脸：3 帧至少 2 帧过、中位数相似度、连续失败 10 次 → PROXY_RUNNING；活体检测未调用 | ✅（1 处 JADX 陷阱） | 3 帧 `FaceCaptureScreenKt.java:129`（`FACE_BURST_COUNT=3`）+ `:130`（330ms）；中位数 + `i>=2` `OfflineFaceVerifierKt.java:63-82`；`FaceDecisionEngine` 同口径 `minPassedFrames=2` `FaceDecisionEngine.java:41/:136`；10 次 `CampusRunCoreManager.java:7042/:7047/:7063-7070`；活体零调用 `CampusFaceSdk.java:50-57`。**陷阱**：JADX 主产物把"通过"判断写反（`SunshineRunFeatureKt$PreRunFaceGate$5$1$1$2$identityResult$1$1.java:70/:100`），字节码为 `if (getPassed()) return personId;`（`[字节码] /tmp/pfg` 同名文件 `:125-130`） |
| 5 | 运行时 6 类事件只有 `SPEED_ANOMALY`/`CADENCE_ANOMALY` 变成上报证据 | ✅（补 1 点） | 映射表 `CampusRunViolationEvidenceKt.java:33-47`；生成 `:52-80`；调用 `LocationForegroundService.java:6888`。**补充**：`CheatEventType` 实际有 **7** 个常量，`CADENCE_MISMATCH`（`RuntimeCheatMonitor.java:64`）从未被 `addEvent`，是第 7 个死枚举 |
| 6 | 离线跑 evidence 上链路不可达（`flushEvidenceLocked` 被 `localRunsOnly` 守卫） | ✅（表述需修正） | `flushEvidenceLocked` **自身无** `localRunsOnly` 守卫（`CampusRunCoreManager.java:9514-9519`，实现见 `[字节码] core_fallback:2627`）。真正的守卫在**上游**：`flushLocked` 首行 `if (localRunsOnly || isOfflineRun(store.load())) return Success`（`CampusRunCoreManager.java:9330`，`[字节码] core_fallback:3247`），因此 `flushWithDiagnosticsLocked`（`:9338` 调用 `flushEvidenceLocked`；`[字节码] core_fallback:3420`）永不被调用；另一入口 `cancelLocked` 在离线分支先 `discardOfflineRun`/`settleLocked` 返回（`CampusRunCoreManager.java:8938-8977`，`[字节码] core_fallback:1646-1700`），`flushEvidenceLocked` 调用点（`:8995`）同样不可达。结论正确，但"被 `localRunsOnly` 守卫"应改为"被 `flushLocked` 入口 + `cancelLocked` 分支双重前置返回拦住" |

**额外发现（不在报告 6 条内，但影响 hook 判断）**

1. `SunshineRunFeatureKt$RunTrackingFeature$9$1` 的 `blockingDetails` 判空分支被 JADX 写反（主产物 `:123` `if (!listBlockingDetails.isEmpty())` 走放行 vs `[字节码] /tmp/rt9:225-248` `isEmpty()` 为真走放行）。真实语义：**空 → 放行，非空 → BLOCKED**。
2. `PaceAnomalyReportGate.observe` 的 `eligible` 在 JADX 主产物被折叠成恒 `false`（`LocationForegroundService.java:2738` 处 `z2 = false`），字节码真实表达式见 §D.4；这直接影响"配速门是否真的会落 `PACE_ANOMALY`"的判断。
3. `FiftyMeterAntiCheatGuard#evaluate` 在 `stepAntiCheatExempt == true` 时会被 `recordFiftyMeterEvaluation` 用 `stepRulesEnabled=false` 重算一遍（`CampusRunCoreManager.java:7281-7300`，事件字段 `stepRulesEnabled` 在 `:7374`），即白名单下服务端侧仍会重放 S1/S3。

---

## F. 最小 hook 清单（落地用）

```java
// ① 环境检测（两点叠加）
hook("com.example.xyp.util.CampusEnvironmentGuard", "blockingDetails",
     "com.example.xyp.network.campus.repository.CampusDetectPolicy", List.class) -> emptyList();
hook("com.example.xyp.util.AntiCheatManager", "performFullCheck") -> CheatCheckResult(CLEAN, 0, [], false×6);

// ② 运行时反作弊
hook("com.example.xyp.util.RuntimeCheatMonitor", "addEvent",
     "com.example.xyp.util.RuntimeCheatMonitor$CheatEvent") -> no-op;
hook("com.example.xyp.location.LocationForegroundService", "markAntiCheatViolation", String.class) -> no-op;
hook("com.example.xyp.network.campus.run.CampusRunCoreManager", "recordDetectedViolation",
     CampusRunViolationType.class, String.class, Map.class, long.class, Double.class, Double.class) -> false;

// ③ 人脸
hook("com.example.xyp.util.FaceCheckManagerKt", "shouldTriggerFaceCheck",
     double.class, "com.example.xyp.util.FaceCheckManager$CheckDistanceWindow", Double.class) -> false;
hook("com.campus.run.OfflineFaceVerifierKt", "decideOfflineIdentity", List.class)
     -> new OfflineIdentityDecision(true, 1.0f, 3, 3);

// ④ 其他
hook("com.example.xyp.location.AppLocation", "isMock") -> false;
hook("com.example.xyp.util.FiftyMeterAntiCheatGuard", "evaluate",
     FiftyMeterAntiCheatState.class, FiftyMeterSample.class, boolean.class, boolean.class)
     -> new FiftyMeterEvaluation(state, emptyList(), emptyList(), emptyList());
hook("com.example.xyp.util.RunCadenceGuard", "evaluate",
     CampusCadencePolicy.class, RunCadenceGuardState.class, RunCadenceSample.class, boolean.class)
     -> new RunCadenceEvaluation(state, sample, null);
hook("com.example.xyp.location.LocationForegroundService", "updateFenceCredit",
     AppLocation.class, Continuation.class) -> { callMethod(this, "setDistanceCountingEnabled", true, "LOCAL_INSIDE"); return Unit.INSTANCE; };
// 或：hook("com.example.xyp.location.LocalRunFence", "check", double.class, double.class, long.class) -> Inside(...)
hook("com.example.xyp.location.PaceAnomalyReportGate", "observe",
     "com.example.xyp.location.TrackRecorder$SpeedAnomalyEvent", double.class, double.class,
     boolean.class, long.class) -> false;

// 最终兜底（唯一必须成功的网络出口）
hook("com.example.xyp.network.campus.offline.OfflineSubmitPayloadKt", "submitPayload",
     OfflineRunHistoryItem.class) -> 原返回值上：violations=[]、hasViolation="0"、isWhitelist="1"
```

---

## G. 复核命令

```bash
# 环境检测：调用点只有两处
grep -rn "performFullCheck\|CampusEnvironmentGuard" --include=*.java work/jadx/sources | grep -v util/

# 环境 guard 的跑中前置条件（缺一不可）
sed -n '3669,3678p' work/jadx/sources/com/example/xyp/location/LocationForegroundService.java

# 跑中 guard 的字节码（JADX 主产物反编译失败）
sed -n '3960,4092p' work/jadx_fallback/sources/com/example/xyp/location/LocationForegroundService.java

# 200m 规则：只有 S1~S6
sed -n '150,254p' work/jadx/sources/com/example/xyp/util/FiftyMeterAntiCheatGuard.java \
  | grep -o "FiftyMeterRule\.[A-Z_0-9]*" | sort | uniq -c

# 运行时事件 → 证据：只有 2 类
sed -n '33,47p' work/jadx/sources/com/example/xyp/network/campus/run/CampusRunViolationEvidenceKt.java

# 人脸通过判定：JADX 写反，取字节码
jadx -d /tmp/pfg -m fallback --single-class \
  'com.campus.run.SunshineRunFeatureKt$PreRunFaceGate$5$1$1$2$identityResult$1$1' evidence/base.apk
sed -n '118,140p' /tmp/pfg/sources/com/campus/run/SunshineRunFeatureKt\$PreRunFaceGate\$5\$1\$1\$2\$identityResult\$1\$1.java

# 跑前 gate 分支：JADX 写反，取字节码
jadx -d /tmp/rt9 -m fallback --single-class \
  'com.campus.run.SunshineRunFeatureKt$RunTrackingFeature$9$1' evidence/base.apk
sed -n '225,248p' /tmp/rt9/sources/com/campus/run/SunshineRunFeatureKt\$RunTrackingFeature\$9\$1.java

# flushEvidenceLocked 真实守卫位置（flushLocked 入口）
sed -n '3244,3252p' work/core_fallback/sources/com/example/xyp/network/campus/run/CampusRunCoreManager.java
sed -n '9328,9333p' work/jadx/sources/com/example/xyp/network/campus/run/CampusRunCoreManager.java

# 围栏里程陷阱：creditFenceRequired 使初值为 false，只有 updateFenceCredit 能打开
grep -n "distanceCountingEnabledForCurrentRun =" work/jadx/sources/com/example/xyp/location/LocationForegroundService.java
grep -n "setDistanceCountingEnabled" work/jadx/sources/com/example/xyp/location/LocationForegroundService.java | grep -v Metadata
```
