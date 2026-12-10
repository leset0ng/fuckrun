**`com/example/xyp/location/LocationManager.java` 第 225–239 行**

GPS 请求参数：1 秒 / 0 米最小距离

```java
        try {
            try {
                this.aMapRef = aMap;
                this.isFirstLocation = true;
                this.satellitesUsedInFix = null;
                this.running = true;
                locationManager.requestLocationUpdates("gps", 1000L, 0.0f, this.locationListener, Looper.getMainLooper());
                if (includeNetworkProvider && locationManager.isProviderEnabled("network")) {
                    locationManager.requestLocationUpdates("network", 1000L, 0.0f, this.locationListener, Looper.getMainLooper());
                }
                locationManager.registerGnssStatusCallback(this.gnssStatusCallback, new Handler(Looper.getMainLooper()));
                Log.i(TAG, "Android 系统定位已启动");
                z = true;
            } catch (Exception e) {
                Log.e(TAG, "启动系统定位失败", e);
```
