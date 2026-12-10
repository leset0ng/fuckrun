**`com/example/xyp/network/campus/offline/CampusOfflineRuntime.java` 第 609–614 行**

有 v1.7 配置即可离线开跑

```java
    public final CampusRunConfiguration launchConfiguration() {
        CampusRunConfiguration campusRunConfigurationConfiguration = configuration();
        if (campusRunConfigurationConfiguration != null && this.uploader.getAvailable() && campusRunConfigurationConfiguration.getOrigin() == CampusConfigOrigin.MODULES_V17) {
            return campusRunConfigurationConfiguration;
        }
        return null;
```
