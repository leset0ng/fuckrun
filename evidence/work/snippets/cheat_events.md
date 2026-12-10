**`com/example/xyp/util/RuntimeCheatMonitor.java` 第 618–646 行**

运行时作弊事件：mock/瞬移/精度/摇一摇/步频

```java
    }

    public final void onLocationReceived(AppLocation location) {
        Intrinsics.checkNotNullParameter(location, "location");
        if (this.isMonitoring) {
            if (location.isMock()) {
                addEvent(new CheatEvent(CheatEventType.MOCK_LOCATION, 10, "系统检测到模拟定位", 0L, 8, null));
                updateSuspicionLevel();
                return;
            }
            if (location.isSatelliteFix()) {
                GpsQualityChecker gpsQualityChecker = this.gpsQualityChecker;
                GpsQualityChecker.GpsQualityResult gpsQualityResultAssess = gpsQualityChecker != null ? gpsQualityChecker.assess(location) : null;
                if (gpsQualityResultAssess != null && gpsQualityResultAssess.getQuality() != GpsQualityChecker.GpsQuality.GOOD) {
                    int i = WhenMappings.$EnumSwitchMapping$0[gpsQualityResultAssess.getQuality().ordinal()];
                    if (i == 1) {
                        addEvent(new CheatEvent(CheatEventType.GPS_TELEPORT, 8, gpsQualityResultAssess.getReason(), 0L, 8, null));
                    } else if (i == 2) {
                        addEvent(new CheatEvent(CheatEventType.GPS_ACCURACY_DROP, 4, "GPS精度下降: " + gpsQualityResultAssess.getReason(), 0L, 8, null));
                    }
                }
                updateSuspicionLevel();
            }
        }
    }

    public final void onSpeedAnomaly(TrackRecorder.SpeedAnomalyEvent event) {
        Intrinsics.checkNotNullParameter(event, "event");
        if (this.isMonitoring && this.isRunning) {
```
