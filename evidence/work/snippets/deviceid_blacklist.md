**`com/example/xyp/network/campus/CampusLoginDeviceInfoKt.java` 第 19–31 行**

android_id 黑名单（模拟器/异常值）过滤

```java
        String string;
        Intrinsics.checkNotNullParameter(fallback, "fallback");
        if (str != null && (string = StringsKt.trim((CharSequence) str).toString()) != null) {
            if (string.length() > 0) {
                Set of = SetsKt.setOf((Object[]) new String[]{EnvironmentCompat.MEDIA_UNKNOWN, "android-unknown", "9774d56d682e549c"});
                String lowerCase = string.toLowerCase(Locale.ROOT);
                Intrinsics.checkNotNullExpressionValue(lowerCase, "toLowerCase(...)");
                if (of.contains(lowerCase)) {
                    string = null;
                }
            } else {
                string = null;
            }
```
