**`com/example/xyp/location/LocationForegroundService.java` 第 3957–3971 行**

50 米分段反作弊规则启动

```java
    private final void startFiftyMeterGuard() {
        FiftyMeterAntiCheatState fiftyMeterAntiCheatState;
        CampusPersistedRunState campusPersistedRunStateCurrentState;
        if (this.backendSessionEnabledForCurrentRun) {
            CampusRunCoreManager campusRunCoreManager = this.runCoreManager;
            if (campusRunCoreManager == null || (campusPersistedRunStateCurrentState = campusRunCoreManager.currentState()) == null || (fiftyMeterAntiCheatState = campusPersistedRunStateCurrentState.getFiftyMeterAntiCheatState()) == null) {
                fiftyMeterAntiCheatState = new FiftyMeterAntiCheatState(null, null, false, 0, null, null, null, null, null, null, 1023, null);
            }
            this.fiftyMeterState = fiftyMeterAntiCheatState;
            breakFiftyMeterContinuity();
            RuntimeCheatMonitor runtimeCheatMonitor = this.runtimeCheatMonitor;
            if (runtimeCheatMonitor != null) {
                runtimeCheatMonitor.onFiftyMeterEvaluation(this.fiftyMeterState);
            }
            String forcedStopReason = this.fiftyMeterState.getForcedStopReason();
```
