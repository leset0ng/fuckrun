**`com/example/xyp/util/FaceCheckManager.java` 第 44–54 行**

跑中人脸抽检：每秒读一次里程

```java
    private static final long DISTANCE_TICK_MS = 1000;
    private static final String TAG = "FaceCheckManager";
    private final MutableStateFlow<FaceCheckEvent> _event;
    private final Function0<Double> distanceMeters;
    private final StateFlow<FaceCheckEvent> event;
    private final Function1<String, Unit> log;
    private final Policy policy;
    private final int restoredWindowIndex;
    private int retryCount;
    private Job scheduledJob;
    private final CoroutineScope scope;
```
