**`com/example/xyp/ui/screen/RunScreenKt.java` 第 1203–1221 行**

结束跑步：汇总 cheatFlag / riskScore / 违规原因

```java
    public static final void RunScreen$finishRunSafely(Context context, HapticFeedback hapticFeedback, FenceManager fenceManager, RunMode runMode, CoroutineScope coroutineScope, MutableState<Boolean> mutableState, MutableState<Boolean> mutableState2, MutableState<LocationForegroundService> mutableState3, MutableState<Boolean> mutableState4, MutableState<String> mutableState5, MutableState<RuntimeCheatMonitor.RuntimeCheatState> mutableState6, MutableState<RuntimeCheatMonitor.CheatRecordData> mutableState7, CampusRunValidityRule campusRunValidityRule, Long l, Function1<? super RunFinishData, Unit> function1, RunDatabaseHelper runDatabaseHelper) {
        String str;
        int iMax;
        String gyroDataJson;
        List<GyroscopeManager.GyroSample> windowSamples;
        RunScreen$lambda$119(mutableState, false);
        if (RunScreen$lambda$124(mutableState2)) {
            return;
        }
        LocationForegroundService locationForegroundServiceRunScreen$lambda$37 = RunScreen$lambda$37(mutableState3);
        if (locationForegroundServiceRunScreen$lambda$37 == null) {
            Toast.makeText(context, "跑步服务尚未连接，请稍后重试", 0).show();
            return;
        }
        RunScreen$lambda$125(mutableState2, true);
        RunScreen$lambda$128(mutableState4, true);
        mutableState5.setValue(null);
        hapticFeedback.mo4892performHapticFeedbackCdsT49E(HapticFeedbackType.INSTANCE.m4900getLongPress5zf0vsI());
        RuntimeCheatMonitor.RuntimeCheatState runtimeCheatStateRunScreen$lambda$48 = RunScreen$lambda$48(mutableState6);
```
