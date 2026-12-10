**`com/example/xyp/location/GpsQualityChecker.java` 第 22–25 行**

GPS 瞬移判定阈值 30 m/s

```java
    private static final double TELEPORT_SPEED_MS = 30.0d;
    private final List<GpsSnapshot> locationHistory = new ArrayList();
    public static final int $stable = 8;

```
