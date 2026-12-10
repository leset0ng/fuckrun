**`com/example/xyp/network/campus/model/CampusRunEventRequest.java` 第 15–33 行**

POST app/run/record/realtime/event 请求体

```java
    public static final int $stable = 8;

    @SerializedName("eventId")
    private final String eventId;

    @SerializedName("eventType")
    private final String eventType;

    @SerializedName("extra")
    private final Map<String, JsonElement> extra;

    @SerializedName("latitude")
    private final String latitude;

    @SerializedName("longitude")
    private final String longitude;

    @SerializedName("recordId")
    private final long recordId;
```
