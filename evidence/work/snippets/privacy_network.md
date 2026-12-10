**`com/example/xyp/XypApplication.java` 第 73–87 行**

网络层初始化与 deviceInfo 注入

```java
    private final void initNetworkLayer() {
        final CampusSessionStore campusSessionStore = new CampusSessionStore(this);
        CampusApiClient.INSTANCE.configureDeviceInfo(new Function0() { // from class: com.example.xyp.XypApplication$$ExternalSyntheticLambda0
            @Override // kotlin.jvm.functions.Function0
            public final Object invoke() {
                return XypApplication.initNetworkLayer$lambda$2(this.f$0);
            }
        });
        CampusApiClient.INSTANCE.initialize(new Function0() { // from class: com.example.xyp.XypApplication$$ExternalSyntheticLambda1
            @Override // kotlin.jvm.functions.Function0
            public final Object invoke() {
                return campusSessionStore.getAccessToken();
            }
        });
    }
```
