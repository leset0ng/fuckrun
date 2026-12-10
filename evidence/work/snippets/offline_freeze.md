**`com/example/xyp/network/campus/offline/CampusSqliteRunStore.java` 第 467–473 行**

跑步结束冻结为 COMPLETED + frozen_result

```java
            CampusPersistedSettlement pendingSettlement = campusPersistedRunState.getPendingSettlement();
            OfflineFrozenResult offlineFrozenResultFreezeOfflineResult = OfflineRunModelsKt.freezeOfflineResult(campusPersistedRunState, RangesKt.coerceAtLeast((pendingSettlement == null || (endedAtEpochMillis = pendingSettlement.getEndedAtEpochMillis()) == null) ? campusSqliteRunStore.now.invoke().longValue() : endedAtEpochMillis.longValue(), campusPersistedRunState.getStartedAtEpochMillis()));
            campusSqliteRunStore.sql.execute("UPDATE offline_run SET phase='COMPLETED',ended_at=?,frozen_result=?,upload_task=? WHERE id=? AND scope=?", CollectionsKt.listOf(Long.valueOf(offlineFrozenResultFreezeOfflineResult.getEndedAtMillis()), campusSqliteRunStore.gson.toJson(offlineFrozenResultFreezeOfflineResult), campusSqliteRunStore.gson.toJson(new OfflineUploadTask(null, 0, null, 0L, 0L, null, 0L, null, null, null, null, 0L, 0, null, null, 0L, null, 131071, null)), campusPersistedRunState.getClientSessionId(), campusSqliteRunStore.scope().getFingerprint()));
            return true;
        }
        List listHistory$default = history$default(campusSqliteRunStore, false, 1, null);
        if (!(listHistory$default instanceof Collection) || !listHistory$default.isEmpty()) {
```
