**`com/example/xyp/network/campus/run/CampusRunCoreManager.java` 第 7059–7075 行**

跑中人脸核验事件的 extra 字段

```java
        mapCreateMapBuilder.put("passed", String.valueOf(z2));
        mapCreateMapBuilder.put("comparisonCompleted", String.valueOf(z));
        mapCreateMapBuilder.put("verificationStage", DebugCoroutineInfoImplKt.RUNNING);
        mapCreateMapBuilder.put("consecutiveFailures", String.valueOf(i));
        mapCreateMapBuilder.put("failureThreshold", "10");
        if (str2 != null) {
            mapCreateMapBuilder.put("cheatType", "PROXY_RUNNING");
            mapCreateMapBuilder.put("remark", "代跑");
            mapCreateMapBuilder.put("failReason", str2);
            mapCreateMapBuilder.put("cheatFlag", "1");
            mapCreateMapBuilder.put("accountMarkRequested", "true");
        }
        Unit unit = Unit.INSTANCE;
        CampusPersistedRunEvent campusPersistedRunEvent = new CampusPersistedRunEvent(string, "FACE_CHECK", j, dValueOf, dValueOf2, MapsKt.build(mapCreateMapBuilder));
        Boolean faceVerificationPending = (z2 || str2 != null) ? false : state.getFaceVerificationPending();
        if (z2 && num != null) {
            completedFaceCheckCount = RangesKt.coerceAtLeast(num.intValue(), 0);
```
