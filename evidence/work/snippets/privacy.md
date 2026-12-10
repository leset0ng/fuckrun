**`com/example/xyp/XypApplication.java` 第 38–48 行**

隐私同意后才初始化

```java
    public void onCreate() {
        super.onCreate();
        if (new PrivacyConsentManager(this).hasAcceptedCurrentVersion()) {
            initializeAfterPrivacyConsent();
        }
    }

    public final synchronized void initializeAfterPrivacyConsent() {
        Object objM8103constructorimpl;
        new PrivacyConsentManager(this).requireAcceptedCurrentVersion();
        RunDiagnostics.INSTANCE.initialize(this);
```
