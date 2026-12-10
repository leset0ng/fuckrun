**`com/example/xyp/location/LocationForegroundService.java` 第 2629–2637 行**

模拟定位→SOFTWARE_CHEATING 违规

```java
                                    runtimeCheatMonitor3.onLocationReceived(appLocation3);
                                }
                                if (locationForegroundService.backendSessionEnabledForCurrentRun) {
                                    TrackRecorder trackRecorder6 = locationForegroundService.trackRecorder;
                                    if (((trackRecorder6 == null || (trackState2 = trackRecorder6.getTrackState()) == null || (value2 = trackState2.getValue()) == null) ? null : value2.getState()) == RunState.RUNNING && (campusRunCoreManager = locationForegroundService.runCoreManager) != null && campusRunCoreManager.recordDetectedViolation(CampusRunViolationType.SOFTWARE_CHEATING, "Android系统检测到模拟定位", (56 & 4) != 0 ? MapsKt.emptyMap() : MapsKt.mapOf(TuplesKt.to("detection", "MOCK_LOCATION")), (56 & 8) != 0 ? System.currentTimeMillis() : 0L, (56 & 16) != 0 ? null : null, (56 & 32) != 0 ? null : null)) {
                                        MainCoroutineDispatcher main2 = Dispatchers.getMain();
                                        LocationForegroundService$startRuntimeCollectors$6$1$1$1 locationForegroundService$startRuntimeCollectors$6$1$1$1 = new LocationForegroundService$startRuntimeCollectors$6$1$1$1(locationForegroundService, null);
                                        locationForegroundService$startRuntimeCollectors$6$1$emit$1.label = 1;
                                        if (BuildersKt.withContext(main2, locationForegroundService$startRuntimeCollectors$6$1$1$1, locationForegroundService$startRuntimeCollectors$6$1$emit$1) == coroutine_suspended) {
```
