**`com/example/xyp/network/campus/run/CampusRunCoreManager.java` 第 8116–8131 行**

自动同步退避：失败次数 × 5 秒

```java
                }
                failure = (CampusRunOperationResult) obj;
                if (failure instanceof CampusRunOperationResult.Failure) {
                    campusRunCoreManager2.automaticFlushFailures++;
                    campusRunCoreManager2.saveAutomaticSyncFailures(campusPersistedRunState.getClientSessionId(), Boxing.boxInt(campusRunCoreManager2.automaticFlushFailures));
                    campusRunCoreManager2.nextAutomaticFlushMs = SystemClock.elapsedRealtime() + (((long) campusRunCoreManager2.automaticFlushFailures) * 5000);
                    RunDiagnostics runDiagnostics = RunDiagnostics.INSTANCE;
                    Pair[] pairArr = new Pair[3];
                    pairArr[0] = TuplesKt.to("failureCount", String.valueOf(campusRunCoreManager2.automaticFlushFailures));
                    code = ((CampusRunOperationResult.Failure) failure).getCode();
                    if (code != null || (string = code.toString()) == null) {
                        string = "none";
                    }
                    pairArr[1] = TuplesKt.to("code", string);
                    pairArr[2] = TuplesKt.to("retryLimitReached", String.valueOf(campusRunCoreManager2.automaticFlushFailures >= 3));
                    RunDiagnostics.record$default(runDiagnostics, "run_auto_sync_failed", MapsKt.mapOf(pairArr), null, 4, null);
```
