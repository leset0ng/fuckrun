**`com/example/xyp/network/campus/run/RunFaceEvidenceFiles.java` 第 24–38 行**

代跑证据：保留最后一张核验帧到 filesDir

```java
    public final File retainLastFrame(File filesDir, List<String> capturePaths) throws Exception {
        Intrinsics.checkNotNullParameter(filesDir, "filesDir");
        Intrinsics.checkNotNullParameter(capturePaths, "capturePaths");
        Object objLastOrNull = CollectionsKt.lastOrNull((List<? extends Object>) capturePaths);
        if (objLastOrNull == null) {
            throw new IllegalArgumentException("没有核验照片".toString());
        }
        File file = new File((String) objLastOrNull);
        if (!file.isFile() || file.length() <= 0) {
            throw new IllegalArgumentException("最后一张核验照片无法读取".toString());
        }
        File file2 = new File(filesDir, DIRECTORY);
        if (!file2.isDirectory() && !file2.mkdirs()) {
            throw new IllegalStateException("无法保存核验证据".toString());
        }
```
