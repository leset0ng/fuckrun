**`com/example/xyp/network/campus/offline/CampusOfflineSubmitUploader.java` 第 142–160 行**

离线补传调用 app/run/record/submit

```java
                        CampusRunConfigScope scope = OfflineRunLifecycleKt.offlineConfiguration(offlineRunHistoryItemInvoke.getState()).getScope();
                        JsonObject jsonObjectSubmitPayload = OfflineSubmitPayloadKt.submitPayload(offlineRunHistoryItemInvoke);
                        String strInvoke = this.readToken.invoke(scope);
                        if (strInvoke == null) {
                            return new OfflineUploadReply.Failed("请登录本场记录所属账号后继续上传", Boxing.boxInt(TypedValues.CycleType.TYPE_CURVE_FIT), false, 0L, "login_required", 12, null);
                        }
                        CampusRunSubmitService campusRunSubmitServiceInvoke = this.service.invoke();
                        CampusBoundAuth campusBoundAuth = new CampusBoundAuth(strInvoke);
                        DiagnosticRunReference diagnosticRunReferenceFromLocalId = DiagnosticRunReference.INSTANCE.fromLocalId(clientRunId);
                        c07651.L$0 = clientRunId;
                        c07651.label = 1;
                        Object objSubmit = campusRunSubmitServiceInvoke.submit(campusBoundAuth, jsonObjectSubmitPayload, diagnosticRunReferenceFromLocalId, c07651);
                        if (objSubmit == coroutine_suspended) {
                            return coroutine_suspended;
                        }
                        str2 = clientRunId;
                        obj = objSubmit;
                    }
                }
```
