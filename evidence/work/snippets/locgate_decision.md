**`com/example/xyp/location/RunLocationGate.java` 第 31–43 行**

精度 >30m 或不可信来源直接丢弃

```java
    public final RunLocationDecision.Reject qualityDecision(float accuracyMeters, boolean sourceAccepted, boolean trusted, boolean weakGps) {
        if (Float.isInfinite(accuracyMeters) || Float.isNaN(accuracyMeters) || accuracyMeters <= 0.0f) {
            return new RunLocationDecision.Reject(RunLocationRejectReason.INVALID_ACCURACY);
        }
        if (accuracyMeters > 30.0f) {
            return new RunLocationDecision.Reject(RunLocationRejectReason.INACCURATE);
        }
        if (sourceAccepted && trusted) {
            return null;
        }
        return new RunLocationDecision.Reject(RunLocationRejectReason.UNTRUSTED_SOURCE);
    }

```
