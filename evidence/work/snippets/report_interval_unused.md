**`com/example/xyp/network/campus/repository/CampusRunSessionRepositoryKt.java` 第 247–258 行**

reportIntervalSeconds 默认 10s，仅解析保存，未作为定时器周期

```java
        Boolean boolBooleanOrNull2 = booleanOrNull(campusRunSessionDto.getCanAppeal());
        String serverTime = campusRunSessionDto.getServerTime();
        if (serverTime == null) {
            serverTime = "";
        }
        String string6 = StringsKt.trim((CharSequence) serverTime).toString();
        Integer reportIntervalSeconds = campusRunSessionDto.getReportIntervalSeconds();
        if (reportIntervalSeconds == null) {
            iIntValue = 10;
        } else {
            if (reportIntervalSeconds.intValue() <= 0) {
                reportIntervalSeconds = null;
```
