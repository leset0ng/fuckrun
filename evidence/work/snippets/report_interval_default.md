**`com/example/xyp/network/campus/repository/CampusRunSessionRepositoryKt.java` 第 251–258 行**

reportIntervalSeconds 缺省 10 秒

```java
        }
        String string6 = StringsKt.trim((CharSequence) serverTime).toString();
        Integer reportIntervalSeconds = campusRunSessionDto.getReportIntervalSeconds();
        if (reportIntervalSeconds == null) {
            iIntValue = 10;
        } else {
            if (reportIntervalSeconds.intValue() <= 0) {
                reportIntervalSeconds = null;
```
