**`com/example/xyp/network/campus/run/CampusRunCoreManager.java` 第 3503–3521 行**  *(fallback 反编译)*

flush：先发实时事件 app/run/record/realtime/event

```java
            com.example.xyp.network.campus.run.CampusPersistedRunEvent r13 = (com.example.xyp.network.campus.run.CampusPersistedRunEvent) r13
            goto L157
        L156:
            r13 = r14
        L157:
            com.example.xyp.network.campus.repository.CampusRunUploadRepository r14 = r15.uploadRepository
            com.example.xyp.network.campus.repository.CampusRunEventCommand r1 = r13.toCommand$app_release(r1)
            r2.L$0 = r15
            r2.L$1 = r13
            r2.L$2 = r12
            r2.Z$0 = r4
            r2.label = r8
            java.lang.Object r1 = r14.reportEvent(r1, r2)
            if (r1 != r3) goto L16e
            return r3
        L16e:
            com.example.xyp.network.campus.repository.CampusRunEventResult r1 = (com.example.xyp.network.campus.repository.CampusRunEventResult) r1
            com.example.xyp.network.campus.repository.CampusRunEventResult$Success r14 = com.example.xyp.network.campus.repository.CampusRunEventResult.Success.INSTANCE
            boolean r14 = kotlin.jvm.internal.Intrinsics.areEqual(r1, r14)
```
