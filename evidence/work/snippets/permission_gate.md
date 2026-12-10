**`com/campus/run/MainActivityKt.java` 第 119060–119067 行**

定位 / 活动识别权限门槛

```java
        boolean z = Intrinsics.areEqual(grants.get("android.permission.ACCESS_FINE_LOCATION"), (Object) true) || ContextCompat.checkSelfPermission(context, "android.permission.ACCESS_FINE_LOCATION") == 0;
        boolean z2 = Build.VERSION.SDK_INT < 29 || Intrinsics.areEqual(grants.get("android.permission.ACTIVITY_RECOGNITION"), (Object) true) || ContextCompat.checkSelfPermission(context, "android.permission.ACTIVITY_RECOGNITION") == 0;
        final CampusRunPlan campusRunPlanDetailScreen$lambda$496 = DetailScreen$lambda$496(mutableState);
        final RunLaunchConfig runLaunchConfigDetailScreen$lambda$499 = DetailScreen$lambda$499(mutableState2);
        mutableState.setValue(null);
        mutableState2.setValue(null);
        if (z && z2 && campusRunPlanDetailScreen$lambda$496 != null && runLaunchConfigDetailScreen$lambda$499 != null) {
            DetailScreen$withOpenFence(coroutineScope, mutableState3, mutableState4, campusOfflineRuntime, function0, function1, mutableIntState, mutableState5, mutableState6, campusRunPlanDetailScreen$lambda$496.getPlanId(), runLaunchConfigDetailScreen$lambda$499.getFenceId(), new Function0() { // from class: com.campus.run.MainActivityKt$$ExternalSyntheticLambda102
```
