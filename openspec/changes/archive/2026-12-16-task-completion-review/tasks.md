# 任务规则验收 · 2026-12-16 补记

依据 12 月 15 日整合版 `bc58adb` 的本地 JUnit 报告，范围限以下接口与模型。手机展示另见二期验收记录。

- [x] T1 验证同名、多人、切换账号及重新登录后的归属。`TaskOwnershipTests` 1 项、`TaskOwnershipTest` 5 项通过。
- [x] T2 验证创始人免审、仅创建人提交、直属上级审核、退回重提及旧记录兼容。`TaskReviewTests` 7 项通过。
- [x] T3 验证超时关闭、保留历史、改期按较早截止时间关闭且不重复通知。`TaskExpiryTests` 4 项通过。
- [x] T4 验证 Android 调用独立完成接口、区分初审和完成结果、待审期间禁止更新进度。`TaskLifecycleApiClientTest` 5 项通过。
