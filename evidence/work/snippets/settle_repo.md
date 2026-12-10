**`com/example/xyp/network/campus/repository/CampusRunSettlementRepository.java` 第 536–546 行**

调用 finish 接口

```java
                long recordId = campusRunSettlementCommand.getRecordId();
                c08141.L$0 = this;
                c08141.L$1 = campusRunSettlementCommand;
                c08141.label = 1;
                objFinishRecord = campusRunRecordService.finishRecord(recordId, request, c08141);
                if (objFinishRecord == coroutine_suspended) {
                    return coroutine_suspended;
                }
                campusRunSettlementRepository = this;
                campusApiResponse = (CampusApiResponse) objFinishRecord;
                if (!campusApiResponse.isSuccess()) {
```
