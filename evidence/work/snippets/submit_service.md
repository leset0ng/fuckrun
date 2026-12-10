**`com/example/xyp/network/campus/service/CampusRunSubmitService.java` 第 17–22 行**

离线结算提交接口

```java
@Metadata(d1 = {"\u0000(\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0002\b\u0002\b`\u0018\u00002\u00020\u0001J4\u0010\u0002\u001a\b\u0012\u0004\u0012\u00020\u00040\u00032\b\b\u0001\u0010\u0005\u001a\u00020\u00062\b\b\u0001\u0010\u0007\u001a\u00020\b2\n\b\u0003\u0010\t\u001a\u0004\u0018\u00010\nH§@¢\u0006\u0002\u0010\u000b¨\u0006\f"}, d2 = {"Lcom/example/xyp/network/campus/service/CampusRunSubmitService;", "", "submit", "Lcom/example/xyp/network/campus/model/CampusApiResponse;", "Lcom/example/xyp/network/campus/model/CampusRunSubmitReceipt;", "auth", "Lcom/example/xyp/network/campus/CampusBoundAuth;", "result", "Lcom/google/gson/JsonObject;", "diagnosticRun", "Lcom/example/xyp/diagnostics/DiagnosticRunReference;", "(Lcom/example/xyp/network/campus/CampusBoundAuth;Lcom/google/gson/JsonObject;Lcom/example/xyp/diagnostics/DiagnosticRunReference;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "app_release"}, k = 1, mv = {2, 0, 0}, xi = ConstraintLayout.LayoutParams.Table.LAYOUT_CONSTRAINT_VERTICAL_CHAINSTYLE)
public interface CampusRunSubmitService {
    @POST("app/run/record/submit")
    Object submit(@Tag CampusBoundAuth campusBoundAuth, @Body JsonObject jsonObject, @Tag DiagnosticRunReference diagnosticRunReference, Continuation<? super CampusApiResponse<CampusRunSubmitReceipt>> continuation);

    /* JADX INFO: compiled from: CampusRunSubmitService.kt */
```
