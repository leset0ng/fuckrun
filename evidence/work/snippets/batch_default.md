**`com/example/xyp/network/campus/repository/CampusRunSessionRepositoryKt.java` 第 267–271 行**

maxBatchPoints 缺省 50

```java
        Integer maxBatchPoints = campusRunSessionDto.getMaxBatchPoints();
        if (maxBatchPoints == null) {
            iIntValue2 = 50;
        } else {
            if (maxBatchPoints.intValue() <= 0) {
```
