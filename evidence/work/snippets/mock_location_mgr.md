**`com/example/xyp/location/LocationManager.java` 第 316–325 行**

定位层检测模拟位置并上报错误

```java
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
```
