**`com/example/xyp/location/LocationForegroundService.java` 第 4143–4159 行**

步频反作弊启动条件

```java
    private final void startCadenceGuard() {
        CampusRunCoreManager campusRunCoreManager;
        CampusPersistedRunState campusPersistedRunStateCurrentState;
        CampusCadencePolicy cadencePolicy;
        if (!this.backendSessionEnabledForCurrentRun || (campusRunCoreManager = this.runCoreManager) == null || (campusPersistedRunStateCurrentState = campusRunCoreManager.currentState()) == null || Intrinsics.areEqual((Object) campusPersistedRunStateCurrentState.getStepAntiCheatExempt(), (Object) true) || (cadencePolicy = campusPersistedRunStateCurrentState.getCadencePolicy()) == null) {
            return;
        }
        RunCadenceGuardState cadenceGuardState = campusPersistedRunStateCurrentState.getCadenceGuardState();
        if (cadenceGuardState == null) {
            cadenceGuardState = new RunCadenceGuardState(AudioStats.AUDIO_AMPLITUDE_NONE, 0L, 0L, 0, 0, 0, false, null, false, FrameMetricsAggregator.EVERY_DURATION, null);
        }
        this.cadenceGuardState = cadenceGuardState;
        CoroutineScope coroutineScope = this.serviceScope;
        if (coroutineScope != null) {
            BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new C07361(cadencePolicy, null), 3, null);
        }
    }
```
