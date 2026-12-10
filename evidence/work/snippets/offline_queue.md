**`com/example/xyp/network/campus/offline/CampusSqliteRunStore.java` 第 602–606 行**

补传顺序：按 ended_at 升序

```java
    public static final List uploadEntries$lambda$40(CampusSqliteRunStore campusSqliteRunStore, String str) {
        List<Map<String, String>> listQuery = campusSqliteRunStore.sql.query("SELECT id,ended_at,upload_task FROM offline_run WHERE scope=? AND phase='COMPLETED' ORDER BY ended_at", CollectionsKt.listOf(str));
        ArrayList arrayList = new ArrayList(CollectionsKt.collectionSizeOrDefault(listQuery, 10));
        Iterator<T> it = listQuery.iterator();
        while (it.hasNext()) {
```
