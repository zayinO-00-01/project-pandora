## 1. 实现与验证

- [x] 1.1 V55、管理员接口、会话撤销及离职档案只读。见 AdminUserController.offboard、CrmContracts.saveStaff。
- [x] 1.2 Web 独立确认框、离职日期和档案缺项提示。见 App.vue 和 CrmAdmin.vue。
- [x] 1.3 CrmAcceptanceTests.departurePreservesEmploymentAndBlocksReusingOldSessions、personnelFilesKeepVerifiedEmailAndRespectDeparture 通过。独立 H2 启动成品 JAR，HTTP 验证新建员工、登录、离职、旧登录 401；Edge 确认离职后刷新仍显示已离职。范围限本地，不代替云端验收。
