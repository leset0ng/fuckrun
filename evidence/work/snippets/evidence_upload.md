**`com/example/xyp/network/campus/repository/CampusRunEvidenceRepository.java` 第 471–480 行**

人脸照片 multipart 上传（purpose=FACE, businessId=recordId）

```java
                MultipartBody.Part partCreateFormData = MultipartBody.Part.INSTANCE.createFormData("file", file.getName(), RequestBody.INSTANCE.create(file, MediaType.INSTANCE.get("image/jpeg")));
                CampusRunEvidenceService campusRunEvidenceService = this.service;
                String strValueOf = String.valueOf(campusRunViolationEvidence.getRecordId());
                c07971.L$0 = this;
                c07971.label = 1;
                objUploadPhoto = campusRunEvidenceService.uploadPhoto("FACE", strValueOf, partCreateFormData, c07971);
                if (objUploadPhoto == coroutine_suspended) {
                    return coroutine_suspended;
                }
                campusRunEvidenceRepository = this;
```
