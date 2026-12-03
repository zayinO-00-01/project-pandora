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
fun taskStatusLabel(status: String)=when(status) {"doing"->"进行中";"done"->"已完成";else->"待开始"}
fun taskIsApproved(task: DispatchTask)=task.approvalStatus==null || task.approvalStatus=="approved"
fun taskHasPendingReview(task: DispatchTask,records: List<TaskReview> = emptyList()) =
    isPendingReview(task.reviewStatus) || records.any {it.taskId==task.id && it.status=="pending"}
fun taskCanReportProgress(task: DispatchTask,records: List<TaskReview> = emptyList())=
    taskIsApproved(task) && !task.deleted && !taskHasPendingReview(task,records)
fun taskApprovalExpired(task: DispatchTask) =
    task.approvalStatus == "rejected" && task.approvalNote?.startsWith("超时关闭") == true
fun taskFeedbackLabel(task: DispatchTask)=when(task.approvalStatus) {
    "pending"->"待上级审核"
    "rejected"->if(taskApprovalExpired(task)) "超时关闭" else "审核未通过"
    else->{
        val overdue=task.status!="done" && task.dueAt?.let {
            runCatching {Instant.parse(it).isBefore(Instant.now())}.getOrDefault(false)
        }==true
        taskStatusLabel(task.status)+(if(overdue)" · 已逾期" else "")
    }
}
fun taskReviewLabel(reviewStatus: String?): String? = when(reviewStatus) {
    "pending_done"->"待验收";"pending_change"->"变更待审";"pending_delete"->"删除待审"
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

fun relatedTasks(tasks: List<DispatchTask>,userId: Long): List<DispatchTask> = orderedTasks(tasks.filter { !it.deleted && (it.createdBy==userId || it.isResponsible(userId)) })

fun directoryAssignees(contacts: List<DirectoryContact>): List<UserSummary> = contacts.filter {it.role in AppRoles.business}.distinctBy {it.id}.map {UserSummary(it.id,it.username,it.displayName,it.role)}
