**`com/example/xyp/util/FiftyMeterAntiCheatGuard.java` 第 22–31 行**

200 米分段规则集版本

```java
    public static final String ENFORCEMENT_POLICY = "strict-recorded-steps-v1";
    public static final FiftyMeterAntiCheatGuard INSTANCE = new FiftyMeterAntiCheatGuard();
    public static final String PREVIOUS_RULE_SET = "two-hundred-meter-weight-10-v3";
    public static final String RULE_SET = "two-hundred-meter-two-consecutive-v4";
    public static final double SEGMENT_METERS = 200.0d;
    private static final int WINDOW = 2;

    private FiftyMeterAntiCheatGuard() {
    }

```
