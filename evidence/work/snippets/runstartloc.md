**`com/example/xyp/location/RunStartLocationKt$awaitRunStartLocation$fix$1.java` 第 78–90 行**

起点定位精度门槛 50m

```java
            ResultKt.throwOnFailure(obj);
            AppLocation appLocation = (AppLocation) this.L$0;
            float accuracy = appLocation.getAccuracy();
            if (!appLocation.isSatelliteFix() || appLocation.isMock() || Float.isInfinite(accuracy) || Float.isNaN(accuracy) || accuracy <= 0.0f) {
                return Boxing.boxBoolean(false);
            }
            Ref.ObjectRef<Float> objectRef = this.$bestAccuracy;
            Float f = objectRef.element;
            objectRef.element = Boxing.boxFloat(Math.min(f != null ? f.floatValue() : accuracy, accuracy));
            return Boxing.boxBoolean(accuracy <= 50.0f);
        }
    }

```
