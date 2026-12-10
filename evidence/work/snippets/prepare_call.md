**`com/example/xyp/location/LocationForegroundService.java` 第 1366–1392 行**

组装开跑命令（deviceId/机型/版本/起点经纬度/精度）

```java
                double latitude = appLocation.getLatitude();
                double longitude = appLocation.getLongitude();
                double accuracy = appLocation.getAccuracy();
                String str7 = this.$runLabel;
                boolean z = this.$enableFaceVerification;
                List<Double> list = this.$faceCheckDistanceWindowsMeters;
                Double d = this.$selectedTargetDistanceMeters;
                if (campusFenceBundle != null) {
                    campusFenceBundle2 = campusFenceBundle;
                    if (LocationForegroundService.this.offlineRulesForCurrentRun == null) {
                        campusFenceBundle3 = campusFenceBundle2;
                    } else {
                        campusFenceBundle3 = null;
                    }
                    if (campusFenceBundle3 != null) {
                        campusFenceBundleForRunCreditSnapshot = LocalRunFenceKt.forRunCreditSnapshot(campusFenceBundle3);
                    } else {
                        campusFenceBundleForRunCreditSnapshot = null;
                    }
                } else {
                    campusFenceBundleForRunCreditSnapshot = null;
                }
                campusRunPrepareCommand = new CampusRunPrepareCommand(string2, str6, l, l2, l3, deviceId, string3, str4, iso8601Utc, j2, latitude, longitude, accuracy, str7, z, list, d, campusFenceBundleForRunCreditSnapshot);
                this.L$0 = campusRunCoreManager;
                this.L$1 = campusRunPrepareCommand;
                this.label = 4;
                objPrepare$app_release = campusRunCoreManager.prepare$app_release(campusRunPrepareCommand, LocationForegroundService.this.offlineRulesForCurrentRun, this);
```
