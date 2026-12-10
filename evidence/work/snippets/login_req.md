**`com/example/xyp/network/campus/model/CampusPasswordLoginRequest.java` 第 15–37 行**

登录请求字段

```java
    public static final int $stable = 0;

    @SerializedName("appVersion")
    private final String appVersion;

    @SerializedName(CampusAuthInterceptor.HEADER_CLIENT_ID)
    private final String clientId;

    @SerializedName("deviceId")
    private final String deviceId;

    @SerializedName("deviceModel")
    private final String deviceModel;

    @SerializedName("grantType")
    private final String grantType;

    @SerializedName(HintConstants.AUTOFILL_HINT_PASSWORD)
    private final String password;

    @SerializedName("phonenumber")
    private final String phoneNumber;

```
