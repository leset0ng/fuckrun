**`com/example/xyp/util/GyroscopeManager.java` 第 33–37 行**

陀螺仪 15 秒滑动窗口

```java
    private static final long WINDOW_MS = 15000;
    private final MutableStateFlow<GyroData> _gyroDataFlow;
    private final Context appContext;
    private final List<GyroSample> dataWindow;
    private final StateFlow<GyroData> gyroDataFlow;
```
