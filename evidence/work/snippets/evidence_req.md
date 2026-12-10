**`com/example/xyp/network/campus/model/CampusRunEvidenceRequest.java` 第 53–77 行**

POST app/run/record/evidence 请求体

```java
    private final BigDecimal similarity;

    @SerializedName("violationType")
    private final String violationType;

    /* JADX INFO: renamed from: component1, reason: from getter */
    public final long getRecordId() {
        return this.recordId;
    }

    /* JADX INFO: renamed from: component10, reason: from getter */
    public final Long getOssId() {
        return this.ossId;
    }

    /* JADX INFO: renamed from: component11, reason: from getter */
    public final String getFileId() {
        return this.fileId;
    }

    /* JADX INFO: renamed from: component12, reason: from getter */
    public final String getCaptureUrl() {
        return this.captureUrl;
    }

```
