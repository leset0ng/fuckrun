**`com/example/xyp/network/campus/run/CampusRunCoreManager.java` 第 7041–7056 行**

连续失败 10 次 → 代跑标记 PROXY_RUNNING

```java
        }
        boolean z3 = z && !z2 && i >= 10;
        String proxyRunningReason = state.getProxyRunningReason();
        if (proxyRunningReason != null) {
            str2 = proxyRunningReason;
        } else if (z3) {
            proxyRunningReason = "代跑：跑中连续人脸识别失败 10 次";
            str2 = proxyRunningReason;
        } else {
            str2 = null;
        }
        String string = UUID.randomUUID().toString();
        Intrinsics.checkNotNullExpressionValue(string, "toString(...)");
        CampusPersistedTrackPoint lastTrackPoint = state.getLastTrackPoint();
        Double dValueOf = lastTrackPoint != null ? Double.valueOf(lastTrackPoint.getLatitude()) : null;
        CampusPersistedTrackPoint lastTrackPoint2 = state.getLastTrackPoint();
```
