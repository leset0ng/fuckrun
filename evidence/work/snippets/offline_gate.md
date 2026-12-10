**`com/example/xyp/network/campus/offline/CampusRunNetworkGateInterceptor.java` 第 15–22 行**

跑步期间拦截其它业务请求

```java
    @Override // okhttp3.Interceptor
    public Response intercept(Interceptor.Chain chain) throws CampusRunRequestDeferred {
        Intrinsics.checkNotNullParameter(chain, "chain");
        if (CampusRunNetworkGate.INSTANCE.getRunning().getValue().booleanValue()) {
            throw new CampusRunRequestDeferred();
        }
        return chain.proceed(chain.request());
    }
```
