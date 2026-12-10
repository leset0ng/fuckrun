**`com/example/xyp/network/campus/run/CampusRunCoreManager.java` 第 3643–3669 行**  *(fallback 反编译)*

flush：再发轨迹批次 app/run/record/realtime/batch

```java
            java.util.Iterator r1 = r1.iterator()
        L29a:
            boolean r8 = r1.hasNext()
            if (r8 == 0) goto L2ae
            java.lang.Object r8 = r1.next()
            com.example.xyp.network.campus.run.CampusPersistedTrackPoint r8 = (com.example.xyp.network.campus.run.CampusPersistedTrackPoint) r8
            com.example.xyp.network.campus.repository.CampusTrackPoint r8 = r8.toDomain$app_release()
            r7.add(r8)
            goto L29a
        L2ae:
            r21 = r7
            java.util.List r21 = (java.util.List) r21
            com.example.xyp.network.campus.repository.CampusTrackBatchCommand r1 = new com.example.xyp.network.campus.repository.CampusTrackBatchCommand
            r13 = r1
            r13.<init>(r14, r15, r17, r18, r20, r21)
            com.example.xyp.network.campus.repository.CampusRunUploadRepository r7 = r5.uploadRepository
            r2.L$0 = r5
            r2.L$1 = r4
            r2.label = r6
            java.lang.Object r1 = r7.reportBatch(r1, r2)
            if (r1 != r3) goto L2c7
            return r3
        L2c7:
            com.example.xyp.network.campus.repository.CampusTrackBatchResult r1 = (com.example.xyp.network.campus.repository.CampusTrackBatchResult) r1
            boolean r7 = r1 instanceof com.example.xyp.network.campus.repository.CampusTrackBatchResult.Failure
            if (r7 == 0) goto L2dd
            com.example.xyp.network.campus.run.CampusRunOperationResult$Failure r2 = new com.example.xyp.network.campus.run.CampusRunOperationResult$Failure
```
