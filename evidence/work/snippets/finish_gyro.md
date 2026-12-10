**`com/example/xyp/ui/screen/RunScreenKt.java` 第 1240–1253 行**

结束前抓取陀螺仪窗口快照一并上报

```java
            } else {
                if (windowSamples.isEmpty()) {
                    windowSamples = null;
                }
                if (windowSamples != null) {
                    gyroDataJson = CheatDataMappingKt.toGyroDataJson(windowSamples);
                } else {
                    gyroDataJson = null;
                }
            }
            str = gyroDataJson;
        } catch (Exception e) {
            Log.w("RunScreen", "读取陀螺仪快照失败", e);
            str = null;
```
