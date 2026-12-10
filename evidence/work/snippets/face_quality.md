**`com/example/xyp/face/FaceQualityThresholds.java` 第 125–137 行**

人脸质量阈值（宽度占比/角度/亮度）

```java

    public /* synthetic */ FaceQualityThresholds(float f, float f2, float f3, float f4, float f5, float f6, float f7, float f8, float f9, float f10, float f11, float f12, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? 0.28f : f, (i & 2) != 0 ? 0.88f : f2, (i & 4) != 0 ? 0.24f : f3, (i & 8) == 0 ? f4 : 0.28f, (i & 16) != 0 ? 16.0f : f5, (i & 32) == 0 ? f6 : 16.0f, (i & 64) != 0 ? 12.0f : f7, (i & 128) != 0 ? 42.0f : f8, (i & 256) != 0 ? 218.0f : f9, (i & 512) != 0 ? 85.0f : f10, (i & 1024) != 0 ? 145.0f : f11, (i & 2048) != 0 ? 32.0f : f12);
    }

    public final float getMinFaceWidthRatio() {
        return this.minFaceWidthRatio;
    }

    public final float getMaxFaceWidthRatio() {
        return this.maxFaceWidthRatio;
    }

```
