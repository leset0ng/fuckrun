# 证据索引

源文件相对于 `work/jadx/sources/`（标 ✱ 的取自 `work/jadx_fallback/sources/`，用于 jadx 主流程拒绝反编译的大方法）。

| 证据 ID | 源文件 | 行范围 | 说明 |
|---|---|---|---|
| [buildconfig](buildconfig.md) | `com/campus/run/BuildConfig.java` | 3–14 | APK 版本与后端地址常量 |
| [manifest_permissions](manifest_permissions.md) | `com/campus/run/BuildConfig.java` | 5–8 | 包名与版本 |
| [apiconfig](apiconfig.md) | `com/example/xyp/network/campus/CampusApiConfig.java` | 1–26 | Retrofit baseUrl / clientId / 超时配置 |
| [clientfactory](clientfactory.md) | `com/example/xyp/network/campus/CampusClientFactory.java` | 81–105 | OkHttp 拦截器链装配 |
| [authinterceptor](authinterceptor.md) | `com/example/xyp/network/campus/CampusAuthInterceptor.java` | 53–71 | clientId 头 + Bearer token 注入与免鉴权白名单 |
| [deviceidentity](deviceidentity.md) | `com/example/xyp/network/campus/CampusDeviceIdentity.java` | 29–49 | deviceId 取 android_id，回退持久化 UUID |
| [deviceid_blacklist](deviceid_blacklist.md) | `com/example/xyp/network/campus/CampusLoginDeviceInfoKt.java` | 19–31 | android_id 黑名单（模拟器/异常值）过滤 |
| [face_policy_defaults](face_policy_defaults.md) | `com/example/xyp/location/LocationForegroundService.java` | 824–829 | 人脸抽检默认参数：首次180s/间隔300s/冷却30s/最多2次 |
| [flush_trigger](flush_trigger.md) | `com/example/xyp/location/LocationForegroundService$startRuntimeCollectors$6$1$1$2.java` | 39–49 | 每个定位点处理后触发一次自动上传（非定时心跳） |
| [report_interval_unused](report_interval_unused.md) | `com/example/xyp/network/campus/repository/CampusRunSessionRepositoryKt.java` | 247–258 | reportIntervalSeconds 默认 10s，仅解析保存，未作为定时器周期 |
| [startintent](startintent.md) | `com/example/xyp/ui/screen/RunScreenKt.java` | 1525–1555 | 点击开始跑步→启动前台定位服务，携带全部参数 |
| [prepare_call](prepare_call.md) | `com/example/xyp/location/LocationForegroundService.java` | 1366–1392 | 组装开跑命令（deviceId/机型/版本/起点经纬度/精度） |
| [prepare_chain](prepare_chain.md) | `com/example/xyp/network/campus/run/CampusRunCoreManager.java` | 1127–1151 | prepare(): 先拉反作弊规则，再创建会话 |
| [createsession_req](createsession_req.md) | `com/example/xyp/network/campus/model/CampusCreateSessionRequest.java` | 17–55 | POST app/run/record 请求体字段 |
| [session_service](session_service.md) | `com/example/xyp/network/campus/service/CampusRunSessionService.java` | 19–27 | 创建/查询/取消会话接口 |
| [record_service](record_service.md) | `com/example/xyp/network/campus/service/CampusRunRecordService.java` | 26–43 | 跑步记录接口（current/finish/pause/resume/list） |
| [locationmanager_start](locationmanager_start.md) | `com/example/xyp/location/LocationManager.java` | 225–239 | GPS 请求参数：1 秒 / 0 米最小距离 |
| [locationmanager_fields](locationmanager_fields.md) | `com/example/xyp/location/LocationManager.java` | 305–331 | Location→AppLocation 字段映射与 mock 检测 |
| [locationmanager_convert](locationmanager_convert.md) | `com/example/xyp/location/LocationManager.java` | 277–287 | WGS84→GCJ02 坐标转换（高德 CoordinateConverter） |
| [applocation](applocation.md) | `com/example/xyp/location/AppLocation.java` | 10–32 | AppLocation 采集字段全集 |
| [locgate](locgate.md) | `com/example/xyp/location/RunLocationGate.java` | 16–26 | 定位质量阈值常量 |
| [locgate_decision](locgate_decision.md) | `com/example/xyp/location/RunLocationGate.java` | 31–43 | 精度 >30m 或不可信来源直接丢弃 |
| [runstartloc](runstartloc.md) | `com/example/xyp/location/RunStartLocationKt$awaitRunStartLocation$fix$1.java` | 78–90 | 起点定位精度门槛 50m |
| [runstartloc_timeout](runstartloc_timeout.md) | `com/example/xyp/location/LocationManager.java` | 46–49 | 首次定位超时 45 秒 |
| [enqueuepoint_call](enqueuepoint_call.md) | `com/example/xyp/location/LocationForegroundService.java` | 2971–2980 | 每个轨迹点入上传队列（含 sessionId/已记录里程） |
| [enqueuepoint_seq](enqueuepoint_seq.md) | `com/example/xyp/network/campus/run/CampusRunCoreManager.java` | 7845–7857 | 轨迹点序号自增与入队 |
| [batch_req](batch_req.md) | `com/example/xyp/network/campus/model/CampusTrackBatchRequest.java` | 13–27 | POST app/run/record/realtime/batch 请求体 |
| [trackpoint_dto](trackpoint_dto.md) | `com/example/xyp/network/campus/model/CampusTrackPointDto.java` | 12–30 | 单个轨迹点上报字段 |
| [event_req](event_req.md) | `com/example/xyp/network/campus/model/CampusRunEventRequest.java` | 15–33 | POST app/run/record/realtime/event 请求体 |
| [upload_service](upload_service.md) | `com/example/xyp/network/campus/service/CampusRunUploadService.java` | 16–23 | 实时上报两个接口 |
| [flush_event](flush_event.md) | ✱ `com/example/xyp/network/campus/run/CampusRunCoreManager.java` | 3345–3348 | flush 状态机起始（事件/轨迹两条队列） |
| [flush_event_call](flush_event_call.md) | ✱ `com/example/xyp/network/campus/run/CampusRunCoreManager.java` | 3503–3521 | flush：先发实时事件 app/run/record/realtime/event |
| [flush_batch_call](flush_batch_call.md) | ✱ `com/example/xyp/network/campus/run/CampusRunCoreManager.java` | 3643–3669 | flush：再发轨迹批次 app/run/record/realtime/batch |
| [flush_batch_limit](flush_batch_limit.md) | ✱ `com/example/xyp/network/campus/run/CampusRunCoreManager.java` | 3610–3625 | 每批最多 maxBatchPoints 个轨迹点，batchId=session-seq-seq |
| [flush_ack](flush_ack.md) | ✱ `com/example/xyp/network/campus/run/CampusRunCoreManager.java` | 3682–3696 | 服务端 ack 的 acceptedThroughSequence 决定本地队列裁剪 |
| [autosync](autosync.md) | `com/example/xyp/network/campus/run/CampusRunCoreManager.java` | 8116–8131 | 自动同步退避：失败次数 × 5 秒 |
| [autosync_limit](autosync_limit.md) | `com/example/xyp/network/campus/run/CampusRunCoreManager.java` | 8162–8165 | 自动同步最多重试 3 次 |
| [report_interval_default](report_interval_default.md) | `com/example/xyp/network/campus/repository/CampusRunSessionRepositoryKt.java` | 251–258 | reportIntervalSeconds 缺省 10 秒 |
| [batch_default](batch_default.md) | `com/example/xyp/network/campus/repository/CampusRunSessionRepositoryKt.java` | 267–271 | maxBatchPoints 缺省 50 |
| [session_dto](session_dto.md) | `com/example/xyp/network/campus/model/CampusRunSessionDto.java` | 129–144 | 服务端下发上报节奏与批次上限 |
| [persist_state](persist_state.md) | `com/example/xyp/network/campus/run/SharedPreferencesCampusRunStateStore.java` | 30–40 | 跑步状态本地持久化（SharedPreferences + Gson） |
| [violation_type](violation_type.md) | `com/example/xyp/network/campus/run/CampusRunViolationType.java` | 12–22 | 违规类型枚举全集 |
| [mock_location](mock_location.md) | `com/example/xyp/location/LocationForegroundService.java` | 2629–2637 | 模拟定位→SOFTWARE_CHEATING 违规 |
| [mock_location_mgr](mock_location_mgr.md) | `com/example/xyp/location/LocationManager.java` | 316–325 | 定位层检测模拟位置并上报错误 |
| [face_event](face_event.md) | `com/example/xyp/network/campus/run/CampusRunCoreManager.java` | 7059–7075 | 跑中人脸核验事件的 extra 字段 |
| [face_proxy](face_proxy.md) | `com/example/xyp/network/campus/run/CampusRunCoreManager.java` | 7041–7056 | 连续失败 10 次 → 代跑标记 PROXY_RUNNING |
| [pace_gate](pace_gate.md) | `com/example/xyp/location/PaceAnomalyReportGate.java` | 30–38 | 配速异常上报门槛（速度/精度/冷却） |
| [pace_report](pace_report.md) | `com/example/xyp/location/LocationForegroundService.java` | 2734–2748 | 配速异常→PACE_ANOMALY 违规上报 |
| [step_sensor](step_sensor.md) | `com/example/xyp/util/StepSensorManager.java` | 117–125 | 计步传感器（TYPE_STEP_COUNTER=19 / DETECTOR=18）注册 |
| [step_sensor_reg](step_sensor_reg.md) | `com/example/xyp/util/StepSensorManager.java` | 133–138 | 采样率 SENSOR_DELAY_UI(3) |
| [gyro](gyro.md) | `com/example/xyp/util/GyroscopeManager.java` | 54–58 | 陀螺仪 Sensor.TYPE_GYROSCOPE |
| [gyro_reg](gyro_reg.md) | `com/example/xyp/util/GyroscopeManager.java` | 343–347 | 陀螺仪采样率 |
| [anticheat_env](anticheat_env.md) | `com/example/xyp/util/AntiCheatManager.java` | 161–171 | 环境检测项：Root/Magisk/模拟器/多开/Hook/VPN/代理 |
| [anticheat_indicators](anticheat_indicators.md) | `com/example/xyp/util/AntiCheatManager.java` | 53–57 | 模拟器特征串与多开路径特征 |
| [fifty_meter](fifty_meter.md) | `com/example/xyp/location/LocationForegroundService.java` | 3957–3971 | 50 米分段反作弊规则启动 |
| [cadence_guard](cadence_guard.md) | `com/example/xyp/location/LocationForegroundService.java` | 4143–4159 | 步频反作弊启动条件 |
| [finish_ui](finish_ui.md) | `com/example/xyp/ui/screen/RunScreenKt.java` | 1203–1221 | 结束跑步：汇总 cheatFlag / riskScore / 违规原因 |
| [finish_gyro](finish_gyro.md) | `com/example/xyp/ui/screen/RunScreenKt.java` | 1240–1253 | 结束前抓取陀螺仪窗口快照一并上报 |
| [settle_req](settle_req.md) | `com/example/xyp/network/campus/model/CampusRunSettlementRequest.java` | 34–56 | POST app/run/record/finish 请求体 |
| [settle_cmd](settle_cmd.md) | `com/example/xyp/network/campus/run/CampusRunCoreManager.java` | 8707–8717 | 结算命令组装 |
| [settle_repo](settle_repo.md) | `com/example/xyp/network/campus/repository/CampusRunSettlementRepository.java` | 536–546 | 调用 finish 接口 |
| [evidence_req](evidence_req.md) | `com/example/xyp/network/campus/model/CampusRunEvidenceRequest.java` | 53–77 | POST app/run/record/evidence 请求体 |
| [evidence_upload](evidence_upload.md) | `com/example/xyp/network/campus/repository/CampusRunEvidenceRepository.java` | 471–480 | 人脸照片 multipart 上传（purpose=FACE, businessId=recordId） |
| [evidence_service](evidence_service.md) | `com/example/xyp/network/campus/service/CampusRunEvidenceService.java` | 26–35 | 证据上报与照片上传接口 |
| [stop_settle](stop_settle.md) | `com/example/xyp/location/LocationForegroundService.java` | 6532–6544 | 结束跑步入口（带互斥锁） |
| [finish_offline](finish_offline.md) | `com/example/xyp/location/LocationForegroundService.java` | 7046–7056 | 离线跑步结束走本地结算 |
| [offline_schema](offline_schema.md) | `com/example/xyp/network/campus/offline/OfflineRunSchema.java` | 13–21 | 离线 SQLite 表结构 |
| [offline_payload](offline_payload.md) | `com/example/xyp/network/campus/offline/OfflineSubmitPayloadKt.java` | 305–325 | 离线补传 payload 字段 |
| [offline_uploader](offline_uploader.md) | `com/example/xyp/network/campus/offline/CampusOfflineSubmitUploader.java` | 142–160 | 离线补传调用 app/run/record/submit |
| [submit_service](submit_service.md) | `com/example/xyp/network/campus/service/CampusRunSubmitService.java` | 17–22 | 离线结算提交接口 |
| [permission_gate](permission_gate.md) | `com/campus/run/MainActivityKt.java` | 119060–119067 | 定位 / 活动识别权限门槛 |
| [privacy](privacy.md) | `com/example/xyp/XypApplication.java` | 38–48 | 隐私同意后才初始化 |
| [privacy_network](privacy_network.md) | `com/example/xyp/XypApplication.java` | 73–87 | 网络层初始化与 deviceInfo 注入 |
| [login_req](login_req.md) | `com/example/xyp/network/campus/model/CampusPasswordLoginRequest.java` | 15–37 | 登录请求字段 |
| [logindata](logindata.md) | `com/example/xyp/network/campus/model/CampusLoginData.java` | 14–34 | 登录返回字段 |
| [studentface](studentface.md) | `com/example/xyp/network/campus/service/CampusStudentFaceService.java` | 19–24 | 人脸底库上传接口 |
| [cheat_events](cheat_events.md) | `com/example/xyp/util/RuntimeCheatMonitor.java` | 618–646 | 运行时作弊事件：mock/瞬移/精度/摇一摇/步频 |
| [shake_threshold](shake_threshold.md) | `com/example/xyp/util/RuntimeCheatMonitor.java` | 41–44 | 摇步器阈值：15s 内超阈值抖动 30 次 |
| [gyro_window](gyro_window.md) | `com/example/xyp/util/GyroscopeManager.java` | 33–37 | 陀螺仪 15 秒滑动窗口 |
| [cadence_segment](cadence_segment.md) | `com/example/xyp/util/RunCadenceGuard.java` | 18–20 | 200 米分段步频/步幅校验 |
| [gps_teleport](gps_teleport.md) | `com/example/xyp/location/GpsQualityChecker.java` | 22–25 | GPS 瞬移判定阈值 30 m/s |
| [fifty_rule_set](fifty_rule_set.md) | `com/example/xyp/util/FiftyMeterAntiCheatGuard.java` | 22–31 | 200 米分段规则集版本 |
| [face_manifest](face_manifest.md) | `assets/face_model_manifest.json` | 19–23 | 人脸比对：facenet 128 维余弦，阈值 0.72 |
| [face_evidence_retain](face_evidence_retain.md) | `com/example/xyp/network/campus/run/RunFaceEvidenceFiles.java` | 24–38 | 代跑证据：保留最后一张核验帧到 filesDir |
| [consent_text](consent_text.md) | `com/example/xyp/ui/screen/ComposableSingletons$FaceConsentScreenKt.java` | 89–94 | 人脸同意书原文：照片不上传（与代跑证据上传存在冲突） |
| [facecheck_policy](facecheck_policy.md) | `com/example/xyp/util/FaceCheckManager.java` | 44–54 | 跑中人脸抽检：每秒读一次里程 |
| [face_quality](face_quality.md) | `com/example/xyp/face/FaceQualityThresholds.java` | 125–137 | 人脸质量阈值（宽度占比/角度/亮度） |
| [camera_capture](camera_capture.md) | `com/example/xyp/ui/screen/FaceCaptureScreenKt.java` | 127–133 | CameraX 连拍张数与间隔 |
| [offline_4async](offline_4async.md) | `com/example/xyp/network/campus/offline/CampusOfflineConfigDownloader.java` | 335–340 | 配置同步：4 个接口并发（围栏/计划/作弊/结算） |
| [offline_service](offline_service.md) | `com/example/xyp/network/campus/service/CampusOfflineConfigService.java` | 22–38 | 离线配置包 5 个接口 |
| [offline_gate](offline_gate.md) | `com/example/xyp/network/campus/offline/CampusRunNetworkGateInterceptor.java` | 15–22 | 跑步期间拦截其它业务请求 |
| [offline_launch](offline_launch.md) | `com/example/xyp/network/campus/offline/CampusOfflineRuntime.java` | 609–614 | 有 v1.7 配置即可离线开跑 |
| [offline_queue](offline_queue.md) | `com/example/xyp/network/campus/offline/CampusSqliteRunStore.java` | 602–606 | 补传顺序：按 ended_at 升序 |
| [offline_backoff](offline_backoff.md) | `com/example/xyp/network/campus/offline/OfflineUploadCoordinatorKt.java` | 22–24 | 离线上传退避：60s / 5min / 15min |
| [offline_freeze](offline_freeze.md) | `com/example/xyp/network/campus/offline/CampusSqliteRunStore.java` | 467–473 | 跑步结束冻结为 COMPLETED + frozen_result |
| [settle_payload](settle_payload.md) | `com/example/xyp/network/campus/repository/CampusRunSettlementRepositoryKt.java` | 114–122 | 结算请求组装（配速/速度单位换算） |
| [sync_cooldown](sync_cooldown.md) | `com/example/xyp/network/campus/cache/CampusConfigSyncCoordinator.java` | 116–123 | 手动刷新配置 5 秒冷却 |
| [run_current](run_current.md) | `com/example/xyp/network/campus/service/CampusRunRecordService.java` | 29–31 | 恢复/进入跑步页查询当前场次 |
