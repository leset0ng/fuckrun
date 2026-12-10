**`com/example/xyp/location/LocationForegroundService$startRuntimeCollectors$6$1$1$2.java` 第 39–49 行**

每个定位点处理后触发一次自动上传（非定时心跳）

```java
    public final Object invokeSuspend(Object obj) {
        Object coroutine_suspended = IntrinsicsKt.getCOROUTINE_SUSPENDED();
        int i = this.label;
        if (i == 0) {
            ResultKt.throwOnFailure(obj);
            this.label = 1;
            if (this.this$0.flushRunAutomatically(this) == coroutine_suspended) {
                return coroutine_suspended;
            }
        } else {
            if (i != 1) {
```
