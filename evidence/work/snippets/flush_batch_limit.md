**`com/example/xyp/network/campus/run/CampusRunCoreManager.java` 第 3610–3625 行**  *(fallback 反编译)*

每批最多 maxBatchPoints 个轨迹点，batchId=session-seq-seq

```java
            java.lang.Iterable r4 = (java.lang.Iterable) r4
            int r7 = r1.getMaxBatchPoints()
            int r7 = kotlin.ranges.RangesKt.coerceAtLeast(r7, r10)
            java.util.List r4 = kotlin.collections.CollectionsKt.take(r4, r7)
            java.lang.String r7 = r1.getSessionId()
            java.lang.Object r8 = kotlin.collections.CollectionsKt.first(r4)
            com.example.xyp.network.campus.run.CampusPersistedTrackPoint r8 = (com.example.xyp.network.campus.run.CampusPersistedTrackPoint) r8
            long r8 = r8.getSequence()
            java.lang.Object r13 = kotlin.collections.CollectionsKt.last(r4)
            com.example.xyp.network.campus.run.CampusPersistedTrackPoint r13 = (com.example.xyp.network.campus.run.CampusPersistedTrackPoint) r13
            long r13 = r13.getSequence()
            java.lang.StringBuilder r15 = new java.lang.StringBuilder
            r15.<init>()
            java.lang.StringBuilder r7 = r15.append(r7)
            java.lang.String r15 = "-"
            java.lang.StringBuilder r7 = r7.append(r15)
```
