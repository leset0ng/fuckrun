**`com/example/xyp/util/GyroscopeManager.java` 第 343–347 行**

陀螺仪采样率

```java
            SensorManager sensorManager = this.sensorManager;
            if (sensorManager != null) {
                sensorManager.registerListener(this, sensor, 3);
            }
            Log.i(TAG, "陀螺仪已启动");
```
