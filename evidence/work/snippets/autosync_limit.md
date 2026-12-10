**`com/example/xyp/network/campus/run/CampusRunCoreManager.java` 第 8162–8165 行**

自动同步最多重试 3 次

```java
                if (campusRunCoreManager.automaticFlushFailures < 3 && SystemClock.elapsedRealtime() >= campusRunCoreManager.nextAutomaticFlushMs) {
                    c08221.L$0 = campusRunCoreManager;
                    c08221.L$1 = mutex;
                    c08221.L$2 = campusPersistedRunStateLoad;
```
