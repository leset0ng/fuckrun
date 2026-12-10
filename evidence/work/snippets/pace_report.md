**`com/example/xyp/location/LocationForegroundService.java` 第 2734–2748 行**

配速异常→PACE_ANOMALY 违规上报

```java
                                                value5 = null;
                                            } else {
                                                value5 = null;
                                            }
                                            if (paceAnomalyReportGate.observe(value5, appLocation2.getSpeed(), appLocation2.getAccuracy(), z2, System.currentTimeMillis())) {
                                                dCalculateAvgPaceSeconds = SportsCalculator.INSTANCE.calculateAvgPaceSeconds(value4.getTotalDistance(), value4.getDuration());
                                                speed = appLocation2.getSpeed();
                                                campusRunCoreManager2 = locationForegroundService2.runCoreManager;
                                                if (campusRunCoreManager2 != null) {
                                                    campusRunViolationType = CampusRunViolationType.PACE_ANOMALY;
                                                    str = String.format(Locale.CHINA, "连续高精度定位点检测到异常高速：当前 %.1f 米/秒，定位精度 %.1f 米", Arrays.copyOf(new Object[]{Boxing.boxDouble(speed), Boxing.boxFloat(appLocation2.getAccuracy())}, 2));
                                                    Intrinsics.checkNotNullExpressionValue(str, "format(...)");
                                                    if (campusRunCoreManager2.recordDetectedViolation(campusRunViolationType, str, MapsKt.mapOf(TuplesKt.to("currentPaceSecondsPerKm", String.valueOf(1000.0d / speed)), TuplesKt.to("averagePaceSecondsPerKm", String.valueOf(dCalculateAvgPaceSeconds))), trackPoint.getTimestamp(), Boxing.boxDouble(trackPoint.getLatitude()), Boxing.boxDouble(trackPoint.getLongitude()))) {
                                                        BuildersKt__Builders_commonKt.launch$default(coroutineScope, Dispatchers.getIO(), null, new LocationForegroundService$startRuntimeCollectors$6$1$1$2(locationForegroundService2, null), 2, null);
                                                    }
```
