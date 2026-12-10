# 模块实现结论（FuckRun · 燃动青春 v1.7.11 LSPosed 模块）

> 实现位于 `app/src/main/kotlin/io/github/leset0ng/fuckrun/`，hook 依据 = `work/hookplan/01~04`。
> 本文档汇总：① 最终 hook 地图 ② 轨迹参数与安全余量 ③ 对 REPORT.md 的全部核验偏差 ④ 已知限制与待真机确认点。

---

## 1. Hook 地图（已实现，`hook/RunHooks.kt` + `hook/Targets.kt`）

### A. 设备环境检测绕过
| Hook | 行为 |
|---|---|
| `CampusEnvironmentGuard#blockingDetails` → `emptyList()` | 跑前 SECURITY_CHECK gate 与跑中 guard 循环两点全覆盖 |
| `AntiCheatManager#performFullCheck` → `CheatCheckResult(CLEAN, 0, [], false×6)` | 压制 LSPosed 自曝（`Class.forName("de.robv…")`、27042 端口、/proc/self/maps、栈帧扫描在 LSPosed 下会真命中） |

### B. 人脸核验绕过（纯本地比对）
| Hook | 行为 |
|---|---|
| `FaceCheckManagerKt#shouldTriggerFaceCheck` → `false` | 跑中 1s ticker 与结束前补检同时封死；`_event` 停在 IDLE，不会 pauseRun("FACE_CHECK")，也不会积累连续失败 |
| `OfflineFaceVerifierKt#decideOfflineIdentity` → `OfflineIdentityDecision(true, 1.0f, 3, 3)` | 跑前 PreRunFaceGate 与跑中结果共用同一判定，单点覆盖 |

### C. 反作弊压制
| Hook | 行为 |
|---|---|
| `RuntimeCheatMonitor#addEvent` → no-op | 全部运行时事件（MOCK/TELEPORT/SHAKE/CADENCE/SPEED…）消失 |
| `LocationForegroundService#markAntiCheatViolation` → no-op | 通知栏"已标记异常"路径 |
| `CampusRunCoreManager#recordDetectedViolation` → `false` | `pendingEvidence`/`violations[]` 源头清空（含 mock 与围栏违规） |
| `AppLocation#isMock/getIsMock` → `false` | mock 判定兜底（自建 `Location("gps")` 本身不会触发 mock） |
| `FiftyMeterAntiCheatGuard#evaluate` → `Evaluation(state, [], [], [])` | 200m 规则集永不命中 |
| `RunCadenceGuard#evaluate` → `Evaluation(state, sample, null)` | 分段步频/步幅永不异常、永不强停 |
| `PaceAnomalyReportGate#observe` → `false` | 配速门永不上报 |
| `LocationForegroundService#updateFenceCredit` → 原逻辑后强制 `setDistanceCountingEnabled(true,"LOCAL_INSIDE")` | 保住围栏跑里程开关（⚠ 不能直接空返回，会锁死里程），同时消掉 08/09 违规 |
| `OfflineSubmitPayloadKt#submitPayload` → 后置改 `violations=[]`、`hasViolation="0"` | 最终闸门；`isWhitelist` 保持应用原值 |

陀螺仪**不 hook**：真实跑步姿态远低于 20 rad/s 阈值，真数据更自然（`SHAKE_DETECTED` 又被 addEvent no-op 兜住）。

### D. 假轨迹 + 假步数注入
| Hook | 行为 |
|---|---|
| `LocationForegroundService#startForegroundLocation`(12参) | 捕获 fenceId/planId/targetDistance，后台线程读配置 |
| `LocationManager#startLocation(AMap,boolean,boolean)` | `recordEveryFix==true`（区别于预热）时启动 TrackDriver，立即泵出首帧 fix |
| `LocationManager#handlePlatformLocation(Location)` | 唯一平台定位入口：替换入参为合成 Location（WGS-84，应用自己转 GCJ-02）；配置未就绪时丢弃真实定位（防真点入轨迹后"瞬移"到路线起点），40s 未就绪则放弃接管回退真实 GPS |
| `LocationManager#stopLocation` / `TrackRecorder#stopRun` | 停止驱动 |
| `RuntimeCheatMonitor#onRunStarted` | 前置读取真实基线步数（`sessionStep - sessionStepAtStart` 公式需要） |
| `TrackRecorder#pauseRun/resumeRun` | 暂停时冻结步进与步频 |
| `StepSensorManager` 4 getter | `getSessionStepCount`(基线+里程/步幅)、`getCurrentCadence`(168±3)、`hasReliableStepData`(true)、`getStepEvidence`(关键键全部覆写) |

### 驱动模型（`engine/`）
- `AppConfig`：读 `noBackupFilesDir/campus-run-config/<sha256>.json`（`formatVersion/configuration.payload` 包装，只读不改，digest 不动），取 fences/checkpoints/plans。**坐标系 GCJ-02**，coords 缓存内已是 `{latitude,longitude}` 对象数组。
- `RouteWalker`：GCJ-02 空间逐秒步进；顺序/无序（最近邻）经过全部**虚拟**打卡点，命中判定走应用自身 `FenceManager`（点落在 triggerRadius-4m 内）；无打卡点时绕围栏质心圆环。每个采样：速度 = 计划配速中值对应速度（缺省 2.55 m/s ≈ 6'32"），精度 5–8 m，坐标 0.5 m 级抖动，步幅恒 ~0.92 m。
- `TrackDriver`：1 Hz 主线程 ticker 独立泵点（室内无 GPS 也跑）；真实 GPS 回调节流复放（<900ms 重复采样，防零距离点堆积）。

## 2. 参数 vs 服务端阈值（04-server-thresholds.md 实拍配置）

| 量 | 生成值 | 阈值（大于触发） | 余量 |
|---|---|---|---|
| 总平均步频 | ~168 spm | 188 | ✅ 12% |
| 分段平均步频 | ~167 spm | 198 | ✅ 16% |
| 总平均步幅 | ~0.92 m | 1.4 m | ✅ 34% |
| 分段平均步幅 | ~0.91 m | 1.5 m | ✅ 39% |
| 速度 | 计划配速中值（≈2.55 m/s） | 8 m/s 配速门 / 30 m/s 瞬移门 | ✅ |
| 精度 | 5–8 m | 30 m 丢弃 / 10 m 配速门 | ✅ |

客户端门槛全部满足：200m 段 ~75s（避开 S1<32s / S3<24s / S6>50% 差），步数/段 ~127（避开 S2<40 步）。

## 3. 对 REPORT.md 的核验偏差汇总（用户要求核验的部分）

**❌ 硬错误 2 处**
1. §4.3"定位质量门"整节语义不成立：`RunLocationGate.segmentDecision`（速度>8m/s 不计距离、抖动阈值）在 5 个 dex 中**零调用点，死代码**；`qualityDecision`(30m) 只打 metrics 标签，点在它之前已入库并计距。真实距离门只有围栏 `DistanceAccumulationGate`。
2. §5.2 payload 键名：`trackPoints[]`/`checkpoints[]` 是 `latitude/longitude`，不是 `lat/lng`。

**⚠️ 不完整/需修正 4 处**
3. §4.7"仅当后台会话开启时才检查"环境检测 → 还需 `detectPolicy.enabled==true`；且拦截条件是**任一启用类别证据 ≥HIGH(15) 即拦**，≥61 分只是兜底累加路径。离线跑同样会检查（`backendSessionEnabledForCurrentRun=true`）。
4. §4.7 摇步器三处失真全部成立 ✅，补充：`CheatEventType` 有第 7 个死枚举 `CADENCE_MISMATCH`。
5. §4.8 人脸结论全部成立 ✅（"通过"判定在 JADX 主产物中被写反，字节码为 `if (getPassed()) return personId`）。
6. §8.8/evidence 链路结论成立 ✅，表述修正：`flushEvidenceLocked` 自身无 localRunsOnly 守卫，真实守卫在 `flushLocked` 入口 + `cancelLocked` 分支双重前置返回。
7. §3.5 离线缓存文件名：真实为 `<sha256(backend,schoolId,studentId)>.json`，外层还有 `formatVersion/scope/savedAtMillis/configuration{payload,digest}` 包装，`digest` 不匹配会静默解码失败（REPORT 只写到目录）。

**JADX 反编译陷阱（写 hook 时已绕开）**
- `LocationForegroundService.java:2777/2783` if 极性写反（字节码为准）
- `RunTrackingFeature$9$1` blockingDetails 判空分支写反（空→放行）
- `PreRunFaceGate$…identityResult$1$1` 通过判断写反
- `PaceAnomalyReportGate.observe` 的 `eligible` 被折叠成恒 false（字节码有真实表达式）

**新发现（REPORT 未覆盖，直接影响实现）**
- `stepCount` 只来自硬件计步器（`StepSensorManager.getSessionStepCount`），且仅在围栏内+时段内+RUNNING 累加；只伪造 GPS 会崩步幅/步频 → 模块同步注入 4 个 getter
- 打卡判定在 **Compose UI 层**（`RunScreen` 驱动 `FenceManager.onLocationReceived`/`updateCheckpointProgress`/`reportCheckpointPass`）→ 跑步界面必须保持前台
- `locallyValid` 全仓无人读取，本地校验不拦上传；唯一 REJECTED 是 HTTP/业务码 {400,403,422}
- `checkpointUnordered` 仅显式 `false` 为顺序打卡；只有 `isVirtual()` 的打卡点能靠 GPS 过（摄像头点不能）
- 围栏 `updateFenceCredit` 是围栏跑唯一开里程开关的地方，不能空返回

## 4. 已知限制 / 待真机确认

1. **跑步页必须保持前台**（打卡判定在 UI 层）；熄屏是否存活组合未验证（hookplan 03 §G.1）。
2. 摄像头打卡点无法靠 GPS 通过——后台若要求 `cameraCheckinRequireCount>0`，该部分需真实摄像头打卡（配置校验本身会拒绝虚拟点不足的围栏，一般不会出现）。
3. 跑前人脸门仍需走一遍同意页+采集页（比对必过）；未 hook 相机流程本身。
4. 摇步器窗口快照 `gyroDataJson` 用真实陀螺仪。
5. 服务端复核（轨迹重算、多设备、后端步频）不受客户端控制；本模块只保证 `submit` payload 自洽且 `hasViolation="0"`。
6. hookplan 03 §G 遗留：`checkpointOrder` 是否真写入 event extra（jadx 丢块）；`runType=="1"` 在 `prepare` 与服务层两处语义需抓包确认（不影响本模块 hook 点选择）。
7. 首帧轨迹 = 第一个打卡点位置（起点即打卡），`passTime` 偏早，如服务端校验打卡时间分布需再调。

## 5. 构建与使用

```sh
./gradlew :app:assembleRelease
# app/build/outputs/apk/release/app-release.apk
```
LSPosed 启用模块，作用域 = `com.gscakids.campusrun.a8fe61b7491164303a149007e9fc18d05`，重启应用。日志标签 `FuckRun`（LSPosed 日志里 `targets:` 行可确认 hook 是否全部命中）。
