package com.projectpandora.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import com.projectpandora.app.R
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel
import com.projectpandora.app.BuildConfig
import com.projectpandora.app.data.*

@Composable fun HomeScreen(state: AppState,model: PandoraViewModel,onExpandedChange: (Boolean)->Unit={}) {
    var selectedPanel by remember {mutableStateOf<String?>(null)}
    DisposableEffect(selectedPanel) {onExpandedChange(selectedPanel!=null);onDispose {onExpandedChange(false)}}
    var selectedCompanyId by remember {mutableStateOf<Long?>(null)}
    var showCompanyExamples by remember {mutableStateOf(false)}
    val companyExamples=state.developmentPreview || (BuildConfig.DEBUG && showCompanyExamples)
    val company=if(companyExamples)CompanyPriorityExamples.items else state.panels?.companyImportant.orEmpty().sortedBy {it.sortOrder}
    val board=taskBoardTasks(state.tasks,state.session?.userId)
    val dispatch=board.map {PanelItem(it.id,it.title,null,null)}
    var tagging by remember {mutableStateOf<Pair<String,Long>?>(null)}
    var chosen by remember {mutableStateOf<List<Long>>(emptyList())}
    fun tags(kind: String,id: Long,fallback: WorkLabel?=null)=state.contentLabels.firstOrNull {it.kind==kind && it.contentId==id}?.labels ?: listOfNotNull(fallback)
    fun pick(kind: String,id: Long,fallback: WorkLabel?=null) {chosen=tags(kind,id,fallback).map {it.id};tagging=kind to id}
    tagging?.let {target->AlertDialog(onDismissRequest={tagging=null},title={Text("选择事项标签（可多选）")},text={Column(Modifier.heightIn(max=360.dp).verticalScroll(rememberScrollState())) {
        state.contentLabelError?.let {Hint(it,true)}
        if(state.labels.isEmpty())Text("暂无标签，请先由创始人维护品牌标签。")
        state.labels.forEach {label->Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {Checkbox(checked=label.id in chosen,onCheckedChange={checked->chosen=if(checked)chosen+label.id else chosen-label.id});Box(Modifier.padding(end=8.dp).size(width=5.dp,height=20.dp).background(labelColor(label),MaterialTheme.shapes.small));Text(label.name)}}
        val inactive=chosen.filter {id->state.labels.none {it.id==id}}
        if(inactive.isNotEmpty())ControlTextButton(onClick={chosen=chosen-inactive.toSet()},enabled=!state.saving) {Text("移除已停用的标签（${inactive.size}）")}
    }},confirmButton={ControlTextButton(onClick={model.saveContentLabels(target.first,target.second,chosen);tagging=null},enabled=!state.saving && state.contentLabelError==null) {Text("保存")}},dismissButton={ControlTextButton(onClick={tagging=null}) {Text("取消")}})}
    AnimatedContent(targetState=selectedPanel,transitionSpec={overviewTransition(if((targetState ?: initialState)=="公司十大事")TransformOrigin(0f,0f) else TransformOrigin(0f,1f))},label="overview-tile-expand") {panel->
    if(panel=="任务看板") {
        androidx.activity.compose.BackHandler {selectedPanel=null}
        val assigned=board
        LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp),
            contentPadding=PaddingValues(start=20.dp,end=20.dp,top=4.dp,bottom=28.dp)) {
            item {Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                SmallBackButton(onClick={selectedPanel=null},enabled=!state.saving)
                Spacer(Modifier.weight(1f))
                Text("共 ${assigned.size} 项",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())
            }}
            item {Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text("任务看板",style=MaterialTheme.typography.titleLarge,modifier=Modifier.inkReadingSurface())
                Text("未完成且未逾期优先，已完成或已逾期置后",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())
            }}
            if(assigned.isEmpty())item {EmptyCard("暂无相关任务","我创建或我负责的任务会显示在这里。")}
            listOf(false,true).forEach {deferred->
            val group=assigned.filter{taskBoardDeferred(it)==deferred}
            item {Text(if(deferred)"已完成 / 已逾期 · ${group.size} 项" else "未完成且未逾期 · ${group.size} 项",style=MaterialTheme.typography.titleSmall,modifier=Modifier.inkReadingSurface())}
            if(group.isEmpty())item{Text(if(deferred)"暂无已完成或已逾期任务" else "暂无未完成且未逾期任务",style=MaterialTheme.typography.bodySmall,modifier=Modifier.inkReadingSurface())}
            group.forEach {task->item(key=task.id) {
                TaskBoardCard(task,!state.saving,contentTags(state,"task",task.id,task.label),
                    onLabelClick=if(state.saving)null else model::openTaskLabel) {model.openTask(task.id)}
            }}
            }
        }
    } else if(panel!=null) {
        PriorityScreen(state,model,panel=="公司十大事",initialSelectedId=if(panel=="公司十大事")selectedCompanyId else null,companyExamples=companyExamples) {selectedPanel=null}
    } else {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(top=4.dp,bottom=12.dp)) {
            state.workspaceError?.let {item {Hint(it,true)}}
            item {Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                OverviewTile("事件纪",if(companyExamples)"组织重点 · 示例" else "组织重点",company.size,Modifier.weight(1f),onOpen={selectedCompanyId=null;selectedPanel="公司十大事"}) {
                    if(state.loading)LinearProgressIndicator(Modifier.fillMaxWidth())
                    if(state.panelError!=null)Text("读取失败，请刷新",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
                    if(company.isEmpty()) {
                        OverviewEmpty("尚未发布重点事项")
                        if(BuildConfig.DEBUG && !state.loading)ControlTextButton(onClick={showCompanyExamples=true},contentPadding=PaddingValues(0.dp)) {Text("查看示例",style=MaterialTheme.typography.labelSmall)}
                    }
                    company.take(2).forEachIndexed {index,entry->CompanyDepthCard(entry,index,compact=true,centerTitle=true) {selectedCompanyId=entry.id;selectedPanel="公司十大事"}}
                }
                OverviewTile("任务看板","工作安排",dispatch.size,Modifier.weight(1f),onOpen={selectedPanel="任务看板"}) {
                    if(dispatch.isEmpty())OverviewEmpty(if(state.taskLoading)"正在读取任务…" else "暂无派发任务")
                    dispatch.take(2).forEachIndexed {index,entry->
                        val task=state.tasks.firstOrNull {it.id==entry.id}
                        CompanyDepthCard(entry,index,compact=true,labels=tags("task",entry.id,task?.label),onLabels=null,onLabelClick=if(state.saving)null else model::openTaskLabel) {model.openTask(entry.id)}
                    }
                }
            }}
            if(state.developmentPreview)item {BusinessHomeReminders()}
            item {DailyTodos(state)}
        }
    }
    }
    }
}
@Composable private fun OverviewEmpty(text: String) {
    Text(text,modifier=Modifier.padding(top=8.dp),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
}
@Composable private fun OverviewTile(title: String,subtitle: String,count: Int,modifier: Modifier,onOpen: ()->Unit,content: @Composable ColumnScope.()->Unit) {
    Surface(color=MaterialTheme.colorScheme.surface,shape=MaterialTheme.shapes.medium,
        border=BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.12f)),modifier=modifier.fillMaxHeight()) {
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth()) {
                val width=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.coerceAtMost(600)
                val scale=androidx.compose.ui.platform.LocalDensity.current.fontScale
                if((width-52)/2-20<128*scale)Column {
                    Text(title,style=MaterialTheme.typography.titleSmall)
                    ControlTextButton(onClick=onOpen,contentPadding=PaddingValues(horizontal=0.dp)) {Text("查看全部 ›",style=MaterialTheme.typography.labelSmall)}
                } else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(title,style=MaterialTheme.typography.titleSmall,modifier=Modifier.weight(1f))
                    ControlTextButton(onClick=onOpen,contentPadding=PaddingValues(horizontal=2.dp)) {Text("查看全部 ›",style=MaterialTheme.typography.labelSmall)}
                }
            }
            Text("$subtitle · $count 项",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,minLines=2,maxLines=2,overflow=TextOverflow.Ellipsis)
            Column(verticalArrangement=Arrangement.spacedBy(6.dp),content=content)
        }
    }
}

@Composable fun TaskSummary(task: DispatchTask,enabled: Boolean,tags: List<WorkLabel> = emptyList(),onLabelClick: ((WorkLabel)->Unit)?=null,onClick: ()->Unit) {
    Surface(onClick=onClick,enabled=enabled,color=MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.onSurface,shape=MaterialTheme.shapes.small,modifier=Modifier.fillMaxWidth()) {
        Row(Modifier.padding(vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                taskReviewLabel(task.reviewStatus)?.let {Text(it,style=MaterialTheme.typography.labelSmall)}
                Text(task.title,style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {TaskPriorityText(task.priority,onLabel=false);Text("${task.assigneeName} · ${taskFeedbackLabel(task)}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                CompactLabelRow(tags,compact=true,onClick=onLabelClick)
            }
        }
    }
    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
}

@Composable private fun TaskBoardCard(task: DispatchTask,enabled: Boolean,tags: List<WorkLabel>,onLabelClick: ((WorkLabel)->Unit)?,onClick: ()->Unit) {
    Surface(onClick=onClick,enabled=enabled,color=MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.onSurface,
        shape=MaterialTheme.shapes.medium,border=BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.22f)),
        shadowElevation=1.dp,modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.Top) {
                Box(Modifier.padding(top=4.dp).size(width=3.dp,height=16.dp).background(taskPriorityColor(task.priority),MaterialTheme.shapes.small))
                Text(task.title,style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f),maxLines=3,overflow=TextOverflow.Ellipsis)
                Surface(color=taskStateColor(task),contentColor=androidx.compose.ui.graphics.Color(0xFF172D33),shape=MaterialTheme.shapes.small) {
                    Text(taskFeedbackLabel(task),modifier=Modifier.widthIn(max=96.dp).padding(horizontal=7.dp,vertical=4.dp),style=MaterialTheme.typography.labelSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                }
            }
            TaskPriorityText(task.priority,onLabel=false)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.console_calendar),null,modifier=Modifier.size(17.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
                Text("截止时间：${dueLabel(task.dueAt)}",style=MaterialTheme.typography.bodySmall,modifier=Modifier.weight(1f))
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.Top) {
                Icon(painterResource(R.drawable.console_person),null,modifier=Modifier.size(17.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
                Text("责任人：${task.assigneeName}",style=MaterialTheme.typography.bodySmall,modifier=Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                CompactLabelRow(tags,Modifier.weight(1f),compact=true,scrollable=true,onClick=onLabelClick)
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(20.dp))
            }
        }
    }
}

@Composable internal fun taskStateColor(task: DispatchTask)=when(taskDisplayState(task)) {
 "overdue"->androidx.compose.ui.graphics.Color(0xFFF3AAA5)
 "done"->androidx.compose.ui.graphics.Color(0xFFB4D6B0)
 "doing"->androidx.compose.ui.graphics.Color(0xFFF1D574)
 else->androidx.compose.ui.graphics.Color.White
}
