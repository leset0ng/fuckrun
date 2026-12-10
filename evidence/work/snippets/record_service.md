**`com/example/xyp/network/campus/service/CampusRunRecordService.java` 第 26–43 行**

跑步记录接口（current/finish/pause/resume/list）

```java
    @POST("app/run/record")
    Object createRecord(@Body CampusCreateSessionRequest campusCreateSessionRequest, Continuation<? super CampusApiResponse<CampusRunSessionDto>> continuation);

    @GET("app/run/record/current")
    Object currentRecord(Continuation<? super CampusApiResponse<CampusRunSessionDto>> continuation);

    @GET("app/run/record/{recordId}")
    Object detail(@Path("recordId") long j, Continuation<? super CampusApiResponse<CampusRunRecordDto>> continuation);

    @POST("app/run/record/finish/{recordId}")
    Object finishRecord(@Path("recordId") long j, @Body CampusRunSettlementRequest campusRunSettlementRequest, Continuation<? super CampusApiResponse<CampusRunRecordDto>> continuation);

    @GET("app/run/record/list")
    Object list(@Query("pageQuery") String str, Continuation<? super CampusRunRecordPageResponse> continuation);

    @POST("app/run/record/pause/{recordId}")
    Object pauseRecord(@Path("recordId") long j, Continuation<? super CampusApiResponse<CampusRunSessionDto>> continuation);

```
