**`com/example/xyp/network/campus/service/CampusRunRecordService.java` 第 29–31 行**

恢复/进入跑步页查询当前场次

```java
    @GET("app/run/record/current")
    Object currentRecord(Continuation<? super CampusApiResponse<CampusRunSessionDto>> continuation);

```
