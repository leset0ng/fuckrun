**`com/example/xyp/location/LocationForegroundService.java` 第 824–829 行**

人脸抽检默认参数：首次180s/间隔300s/冷却30s/最多2次

```java
                                boolean booleanExtra4 = intent.getBooleanExtra(EXTRA_DEFER_UNTIL_FACE, false);
                                try {
                                    FaceCheckManager.Policy policy = new FaceCheckManager.Policy(intent.getBooleanExtra(EXTRA_FACE_POLICY_ENABLED, true), intent.getLongExtra(EXTRA_FACE_FIRST_DELAY_MS, PaceAnomalyReportGate.REPORT_COOLDOWN_MS), intent.getLongExtra(EXTRA_FACE_INTERVAL_MS, PeriodicWorkRequest.MIN_PERIODIC_FLEX_MILLIS), intent.getLongExtra(EXTRA_FACE_RETRY_COOLDOWN_MS, WorkRequest.DEFAULT_BACKOFF_DELAY_MILLIS), intent.getIntExtra(EXTRA_FACE_MAX_RETRIES, 2), null, null, 96, null);
                                    double[] doubleArrayExtra = intent.getDoubleArrayExtra(EXTRA_FACE_CHECK_DISTANCE_WINDOWS_METERS);
                                    if (doubleArrayExtra != null) {
                                        try {
```
