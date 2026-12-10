**`com/example/xyp/network/campus/service/CampusOfflineConfigService.java` 第 22–38 行**

离线配置包 5 个接口

```java
public interface CampusOfflineConfigService {
    @GET("app/runCheatConfig/all")
    Object antiCheat(@Tag CampusBoundAuth campusBoundAuth, Continuation<? super CampusApiResponse<CampusCheatBundleDto>> continuation);

    @GET("app/run/geofence/activeAreasList")
    Object fences(@Tag CampusBoundAuth campusBoundAuth, Continuation<? super CampusApiResponse<List<CampusGeofenceAreaDto>>> continuation);

    @GET("app/run/plans/availableList")
    Object plans(@Tag CampusBoundAuth campusBoundAuth, @Query("runType") String str, Continuation<? super CampusApiResponse<List<CampusRunPlanDto>>> continuation);

    @GET("app/run/record/list")
    Object records(@Tag CampusBoundAuth campusBoundAuth, @Query("pageQuery") String str, Continuation<? super CampusRunRecordPageResponse> continuation);

    @GET("app/run/settleConfig/current")
    Object settlement(@Tag CampusBoundAuth campusBoundAuth, Continuation<? super CampusApiResponse<CampusSettleConfigDto>> continuation);
}

```
