**`com/example/xyp/network/campus/service/CampusRunEvidenceService.java` 第 26–35 行**

证据上报与照片上传接口

```java
    Object list(@Path("recordId") long j, Continuation<? super CampusApiResponse<List<CampusRunEvidenceDto>>> continuation);

    @POST("app/run/record/evidence")
    Object report(@Body CampusRunEvidenceRequest campusRunEvidenceRequest, Continuation<? super CampusApiResponse<CampusRunEvidenceReportDto>> continuation);

    @POST("app/files")
    @Multipart
    Object uploadPhoto(@Query("purpose") String str, @Query("businessId") String str2, @Part MultipartBody.Part part, Continuation<? super CampusApiResponse<CampusFileDto>> continuation);
}

```
