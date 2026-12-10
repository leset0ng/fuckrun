# 服务端检测设置（后台实拍，2026-12）

来源：用户提供的后台管理界面截图（步频步幅 Tab，另有检测设置/多登设置/跑步中断/人脸识别 Tab）。

## 步频步幅阈值

| 阈值 | 配置值 | 语义 |
|---|---|---|
| 分段平均步频 | 198 步/分钟 | 大于触发 |
| 分段步频异常次数 | 3 次 | 大于触发 |
| 总平均步频 | 188 步/分钟 | 大于触发 |
| 分段平均步幅 | 1.5 米 | 大于触发 |
| 分段步幅异常次数 | 3 次 | 大于触发 |
| 总平均步幅 | 1.4 米 | 大于触发 |

对应 `POST app/run/record/submit` payload 中的六个字段（见 REPORT §5.5、findings/04 §5.2）：

- `segmentCadence`（分段步频阈值）/ `segmentCadenceAbnormalTimes`（分段步频异常次数）
- `totalCadence`（总平均步频）
- `segmentStride`（分段步幅阈值）/ `segmentStrideAbnormalTimes`（分段步幅异常次数）
- `totalStride`（总平均步幅）

结论：这组值是服务端复核步频/步幅的触发线（"大于即触发"），客户端 `CampusCadencePolicy` 由
`GET app/runCheatConfig/all` 下发，应与本页配置一致。

## 对假轨迹参数的约束

生成引擎（app/src/main/kotlin/io/github/leset0ng/fuckrun/engine/RouteGenerator.kt）参数：

- 步频 166±7 spm → 远低于总平均 188 / 分段 198 触发线 ✅
- 步幅 ≈ 60/166×速度 ≈ 0.92 m（速度 2.55 m/s 时）→ 低于总平均 1.4 m / 分段 1.5 m 触发线 ✅
- 安全余量充足；即使加上抖动，也不会触碰 6 个阈值中的任何一个。

注意：触发条件是"次数 >3"，意味着单段偶尔越线也安全，但我们的参数根本不越线。
