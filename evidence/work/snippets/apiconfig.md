**`com/example/xyp/network/campus/CampusApiConfig.java` 第 1–26 行**

Retrofit baseUrl / clientId / 超时配置

```java
package com.example.xyp.network.campus;

import androidx.constraintlayout.widget.ConstraintLayout;
import com.campus.run.BuildConfig;
import kotlin.Metadata;

/* JADX INFO: compiled from: CampusApiConfig.kt */
/* JADX INFO: loaded from: classes3.dex */
@Metadata(d1 = {"\u0000\u001c\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0002\b\u0003\n\u0002\u0010\u000e\n\u0002\b\u0004\n\u0002\u0010\t\n\u0002\b\u0004\bÇ\u0002\u0018\u00002\u00020\u0001B\t\b\u0002¢\u0006\u0004\b\u0002\u0010\u0003R\u0014\u0010\u0004\u001a\u00020\u0005X\u0086D¢\u0006\b\n\u0000\u001a\u0004\b\u0006\u0010\u0007R\u000e\u0010\b\u001a\u00020\u0005X\u0086T¢\u0006\u0002\n\u0000R\u000e\u0010\t\u001a\u00020\nX\u0086T¢\u0006\u0002\n\u0000R\u000e\u0010\u000b\u001a\u00020\nX\u0086T¢\u0006\u0002\n\u0000R\u000e\u0010\f\u001a\u00020\nX\u0086T¢\u0006\u0002\n\u0000R\u000e\u0010\r\u001a\u00020\nX\u0086T¢\u0006\u0002\n\u0000¨\u0006\u000e"}, d2 = {"Lcom/example/xyp/network/campus/CampusApiConfig;", "", "<init>", "()V", "BASE_URL", "", "getBASE_URL", "()Ljava/lang/String;", "CLIENT_ID", "CALL_TIMEOUT_SECONDS", "", "CONNECT_TIMEOUT_SECONDS", "READ_TIMEOUT_SECONDS", "WRITE_TIMEOUT_SECONDS", "app_release"}, k = 1, mv = {2, 0, 0}, xi = ConstraintLayout.LayoutParams.Table.LAYOUT_CONSTRAINT_VERTICAL_CHAINSTYLE)
public final class CampusApiConfig {
    public static final int $stable = 0;
    public static final long CALL_TIMEOUT_SECONDS = 45;
    public static final String CLIENT_ID = "428a8310cd442757ae699df5d894f051";
    public static final long CONNECT_TIMEOUT_SECONDS = 15;
    public static final long READ_TIMEOUT_SECONDS = 30;
    public static final long WRITE_TIMEOUT_SECONDS = 30;
    public static final CampusApiConfig INSTANCE = new CampusApiConfig();
    private static final String BASE_URL = BuildConfig.CAMPUS_API_BASE_URL;

    private CampusApiConfig() {
    }

    public final String getBASE_URL() {
        return BASE_URL;
    }
}
```
