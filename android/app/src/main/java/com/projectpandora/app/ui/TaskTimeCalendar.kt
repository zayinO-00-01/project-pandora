package com.projectpandora.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.projectpandora.app.data.TaskDispatchValidation
import com.projectpandora.app.data.today
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

internal fun taskTimeSelectionError(candidate: LocalDateTime,isStart: Boolean,start: LocalDateTime?,due: LocalDateTime?,minimum: LocalDateTime): String? = when {
    isStart && due!=null && candidate>due -> "开始时间不能晚于截止时间"
    !isStart && candidate<minimum -> "截止时间不能早于当前时间"
    !isStart && start!=null && candidate<start -> "截止时间不能早于开始时间"
    else -> null
}

private val TaskTimeFormat=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")

internal fun taskTimeRangeAfterSelection(startValue: String,dueValue: String,chosen: LocalDateTime,editingStart: Boolean?=null): Pair<String,String> =
    if(editingStart ?: (TaskDispatchValidation.localTime(startValue)==null))chosen.format(TaskTimeFormat) to dueValue
    else startValue to chosen.format(TaskTimeFormat)

/** Confirm the first date/time as the start; subsequent selections set the deadline. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun TaskTimeCalendar(startValue: String,dueValue: String,enabled: Boolean,allowPast: Boolean=false,endLabel: String="截止",onChange: (String,String)->Unit) {
    val start=TaskDispatchValidation.localTime(startValue)
    val due=TaskDispatchValidation.localTime(dueValue)
    var visibleDate by rememberSaveable {mutableStateOf((start?.toLocalDate() ?: today()).toString())}
    var pendingDate by rememberSaveable {mutableStateOf<String?>(null)}
    var deletingDate by rememberSaveable {mutableStateOf<String?>(null)}
    var editingStart by rememberSaveable {mutableStateOf<Boolean?>(null)}
    val choosingStart=editingStart ?: (start==null)
    val visible=LocalDate.parse(visibleDate)
    val weeks=(visible.withDayOfMonth(1).dayOfWeek.value%7+visible.lengthOfMonth()+6)/7
    val rowHeight=if(start!=null || due!=null)96 else 64
    val nowMinimum=currentDeadlineMinimum()
    val minimum=if(allowPast)LocalDateTime.of(2000,1,1,0,0) else nowMinimum
    val earliestDue=maxOf(minimum,start ?: minimum)
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(if(editingStart==null)"选择开始/${endLabel}时间" else "选择${if(choosingStart)"开始" else endLabel}时间",modifier=Modifier.inkReadingSurface(),style=MaterialTheme.typography.titleMedium)
        WorkspaceCalendar(LocalDate.parse(visibleDate),onDate={date->
            if(enabled) {visibleDate=date.toString();pendingDate=date.toString()}
        },compact=true,gridHeight=(weeks*rowHeight*LocalDensity.current.fontScale.coerceAtLeast(1f)).dp,dateSelectable={date->enabled && if(choosingStart)due==null || date<=due.toLocalDate() else date>=earliestDue.toLocalDate()}) {date->
            val marks=listOf("起" to start,"止" to due).filter {it.second?.toLocalDate()==date}
            if(marks.isNotEmpty())Text(
                marks.joinToString("\n") {(label,time)->"$label ${time!!.format(DateTimeFormatter.ofPattern("HH:mm"))}"},
                modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).inkReadingSurface()
                    .clickable(enabled=enabled,onClickLabel="调整起止时间") {deletingDate=date.toString()}
                    .semantics {contentDescription=marks.joinToString("，") {(label,time)->"$label $time"}+"，点击调整"}
                    .wrapContentHeight(Alignment.CenterVertically),
                textAlign=TextAlign.Center,style=MaterialTheme.typography.labelSmall.copy(fontSize=11.sp,lineHeight=16.sp),
                color=MaterialTheme.colorScheme.secondary)
        }
    }
    deletingDate?.let {date->
        AlertDialog(onDismissRequest={deletingDate=null},title={Text("调整起止时间")},
            text={Column {
                if(start?.toLocalDate()?.toString()==date)ControlTextButton(onClick={editingStart=true;deletingDate=null}) {Text("修改开始时间")}
                if(due?.toLocalDate()?.toString()==date)ControlTextButton(onClick={editingStart=false;deletingDate=null}) {Text("修改${endLabel}时间")}
                if(start?.toLocalDate()?.toString()==date)ControlTextButton(onClick={onChange("","");deletingDate=null}) {Text("删除开始时间")}
                if(due?.toLocalDate()?.toString()==date)ControlTextButton(onClick={onChange(startValue,"");deletingDate=null}) {Text("删除截止时间")}
            }},
            confirmButton={ControlTextButton(onClick={deletingDate=null}) {Text("取消")}})
    }
    pendingDate?.let {dayText->
        val day=LocalDate.parse(dayText)
        val original=if(choosingStart)start else due
        val proposed=day.atTime(original?.toLocalTime() ?: if(choosingStart)LocalTime.of(9,0) else LocalTime.of(18,0))
        val initial=when {
            !choosingStart && day==earliestDue.toLocalDate() && proposed<earliestDue -> earliestDue
            choosingStart && due!=null && day==due.toLocalDate() && proposed>due -> due
            else -> proposed
        }
        var hour by rememberSaveable(dayText,choosingStart) {mutableIntStateOf(initial.hour)}
        var minute by rememberSaveable(dayText,choosingStart) {mutableIntStateOf(initial.minute)}
        val chosen=day.atTime(hour,minute)
        val error=taskTimeSelectionError(chosen,choosingStart,start,due,minimum)
        ModalBottomSheet(onDismissRequest={pendingDate=null},containerColor=MaterialTheme.colorScheme.surface,
            sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=20.dp).padding(bottom=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("${if(choosingStart)"开始" else "截止"}时刻",style=MaterialTheme.typography.titleMedium)
                Text(day.toString(),style=MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    TimeWheel(hour,23,"小时",Modifier.weight(1f)) {hour=it}
                    Text(":",style=MaterialTheme.typography.titleLarge)
                    TimeWheel(minute,59,"分钟",Modifier.weight(1f)) {minute=it}
                }
                error?.let {Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                    ControlTextButton(onClick={pendingDate=null}) {Text("取消")}
                    Spacer(Modifier.width(12.dp))
                    ControlButton(onClick={
                        if(taskTimeSelectionError(chosen,choosingStart,start,due,if(allowPast)minimum else TaskDispatchValidation.earliestDeadlineMinute())==null) {
                            val (newStart,newDue)=taskTimeRangeAfterSelection(startValue,dueValue,chosen,choosingStart)
                            onChange(newStart,newDue)
                            pendingDate=null;editingStart=null
                        }
                    },enabled=enabled && error==null) {Text("确定")}
                }
            }
        }
    }
}
