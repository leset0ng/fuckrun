**`com/example/xyp/network/campus/model/CampusTrackBatchRequest.java` 第 13–27 行**

POST app/run/record/realtime/batch 请求体

```java
    public static final int $stable = 8;

    @SerializedName("batchId")
    private final String batchId;

    @SerializedName("deviceId")
    private final String deviceId;

    @SerializedName("points")
    private final List<CampusTrackPointDto> points;

    @SerializedName("recordId")
    private final long recordId;

    @SerializedName("sequenceStart")
```
