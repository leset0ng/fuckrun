#!/usr/bin/env python3
"""Extract exact source excerpts from the jadx output into snippets/.

Each snippet is located by an ANCHOR regex that must match exactly one line of
the target file, plus a +/- window. Emitted file:line ranges are therefore real
and verifiable.

Two decompiler bases are available:
  src = work/jadx/sources        (normal decompilation)
  fb  = work/jadx_fallback/sources (fallback mode, for methods the normal pass
                                    refused to decompile, e.g. flushLocked)
"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.abspath(__file__))
BASES = {
    "src": os.path.join(ROOT, "jadx", "sources"),
    "fb": os.path.join(ROOT, "jadx_fallback", "sources"),
    "res": os.path.join(ROOT, "jadx", "resources"),
}
OUT = os.path.join(ROOT, "snippets")

# id, base, file, anchor regex, before, after, note
SPECS = [
    # ---------- 构建 ----------
    ("buildconfig", "src", "com/campus/run/BuildConfig.java",
     r'CAMPUS_API_BASE_URL', 5, 6, "APK 版本与后端地址常量"),
    ("manifest_permissions", "src", "com/campus/run/BuildConfig.java",
     r'APPLICATION_ID', 0, 3, "包名与版本"),

    # ---------- 网络层 ----------
    ("apiconfig", "src", "com/example/xyp/network/campus/CampusApiConfig.java",
     r'private static final String BASE_URL', 20, 8, "Retrofit baseUrl / clientId / 超时配置"),
    ("clientfactory", "src", "com/example/xyp/network/campus/CampusClientFactory.java",
     r'Retrofit retrofitBuild = new Retrofit\.Builder\(\)', 4, 20, "OkHttp 拦截器链装配"),
    ("authinterceptor", "src", "com/example/xyp/network/campus/CampusAuthInterceptor.java",
     r'builderHeader\.removeHeader\(HttpHeaders\.AUTHORIZATION\)', 6, 12, "clientId 头 + Bearer token 注入与免鉴权白名单"),
    ("deviceidentity", "src", "com/example/xyp/network/campus/CampusDeviceIdentity.java",
     r'Settings\.Secure\.getString', 6, 14, "deviceId 取 android_id，回退持久化 UUID"),
    ("deviceid_blacklist", "src", "com/example/xyp/network/campus/CampusLoginDeviceInfoKt.java",
     r'9774d56d682e549c', 4, 8, "android_id 黑名单（模拟器/异常值）过滤"),

    ("face_policy_defaults", "src", "com/example/xyp/location/LocationForegroundService.java",
     r'new FaceCheckManager\.Policy\(intent\.getBooleanExtra', 2, 3, "人脸抽检默认参数：首次180s/间隔300s/冷却30s/最多2次"),

    # ---------- 上传触发（无固定心跳） ----------
    ("flush_trigger", "src", "com/example/xyp/location/LocationForegroundService$startRuntimeCollectors$6$1$1$2.java",
     r'flushRunAutomatically', 6, 4, "每个定位点处理后触发一次自动上传（非定时心跳）"),
    ("report_interval_unused", "src", "com/example/xyp/network/campus/repository/CampusRunSessionRepositoryKt.java",
     r'iIntValue = 10;', 8, 3, "reportIntervalSeconds 默认 10s，仅解析保存，未作为定时器周期"),

    # ---------- 开跑 ----------
    ("startintent", "src", "com/example/xyp/ui/screen/RunScreenKt.java",
     r'intent\.setAction\(LocationForegroundService\.ACTION_START\)', 4, 26, "点击开始跑步→启动前台定位服务，携带全部参数"),
    ("prepare_call", "src", "com/example/xyp/location/LocationForegroundService.java",
     r'campusRunPrepareCommand = new CampusRunPrepareCommand', 22, 4, "组装开跑命令（deviceId/机型/版本/起点经纬度/精度）"),
    ("prepare_chain", "src", "com/example/xyp/network/campus/run/CampusRunCoreManager.java",
     r'objLoadPolicy = campusAntiCheatRepository\.loadPolicy', 6, 18, "prepare(): 先拉反作弊规则，再创建会话"),
    ("createsession_req", "src", "com/example/xyp/network/campus/model/CampusCreateSessionRequest.java",
     r'@SerializedName\("clientSessionId"\)', 4, 34, "POST app/run/record 请求体字段"),
    ("session_service", "src", "com/example/xyp/network/campus/service/CampusRunSessionService.java",
     r'@POST\("app/run/record"\)', 2, 8, "创建/查询/取消会话接口"),
    ("record_service", "src", "com/example/xyp/network/campus/service/CampusRunRecordService.java",
     r'@GET\("app/run/record/current"\)', 3, 14, "跑步记录接口（current/finish/pause/resume/list）"),

    # ---------- 定位采集 ----------
    ("locationmanager_start", "src", "com/example/xyp/location/LocationManager.java",
     r'locationManager\.requestLocationUpdates\("gps"', 6, 8, "GPS 请求参数：1 秒 / 0 米最小距离"),
    ("locationmanager_fields", "src", "com/example/xyp/location/LocationManager.java",
     r'AppLocation appLocation = new AppLocation\(', 12, 14, "Location→AppLocation 字段映射与 mock 检测"),
    ("locationmanager_convert", "src", "com/example/xyp/location/LocationManager.java",
     r'CoordinateConverter\.CoordType\.GPS', 6, 4, "WGS84→GCJ02 坐标转换（高德 CoordinateConverter）"),
    ("applocation", "src", "com/example/xyp/location/AppLocation.java",
     r'private final boolean isMock', 8, 14, "AppLocation 采集字段全集"),
    ("locgate", "src", "com/example/xyp/location/RunLocationGate.java",
     r'MAX_ACCURACY_METERS = 30', 0, 10, "定位质量阈值常量"),
    ("locgate_decision", "src", "com/example/xyp/location/RunLocationGate.java",
     r'qualityDecision\(float accuracyMeters', 0, 12, "精度 >30m 或不可信来源直接丢弃"),
    ("runstartloc", "src", "com/example/xyp/location/RunStartLocationKt$awaitRunStartLocation$fix$1.java",
     r'accuracy <= 50\.0f', 9, 3, "起点定位精度门槛 50m"),
    ("runstartloc_timeout", "src", "com/example/xyp/location/LocationManager.java",
     r'FIRST_FIX_TIMEOUT_MILLIS = 45000', 0, 3, "首次定位超时 45 秒"),

    # ---------- 轨迹上报 ----------
    ("enqueuepoint_call", "src", "com/example/xyp/location/LocationForegroundService.java",
     r'campusRunCoreManager\.enqueuePoint\(point\.getLatitude', 6, 3, "每个轨迹点入上传队列（含 sessionId/已记录里程）"),
    ("enqueuepoint_seq", "src", "com/example/xyp/network/campus/run/CampusRunCoreManager.java",
     r'long nextSequence = state\.getNextSequence\(\)', 2, 10, "轨迹点序号自增与入队"),
    ("batch_req", "src", "com/example/xyp/network/campus/model/CampusTrackBatchRequest.java",
     r'@SerializedName\("batchId"\)', 2, 12, "POST app/run/record/realtime/batch 请求体"),
    ("trackpoint_dto", "src", "com/example/xyp/network/campus/model/CampusTrackPointDto.java",
     r'@SerializedName\("accuracyMeters"\)', 2, 16, "单个轨迹点上报字段"),
    ("event_req", "src", "com/example/xyp/network/campus/model/CampusRunEventRequest.java",
     r'@SerializedName\("eventId"\)', 2, 16, "POST app/run/record/realtime/event 请求体"),
    ("upload_service", "src", "com/example/xyp/network/campus/service/CampusRunUploadService.java",
     r'@POST\("app/run/record/realtime/batch"\)', 2, 5, "实时上报两个接口"),
    ("flush_event", "fb", "com/example/xyp/network/campus/run/CampusRunCoreManager.java",
     r'"实时事件确认未能保存，请重试"', 0, 3, "flush 状态机起始（事件/轨迹两条队列）"),
    ("flush_event_call", "fb", "com/example/xyp/network/campus/run/CampusRunCoreManager.java",
     r'com\.example\.xyp\.network\.campus\.repository\.CampusRunEventCommand r1 = r13\.toCommand', 6, 12, "flush：先发实时事件 app/run/record/realtime/event"),
    ("flush_batch_call", "fb", "com/example/xyp/network/campus/run/CampusRunCoreManager.java",
     r'com\.example\.xyp\.network\.campus\.repository\.CampusTrackBatchCommand r1 = new', 12, 14, "flush：再发轨迹批次 app/run/record/realtime/batch"),
    ("flush_batch_limit", "fb", "com/example/xyp/network/campus/run/CampusRunCoreManager.java",
     r'java\.util\.List r4 = kotlin\.collections\.CollectionsKt\.take\(r4, r7\)', 3, 12, "每批最多 maxBatchPoints 个轨迹点，batchId=session-seq-seq"),
    ("flush_ack", "fb", "com/example/xyp/network/campus/run/CampusRunCoreManager.java",
     r'后台没有确认任何轨迹点', 6, 8, "服务端 ack 的 acceptedThroughSequence 决定本地队列裁剪"),
    ("autosync", "src", "com/example/xyp/network/campus/run/CampusRunCoreManager.java",
     r'campusRunCoreManager2\.nextAutomaticFlushMs = SystemClock\.elapsedRealtime\(\)', 5, 10, "自动同步退避：失败次数 × 5 秒"),
    ("autosync_limit", "src", "com/example/xyp/network/campus/run/CampusRunCoreManager.java",
     r'automaticFlushFailures < 3', 0, 3, "自动同步最多重试 3 次"),
    ("report_interval_default", "src", "com/example/xyp/network/campus/repository/CampusRunSessionRepositoryKt.java",
     r'iIntValue = 10;', 4, 3, "reportIntervalSeconds 缺省 10 秒"),
    ("batch_default", "src", "com/example/xyp/network/campus/repository/CampusRunSessionRepositoryKt.java",
     r'iIntValue2 = 50;', 2, 2, "maxBatchPoints 缺省 50"),
    ("session_dto", "src", "com/example/xyp/network/campus/model/CampusRunSessionDto.java",
     r'@SerializedName\("reportIntervalSeconds"\)', 3, 12, "服务端下发上报节奏与批次上限"),
    ("persist_state", "src", "com/example/xyp/network/campus/run/SharedPreferencesCampusRunStateStore.java",
     r'PREFS_NAME = "campus_run_core_state_v1"', 2, 8, "跑步状态本地持久化（SharedPreferences + Gson）"),

    # ---------- 反作弊 ----------
    ("violation_type", "src", "com/example/xyp/network/campus/run/CampusRunViolationType.java",
     r'PROXY_RUNNING\(', 0, 10, "违规类型枚举全集"),
    ("mock_location", "src", "com/example/xyp/location/LocationForegroundService.java",
     r'recordDetectedViolation\(CampusRunViolationType\.SOFTWARE_CHEATING', 4, 4, "模拟定位→SOFTWARE_CHEATING 违规"),
    ("mock_location_mgr", "src", "com/example/xyp/location/LocationManager.java",
     r'setError\(MOCK_LOCATION_DETECTED', 3, 6, "定位层检测模拟位置并上报错误"),
    ("face_event", "src", "com/example/xyp/network/campus/run/CampusRunCoreManager.java",
     r'mapCreateMapBuilder\.put\("passed"', 0, 16, "跑中人脸核验事件的 extra 字段"),
    ("face_proxy", "src", "com/example/xyp/network/campus/run/CampusRunCoreManager.java",
     r'boolean z3 = z && !z2 && i >= 10', 1, 14, "连续失败 10 次 → 代跑标记 PROXY_RUNNING"),
    ("pace_gate", "src", "com/example/xyp/location/PaceAnomalyReportGate.java",
     r'MIN_SPEED = 8\.0d', 0, 8, "配速异常上报门槛（速度/精度/冷却）"),
    ("pace_report", "src", "com/example/xyp/location/LocationForegroundService.java",
     r'paceAnomalyReportGate\.observe\(value5', 4, 10, "配速异常→PACE_ANOMALY 违规上报"),
    ("step_sensor", "src", "com/example/xyp/util/StepSensorManager.java",
     r'register\(this\.stepCounterSensor\)', 4, 4, "计步传感器（TYPE_STEP_COUNTER=19 / DETECTOR=18）注册"),
    ("step_sensor_reg", "src", "com/example/xyp/util/StepSensorManager.java",
     r'sensorManager\.registerListener\(this, sensor, 3, 0, this\.mainHandler\)', 2, 3, "采样率 SENSOR_DELAY_UI(3)"),
    ("gyro", "src", "com/example/xyp/util/GyroscopeManager.java",
     r'getDefaultSensor\(4\)', 2, 2, "陀螺仪 Sensor.TYPE_GYROSCOPE"),
    ("gyro_reg", "src", "com/example/xyp/util/GyroscopeManager.java",
     r'sensorManager\.registerListener\(this, sensor, 3\)', 2, 2, "陀螺仪采样率"),
    ("anticheat_env", "src", "com/example/xyp/util/AntiCheatManager.java",
     r'ROOT\("Root"\)', 0, 10, "环境检测项：Root/Magisk/模拟器/多开/Hook/VPN/代理"),
    ("anticheat_indicators", "src", "com/example/xyp/util/AntiCheatManager.java",
     r'EMULATOR_INDICATORS_HARD = ', 0, 4, "模拟器特征串与多开路径特征"),
    ("fifty_meter", "src", "com/example/xyp/location/LocationForegroundService.java",
     r'private final void startFiftyMeterGuard\(\)', 0, 14, "50 米分段反作弊规则启动"),
    ("cadence_guard", "src", "com/example/xyp/location/LocationForegroundService.java",
     r'private final void startCadenceGuard\(\)', 0, 16, "步频反作弊启动条件"),

    # ---------- 结束 ----------
    ("finish_ui", "src", "com/example/xyp/ui/screen/RunScreenKt.java",
     r'RunScreen\$finishRunSafely\(Context context', 0, 18, "结束跑步：汇总 cheatFlag / riskScore / 违规原因"),
    ("finish_gyro", "src", "com/example/xyp/ui/screen/RunScreenKt.java",
     r'gyroDataJson = CheatDataMappingKt\.toGyroDataJson', 5, 8, "结束前抓取陀螺仪窗口快照一并上报"),
    ("settle_req", "src", "com/example/xyp/network/campus/model/CampusRunSettlementRequest.java",
     r'@SerializedName\("clientSubmissionId"\)', 2, 20, "POST app/run/record/finish 请求体"),
    ("settle_cmd", "src", "com/example/xyp/network/campus/run/CampusRunCoreManager.java",
     r'CampusRunSettlementCommand campusRunSettlementCommand = new CampusRunSettlementCommand', 4, 6, "结算命令组装"),
    ("settle_repo", "src", "com/example/xyp/network/campus/repository/CampusRunSettlementRepository.java",
     r'objFinishRecord = campusRunRecordService\.finishRecord', 4, 6, "调用 finish 接口"),
    ("evidence_req", "src", "com/example/xyp/network/campus/model/CampusRunEvidenceRequest.java",
     r'@SerializedName\("violationType"\)', 2, 22, "POST app/run/record/evidence 请求体"),
    ("evidence_upload", "src", "com/example/xyp/network/campus/repository/CampusRunEvidenceRepository.java",
     r'campusRunEvidenceService\.uploadPhoto\("FACE"', 5, 4, "人脸照片 multipart 上传（purpose=FACE, businessId=recordId）"),
    ("evidence_service", "src", "com/example/xyp/network/campus/service/CampusRunEvidenceService.java",
     r'@POST\("app/run/record/evidence"\)', 2, 8, "证据上报与照片上传接口"),
    ("stop_settle", "src", "com/example/xyp/location/LocationForegroundService.java",
     r'public final Object stopRunAndSettle\(', 0, 12, "结束跑步入口（带互斥锁）"),
    ("finish_offline", "src", "com/example/xyp/location/LocationForegroundService.java",
     r'public final Object finishOfflineRun\(', 0, 10, "离线跑步结束走本地结算"),

    # ---------- 离线 ----------
    ("offline_schema", "src", "com/example/xyp/network/campus/offline/OfflineRunSchema.java",
     r'CREATE TABLE IF NOT EXISTS offline_run', 0, 8, "离线 SQLite 表结构"),
    ("offline_payload", "src", "com/example/xyp/network/campus/offline/OfflineSubmitPayloadKt.java",
     r'"trackPoints"', 6, 14, "离线补传 payload 字段"),
    ("offline_uploader", "src", "com/example/xyp/network/campus/offline/CampusOfflineSubmitUploader.java",
     r'CampusRunSubmitService campusRunSubmitServiceInvoke', 6, 12, "离线补传调用 app/run/record/submit"),
    ("submit_service", "src", "com/example/xyp/network/campus/service/CampusRunSubmitService.java",
     r'@POST\("app/run/record/submit"\)', 2, 3, "离线结算提交接口"),

    # ---------- 权限/隐私 ----------
    ("permission_gate", "src", "com/campus/run/MainActivityKt.java",
     r'boolean z2 = Build\.VERSION\.SDK_INT < 29', 1, 6, "定位 / 活动识别权限门槛"),
    ("privacy", "src", "com/example/xyp/XypApplication.java",
     r'hasAcceptedCurrentVersion\(\)', 2, 8, "隐私同意后才初始化"),
    ("privacy_network", "src", "com/example/xyp/XypApplication.java",
     r'private final void initNetworkLayer', 0, 14, "网络层初始化与 deviceInfo 注入"),

    # ---------- 账号 ----------
    ("login_req", "src", "com/example/xyp/network/campus/model/CampusPasswordLoginRequest.java",
     r'@SerializedName\("appVersion"\)', 2, 20, "登录请求字段"),
    ("logindata", "src", "com/example/xyp/network/campus/model/CampusLoginData.java",
     r'@SerializedName\("access_token"\)', 2, 18, "登录返回字段"),
    ("studentface", "src", "com/example/xyp/network/campus/service/CampusStudentFaceService.java",
     r'@POST\("app/student/face"\)', 2, 3, "人脸底库上传接口"),

    # ---------- 补充：反作弊细节 ----------
    ("cheat_events", "src", "com/example/xyp/util/RuntimeCheatMonitor.java",
     r'CheatEventType.MOCK_LOCATION, 10', 6, 22, "运行时作弊事件：mock/瞬移/精度/摇一摇/步频"),
    ("shake_threshold", "src", "com/example/xyp/util/RuntimeCheatMonitor.java",
     r'SHAKE_COUNT_THRESHOLD = 30', 0, 3, "摇步器阈值：15s 内超阈值抖动 30 次"),
    ("gyro_window", "src", "com/example/xyp/util/GyroscopeManager.java",
     r'WINDOW_MS = 15000', 0, 4, "陀螺仪 15 秒滑动窗口"),
    ("cadence_segment", "src", "com/example/xyp/util/RunCadenceGuard.java",
     r'SEGMENT_METERS = 200\.0d', 0, 2, "200 米分段步频/步幅校验"),
    ("gps_teleport", "src", "com/example/xyp/location/GpsQualityChecker.java",
     r'TELEPORT_SPEED_MS = 30\.0d', 0, 3, "GPS 瞬移判定阈值 30 m/s"),
    ("fifty_rule_set", "src", "com/example/xyp/util/FiftyMeterAntiCheatGuard.java",
     r'two-hundred-meter-two-consecutive-v4', 3, 6, "200 米分段规则集版本"),
    ("face_manifest", "res", "assets/face_model_manifest.json",
     r'matchThreshold', 0, 4, "人脸比对：facenet 128 维余弦，阈值 0.72"),
    ("face_evidence_retain", "src", "com/example/xyp/network/campus/run/RunFaceEvidenceFiles.java",
     r'public final File retainLastFrame', 0, 14, "代跑证据：保留最后一张核验帧到 filesDir"),
    ("consent_text", "src", "com/example/xyp/ui/screen/ComposableSingletons$FaceConsentScreenKt.java",
     r'现场照片仅在手机本地检测和比对', 2, 3, "人脸同意书原文：照片不上传（与代跑证据上传存在冲突）"),
    ("facecheck_policy", "src", "com/example/xyp/util/FaceCheckManager.java",
     r'DISTANCE_TICK_MS = 1000', 0, 10, "跑中人脸抽检：每秒读一次里程"),
    ("face_quality", "src", "com/example/xyp/face/FaceQualityThresholds.java",
     r'0\.28f', 2, 10, "人脸质量阈值（宽度占比/角度/亮度）"),
    ("camera_capture", "src", "com/example/xyp/ui/screen/FaceCaptureScreenKt.java",
     r'FACE_BURST_COUNT', 0, 6, "CameraX 连拍张数与间隔"),

    # ---------- 补充：离线 ----------
    ("offline_4async", "src", "com/example/xyp/network/campus/offline/CampusOfflineConfigDownloader.java",
     r'CampusOfflineConfigDownloader\$download\$2\$1\$fences\$1', 1, 4, "配置同步：4 个接口并发（围栏/计划/作弊/结算）"),
    ("offline_service", "src", "com/example/xyp/network/campus/service/CampusOfflineConfigService.java",
     r'@GET\("app/runCheatConfig/all"\)', 1, 16, "离线配置包 5 个接口"),
    ("offline_gate", "src", "com/example/xyp/network/campus/offline/CampusRunNetworkGateInterceptor.java",
     r'throw new CampusRunRequestDeferred', 4, 3, "跑步期间拦截其它业务请求"),
    ("offline_launch", "src", "com/example/xyp/network/campus/offline/CampusOfflineRuntime.java",
     r'getOrigin\(\) == CampusConfigOrigin\.MODULES_V17', 2, 3, "有 v1.7 配置即可离线开跑"),
    ("offline_queue", "src", "com/example/xyp/network/campus/offline/CampusSqliteRunStore.java",
     r'ORDER BY ended_at', 1, 3, "补传顺序：按 ended_at 升序"),
    ("offline_backoff", "src", "com/example/xyp/network/campus/offline/OfflineUploadCoordinatorKt.java",
     r'automaticDelays = CollectionsKt\.listOf', 0, 2, "离线上传退避：60s / 5min / 15min"),
    ("offline_freeze", "src", "com/example/xyp/network/campus/offline/CampusSqliteRunStore.java",
     r"UPDATE offline_run SET phase='COMPLETED'", 2, 4, "跑步结束冻结为 COMPLETED + frozen_result"),
    ("settle_payload", "src", "com/example/xyp/network/campus/repository/CampusRunSettlementRepositoryKt.java",
     r'return new CampusRunSettlementRequest', 2, 6, "结算请求组装（配速/速度单位换算）"),
    ("sync_cooldown", "src", "com/example/xyp/network/campus/cache/CampusConfigSyncCoordinator.java",
     r'5000L', 3, 4, "手动刷新配置 5 秒冷却"),
    ("run_current", "src", "com/example/xyp/network/campus/service/CampusRunRecordService.java",
     r'@GET\("app/run/record/current"\)', 0, 2, "恢复/进入跑步页查询当前场次"),
]


def load(path):
    with open(path, "r", encoding="utf-8", errors="replace") as f:
        return f.read().split("\n")


def main():
    os.makedirs(OUT, exist_ok=True)
    index, problems = [], []
    for sid, base, rel, anchor, before, after, note in SPECS:
        path = os.path.normpath(os.path.join(BASES[base], rel))
        if not os.path.exists(path):
            problems.append("MISSING FILE  %s -> %s" % (sid, path))
            continue
        lines = load(path)
        rx = re.compile(anchor)
        hits = [i for i, l in enumerate(lines) if rx.search(l)]
        if not hits:
            problems.append("NO MATCH      %s -> %s  /%s/" % (sid, rel, anchor))
            continue
        if len(hits) > 1:
            problems.append("MULTI MATCH   %s -> %s (%d hits, first used)" % (sid, rel, len(hits)))
        i = hits[0]
        start = max(1, i + 1 - before)
        end = min(len(lines), i + 1 + after)
        body = "\n".join(lines[start - 1:end])
        tag = "" if base == "src" else "  *(fallback 反编译)*"
        with open(os.path.join(OUT, sid + ".md"), "w", encoding="utf-8") as f:
            f.write("**`%s` 第 %d–%d 行**%s\n\n%s\n\n```java\n%s\n```\n"
                    % (rel, start, end, tag, note, body))
        index.append((sid, base, rel, start, end, note))

    with open(os.path.join(OUT, "INDEX.md"), "w", encoding="utf-8") as f:
        f.write("# 证据索引\n\n"
                "源文件相对于 `work/jadx/sources/`（标 ✱ 的取自 `work/jadx_fallback/sources/`，"
                "用于 jadx 主流程拒绝反编译的大方法）。\n\n")
        f.write("| 证据 ID | 源文件 | 行范围 | 说明 |\n|---|---|---|---|\n")
        for sid, base, rel, start, end, note in index:
            mark = "✱ " if base == "fb" else ""
            f.write("| [%s](%s.md) | %s`%s` | %d–%d | %s |\n"
                    % (sid, sid, mark, rel, start, end, note))

    print("wrote %d snippets" % len(index))
    for p in problems:
        print(p, file=sys.stderr)


if __name__ == "__main__":
    main()
