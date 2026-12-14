package com.projectpandora.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel
import com.projectpandora.app.data.*

@Composable fun RelatedTaskList(state: AppState,model: PandoraViewModel) {
    val me=state.session ?: return
    var query by rememberSaveable(me.server,me.userId,state.taskLabelFilter?.id) {mutableStateOf("")}
    var filter by rememberSaveable(me.server,me.userId,state.taskLabelFilter?.id) {mutableStateOf("all")}
    val prefs=androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("task-pins",0)
    val pinKey=me.server+":"+me.userId
    var pins by remember(pinKey) {mutableStateOf(prefs.getStringSet(pinKey,emptySet()).orEmpty().toSet())}
    fun togglePin(id: Long) {
        val key=id.toString()
        pins=if(key in pins)pins-key else pins+key
        prefs.edit().putStringSet(pinKey,pins).apply()
    }
    var showExample by remember(me.server,me.userId){mutableStateOf(false)}
    val example=roleTaskExample(me.role)
    if(showExample)AlertDialog(onDismissRequest={showExample=false},title={Text("岗位业务示例 · 尚未创建")},text={Column{Text(example.first);Spacer(Modifier.height(12.dp));Text(example.second);Text("仅作为填写参考，确认创建后才会成为真实任务。")}},confirmButton={TextButton(onClick={showExample=false;model.openTaskExample(example.first,example.second)},enabled=!state.saving){Text("使用此示例填写")}},dismissButton={TextButton(onClick={showExample=false}){Text("关闭")}})
    val selectedLabel=state.taskLabelFilter
    val tasks=relatedTasks(state.tasks,me.userId).filter {
        (selectedLabel==null || contentTags(state,"task",it.id,it.label).any {label->label.id==selectedLabel.id}) &&
        personalTaskMatch(it,me.userId,filter) &&
        (query.isBlank() || it.title.contains(query.trim(),true) || it.assigneeName.contains(query.trim(),true))
    }.let {boardOrderedTasks(it)}.sortedWith(compareBy<DispatchTask>{taskBoardDeferred(it)}.thenByDescending{it.id.toString() in pins})
    Column(Modifier.fillMaxSize().padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            SmallBackButton(onClick={model.screen("day")})
            ControlButton(onClick=model::openDispatch,enabled=!state.saving) {Text("创建任务")}
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            Text("与我相关的任务",style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f).inkReadingSurface())
            TextButton(onClick={showExample=true},enabled=!state.saving,contentPadding=PaddingValues(0.dp)){Text("岗位业务示例")}
        }
        OutlinedTextField(query,{query=it},singleLine=true,label={Text("搜索任务或责任人")},modifier=Modifier.fillMaxWidth(),colors=inkFieldColors())
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf("all" to "全部","assigned" to "我负责的","created" to "我创建的").forEach {(key,label)->FilterChip(selected=filter==key,onClick={filter=key},label={Text(label)})}
        }
        if(selectedLabel!=null)InputChip(selected=true,onClick=model::clearTaskLabelFilter,label={Text(selectedLabel.name)},
            trailingIcon={Text("×",Modifier.semantics {contentDescription="清除标签筛选"})})
        if(state.taskLoading)LinearProgressIndicator(Modifier.fillMaxWidth())
        state.taskError?.let {Hint(it,true,onRetry=model::refresh)}
        Text("${tasks.size} 项",style=MaterialTheme.typography.labelSmall,modifier=Modifier.inkReadingSurface())
        if(tasks.isEmpty() && !state.taskLoading)EmptyCard("暂无匹配的任务","只有本人创建或负责的任务会显示在这里。")
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val nameWidth=(maxWidth.value.toInt()-45-112).coerceAtLeast(108)
            Box(Modifier.horizontalScroll(rememberScrollState())) {
            LazyColumn(Modifier.width((767+nameWidth).dp).fillMaxHeight(),contentPadding=PaddingValues(bottom=24.dp)) {
                item {Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical=12.dp)) {
                    TaskCell("置顶",45);TaskCell("任务名称",nameWidth);TaskCell("截止时间",112);TaskCell("优先级",110);TaskCell("完成情况",110);TaskCell("进度备注",230);TaskCell("负责人",160)
                }}
                items(tasks,key={it.id}) {task->
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).clickable(enabled=!state.saving) {model.openTask(task.id)}.padding(vertical=14.dp)) {
                        Box(Modifier.width(45.dp)) {
                            val pinned=task.id.toString() in pins
                            ControlTextButton(onClick={togglePin(task.id)},contentPadding=PaddingValues(0.dp),
                                modifier=Modifier.semantics {contentDescription=(if(pinned)"取消置顶：" else "置顶：")+task.title}) {
                                Text(if(pinned)"★" else "☆")
                            }
                        };Column(Modifier.width(nameWidth.dp)) {TaskCell(taskDisplayTitle(task)+"\n#${task.id} · 创建人：${task.creatorName}",nameWidth);CompactLabelRow(contentTags(state,"task",task.id,task.label),Modifier.padding(start=8.dp,top=4.dp,end=8.dp),compact=true,onClick=if(state.saving)null else model::openTaskLabel)};TaskCell(dueLabel(task.dueAt).replace(" ","\n"),112)
                        Box(Modifier.width(110.dp).padding(horizontal=8.dp)) {TaskPriorityText(task.priority,onLabel=false)}
                        TaskCell(taskFeedbackLabel(task),110);TaskCell(task.progressNote.ifBlank {"暂无进度说明"},230);TaskCell(task.assigneeName,160)
                    }}
                    HorizontalDivider()
                }
                }
            }
        }
    }
}
@Composable private fun TaskCell(text: String,width: Int) {Text(text,modifier=Modifier.width(width.dp).padding(horizontal=8.dp),style=MaterialTheme.typography.bodySmall,maxLines=2,overflow=TextOverflow.Ellipsis)}
