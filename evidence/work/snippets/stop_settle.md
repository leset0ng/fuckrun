**`com/example/xyp/location/LocationForegroundService.java` 第 6532–6544 行**

结束跑步入口（带互斥锁）

```java
    public final Object stopRunAndSettle(int i, boolean z, int i2, Continuation<? super CampusRunStopResult> continuation) throws Throwable {
        C07491 c07491;
        Mutex mutex;
        LocationForegroundService locationForegroundService;
        Mutex mutex2;
        if (continuation instanceof C07491) {
            c07491 = (C07491) continuation;
            if ((c07491.label & Integer.MIN_VALUE) != 0) {
                c07491.label -= Integer.MIN_VALUE;
            } else {
                c07491 = new C07491(continuation);
            }
        } else {
```
