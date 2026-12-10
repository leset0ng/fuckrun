**`com/example/xyp/util/GyroscopeManager.java` 第 54–58 行**

陀螺仪 Sensor.TYPE_GYROSCOPE

```java
        SensorManager sensorManager = systemService instanceof SensorManager ? (SensorManager) systemService : null;
        this.sensorManager = sensorManager;
        this.gyroscopeSensor = sensorManager != null ? sensorManager.getDefaultSensor(4) : null;
        MutableStateFlow<GyroData> MutableStateFlow = StateFlowKt.MutableStateFlow(new GyroData(0.0f, 0.0f, 0.0f, 0.0f, false, 0L, 63, null));
        this._gyroDataFlow = MutableStateFlow;
```
