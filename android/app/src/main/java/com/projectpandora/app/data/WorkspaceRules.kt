package com.projectpandora.app.data

import java.time.LocalDate
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import java.time.Instant
import java.time.ZoneId

fun canWriteLog(date: String,reference: LocalDate=today()): Boolean = runCatching {
    val parsed=LocalDate.parse(date)
    parsed>=reference.minusDays(2) && parsed<=reference
}.getOrDefault(false)

/** The creation instant fixes the edit deadline, including historical and range logs. */
fun canModifyLog(log: WorkLog,reference: Instant=Instant.now()): Boolean = runCatching {
    val created=Instant.parse(log.createdAt)
    !reference.isBefore(created) && reference.isBefore(created.plusSeconds(24*60*60))
}.getOrDefault(false)

fun logDraftForOpening(saved: EditBuffer?,selected: WorkLog?,reference: Instant=Instant.now()): EditBuffer? =
    saved?.takeIf {selected==null || selected.id==it.logId || canModifyLog(selected,reference)}

fun logEditorState(buffer: EditBuffer,logs: List<WorkLog>,loaded: Boolean,failed: Boolean): String {
    if(buffer.logId==null)return "editable"
    val original=logs.firstOrNull {it.id==buffer.logId}
    return when {
        original!=null && !canModifyLog(original)->"expired"
        failed->"unavailable"
        !loaded->"loading"
        original==null->"missing"
        buffer.baseRevision!=original.revision->"changed"
        else->"editable"
    }
}

fun logEditorReadOnly(buffer: EditBuffer,logs: List<WorkLog>): Boolean =
    logEditorState(buffer,logs,true,false) in setOf("expired","missing")

object AppRoles {
    fun canViewDown(role: String)=role in setOf("FOUNDER","DEPT_HEAD","TEAM_LEAD")
    fun canReview(role: String)=canViewDown(role)
    fun canDispatch(role: String)=role in business
    fun canCreateTask(role: String)=role in business
    fun homeTitle(role: String)=when(role) {"FOUNDER"->"公司总览";"DEPT_HEAD"->"部门总览";"TEAM_LEAD"->"团队总览";else->"我的工作"}
    fun scopeLabel(role: String)=when(role) {"FOUNDER"->"公司组织";"DEPT_HEAD"->"部门成员";"TEAM_LEAD"->"团队成员";else->"查看上级"}
    val business=setOf("STAFF","TEAM_LEAD","DEPT_HEAD","FOUNDER")
    fun label(role: String)=when(role) {
        "STAFF"->"员工";"TEAM_LEAD"->"团队长";"DEPT_HEAD"->"部门老总";"FOUNDER"->"创始人"
        "ADMIN"->"系统管理员";else->"未知角色"
    }
}
fun periodDates(date: LocalDate, mode: String): List<LocalDate> {
    val first=when(mode) {"week"->date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));"month"->date.withDayOfMonth(1);else->date}
    val count=when(mode) {"week"->7;"month"->date.lengthOfMonth();else->1}
    return (0 until count).map {first.plusDays(it.toLong())}
}
fun taskDate(task: DispatchTask): LocalDate?=task.dueAt?.let {
    runCatching {Instant.parse(it).atZone(ZoneId.of("Asia/Shanghai")).toLocalDate()}.getOrNull()
}

// Used only when upgrading older percentage-only feedback or local drafts.
fun legacyTaskStatus(progress: Int?): String=when(progress) {0,null->"todo";100->"done";else->"doing"}
fun taskDisplayState(task: DispatchTask,now: Instant=Instant.now()): String {
    fun reached(value: String?)=value?.let {runCatching{!Instant.parse(it).isAfter(now)}.getOrDefault(false)}==true
    return when {task.status=="done"->"done";reached(task.dueAt)->"overdue";reached(task.startAt)->"doing";task.startAt!=null->"todo";else->task.status}
}
fun taskBoardDeferred(task: DispatchTask,now: Instant=Instant.now())=taskDisplayState(task,now) in setOf("done","overdue")
fun taskStatusLabel(status: String)=when(status) {"doing"->"进行中";"done"->"已完成";else->"待开始"}
fun taskIsApproved(task: DispatchTask)=task.approvalStatus==null || task.approvalStatus=="approved"
fun taskHasPendingReview(task: DispatchTask,records: List<TaskReview> = emptyList()) =
    isPendingReview(task.reviewStatus) || records.any {it.taskId==task.id && it.status=="pending"}
fun taskCanReportProgress(task: DispatchTask,records: List<TaskReview> = emptyList())=
    taskIsApproved(task) && task.status!="done" && !task.deleted && !taskHasPendingReview(task,records)
fun taskApprovalExpired(task: DispatchTask) =
    task.approvalStatus == "rejected" && task.approvalNote?.startsWith("超时关闭") == true
fun taskFeedbackLabel(task: DispatchTask)=when(task.approvalStatus) {
    "pending"->"待上级审核"
    "rejected"->if(taskApprovalExpired(task)) "超时关闭" else "审核未通过"
    else->if(task.reviewStatus=="pending_done")"待审核" else when(taskDisplayState(task)){"done"->"已完成";"overdue"->"已逾期";"doing"->"进行中";else->"待开始"}

}
fun taskReviewLabel(reviewStatus: String?): String? = when(reviewStatus) {
    "pending_done"->"完成待审核";"pending_change"->"变更待审";"pending_delete"->"删除待审"
    "rejected"->"已驳回";else->null
}
fun isPendingReview(reviewStatus: String?): Boolean =
    reviewStatus=="pending_done" || reviewStatus=="pending_change" || reviewStatus=="pending_delete"

/** Staff see only their pending work; leaders see their authored assignments, including completed ones. */
fun dutyTasks(tasks: List<DispatchTask>,userId: Long,leader: Boolean): List<DispatchTask> =
    orderedTasks(tasks.filter {if(leader)it.createdBy==userId else it.isResponsible(userId) && it.status!="done"})

fun taskPriorityRank(priority: String)=when(priority) {"high"->0;"low"->2;else->1}
fun taskPriorityLabel(priority: String)=when(priority) {"high"->"高优先级";"low"->"低优先级";else->"普通优先级"}
fun orderedTasks(tasks: List<DispatchTask>): List<DispatchTask> = tasks.sortedWith(
    compareBy<DispatchTask> {it.status=="done"}.thenBy {taskPriorityRank(it.priority)}
        .thenBy {it.dueAt?.let {due->runCatching {Instant.parse(due)}.getOrNull()} ?: Instant.MAX}.thenBy {it.id})

fun taskBoardTasks(tasks: List<DispatchTask>,userId: Long?,now: Instant=Instant.now()): List<DispatchTask> =
    if(userId==null)emptyList() else boardOrderedTasks(tasks.filter{!it.deleted && !isLegacyTaskExample(it) && (it.createdBy==userId || it.isResponsible(userId))},now)

fun boardOrderedTasks(tasks: List<DispatchTask>,now: Instant=Instant.now()): List<DispatchTask> = tasks.sortedWith(
    compareBy<DispatchTask> {taskBoardDeferred(it,now)}
        .thenBy {taskPriorityRank(it.priority)}
        .thenBy {it.dueAt?.let {due->runCatching {Instant.parse(due)}.getOrNull()} ?: Instant.MAX}.thenBy {it.id})

fun reorderedPriorities(items: List<PanelItem>,id: Long,targetId: Long): List<PanelItem> {
    val from=items.indexOfFirst {it.id==id};val to=items.indexOfFirst {it.id==targetId}
    if(from<0 || to<0 || from==to)return items
    return items.toMutableList().apply {add(to,removeAt(from))}.mapIndexed {index,item->item.copy(sortOrder=index)}
}

val WorkLog.lastDate: String get()=endDate ?: logDate
fun WorkLog.covers(date: String): Boolean = date>=logDate && date<=lastDate
fun WorkLog.isMultiDay(): Boolean = lastDate>logDate
fun logRangeDays(start: String,end: String?): Long = runCatching {java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(start),LocalDate.parse(end ?: start))+1}.getOrDefault(0)
fun logDateLabel(start: String,end: String?): String = if(end==null || end==start)start else "$start 至 $end · ${logRangeDays(start,end)} 天"
fun canWriteLogRange(start: String,end: String?,reference: LocalDate=today()): Boolean = canWriteLog(start,reference) && (end==null || end==start)

fun relatedTasks(tasks: List<DispatchTask>,userId: Long): List<DispatchTask> = orderedTasks(tasks.filter { !it.deleted && !isLegacyTaskExample(it) && (it.createdBy==userId || it.isResponsible(userId)) })

fun directoryAssignees(contacts: List<DirectoryContact>): List<UserSummary> = contacts.filter {it.role in AppRoles.business}.distinctBy {it.id}.map {UserSummary(it.id,it.username,it.displayName,it.role)}

fun taskDisplayTitle(task: DispatchTask)=if(task.detail.orEmpty().startsWith("演示任务：")) "${task.title}（${task.creatorName} · #${task.id}）" else task.title
fun personalTaskMatch(task: DispatchTask,userId: Long,filter: String)=when(filter){"created"->task.createdBy==userId;"assigned"->task.isResponsible(userId);else->task.createdBy==userId || task.isResponsible(userId)}

private val legacyExampleTitles=setOf("梳理本周交付清单","完成客户需求核对","整理接口联调记录","跟进质量问题修复","提交阶段进展说明","复核测试用例边界","核对验收演示流程","整理下周工作计划","确认资料归档目录","评审任务拆分方案","补充历史工作记录","准备中期验收材料","核对项目验收流程","准备阶段汇报材料")
fun isLegacyTaskExample(task: DispatchTask): Boolean {
 if(task.createdBy!=task.assigneeId || task.responsibleIds().size!=1) return false
 val title=task.title.orEmpty().substringAfterLast(" · ","")
 if(title !in legacyExampleTitles) return false
 val detail=task.detail.orEmpty()
 return detail.startsWith("演示任务：") || detail.startsWith("任务内容：$title。\n目标：明确交付范围，记录过程与结果。")
}
fun roleTaskExample(role: String): Pair<String,String> = when(role) {
 "FOUNDER"->"确认12月商城与演出业务的资源优先级" to "梳理两块业务的资源冲突、预算边界和审批人，输出一页决策清单。"
 "DEPT_HEAD"->"复核企业参访方案：接待预算、人员与交付日期" to "核对接待方案的预算、岗位分工和关键日期，列出待确认事项。"
 "TEAM_LEAD"->"安排周六沙龙接待分工：签到、摄影与回访" to "形成接待分工表，明确每项工作的责任人、完成时刻及交接方式。"
 else->"核对商城订单的收货信息与实付金额" to "核对收货地址、联系方式与付款明细，登记差异并跟进处理结果。"
}
