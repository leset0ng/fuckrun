**`com/example/xyp/util/StepSensorManager.java` 第 133–138 行**

采样率 SENSOR_DELAY_UI(3)

```java
        try {
            SensorManager sensorManager = this.sensorManager;
            if (sensorManager == null || !sensorManager.registerListener(this, sensor, 3, 0, this.mainHandler)) {
                Log.w(TAG, "计步传感器注册失败: type=" + sensor.getType() + ", name=" + sensor.getName());
            } else {
                this.registeredTypes.add(Integer.valueOf(sensor.getType()));
```
