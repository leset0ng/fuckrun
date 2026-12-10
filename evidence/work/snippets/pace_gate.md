**`com/example/xyp/location/PaceAnomalyReportGate.java` 第 30–38 行**

配速异常上报门槛（速度/精度/冷却）

```java
    public static final double MIN_SPEED = 8.0d;

    @Deprecated
    public static final long REPORT_COOLDOWN_MS = 180000;
    private TrackRecorder.SpeedAnomalyEvent candidateEvent;
    private double candidateSpeed;
    private long candidateStartedAt;
    private long lastReportAt;
    private TrackRecorder.SpeedAnomalyEvent lastStartedEvent;
```
