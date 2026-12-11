# 旧版演示任务清理

此工具独立运行，只用于归档旧 `ResetDemoData.java` 生成的模板任务。应用启动、登录和切换账号均不会调用它。旧的重置脚本是历史演示环境工具，会批量重建演示数据，不用于当前数据库。

在维护窗口内，按目标数据库的常规流程先做好备份。使用与目标应用相同的 `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`；H2 文件路径须是绝对路径。以下命令需要 Java 17 或更新版本，并提供与目标库匹配的 H2 或 MySQL JDBC 驱动 JAR。不要将数据库文件、备份或凭据放入仓库。

先预览。默认模式只读，输出候选任务 ID：

```text
java -Dfile.encoding=UTF-8 --source 17 --class-path /path/to/jdbc-driver.jar backend/src/main/java/com/projectpandora/api/task/LegacyDemoTaskCleanup.java --preview
```

候选任务须同时满足：明细从「演示任务：」开始，标题完全符合历史的四种岗位前缀、固定分隔符和十二个模板之一，创建人和主责任人相同，且只有自己的责任人关联。核对实际编号后，使用显式执行参数；下例的创始人 ID 和任务 ID 须换成核对后的值：

```text
java -Dfile.encoding=UTF-8 --source 17 --class-path /path/to/jdbc-driver.jar backend/src/main/java/com/projectpandora/api/task/LegacyDemoTaskCleanup.java --apply ARCHIVE-LEGACY-DEMO-TASKS 7 1031,1034 /private/backup-file
```

执行时会再次核对每个指定编号；任一记录不再匹配则回滚。工具只设置软删除字段并添加审计事件，关闭相应任务的待审变更，把这些任务的已知通知类型标为已读。任务、备注、既有审核与通知记录保留。已归档的匹配任务可以安全重复提交，工具不会重复写入历史。执行后再预览并核对清单、公司日历、待审和未读数量。
