**`com/example/xyp/network/campus/run/CampusRunCoreManager.java` 第 8707–8717 行**

结算命令组装

```java
                    long stepCount = campusRunSettlementMetricsWithPolicyFlags.getStepCount();
                    double averageCadence = campusRunSettlementMetricsWithPolicyFlags.getAverageCadence();
                    double averageStrideMeters = campusRunSettlementMetricsWithPolicyFlags.getAverageStrideMeters();
                    Integer virtualCheckpointPassCount = campusRunSettlementMetricsWithPolicyFlags.getVirtualCheckpointPassCount();
                    CampusRunSettlementCommand campusRunSettlementCommand = new CampusRunSettlementCommand(clientSubmissionId, sessionId, recordId, jCoerceAtLeast, distanceMeters, durationSeconds, averagePaceSecondsPerKm, averageSpeedMetersPerSecond, maximumSpeedMetersPerSecond, calories, stepCount, averageCadence, averageStrideMeters, virtualCheckpointPassCount != null ? virtualCheckpointPassCount.intValue() : i2, campusRunSettlementMetricsWithPolicyFlags.getCheatFlag(), campusRunSettlementMetricsWithPolicyFlags.getRiskScore(), campusRunSettlementMetricsWithPolicyFlags.getVirtualCheckpointPassCount(), null, 131072, null);
                    c08381.L$0 = campusRunCoreManager;
                    c08381.L$1 = campusPersistedRunStateLoad;
                    c08381.label = 4;
                    obj = campusRunSettlementRepository.settle(campusRunSettlementCommand, c08381);
                    if (obj == coroutine_suspended) {
                        return coroutine_suspended;
```
