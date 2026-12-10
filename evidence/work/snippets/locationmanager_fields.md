**`com/example/xyp/location/LocationManager.java` 第 305–331 行**

Location→AppLocation 字段映射与 mock 检测

```java
                    }
                    float fFloatValue4 = fValueOf2 != null ? fValueOf2.floatValue() : 0.0f;
                    if (location.hasBearing()) {
                        float bearing = location.getBearing();
                        if (Float.isInfinite(bearing) || Float.isNaN(bearing)) {
                            z = false;
                        } else {
                            z = true;
                        }
                    } else {
                        z = false;
                    }
                    AppLocation appLocation = new AppLocation(d, d2, wallMillis, elapsedRealtimeNanos, fFloatValue2, accuracy, fFloatValue4, z, appLocationSourceLocationSource, LocationCompat.isMock(location), appLocationSourceLocationSource == AppLocationSource.SATELLITE ? this.satellitesUsedInFix : null, runLocationClockSnapshotCapture);
                    if (appLocation.isMock()) {
                        setError(MOCK_LOCATION_DETECTED, "检测到模拟定位");
                    } else if (appLocation.isSatelliteFix()) {
                        MutableStateFlow<GpsStatus> mutableStateFlow = this._gpsStatus;
                        do {
                            value = mutableStateFlow.getValue();
                        } while (!mutableStateFlow.compareAndSet(value, GpsStatus.copy$default(value, null, null, Float.valueOf(appLocation.getAccuracy()), Long.valueOf(runLocationClockSnapshotCapture.getElapsedNanos() / AnimationKt.MillisToNanos), 3, null)));
                    }
                    this.lastEmittedLocationTime = Math.max(this.lastEmittedLocationTime, appLocation.getTime());
                    this._locationFlow.setValue(appLocation);
                    if (this.recordEveryFix && !this.recordingBuffer.offer(appLocation)) {
                        RunDiagnostics.record$default(RunDiagnostics.INSTANCE, "location_buffer_closed", null, null, 6, null);
                    }
                    if (!appLocation.isMock()) {
```
