**`com/example/xyp/ui/screen/RunScreenKt.java` 第 1525–1555 行**

点击开始跑步→启动前台定位服务，携带全部参数

```java
        RunScreen$lambda$137(mutableState, false);
        try {
            AppLocationWarmup.INSTANCE.stop();
            Intent intent = new Intent(context, (Class<?>) LocationForegroundService.class);
            intent.setAction(LocationForegroundService.ACTION_START);
            intent.putExtra(LocationForegroundService.EXTRA_FACE_VERIFICATION, runMode.getRequiresFaceVerification());
            intent.putExtra(LocationForegroundService.EXTRA_DEFER_UNTIL_FACE, shouldDeferRunUntilFace(runMode, z, z2));
            intent.putExtra(LocationForegroundService.EXTRA_RUN_LABEL, str == null ? runMode.getDisplayName() : str);
            intent.putExtra(LocationForegroundService.EXTRA_RUN_TYPE, runMode.getRunType().toString());
            intent.putExtra(LocationForegroundService.EXTRA_BACKEND_SESSION_ENABLED, runMode.getRequiresBackendSession());
            if (l != null) {
                intent.putExtra(LocationForegroundService.EXTRA_ACTIVITY_ID, l.longValue());
            }
            if (l2 != null) {
                intent.putExtra(LocationForegroundService.EXTRA_PLAN_ID, l2.longValue());
            }
            if (d != null) {
                intent.putExtra(LocationForegroundService.EXTRA_TARGET_DISTANCE_METERS, d.doubleValue());
            }
            if (!list.isEmpty()) {
                intent.putExtra(LocationForegroundService.EXTRA_FACE_CHECK_DISTANCE_WINDOWS_METERS, CollectionsKt.toDoubleArray(list));
            }
            Long lResolveRunFenceId = RunFenceSelectionKt.resolveRunFenceId((campusFenceBundle == null || (area = campusFenceBundle.getArea()) == null) ? null : area.getFenceId(), l3);
            if (lResolveRunFenceId != null) {
                intent.putExtra(LocationForegroundService.EXTRA_FENCE_ID, lResolveRunFenceId.longValue());
            }
            intent.putExtra(LocationForegroundService.EXTRA_DISTANCE_COUNTING_ENABLED, !runMode.getUsesFence() || z3);
            ContextCompat.startForegroundService(context, intent);
            existingRunServiceBinding.connectIfRunning();
            RunScreen$lambda$140(mutableState2, runMode == RunMode.SUNSHINE);
        } catch (Exception e) {
```
