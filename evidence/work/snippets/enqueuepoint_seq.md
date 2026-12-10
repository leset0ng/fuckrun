**`com/example/xyp/network/campus/run/CampusRunCoreManager.java` 第 7845–7857 行**

轨迹点序号自增与入队

```java
            return state;
        }
        long nextSequence = state.getNextSequence();
        CampusPersistedTrackPoint campusPersistedTrackPoint = new CampusPersistedTrackPoint(nextSequence, d, d2, d3, d4, i, j, str2, Boolean.valueOf(z));
        if (d5 != null) {
            localDistanceMeters = Math.max(d5.doubleValue(), state.getLocalDistanceMeters());
        } else {
            localDistanceMeters = state.getLocalDistanceMeters();
        }
        double d7 = localDistanceMeters;
        if (d6 != null) {
            double dDoubleValue = d6.doubleValue();
            Double localRecordedDistanceMeters2 = state.getLocalRecordedDistanceMeters();
```
