**`com/example/xyp/network/campus/offline/CampusOfflineConfigDownloader.java` 第 335–340 行**

配置同步：4 个接口并发（围栏/计划/作弊/结算）

```java
                CoroutineScope coroutineScope = (CoroutineScope) this.L$0;
                Deferred deferredAsync$default3 = BuildersKt__Builders_commonKt.async$default(coroutineScope, null, null, new CampusOfflineConfigDownloader$download$2$1$fences$1(this.$api, this.$auth, null), 3, null);
                deferredAsync$default = BuildersKt__Builders_commonKt.async$default(coroutineScope, null, null, new CampusOfflineConfigDownloader$download$2$1$plans$1(this.$api, this.$auth, null), 3, null);
                Deferred deferredAsync$default4 = BuildersKt__Builders_commonKt.async$default(coroutineScope, null, null, new CampusOfflineConfigDownloader$download$2$1$cheat$1(this.$api, this.$auth, null), 3, null);
                deferredAsync$default2 = BuildersKt__Builders_commonKt.async$default(coroutineScope, null, null, new CampusOfflineConfigDownloader$download$2$1$settle$1(this.$api, this.$auth, null), 3, null);
                campusRunConfigScope = this.$scope;
```
