**`com/example/xyp/util/AntiCheatManager.java` 第 53–57 行**

模拟器特征串与多开路径特征

```java
    private static final List<String> EMULATOR_INDICATORS_HARD = CollectionsKt.listOf((Object[]) new String[]{"ranchu", "vbox86p", "goldfish", "emulator", "simulator"});
    private static final List<String> EMULATOR_INDICATORS_SOFT = CollectionsKt.listOf((Object[]) new String[]{"generic", EnvironmentCompat.MEDIA_UNKNOWN, "google_sdk", "sdk", "sdk_x86"});
    private static final List<String> XPOSED_INDICATORS = CollectionsKt.listOf((Object[]) new String[]{"de.robv.android.xposed.installer", "com.saurik.substrate", "de.robv.android.xposed"});
    private static final List<String> FRIDA_INDICATORS = CollectionsKt.listOf((Object[]) new String[]{"frida-server", "frida-gadget", "frida-agent"});
    private static final List<String> DUAL_APP_PATHS = CollectionsKt.listOf((Object[]) new String[]{"/dualapp/", "/parallel/", "/pp/", "/apace/", "/parallelapp/", "/multi/", "/clone/", "/user/999/", "/user/10/", "/user/11/"});
```
