**`com/example/xyp/network/campus/run/CampusRunCoreManager.java` 第 1127–1151 行**

prepare(): 先拉反作弊规则，再创建会话

```java
                                                anonymousClass4.L$0 = campusRunCoreManager4;
                                                anonymousClass4.L$1 = campusRunPrepareCommand5;
                                                anonymousClass4.L$2 = mutex6;
                                                anonymousClass4.L$3 = campusRunPlan;
                                                anonymousClass4.L$4 = campusRunPrepareCommandCopy;
                                                anonymousClass4.label = 5;
                                                objLoadPolicy = campusAntiCheatRepository.loadPolicy(false, anonymousClass4);
                                                if (objLoadPolicy == coroutine_suspended) {
                                                    return coroutine_suspended;
                                                }
                                                campusRunPlan2 = campusRunPlan;
                                                objCancelLocked = objLoadPolicy;
                                                mutex9 = mutex6;
                                                campusAntiCheatLoadResult = (CampusAntiCheatLoadResult) objCancelLocked;
                                                if (!(campusAntiCheatLoadResult instanceof CampusAntiCheatLoadResult.Success)) {
                                                    policy = ((CampusAntiCheatLoadResult.Success) campusAntiCheatLoadResult).getPolicy();
                                                    CampusRunSessionRepository campusRunSessionRepository = campusRunCoreManager4.sessionRepository;
                                                    CampusCreateSessionCommand sessionCommand$app_release = campusRunPrepareCommand5.toSessionCommand$app_release();
                                                    anonymousClass4.L$0 = campusRunCoreManager4;
                                                    anonymousClass4.L$1 = campusRunPrepareCommand5;
                                                    anonymousClass4.L$2 = mutex9;
                                                    anonymousClass4.L$3 = campusRunPlan2;
                                                    anonymousClass4.L$4 = campusRunPrepareCommandCopy;
                                                    anonymousClass4.L$5 = policy;
                                                    anonymousClass4.label = 6;
```
