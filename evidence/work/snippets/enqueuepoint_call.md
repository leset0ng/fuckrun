**`com/example/xyp/location/LocationForegroundService.java` 第 2971–2980 行**

每个轨迹点入上传队列（含 sessionId/已记录里程）

```java
                Intrinsics.checkNotNullParameter(point, "point");
                if (locationForegroundService.backendSessionEnabledForCurrentRun) {
                    TrackRecorder trackRecorder = locationForegroundService.trackRecorder;
                    TrackState value = (trackRecorder == null || (trackState = trackRecorder.getTrackState()) == null) ? null : trackState.getValue();
                    CampusRunCoreManager campusRunCoreManager = locationForegroundService.runCoreManager;
                    if (campusRunCoreManager != null) {
                        campusRunCoreManager.enqueuePoint(point.getLatitude(), point.getLongitude(), point.getSpeed(), point.getAccuracy(), i, point.getTimestamp(), (64 & 64) != 0 ? "LOCATION_UPDATE" : null, (64 & 128) != 0 ? true : z, (64 & 256) != 0 ? null : locationForegroundService.runtimeSnapshotSessionId, (64 & 512) != 0 ? null : value != null ? value.getRecordedDistanceMeters() : null, (64 & 1024) != 0 ? null : value != null ? Double.valueOf(value.getTotalDistance()) : null);
                    }
                }
                return Unit.INSTANCE;
```
