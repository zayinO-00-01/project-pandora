package com.projectpandora.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.projectpandora.app.data.*
import java.time.LocalDate
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.ui.text.font.FontWeight

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun WorkspaceCalendar(
    selected: LocalDate,
    onDate: (LocalDate)->Unit,
    mode: String="month",
    onMode: ((String)->Unit)?=null,
    gridHeight: androidx.compose.ui.unit.Dp?=null,
    monthGridHeight: androidx.compose.ui.unit.Dp?=null,
    onResizeToggle: (() -> Unit)?=null,
    drag: CalendarItemDrag?=null,
    compact: Boolean=false,
    resetOnEnter: Boolean=false,
    dateSelectable: (LocalDate)->Boolean={true},
    dayContent: @Composable (LocalDate)->Unit
) {
    var entered by rememberSaveable {mutableStateOf(false)}
    LaunchedEffect(Unit) {if(resetOnEnter && !entered) {entered=true;onDate(today())}}
    var showDateJump by rememberSaveable {mutableStateOf(false)}
    val dates=if(mode=="week") {val first=selected.minusDays((selected.dayOfWeek.value%7).toLong());(0..6).map {first.plusDays(it.toLong())}} else periodDates(selected,mode)
    val weekdays=listOf("日","一","二","三","四","五","六")
    val unit=when(mode) {"week"->"周";"day"->"天";else->"月"}
    fun navigate(amount: Long) {
        onDate(when(mode) {"week"->selected.plusWeeks(amount);"day"->selected.plusDays(amount);else->selected.plusMonths(amount)})
    }
    val feedback=LocalControlFeedback.current
    val weekCount=(selected.withDayOfMonth(1).dayOfWeek.value%7+selected.lengthOfMonth()+6)/7
    val baseRowHeight=monthGridHeight?.value?.div(weekCount) ?: (64f*LocalDensity.current.fontScale.coerceAtLeast(1f))
    val normalHeight=baseRowHeight*weekCount
    val height=gridHeight?.value ?: if(mode=="week")baseRowHeight else normalHeight
    val calendarRowHeight=maxOf(baseRowHeight,height/weekCount).dp
    val collapse=((normalHeight-height)/(normalHeight-baseRowHeight)).coerceIn(0f,1f)
    val density=LocalDensity.current
    val monthDates=periodDates(selected,"month")
    val gridStart=monthDates.first().minusDays((monthDates.first().dayOfWeek.value%7).toLong())
    val padded=List(weekCount*7) {gridStart.plusDays(it.toLong())}
    val selectedRow=padded.indexOf(selected)/7
    LoadHolidaySchedules((padded.map {it.year}+(selected.year+1)).toSet())
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if(onMode!=null)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
            SingleChoiceSegmentedButtonRow(Modifier.width(180.dp)) {
                listOf("month" to "月","week" to "周","day" to "日").forEachIndexed {index,(key,label)->
                    SegmentedButton(selected=mode==key,onClick={feedback();onMode(key)},
                        shape=SegmentedButtonDefaults.itemShape(index,3),modifier=Modifier.height(36.dp).semantics {contentDescription="${label}视图"},
                        icon={},border=androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.18f)),
                        colors=SegmentedButtonDefaults.colors(activeContainerColor=MaterialTheme.colorScheme.primary,activeContentColor=MaterialTheme.colorScheme.onPrimary,inactiveContainerColor=MaterialTheme.colorScheme.surface,inactiveContentColor=MaterialTheme.colorScheme.onSurface)) {
                        Text(label,style=MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().inkReadingSurface(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            IconButton(onClick={feedback();navigate(-1)}) {Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft,"上一$unit")}
            val heading="${selected.year}年${selected.monthValue}月"
            Box(Modifier.weight(1f).heightIn(min=48.dp).clickable(role=Role.Button,onClickLabel="选择年月") {feedback();showDateJump=true}
                .semantics {contentDescription="$heading，选择年月"},contentAlignment=androidx.compose.ui.Alignment.Center) {
                Text("$heading ▾",style=MaterialTheme.typography.titleMedium)
            }
            IconButton(onClick={feedback();navigate(1)}) {Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,"下一$unit")}
        }
        if(mode!="day")Column(Modifier.fillMaxWidth()) {
            Row(Modifier.inkReadingSurface()) {weekdays.forEach {Text(it,modifier=Modifier.weight(1f).padding(vertical=8.dp),textAlign=androidx.compose.ui.text.style.TextAlign.Center,style=MaterialTheme.typography.labelMedium.copy(fontWeight=FontWeight.Medium),color=MaterialTheme.colorScheme.onSurfaceVariant)}}
            Box(Modifier.fillMaxWidth().height(height.dp).clipToBounds()) {
            // Measure every month row before clipping to the selected week.
            Column(Modifier.offset {IntOffset(0,(-selectedRow*baseRowHeight*collapse*density.density).roundToInt())}.wrapContentHeight(androidx.compose.ui.Alignment.Top,unbounded=true)) {
                padded.chunked(7).forEach {week->
                    Row(Modifier.fillMaxWidth()) {
                        week.forEach {date->
                            val festival=remember(date) {festivalName(date)}
                            val target=if(drag==null)Modifier else {
                                DisposableEffect(drag,date) {onDispose {drag.cells.remove(date)}}
                                Modifier.onGloballyPositioned {drag.cells[date]=it.boundsInRoot()}
                            }
                            Column(Modifier.weight(1f).height(calendarRowHeight).then(target).background(when(date) {
                                drag?.hover->MaterialTheme.colorScheme.secondaryContainer
                                else->androidx.compose.ui.graphics.Color.Transparent
                            },MaterialTheme.shapes.small),
                                horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(1.dp)) {
                                Column(Modifier.fillMaxWidth().clickable(enabled=dateSelectable(date),role=Role.Button,onClickLabel="查看当天安排") {feedback();onDate(date)}
                                    .semantics(mergeDescendants=true) {
                                        this.selected=date==selected
                                        contentDescription=listOfNotNull(date.toString(),festival,holidayScheduleLabel(date)).distinct().joinToString("，")
                                    },horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {
                                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {CalendarDateNumber(date,date==selected);HolidayBadge(date)}
                                    if(festival!=null)Text(festival,maxLines=1,overflow=TextOverflow.Ellipsis,
                                        style=MaterialTheme.typography.labelSmall.copy(fontSize=9.sp,lineHeight=11.sp),color=MaterialTheme.colorScheme.secondary)
                                }
                                Column(Modifier.fillMaxWidth().padding(horizontal=2.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {dayContent(date)}
                            }
                        }
                    }
                }
            }
            }
            if(onResizeToggle!=null)Box(Modifier.fillMaxWidth().height(28.dp).semantics {
                contentDescription="调整日历大小"
            }.clickable(onClick=onResizeToggle),contentAlignment=androidx.compose.ui.Alignment.Center) {
                Box(Modifier.size(width=36.dp,height=4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.5f),MaterialTheme.shapes.small))
            }
        }
    }
    if(showDateJump)CalendarJumpDialog(selected,{showDateJump=false}) {onDate(it);showDateJump=false}
}

@Composable private fun CalendarDateNumber(date: LocalDate,selected: Boolean) {
    val colors=MaterialTheme.colorScheme
    Box(Modifier.size(30.dp).background(if(selected)colors.secondary else androidx.compose.ui.graphics.Color.Transparent,androidx.compose.foundation.shape.CircleShape),contentAlignment=androidx.compose.ui.Alignment.Center) {
        Text(date.dayOfMonth.toString(),color=if(selected)colors.onSecondary else if(date==today())colors.secondary else colors.onSurface,
            style=MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings="tnum",fontSize=18.sp,lineHeight=24.sp,fontWeight=if(selected || date==today())FontWeight.SemiBold else FontWeight.Normal))
    }
}
