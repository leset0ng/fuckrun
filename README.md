# FuckRun

燃动青春（Campus Run）v1.7.11 的 LSPosed 模块（libxposed API 102）。

## 功能

- 绕过设备环境检测（root / Magisk / 模拟器 / 多开 / Xposed / Frida / VPN / 代理）。
- 绕过跑前与跑中人脸核验（纯本地 facenet 比对，直接判定通过）。
- 开跑后自动生成经过全部虚拟打卡点的假轨迹：速度取计划配速中值、步数与里程自洽（步幅 ~0.92 m、步频 ~168 spm）、坐标/速度/精度带高斯抖动，全部避开应用与服务端已知检测阈值。
- 压制全部本地反作弊判定与违规证据，保证 `POST app/run/record/submit` 上传的 payload `hasViolation="0"`、`violations=[]`。

## 使用

1. `./gradlew :app:assembleRelease` 构建并安装 APK。
2. 在 LSPosed 中启用模块，作用域为燃动青春，重启应用。
3. 正常登录、同步配置、选路线开跑；跑步页保持前台（打卡判定在 UI 层）；跑完联网自动上传。

## 结构

- `hook/Targets.kt` — 按类名/方法名解析目标（全部 best-effort，失败只跳过对应 hook 并写 LSPosed 日志）
- `hook/RunHooks.kt` — 环境 / 人脸 / 反作弊 / 轨迹四组 hook
- `engine/AppConfig.kt` — 读取应用离线配置缓存（围栏多边形、打卡点、计划配速）
- `engine/RouteWalker.kt` — GCJ-02 空间逐秒步进生成轨迹
- `engine/TrackDriver.kt` — 1 Hz 驱动，替换 `LocationManager.handlePlatformLocation` 入参
- `evidence/` — 目标应用逆向分析报告、证据切片与 hook 方案（含对报告结论的核验）

分析依据见 `evidence/REPORT.md`、`evidence/MODULE-IMPLEMENTATION.md`、`evidence/work/hookplan/`。

## 许可证

Apache License 2.0
