package com.projectpandora.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel
import com.projectpandora.app.data.*
import java.time.LocalDate
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription

@OptIn(ExperimentalLayoutApi::class)
@Composable fun LogCard(log: WorkLog, busy: Boolean, onEdit: ()->Unit,showDate: Boolean=true,tags: List<WorkLabel> = listOfNotNull(log.label)) {
    Surface(onClick=onEdit,enabled=!busy,color=androidx.compose.ui.graphics.Color.Transparent,modifier=Modifier.fillMaxWidth().inkReadingSurface()) {Column(Modifier.padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FlowRow(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                if(showDate)Text(logDateLabel(log.logDate,log.endDate),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text(timestamp(log.updatedAt).substringAfter(' '),style=MaterialTheme.typography.labelSmall,modifier=Modifier.semantics {contentDescription="更新时间 ${timestamp(log.updatedAt)}"},color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(log.status=="draft")Text("草稿 · 仅自己可见",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,"查看日志",modifier=Modifier.size(16.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("创建时间  ${timestamp(log.createdAt)}",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Text("最近修改  ${timestamp(log.updatedAt)}",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(!showDate && log.isMultiDay())Text(logDateLabel(log.logDate,log.endDate),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
        val (summary,detail)=recordPreview(log.content)
        Text(summary,style=MaterialTheme.typography.bodyLarge.copy(fontSize=15.sp,lineHeight=24.sp,fontWeight=FontWeight.Medium,lineBreak=androidx.compose.ui.text.style.LineBreak.Heading),maxLines=2,overflow=TextOverflow.Ellipsis)
        val nextStep=detail.indexOf("下一步")
        val preview=if(nextStep>=0)detail.substring(0,nextStep).trim() else detail
        if(preview.isNotEmpty())Text(preview,style=MaterialTheme.typography.bodySmall.copy(lineHeight=18.sp),maxLines=2,overflow=TextOverflow.Ellipsis,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(nextStep>=0)Text(detail.substring(nextStep).trim(),style=MaterialTheme.typography.bodySmall.copy(lineHeight=18.sp),maxLines=1,overflow=TextOverflow.Ellipsis,color=MaterialTheme.colorScheme.onSurfaceVariant)
        CompactLabelRow(tags,compact=true)

    }}
}
@Composable fun LogsScreen(state: AppState, model: PandoraViewModel, allDates: Boolean, onToggleDates: ()->Unit, dayOnly: Boolean=false) {
    val logs=if(!dayOnly && allDates)state.logs else state.logs.filter {it.covers(state.selectedDate)}
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=24.dp),contentPadding=PaddingValues(top=4.dp,bottom=32.dp)) {
        item {Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                if(!dayOnly && allDates)Text("全部记录 · ${logs.size} 条",modifier=Modifier.inkReadingSurface().padding(vertical=14.dp),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                else Text(state.selectedDate,modifier=Modifier.inkReadingSurface().padding(vertical=14.dp),style=MaterialTheme.typography.labelMedium)
                if(!dayOnly)BackdropTextButton(onClick=onToggleDates,enabled=!state.saving) {Text(if(allDates)"日志月历" else "全部记录",style=MaterialTheme.typography.labelMedium)}
            }
            if(dayOnly)Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                ControlOutlinedButton(onClick={model.selectDate(LocalDate.parse(state.selectedDate).minusDays(1).toString())}) {Text("← 前一天")}

            }
            state.logError?.let {Hint("读取失败：$it\n下面可能是上次成功读取的记录，请刷新。",true)}
            if(state.loading)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(state.checkingIntegrity)Hint("正在校验日志连接，请稍候。")
            HorizontalDivider(color=MaterialTheme.colorScheme.onSurface,thickness=1.dp)
        }}
        if(!dayOnly && !allDates) {
            item {LogCalendar(state,model)}
            val date=LocalDate.parse(state.selectedDate)
            holidayLabel(date)?.let {label->item {Text(label,modifier=Modifier.inkReadingSurface(),color=MaterialTheme.colorScheme.secondary)}}
            item {Text("当天日志 · ${logs.size} 条",style=MaterialTheme.typography.titleMedium,modifier=Modifier.inkReadingSurface().padding(top=12.dp))}
        }
        if(logs.isEmpty() && !state.loading && state.logError==null)item {
            if(dayOnly)EmptyCard("还没有工作记录","换个日期看看，或去日志页记录工作。")
            else Column(Modifier.fillMaxWidth().padding(top=48.dp,bottom=32.dp).inkReadingSurface(),verticalArrangement=Arrangement.Top) {
                Text(if(allDates)"从第一条记录开始" else "这一天，还没有记录。",style=MaterialTheme.typography.titleLarge.copy(fontWeight=FontWeight.Medium))
                Spacer(Modifier.height(12.dp))
                Text("留下完成的事、遇到的问题与下一步。\n草稿仅自己可见。",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val ordered=logs.sortedWith(compareByDescending<WorkLog> {it.logDate}.thenByDescending {it.updatedAt})
        ordered.groupBy {it.logDate.take(7)}.forEach {(month,monthLogs)->
            item(key="month-$month") {Text(month.replace("-"," / "),modifier=Modifier.inkReadingSurface().padding(top=16.dp,bottom=4.dp),style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
            items(monthLogs.groupBy {it.logDate}.entries.toList(),key={it.key}) {(logDate,entries)->
                Row(Modifier.fillMaxWidth().padding(top=8.dp,bottom=16.dp).inkReadingSurface(),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    Surface(modifier=Modifier.width(52.dp).heightIn(min=76.dp),shape=MaterialTheme.shapes.small,
                        color=androidx.compose.ui.graphics.Color.Transparent) {
                        Column(Modifier.padding(horizontal=3.dp,vertical=8.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally,
                            verticalArrangement=Arrangement.spacedBy(4.dp,androidx.compose.ui.Alignment.CenterVertically)) {
                            val date=runCatching {LocalDate.parse(logDate)}.getOrNull()
                            Text(date?.dayOfMonth?.toString() ?: "—",style=MaterialTheme.typography.headlineMedium.copy(fontSize=30.sp,lineHeight=34.sp),
                                fontFamily=androidx.compose.ui.text.font.FontFamily.Serif,fontWeight=FontWeight.Normal,
                                textAlign=androidx.compose.ui.text.style.TextAlign.Center,maxLines=1)
                            Text(date?.let {listOf("周一","周二","周三","周四","周五","周六","周日")[it.dayOfWeek.value-1]} ?: logDate,
                                style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign=androidx.compose.ui.text.style.TextAlign.Center,maxLines=1)
                        }
                    }
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {entries.forEach {log->LogCard(log,state.saving,{model.edit(log)},showDate=false,tags=contentTags(state,"log",log.id,log.label))}}
                }
            }
        }

    }
}
@Composable fun EditorScreen(state: AppState, model: PandoraViewModel) {
    val editor=state.editor ?: return
    val source=state.logs.firstOrNull {it.id==editor.logId}
    val editorState=logEditorState(editor,state.logs,state.logsLoaded,state.logError!=null)
    val readOnly=editorState!="editable"
    var discard by remember {mutableStateOf(false)}
    var more by remember {mutableStateOf(false)}
    BackHandler {if(!state.saving)model.closeLogEditor()}
    if(discard)AlertDialog(modifier=Modifier.panelOutline(MaterialTheme.shapes.extraLarge),containerColor=MaterialTheme.colorScheme.surface,onDismissRequest={discard=false},title={Text("放弃这次修改？")},text={Text("未保存内容会被清除，服务器里的日志不会改变。")},confirmButton={ControlTextButton(onClick={discard=false;model.discardEditor()}) {Text("放弃修改")}},dismissButton={ControlTextButton(onClick={discard=false}) {Text("继续编辑")}})
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().inkReadingSurface().padding(horizontal=20.dp,vertical=8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            SmallBackButton(onClick=model::closeLogEditor,enabled=!state.saving)
            Text(if(readOnly)"查看工作日志" else if(editor.logId==null)"新建工作日志" else "编辑工作日志",style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
            Box {
                IconButton(onClick={more=true},enabled=!state.saving) {Text("⋯",style=MaterialTheme.typography.titleLarge)}
                DropdownMenu(expanded=more,onDismissRequest={more=false}) {
                    DropdownMenuItem(text={Text("放弃修改")},onClick={more=false;discard=true},enabled=!readOnly)
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(16.dp,androidx.compose.ui.Alignment.CenterVertically),contentPadding=PaddingValues(20.dp)) {

            when(editorState) {
                "expired"->item {Hint("已超过创建后 24 小时，只能查看。")}
                "loading"->item {LinearProgressIndicator(Modifier.fillMaxWidth())}
                "unavailable"->item {Hint("暂时无法读取原日志，本机内容仍在。",true,onRetry=model::refresh)}
                "missing"->item {Hint("服务器未返回原日志，本机内容仍在。",true,onRetry=model::refresh)}
                "changed"->item {Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Hint("日志已有更新。请对照服务器内容，再决定使用哪个版本。")
                    Text("服务器内容：${source?.content.orEmpty()}",style=MaterialTheme.typography.bodyMedium,modifier=Modifier.inkReadingSurface())
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        ControlTextButton(onClick={model.reconcileLogEditor(true)}) {Text("使用服务器内容")}
                        ControlTextButton(onClick={model.reconcileLogEditor(false)}) {Text("保留本机内容")}
                    }
                }}
            }
            source?.let {saved->
                item {Text("创建时间  ${timestamp(saved.createdAt)}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())}
                item {Text("最近修改  ${timestamp(saved.updatedAt)}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())}
            }
            item {LogDayButton(editor.date,editor.endDate,!state.saving && !readOnly && editor.logId==null,state.logs) {model.changeEditor(date=it)}}
            if(editor.logId==null && editor.date!=today().toString())item {Hint("每天仅一篇，草稿也占用当天名额；创建后 24 小时内可修改，保存后日期固定。")}
            state.workspaceError?.let {item {Hint("标签读取失败：$it",true)}}
            item {OutlinedTextField(value=editor.content,onValueChange={if(it.length<=5000)model.changeEditor(content=it)},readOnly=readOnly,label={Text(if(editorState=="changed")"本机内容" else "工作记录")},placeholder={Text("今天完成了什么？遇到哪些问题？下一步准备做什么？")},enabled=!state.saving,modifier=Modifier.fillMaxWidth().heightIn(min=270.dp),minLines=6,supportingText={Text(modifier=Modifier.inkReadingSurface(),text="${editor.content.length} / 5000")},colors=inkFieldColors())}
            if(!readOnly && state.developmentPreview)item {key(state.session?.userId,editor.logId,editor.date) {BusinessLogAssociation()}}
            if(!readOnly)state.labelError?.let {item {Hint(it,true,onRetry=model::loadWorkspaceExtras)}}
            if(!readOnly)item {
                val displayedLabels=editor.labelIds ?: if(editor.labelId!=null)listOfNotNull(editor.labelId.takeIf {it>0})
                    else source?.let {contentTags(state,"log",it.id,it.label).map {tag->tag.id}}.orEmpty()
                MultiLabelPicker(state.labels,displayedLabels,!state.saving,historical=source?.let {contentTags(state,"log",it.id,it.label)}.orEmpty(),onChange=model::changeLogLabels)
            }

            state.editorError?.let {item {Hint(it,true)}}
            item {
                val submitted=editor.status=="submitted" || source?.status=="submitted"
                Row(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp,androidx.compose.ui.Alignment.End)) {
                    if(!readOnly) {
                        if(!submitted)ControlTextButton(onClick={model.save("draft")},enabled=!state.saving,contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp)) {LogActionLabel("存草稿")}
                        ControlButton(onClick={model.save("submitted")},enabled=!state.saving && !state.checkingIntegrity,contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp)) {LogActionLabel(if(state.saving)"保存中…" else if(submitted)"保存修改" else "提交日志")}
                    }
                }
            }
        }
    }
}


@Composable private fun LogActionLabel(text: String) {
    Text(text,style=MaterialTheme.typography.labelLarge,maxLines=1,softWrap=false,overflow=TextOverflow.Ellipsis)
}
