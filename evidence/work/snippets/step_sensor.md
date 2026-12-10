**`com/example/xyp/util/StepSensorManager.java` 第 117–125 行**

计步传感器（TYPE_STEP_COUNTER=19 / DETECTOR=18）注册

```java
        if (this.isListening) {
            return;
        }
        this.registeredTypes.clear();
        register(this.stepCounterSensor);
        register(this.stepDetectorSensor);
        this.sensorRegistered = !this.registeredTypes.isEmpty();
        this.isListening = this.sensorRegistered;
        reset();
```
