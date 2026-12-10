**`com/example/xyp/location/LocationManager.java` 第 277–287 行**

WGS84→GCJ02 坐标转换（高德 CoordinateConverter）

```java
        GpsStatus value;
        if (this.running && isValidPlatformLocation(location)) {
            RunLocationClockSnapshot runLocationClockSnapshotCapture = RunLocationClockSnapshot.INSTANCE.capture();
            if (this.recordEveryFix || location.getTime() + 1000 >= this.lastEmittedLocationTime) {
                try {
                    synchronized (this.coordinateConverter) {
                        latLngConvert = this.coordinateConverter.from(CoordinateConverter.CoordType.GPS).coord(new LatLng(location.getLatitude(), location.getLongitude())).convert();
                    }
                    if (latLngConvert == null || !isValidCoordinate(latLngConvert.latitude, latLngConvert.longitude)) {
                        setError(COORDINATE_CONVERSION_FAILED, "定位坐标转换失败");
                        return;
```
