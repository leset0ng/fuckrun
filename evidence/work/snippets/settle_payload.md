**`com/example/xyp/network/campus/repository/CampusRunSettlementRepositoryKt.java` 第 114–122 行**

结算请求组装（配速/速度单位换算）

```java
        String strDecimal7 = decimal(campusRunSettlementCommand.getAverageStride());
        Integer virtualCheckpointPassCount = campusRunSettlementCommand.getVirtualCheckpointPassCount();
        return new CampusRunSettlementRequest(string, string2, recordId, lastSequence, strDecimal, durationSeconds, strDecimal2, strDecimal3, strDecimal4, strDecimal5, stepCount, strDecimal6, strDecimal7, virtualCheckpointPassCount != null ? virtualCheckpointPassCount.intValue() : 0, StringsKt.trim((CharSequence) campusRunSettlementCommand.getCheatFlag()).toString(), decimal(campusRunSettlementCommand.getRiskScore()));
    }

    public static final CampusSettledRunRecord toDomain(CampusRunRecordDto campusRunRecordDto) {
        String string;
        Intrinsics.checkNotNullParameter(campusRunRecordDto, "<this>");
        CampusSettledRunRecord recordDomain = toRecordDomain(campusRunRecordDto);
```
