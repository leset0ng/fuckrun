**`com/example/xyp/network/campus/run/CampusRunCoreManager.java` 第 3682–3696 行**  *(fallback 反编译)*

服务端 ack 的 acceptedThroughSequence 决定本地队列裁剪

```java
            java.lang.Object r4 = kotlin.collections.CollectionsKt.first(r4)
            com.example.xyp.network.campus.run.CampusPersistedTrackPoint r4 = (com.example.xyp.network.campus.run.CampusPersistedTrackPoint) r4
            long r13 = r4.getSequence()
            int r4 = (r7 > r13 ? 1 : (r7 == r13 ? 0 : -1))
            if (r4 >= 0) goto L302
            com.example.xyp.network.campus.run.CampusRunOperationResult$Failure r1 = new com.example.xyp.network.campus.run.CampusRunOperationResult$Failure
            java.lang.String r2 = "后台没有确认任何轨迹点，已停止重试以避免死循环"
            r1.<init>(r2, r12, r11, r12)
            return r1
        L302:
            com.example.xyp.network.campus.run.CampusRunStateStore r4 = r5.store
            com.example.xyp.network.campus.run.CampusRunCoreManager$$ExternalSyntheticLambda47 r9 = new com.example.xyp.network.campus.run.CampusRunCoreManager$$ExternalSyntheticLambda47
            r9.<init>(r7, r1)
            boolean r1 = r4.update(r9)
            if (r1 != 0) goto L317
```
