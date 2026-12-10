**`com/example/xyp/network/campus/model/CampusRunSettlementRequest.java` 第 34–56 行**

POST app/run/record/finish 请求体

```java
    private final int checkpointPassCount;

    @SerializedName("clientSubmissionId")
    private final String clientSubmissionId;

    @SerializedName("distance")
    private final String distance;

    @SerializedName(TypedValues.TransitionType.S_DURATION)
    private final long duration;

    @SerializedName("lastSequence")
    private final long lastSequence;

    @SerializedName("maxSpeed")
    private final String maxSpeed;

    @SerializedName("recordId")
    private final long recordId;

    @SerializedName("riskScore")
    private final String riskScore;

```
