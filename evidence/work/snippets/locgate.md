**`com/example/xyp/location/RunLocationGate.java` 第 16–26 行**

定位质量阈值常量

```java
    public static final float MAX_ACCURACY_METERS = 30.0f;
    private static final double MAX_MIN_DISPLACEMENT_METERS = 8.0d;
    private static final long MAX_RECOVERABLE_GAP_MILLIS = 30000;
    private static final double MAX_RECOVERY_SPEED_METERS_PER_SECOND = 5.0d;
    private static final double MAX_RUNNING_SPEED_METERS_PER_SECOND = 8.0d;
    private static final long MAX_SEGMENT_GAP_MILLIS = 12000;
    private static final float RECOVERY_ACCURACY_METERS = 12.0f;

    public final boolean isLongGap(long elapsedMillis) {
        return elapsedMillis > 12000;
    }
```
