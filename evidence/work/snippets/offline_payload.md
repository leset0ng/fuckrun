**`com/example/xyp/network/campus/offline/OfflineSubmitPayloadKt.java` 第 305–325 行**

离线补传 payload 字段

```java
            put(jsonObject3, "accuracyMeters", Double.valueOf(campusPersistedTrackPoint.getAccuracyMeters()));
            put(jsonObject3, "cadenceSpm", Integer.valueOf(campusPersistedTrackPoint.getCadenceStepsPerMinute()));
            put(jsonObject3, "timestamp", Long.valueOf(campusPersistedTrackPoint.getTimestamp()));
            jsonArray.add(jsonObject3);
        }
        Unit unit = Unit.INSTANCE;
        jsonObject2.add("trackPoints", jsonArray);
        JsonArray jsonArray2 = new JsonArray();
        Iterator it9 = arrayList12.iterator();
        int i3 = 0;
        while (it9.hasNext()) {
            Object next3 = it9.next();
            int i4 = i3 + 1;
            if (i3 < 0) {
                CollectionsKt.throwIndexOverflow();
            }
            Pair pair2 = (Pair) next3;
            long jLongValue = ((Number) pair2.component1()).longValue();
            CampusPersistedRunEvent campusPersistedRunEvent2 = (CampusPersistedRunEvent) pair2.component2();
            CampusCheckpoint campusCheckpoint = (CampusCheckpoint) linkedHashMap.get(String.valueOf(jLongValue));
            JsonObject jsonObject4 = new JsonObject();
```
