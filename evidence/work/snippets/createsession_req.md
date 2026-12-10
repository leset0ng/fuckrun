**`com/example/xyp/network/campus/model/CampusCreateSessionRequest.java` 第 17–55 行**

POST app/run/record 请求体字段

```java

    @SerializedName("appVersion")
    private final String appVersion;

    @SerializedName("clientSessionId")
    private final String clientSessionId;

    @SerializedName("deviceId")
    private final String deviceId;

    @SerializedName("deviceModel")
    private final String deviceModel;

    @SerializedName("fenceId")
    private final Long fenceId;

    @SerializedName("initialAccuracyMeters")
    private final String initialAccuracyMeters;

    @SerializedName("initialLatitude")
    private final String initialLatitude;

    @SerializedName("initialLocation")
    private final CampusInitialLocationDto initialLocation;

    @SerializedName("initialLongitude")
    private final String initialLongitude;

    @SerializedName("planId")
    private final Long planId;

    @SerializedName("runType")
    private final String runType;

    @SerializedName("startedAt")
    private final String startedAt;

    /* JADX INFO: renamed from: component1, reason: from getter */
    public final String getClientSessionId() {
```
