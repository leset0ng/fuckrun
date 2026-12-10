**`com/example/xyp/network/campus/service/CampusRunSessionService.java` 第 19–27 行**

创建/查询/取消会话接口

```java
    Object cancel(@Path("sessionId") String str, Continuation<? super CampusApiResponse<CampusRunSessionDto>> continuation);

    @POST("app/run/record")
    Object create(@Body CampusCreateSessionRequest campusCreateSessionRequest, Continuation<? super CampusApiResponse<CampusRunSessionDto>> continuation);

    @GET("app/run/record/{sessionId}")
    Object detail(@Path("sessionId") String str, Continuation<? super CampusApiResponse<CampusRunSessionDto>> continuation);
}

```
