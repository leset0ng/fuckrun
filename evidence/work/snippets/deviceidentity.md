**`com/example/xyp/network/campus/CampusDeviceIdentity.java` 第 29–49 行**

deviceId 取 android_id，回退持久化 UUID

```java
        Object objM8103constructorimpl;
        Intrinsics.checkNotNullParameter(context, "context");
        new PrivacyConsentManager(context).requireAcceptedCurrentVersion();
        try {
            Result.Companion companion = Result.INSTANCE;
            CampusDeviceIdentity campusDeviceIdentity = this;
            objM8103constructorimpl = Result.m8103constructorimpl(Settings.Secure.getString(context.getContentResolver(), "android_id"));
        } catch (Throwable th) {
            Result.Companion companion2 = Result.INSTANCE;
            objM8103constructorimpl = Result.m8103constructorimpl(ResultKt.createFailure(th));
        }
        if (Result.m8109isFailureimpl(objM8103constructorimpl)) {
            objM8103constructorimpl = null;
        }
        return new CampusLoginDeviceInfo(CampusLoginDeviceInfoKt.resolveCampusDeviceId((String) objM8103constructorimpl, new Function0() { // from class: com.example.xyp.network.campus.CampusDeviceIdentity$$ExternalSyntheticLambda0
            @Override // kotlin.jvm.functions.Function0
            public final Object invoke() {
                return CampusDeviceIdentity.current$lambda$4(context);
            }
        }), StringsKt.trim((CharSequence) (Build.MANUFACTURER + " " + Build.MODEL)).toString(), BuildConfig.VERSION_NAME);
    }
```
