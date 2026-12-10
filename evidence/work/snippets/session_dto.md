**`com/example/xyp/network/campus/model/CampusRunSessionDto.java` 第 129–144 行**

服务端下发上报节奏与批次上限

```java
    @SerializedName("recordId")
    private final Long recordId;

    @SerializedName("reportIntervalSeconds")
    private final Integer reportIntervalSeconds;

    @SerializedName("ruleSnapshotVersion")
    private final String ruleSnapshotVersion;

    @SerializedName("runDate")
    private final String runDate;

    @SerializedName("runStatus")
    private final String runStatus;

    @SerializedName("runType")
```
