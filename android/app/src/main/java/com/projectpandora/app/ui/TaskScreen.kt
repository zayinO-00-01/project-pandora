package com.projectpandora.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel
import com.projectpandora.app.data.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable fun TaskScreen(state: AppState, model: PandoraViewModel) {
    val selected=state.selectedTaskId
    val listedTask=state.tasks.firstOrNull {it.id==selected} ?: state.pendingTaskApprovals.firstOrNull {it.id==selected} ?: state.reviews.firstOrNull {it.id==selected}
    val task=if(state.taskDetailError!=null)null else state.selectedTaskDetail?.takeIf {it.id==selected} ?: listedTask
    val ordinaryDetail=listedTask!=null
    var reviewNote by rememberSaveable(selected) {mutableStateOf("")}
    val buffer=state.taskEditor
    var discard by remember {mutableStateOf(false)}
    var rejectTarget by remember {mutableStateOf<DispatchTask?>(null)}
    var rejectReason by remember {mutableStateOf("")}
    var deleteTarget by remember {mutableStateOf<DispatchTask?>(null)}
    val mine=state.session?.userId
    val isFounder=state.session?.role=="FOUNDER"
    val reviewIds=state.reviews.map {it.id}.toSet()
    state.pendingDispatchTarget?.let {target->
        AlertDialog(onDismissRequest=model::dismissDispatchDraftConflict,title={Text("已有未保存的任务")},text={
            Text("已有「${state.dispatchEditor?.title.orEmpty().ifBlank {"未命名任务"}}」的本机草稿。放弃这份草稿后，才会编辑「${target.title}」。")
        },confirmButton={ControlTextButton(onClick=model::replaceDispatchDraft) {Text("放弃草稿并打开")}},
            dismissButton={ControlTextButton(onClick=model::openDispatch) {Text("继续填写草稿")}})
    }
    if(rejectTarget!=null) {
        val target=rejectTarget!!
        AlertDialog(modifier=Modifier.panelOutline(MaterialTheme.shapes.extraLarge),containerColor=MaterialTheme.colorScheme.surface,onDismissRequest={if(!state.saving){rejectTarget=null;rejectReason=""}},title={Text("驳回审核")},
            text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("驳回「${target.title}」",style=MaterialTheme.typography.bodyMedium)
                OutlinedTextField(value=rejectReason,onValueChange={rejectReason=it.take(500)},enabled=!state.saving,label={Text("驳回理由（必填）")},minLines=3,modifier=Modifier.fillMaxWidth(),colors=inkFieldColors())
            }},
            confirmButton={ControlTextButton(onClick={model.rejectTask(target,rejectReason);rejectTarget=null;rejectReason=""},enabled=!state.saving && rejectReason.isNotBlank()) {Text("确认驳回")}},
            dismissButton={ControlTextButton(onClick={rejectTarget=null;rejectReason=""},enabled=!state.saving) {Text("取消")}})
    }
    deleteTarget?.let {target->
        AlertDialog(modifier=Modifier.panelOutline(MaterialTheme.shapes.extraLarge),containerColor=MaterialTheme.colorScheme.surface,onDismissRequest={if(!state.saving)deleteTarget=null},title={Text("删除任务")},
            text={Text(if(isFounder)"作为创始人，将直接删除「${target.title}」并留下审计记录。" else "将申请删除「${target.title}」。已开始或已完成的任务需上级审核，未开始的任务直接删除。",modifier=Modifier.inkReadingSurface())},
            confirmButton={ControlTextButton(onClick={model.deleteTask(target);deleteTarget=null},enabled=!state.saving) {Text("确认删除")}},
            dismissButton={ControlTextButton(onClick={deleteTarget=null},enabled=!state.saving) {Text("取消")}})
    }
    if(state.dispatchOpen) {
        BackHandler(enabled=!state.saving) {model.closeDispatch()}
        DispatchTaskForm(state,model)
        return
    }
    BackHandler(enabled=selected!=null) {if(!state.saving)model.closeTask()}
    if(discard)AlertDialog(modifier=Modifier.panelOutline(MaterialTheme.shapes.extraLarge),containerColor=MaterialTheme.colorScheme.surface,onDismissRequest={discard=false},title={Text("放弃未提交的反馈？")},
        text={Text("此次输入会被清除，已保存的任务进度不会改变。")},
        confirmButton={ControlTextButton(onClick={discard=false;model.discardTaskEditor()}) {Text("放弃反馈")}},
        dismissButton={ControlTextButton(onClick={discard=false}) {Text("继续保留")}})
    if(selected==null) {
        RelatedTaskList(state,model)
        return
    }
    var menu by remember(selected){mutableStateOf(false)}
    var editLabels by rememberSaveable(selected){mutableStateOf(false)}
    val completionReview=task?.reviewStatus=="pending_done"
    val reviewing=completionReview && task?.id in reviewIds
    Column(Modifier.fillMaxSize().imePadding()) {
    Row(Modifier.fillMaxWidth().inkReadingSurface().padding(horizontal=12.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
        SmallBackButton(onClick=model::closeTask,enabled=!state.saving)
        Text(if(reviewing)"任务审核" else "任务详情",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
        if(task!=null && ordinaryDetail && !task.deleted && (task.createdBy==mine || isFounder))Box {
            val pending=taskHasPendingReview(task,state.taskReviewRecords)
            TextButton(onClick={menu=true},enabled=!state.saving){Text("•••")}
            DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                DropdownMenuItem(text={Text("修改任务")},enabled=!pending && task.approvalStatus!="pending",onClick={menu=false;model.editTaskDetails(task)})
                DropdownMenuItem(text={Text("删除任务",color=MaterialTheme.colorScheme.error)},enabled=!pending || isFounder,onClick={menu=false;deleteTarget=task})
            }
        }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal=20.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(bottom=28.dp)) {
        item {Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            state.taskDetailError?.let {Hint(it,true,onRetry=model::loadSelectedTaskDetail)}
            state.taskReviewError?.let {Hint(it,true,onRetry=model::refresh)}
            if(state.taskLoading)LinearProgressIndicator(Modifier.fillMaxWidth())
            state.taskError?.let {Hint("任务读取失败：$it\n请刷新；已显示的任务可能是上次读取的内容。",true)}
        }}
        if(buffer!=null && buffer.taskId!=selected)item {Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Hint("另一个任务有未提交的反馈，离开页面会保留输入。")
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                ControlTextButton(onClick={model.openTask(buffer.taskId)},enabled=!state.saving) {Text("继续填写")}
                ControlTextButton(onClick={discard=true},enabled=!state.saving) {Text("放弃反馈")}
            }
        }}
        if(task==null) {
            if(!state.taskLoading && state.taskError==null)item {EmptyCard("暂时无法查看此任务","任务可能已不在你的可见范围内，请返回列表或刷新。")}
            if(buffer?.taskId==selected)item {Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Hint("未提交反馈仍在本机保留。刷新确认任务后即可继续填写。")
                Text("状态：${taskStatusLabel(buffer.status ?: "todo")}\n说明：${buffer.note}",style=MaterialTheme.typography.bodyMedium,modifier=Modifier.inkReadingSurface())
                ControlTextButton(onClick={discard=true},enabled=!state.saving) {Text("放弃未提交反馈")}
            }}
        } else {
            val pendingRecords=state.taskReviewRecords.filter {it.taskId==task.id && it.status=="pending"}
            val pendingReview=taskHasPendingReview(task,state.taskReviewRecords)
            val canLabel=!reviewing && !task.deleted && !pendingReview && (task.createdBy==mine || task.isResponsible(mine) || isFounder)
            state.workspaceError?.let {item {Hint(it,true)}}
            item {Column(Modifier.fillMaxWidth().inkReadingSurface().padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    Text(task.title,Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    Text(taskFeedbackLabel(task),color=MaterialTheme.colorScheme.secondary)
                }
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){Text("#"+task.id);TaskPriorityText(task.priority,onLabel=false)}
                listOf("创建人" to task.creatorName,"责任人" to task.assigneeName,
                    "开始时间" to dueLabel(task.startAt),"截止时间" to dueLabel(task.dueAt)).forEach {(label,value)->
                    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Text(label,Modifier.width(80.dp),style=MaterialTheme.typography.bodyMedium)
                        Text(value,Modifier.weight(1f),textAlign=androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
                HorizontalDivider()
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Text("任务标签",Modifier.width(80.dp))
                    Box(Modifier.weight(1f),contentAlignment=androidx.compose.ui.Alignment.CenterEnd){
                        CompactLabelRow(contentTags(state,"task",task.id,task.label),onClick=if(state.saving)null else model::openTaskLabel)
                    }
                    if(canLabel)TextButton(onClick={editLabels=!editLabels}){Text(if(editLabels)"收起" else "编辑")}
                }
                Text(task.detail.ifBlank {"暂无任务说明"},style=MaterialTheme.typography.bodyLarge)
            }}
            if(canLabel && editLabels)item {
                var chosen by remember(task.id,state.contentLabels) {mutableStateOf(contentTags(state,"task",task.id,task.label).map {it.id})}
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    MultiLabelPicker(state.labels,chosen,!state.saving,historical=contentTags(state,"task",task.id,task.label)) {chosen=it}
                    ControlTextButton(onClick={model.saveContentLabels("task",task.id,chosen)},enabled=!state.saving && chosen!=contentTags(state,"task",task.id,task.label).map {it.id}) {Text("保存任务标签")}
                    state.workspaceError?.let {Hint(it,true)}
                }
            }

            if(!taskIsApproved(task) && !taskApprovalExpired(task))item {Hint(if(task.approvalStatus=="pending")"等待创建人当前直属上级审核，批准后才能开始反馈进度。" else "此任务未获批准，请根据审核意见重新安排。")}
            if(taskApprovalExpired(task) && task.approvalExpiryHistory.isNullOrEmpty()) {
                item {Hint(task.approvalNote.orEmpty())}
            } else if(!taskApprovalExpired(task) && !task.approvalNote.isNullOrBlank()) {
                item {Hint("审核意见：${task.approvalNote}")}
            }
            task.approvalExpiryHistory.orEmpty().forEach { closure ->
                item {Hint("${dueLabel(closure.closedAt)} · ${closure.reason}")}
            }
            if(ordinaryDetail && task.createdBy==mine && (task.approvalStatus=="pending" || task.reviewStatus=="pending_change"))item {
                ControlOutlinedButton(onClick={model.withdrawTask(task.id)},enabled=!state.saving) {Text("撤回申请")}
            }
            pendingRecords.forEach {record->item(key="pending-${record.id}") {
                OutlinedCard(Modifier.fillMaxWidth()) {Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("${reviewOperation(record.operation)} · 待审核",style=MaterialTheme.typography.titleMedium,modifier=Modifier.inkReadingSurface())
                    Text("申请人 ${record.applicantName} · 当前审核人 ${record.reviewerName}",style=MaterialTheme.typography.bodySmall)
                    Text(remember(record.payload) {reviewDetails(record.payload)},style=MaterialTheme.typography.bodyMedium)
                    Text("批准前保留当前已生效内容。",style=MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(record.applicantId==mine)ControlTextButton(onClick={model.decideTask(record.id,"canceled")},enabled=!state.saving) {Text("撤回申请")}
                        if(record.reviewerId==mine) {
                            ControlButton(onClick={model.decideTask(record.id,"approved")},enabled=!state.saving) {Text("批准")}
                            ControlOutlinedButton(onClick={model.decideTask(record.id,"rejected")},enabled=!state.saving) {Text("拒绝")}
                        }
                    }
                }}
            }}
            if(state.pendingTaskApprovals.any {it.id==task.id})item {
                OutlinedCard(Modifier.fillMaxWidth()) {Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text("审核创建申请",style=MaterialTheme.typography.titleMedium)
                    Text("确认工作目标与安排是否合适，批准后责任人即可反馈进度。",style=MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value=reviewNote,onValueChange={reviewNote=it.take(500)},enabled=!state.saving,label={Text("审核意见（选填）")},modifier=Modifier.fillMaxWidth(),colors=inkFieldColors())
                    state.taskReviewError?.let {Hint(it,true)}
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        ControlOutlinedButton(onClick={model.reviewTask(task.id,"rejected",reviewNote)},enabled=!state.saving,modifier=Modifier.weight(1f)) {Text("拒绝")}
                        ControlButton(onClick={model.reviewTask(task.id,"approved",reviewNote)},enabled=!state.saving,modifier=Modifier.widthIn(min=112.dp)) {Text(if(state.saving)"提交中…" else "批准")}
                    }
                }}
            }
            val reviewLabel=taskReviewLabel(task.reviewStatus)
            if(reviewLabel!=null && !completionReview)item {OutlinedCard(Modifier.fillMaxWidth()) {Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("审核状态：$reviewLabel",style=MaterialTheme.typography.titleMedium)
                task.pendingChange?.takeIf {it.isNotBlank()}?.let {payload->
                    Text("拟变更内容",style=MaterialTheme.typography.labelLarge)
                    Text(remember(payload) {reviewDetails(payload)},style=MaterialTheme.typography.bodyMedium)
                }
                task.reviewReason?.takeIf {it.isNotBlank()}?.let {Text("理由：$it",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                if(task.id in reviewIds) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    ControlButton(onClick={model.approveTask(task)},enabled=!state.saving) {Text("通过")}
                    ControlTextButton(onClick={rejectTarget=task;rejectReason=""},enabled=!state.saving) {Text("驳回")}
                } else if(isPendingReview(task.reviewStatus))Text("等待相关人审核。",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }}}
            if(taskIsApproved(task) && !task.deleted) {
            val canReport=ordinaryDetail && (isFounder || taskDisplayState(task)!="overdue") && task.isResponsible(mine) && taskCanReportProgress(task,state.taskReviewRecords)
            item {Column(Modifier.fillMaxWidth().inkReadingSurface().padding(horizontal=14.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    Text("最新进度",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    if(canReport && buffer==null) TextButton(onClick={model.editTask(task)},enabled=!state.saving && !state.taskLoading && state.taskReviewRecordsReady){Text("反馈进度")}
                }
                Text(task.progressNote.ifBlank {"尚未反馈进度"})
                task.milestones.orEmpty().forEach {event->
                    Row {
                        Text("●  ",color=MaterialTheme.colorScheme.secondary)
                        Column {
                            Text(event.description,style=MaterialTheme.typography.bodyMedium)
                            val time=runCatching {DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Shanghai")).format(Instant.parse(event.at))}.getOrDefault(event.at)
                            Text(event.actor+" · "+time,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                state.taskReviewRecords.filter {it.taskId==task.id && it.status!="pending" && !(it.operation=="PROGRESS" && it.status=="approved" && !task.milestones.isNullOrEmpty())}.take(3).forEach {record->
                    Text(reviewOperation(record.operation)+" · "+reviewStatus(record.status)+" · "+record.reviewerName,style=MaterialTheme.typography.bodySmall)
                }
            }}
            if(!reviewing && state.taskNote.taskId==task.id)item {PrivateTaskNote(state,model)}
            if(!canReport && buffer?.taskId==selected)item {
                Text("未提交的反馈已保留在本机。")
                ControlTextButton(onClick={discard=true},enabled=!state.saving){Text("放弃反馈")}
            }
            if(canReport && buffer?.taskId==selected) {
                if(buffer.status=="done") item {Hint("请重新选择进度状态，完成申请由创建人单独提交。")}
                item {Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("工作状态",style=MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        listOf("todo","doing").forEach {status->FilterChip(
                            selected=buffer.status==status,onClick={model.changeTaskEditor(status=status)},enabled=!state.saving,
                            label={Text(taskStatusLabel(status))},modifier=Modifier.weight(1f).heightIn(min=48.dp))}
                    }
                }}
                item {OutlinedTextField(value=buffer.note,onValueChange={if(it.length<=2000)model.changeTaskEditor(note=it)},enabled=!state.saving,
                    label={Text("进度说明（必填）")},placeholder={Text("完成了什么？有哪些问题？下一步是什么？")},minLines=5,
                    supportingText={Text(modifier=Modifier.inkReadingSurface(),text="${buffer.note.length} / 2000")},modifier=Modifier.fillMaxWidth(),colors=inkFieldColors())}
                state.taskEditorError?.let {item {Hint(it,true)}}
                item {Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    ControlTextButton(onClick={discard=true},enabled=!state.saving) {Text("放弃反馈")}
                    ControlButton(onClick=model::saveTaskProgress,enabled=buffer.status!="done" && !state.saving && !state.taskLoading && state.taskReviewRecordsReady,modifier=Modifier.widthIn(min=112.dp)) {Text(if(state.saving)"提交中…" else "提交进度")}
                }}
                item {Text(if(isFounder)"返回或切换页面会保留输入；本人提交进度直接生效。" else "返回或切换页面会保留输入；进度提交当前直属上级批准后生效。",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())}
            }
            }
        }
    }
    if(task!=null && taskIsApproved(task) && !task.deleted && (buffer?.taskId!=selected || !taskCanReportProgress(task,state.taskReviewRecords))) {
        val start=task.startAt?.let {runCatching {Instant.parse(it)}.getOrNull()}
        var started by remember(start){mutableStateOf(start!=null && !start.isAfter(Instant.now()))}
        LaunchedEffect(start){
            if(start!=null && !started){
                kotlinx.coroutines.delay(java.time.Duration.between(Instant.now(),start).toMillis().coerceAtLeast(0)+1)
                started=true
            }
        }
        val due=task.dueAt?.let {runCatching { Instant.parse(it) }.getOrNull()}
        var expired by remember(due){mutableStateOf(due!=null && !due.isAfter(Instant.now()))}
        LaunchedEffect(due){
            if(due!=null && !expired){
                kotlinx.coroutines.delay(java.time.Duration.between(Instant.now(),due).toMillis().coerceAtLeast(0)+1)
                expired=true
            }
        }
        val enabled=!state.saving && !state.taskLoading && !state.taskDetailLoading && !state.developmentPreview
        Row(Modifier.fillMaxWidth().inkReadingSurface().padding(horizontal=20.dp,vertical=12.dp),
            verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            when {
                expired && task.status!="done" -> Text("任务已过截止时间",Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                reviewing -> {
                    ControlTextButton(onClick={rejectTarget=task;rejectReason=""},enabled=enabled){Text("退回修改")}
                    Button(onClick={model.approveTask(task)},enabled=enabled,colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.secondary)){Text("审核通过")}
                }
                completionReview -> Text("等待创建人的直属上级审核")
                task.status=="done" -> Text("✓  已完成  "+(task.lifecycleReviewedAt?.let {dueLabel(it) + if (task.reviewStatus == "approved") " 审核通过" else ""} ?: ""))
                !started -> Text(if(start==null)"请先设置开始时间" else dueLabel(task.startAt)+" 开始",Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                task.createdBy!=mine -> Text("仅创建人可提交完成申请",style=MaterialTheme.typography.bodySmall)
                taskHasPendingReview(task,state.taskReviewRecords) -> Text("请先处理待审核申请")
                else -> {
                    Text(if(isFounder) "直接完成，无需审核" else "提交给直属上级审核",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                    Button(onClick={model.requestCompletion(task)},enabled=enabled && state.taskReviewRecordsReady,
                        colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.secondary),
                        modifier=Modifier.heightIn(min=48.dp)){Text("✓  完成任务")}
                }
            }
        }
    }
    }
}
@Composable private fun PrivateTaskNote(state: AppState,model: PandoraViewModel) {
    val note=state.taskNote
    var expanded by rememberSaveable(note.taskId){mutableStateOf(note.dirty)}
    Surface(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.85f)) {Column(Modifier.padding(horizontal=14.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            Text("我的私密备注",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            Text("仅本人可见",style=MaterialTheme.typography.bodySmall)
            TextButton(onClick={expanded=!expanded}){Text(if(expanded)"收起" else "编辑")}
        }
        if(!expanded && note.loaded)Text((if(note.dirty)"未保存 · " else "")+note.content.ifBlank {"尚未填写"},maxLines=2,overflow=TextOverflow.Ellipsis)
        if(note.loading)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(note.loaded && expanded) {
            OutlinedTextField(value=note.content,onValueChange=model::changeTaskNote,enabled=!note.loading,
                label={Text("任务备注")},minLines=3,supportingText={Text(modifier=Modifier.inkReadingSurface(),text="${note.content.length} / 2000")},modifier=Modifier.fillMaxWidth(),colors=inkFieldColors())
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                ControlButton(onClick=model::saveTaskNote,enabled=note.dirty && !note.saving && !note.loading) {Text(if(note.saving)"保存中…" else "保存备注")}
                ControlTextButton(onClick={model.changeTaskNote("")},enabled=note.content.isNotEmpty() && !note.loading) {Text("清空输入")}
            }
            if(note.dirty)Text("未保存；切换任务会保留本机输入。清空后也需保存。",style=MaterialTheme.typography.bodySmall)
            else note.savedMessage?.let {Text(it,style=MaterialTheme.typography.bodySmall)}
        }
        note.error?.let {Hint(it,true,onRetry=if(note.loaded)model::saveTaskNote else model::loadTaskNote,retryEnabled=!note.saving && !note.loading)}
    }}
}
internal fun dueLabel(value: String?): String = if(value==null)"未设置" else runCatching {
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Shanghai")).format(Instant.parse(value))
}.getOrDefault(value)

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun DispatchTaskForm(state: AppState,model: PandoraViewModel) {
    val draft=state.dispatchEditor ?: return
    val enabled=!state.saving
    var assigneesExpanded by remember {mutableStateOf(false)}
    var discard by remember {mutableStateOf(false)}
    val selected=state.dispatchMembers.firstOrNull {it.id==draft.assigneeId}
    val selectedIds=TaskDispatchValidation.assigneeIds(draft)
    if(assigneesExpanded)AssigneeDirectoryDialog(state,selectedIds,model::toggleDispatchAssignee,model::loadDispatchMembers) {assigneesExpanded=false}
    val needsApproval=state.session?.role!="FOUNDER"
    if(discard)AlertDialog(modifier=Modifier.panelOutline(MaterialTheme.shapes.extraLarge),onDismissRequest={discard=false},title={Text("放弃未提交的任务？")},text={Text("本机保存的任务输入将被清除。")},
        confirmButton={ControlTextButton(onClick={discard=false;model.discardDispatch()}) {Text("放弃")}},dismissButton={ControlTextButton(onClick={discard=false}) {Text("继续填写")}})
    LazyColumn(Modifier.fillMaxSize().imePadding().padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(bottom=28.dp)) {
        item {SmallBackButton(onClick=model::closeDispatch,enabled=enabled)}
        item {OutlinedTextField(value=draft.title,onValueChange={model.changeDispatch(title=it.take(128))},enabled=enabled,label={Text("事项名称（必填）")},singleLine=true,supportingText={Text(modifier=Modifier.inkReadingSurface(),text="${draft.title.length} / 128")},modifier=Modifier.fillMaxWidth(),colors=inkFieldColors())}
        item {Column(Modifier.fillMaxWidth().inkReadingSurface(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            state.workspaceError?.let {Hint("标签或审核连接异常：$it",true)}
            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Text(if(draft.taskId==null)"责任人 · 必选，可多选" else "责任人",style=MaterialTheme.typography.labelLarge,modifier=Modifier.weight(1f))
                if(draft.taskId==null)ControlTextButton(onClick={assigneesExpanded=true},enabled=enabled && !state.dispatchLoading,
                    modifier=Modifier.size(36.dp),contentPadding=PaddingValues(0.dp)) {
                    Text("+",modifier=Modifier.semantics {contentDescription="选择责任人"},style=MaterialTheme.typography.titleLarge)
                }
            }
            if(state.dispatchLoading)LinearProgressIndicator(Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                selectedIds.forEach {id->
                    val person=state.dispatchMembers.firstOrNull {it.id==id}
                    InputChip(selected=true,onClick={assigneesExpanded=true},enabled=enabled && draft.taskId==null,
                        label={Text(person?.displayName ?: person?.username ?: state.selectedTaskDetail?.assigneeName ?: "责任人")},
                        leadingIcon={AssigneeAvatar(person ?: UserSummary(id,"",state.selectedTaskDetail?.assigneeName ?: "责任人","STAFF"),state,28)},
                        trailingIcon={if(draft.taskId==null)IconButton(onClick={model.toggleDispatchAssignee(id)},enabled=enabled,modifier=Modifier.size(24.dp)) {Text("×")}})
                }

            }
            if(!state.dispatchLoading && state.dispatchMembers.isEmpty())Text("人员列表尚未加载，请检查网络。",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }}
        item {Column {Text("优先级",style=MaterialTheme.typography.labelLarge,modifier=Modifier.inkReadingSurface());Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf("low" to "低","normal" to "普通","high" to "高").forEach {(value,label)->FilterChip(selected=draft.priority==value,onClick={model.changeDispatch(priority=value)},enabled=enabled,label={Text(label,color=taskPriorityColor(value))})}
        }}}
        if(draft.taskId==null) {
            state.labelError?.let {item {Hint(it,true,onRetry=model::loadWorkspaceExtras)}}
            item {MultiLabelPicker(state.labels,draft.labelIds ?: listOfNotNull(draft.labelId?.takeIf {it>0}),enabled,historical=draft.taskId?.let {id->contentTags(state,"task",id,state.tasks.firstOrNull {it.id==id}?.label)}.orEmpty(),onChange=model::changeDispatchLabels)}
        }
        val isNew=draft.taskId==null
        item {TaskTimeCalendar(draft.startDate.orEmpty(),draft.dueDate,enabled) {start,due->
            model.changeDispatch(startDate=start,dueDate=due)
        }}
        item {OutlinedTextField(value=draft.detail,onValueChange={model.changeDispatch(detail=it.take(5000))},enabled=enabled,label={Text("详细说明")},minLines=5,supportingText={Text(modifier=Modifier.inkReadingSurface(),text="${draft.detail.length} / 5000")},modifier=Modifier.fillMaxWidth(),colors=inkFieldColors())}
        state.dispatchError?.let {item {Hint(it,true)}}
        item {Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            BackdropTextButton(onClick={discard=true},enabled=enabled) {Text("放弃填写")}
            Spacer(Modifier.weight(1f))
            ControlButton(onClick=model::createTask,enabled=enabled && !state.dispatchLoading && selected!=null &&
                (!isNew || (!draft.startDate.isNullOrBlank() && draft.dueDate.isNotBlank())),modifier=Modifier.widthIn(min=112.dp)) {Text(if(state.saving)"提交中…" else if(!isNew)"提交修改" else if(needsApproval)"提交审核" else if(selectedIds.any {it!=state.session?.userId})"派发任务" else "创建任务")}
        }}
    }
}
