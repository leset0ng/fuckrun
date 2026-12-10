**`com/example/xyp/network/campus/offline/OfflineUploadCoordinatorKt.java` 第 22–24 行**

离线上传退避：60s / 5min / 15min

```java
    private static final List<Long> automaticDelays = CollectionsKt.listOf((Object[]) new Long[]{60000L, Long.valueOf(PeriodicWorkRequest.MIN_PERIODIC_FLEX_MILLIS), 900000L});

    private static final long thirdRetryExpiresAt(List<Long> list) {
```
