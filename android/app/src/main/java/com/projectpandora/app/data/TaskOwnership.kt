package com.projectpandora.app.data

internal enum class TaskOwnership(val label: String) {
    ALL("全部"), ASSIGNED("我负责的"), CREATED("我创建的")
}

private val demoAreas = setOf("经营计划", "部门交付", "团队协作", "项目执行")
private val demoTitles = setOf(
    "梳理本周交付清单", "完成客户需求核对", "整理接口联调记录", "跟进质量问题修复",
    "提交阶段进展说明", "复核测试用例边界", "核对验收演示流程", "整理下周工作计划",
    "确认资料归档目录", "评审任务拆分方案", "补充历史工作记录", "准备中期验收材料"
)

private fun DispatchTask.isLegacyDemoTemplate(): Boolean =
    createdBy == assigneeId && responsibleIds().size == 1 && detail.startsWith("演示任务：") &&
        title.substringBefore(" · ") in demoAreas && title.substringAfter(" · ", "") in demoTitles

internal fun visibleRelatedTasks(tasks: List<DispatchTask>, userId: Long, ownership: TaskOwnership = TaskOwnership.ALL) =
    relatedTasks(tasks.filterNot(DispatchTask::isLegacyDemoTemplate), userId).filter {
        when (ownership) {
            TaskOwnership.ALL -> true
            TaskOwnership.CREATED -> it.createdBy == userId
            TaskOwnership.ASSIGNED -> it.isResponsible(userId)
        }
    }

internal fun visibleBoardTasks(tasks: List<DispatchTask>, userId: Long?): List<DispatchTask> =
    if (userId == null) emptyList() else visibleRelatedTasks(tasks, userId, TaskOwnership.ASSIGNED).filter(::taskIsApproved)

internal data class TaskRoleExample(val title: String, val detail: String)

internal fun taskRoleExample(role: String): TaskRoleExample? = when (role) {
    "FOUNDER" -> TaskRoleExample("确认下月商城与演出业务资源安排", "示例编号 DEMO-PLAN-01：比较预算和人员投入，列出优先事项及待确认的决策。")
    "DEPT_HEAD" -> TaskRoleExample("复核企业参访安排", "示例编号 DEMO-VISIT-01：复核预算、人员分工、日期与风险，列出需要补充确认的事项。")
    "TEAM_LEAD" -> TaskRoleExample("安排周六沙龙人员分工", "示例编号 DEMO-SALON-01：安排签到、摄影、客户回访负责人，列出对应的交付时间。")
    "STAFF" -> TaskRoleExample("核对商城示例订单", "示例编号 DEMO-ORDER-01：核对收货信息与实付金额，记录差异供复核。")
    else -> null
}

internal fun prefillTaskExample(draft: TaskDispatchBuffer, example: TaskRoleExample): TaskDispatchBuffer? =
    draft.takeIf {
        it.taskId == null && it.title.isEmpty() && it.detail.isEmpty() && it.priority == "normal" &&
            it.startDate.isNullOrEmpty() && it.dueDate.isEmpty() && it.labelId == null && it.labelIds.isNullOrEmpty()
    }?.copy(title = example.title, detail = example.detail)
