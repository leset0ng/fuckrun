**`com/example/xyp/network/campus/service/CampusStudentFaceService.java` 第 19–24 行**

人脸底库上传接口

```java
    Object getCurrent(Continuation<? super CampusApiResponse<CampusStudentFaceDto>> continuation);

    @POST("app/student/face")
    @Multipart
    Object uploadAndSave(@Part MultipartBody.Part part, Continuation<? super CampusApiResponse<CampusStudentFaceDto>> continuation);
}
```
