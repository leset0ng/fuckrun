**`com/example/xyp/network/campus/service/CampusRunUploadService.java` 第 16–23 行**

实时上报两个接口

```java
@Metadata(d1 = {"\u0000(\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0018\u0002\n\u0002\u0018\u0002\n\u0002\b\u0002\bf\u0018\u00002\u00020\u0001J\u001e\u0010\u0002\u001a\b\u0012\u0004\u0012\u00020\u00040\u00032\b\b\u0001\u0010\u0005\u001a\u00020\u0006H§@¢\u0006\u0002\u0010\u0007J\u001e\u0010\b\u001a\b\u0012\u0004\u0012\u00020\t0\u00032\b\b\u0001\u0010\u0005\u001a\u00020\nH§@¢\u0006\u0002\u0010\u000b¨\u0006\f"}, d2 = {"Lcom/example/xyp/network/campus/service/CampusRunUploadService;", "", "reportEvent", "Lcom/example/xyp/network/campus/model/CampusApiResponse;", "Lcom/google/gson/JsonElement;", "request", "Lcom/example/xyp/network/campus/model/CampusRunEventRequest;", "(Lcom/example/xyp/network/campus/model/CampusRunEventRequest;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "reportBatch", "Lcom/example/xyp/network/campus/model/CampusTrackBatchAckDto;", "Lcom/example/xyp/network/campus/model/CampusTrackBatchRequest;", "(Lcom/example/xyp/network/campus/model/CampusTrackBatchRequest;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "app_release"}, k = 1, mv = {2, 0, 0}, xi = ConstraintLayout.LayoutParams.Table.LAYOUT_CONSTRAINT_VERTICAL_CHAINSTYLE)
public interface CampusRunUploadService {
    @POST("app/run/record/realtime/batch")
    Object reportBatch(@Body CampusTrackBatchRequest campusTrackBatchRequest, Continuation<? super CampusApiResponse<CampusTrackBatchAckDto>> continuation);

    @POST("app/run/record/realtime/event")
    Object reportEvent(@Body CampusRunEventRequest campusRunEventRequest, Continuation<? super CampusApiResponse<JsonElement>> continuation);
}
```
