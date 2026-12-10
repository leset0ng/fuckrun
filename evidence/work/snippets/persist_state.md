**`com/example/xyp/network/campus/run/SharedPreferencesCampusRunStateStore.java` 第 30–40 行**

跑步状态本地持久化（SharedPreferences + Gson）

```java

    @Deprecated
    public static final String PREFS_NAME = "campus_run_core_state_v1";
    private final Gson gson;
    private final SharedPreferences preferences;
    private final Function0<Long> studentIdProvider;
    private static final Companion Companion = new Companion(null);
    public static final int $stable = 8;

    public SharedPreferencesCampusRunStateStore(Context context, Function0<Long> studentIdProvider) {
        Intrinsics.checkNotNullParameter(context, "context");
```
