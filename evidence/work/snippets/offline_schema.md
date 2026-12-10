**`com/example/xyp/network/campus/offline/OfflineRunSchema.java` 第 13–21 行**

离线 SQLite 表结构

```java
    private static final List<String> statements = CollectionsKt.listOf((Object[]) new String[]{"CREATE TABLE IF NOT EXISTS offline_run (\n            id TEXT PRIMARY KEY, scope TEXT NOT NULL, phase TEXT NOT NULL CHECK(phase IN ('ACTIVE','COMPLETED')),\n            started_at INTEGER NOT NULL, ended_at INTEGER, snapshot TEXT NOT NULL, revision INTEGER NOT NULL DEFAULT 0,\n            frozen_result TEXT, upload_task TEXT)", "CREATE UNIQUE INDEX IF NOT EXISTS offline_run_one_active ON offline_run(scope) WHERE phase='ACTIVE'", "CREATE TABLE IF NOT EXISTS offline_run_item (\n            run_id TEXT NOT NULL, kind TEXT NOT NULL, item_key TEXT NOT NULL, position INTEGER NOT NULL,\n            payload TEXT NOT NULL, PRIMARY KEY(run_id,kind,item_key))", "CREATE INDEX IF NOT EXISTS offline_run_scope ON offline_run(scope,started_at)"});
    public static final int $stable = 8;

    private OfflineRunSchema() {
    }

    public final List<String> getStatements() {
        return statements;
    }
```
