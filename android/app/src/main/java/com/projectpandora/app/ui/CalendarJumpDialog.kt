package com.projectpandora.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.projectpandora.app.data.CALENDAR_FIRST_YEAR
import com.projectpandora.app.data.CALENDAR_LAST_YEAR
import com.projectpandora.app.data.jumpCalendarDate
import java.time.LocalDate

@Composable internal fun CalendarJumpDialog(selected: LocalDate,onDismiss: ()->Unit,onConfirm: (LocalDate)->Unit) {
    var year by rememberSaveable(selected.toString()) {mutableIntStateOf(selected.year)}
    var month by rememberSaveable(selected.toString()) {mutableIntStateOf(selected.monthValue)}
    var choosingYear by rememberSaveable {mutableStateOf(false)}
    var yearText by rememberSaveable {mutableStateOf(selected.year.toString())}
    val target=if(choosingYear && yearText.toIntOrNull()!=year)null else jumpCalendarDate(selected,year,month)
    AlertDialog(onDismissRequest=onDismiss,containerColor=MaterialTheme.colorScheme.surface,
        title={Text("选择年月")},text={Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick={year--;yearText=year.toString()},enabled=year>CALENDAR_FIRST_YEAR,modifier=Modifier.semantics {contentDescription="上一年"}) {Text("‹")}
                ControlTextButton(onClick={yearText=year.toString();choosingYear=!choosingYear},modifier=Modifier.weight(1f)) {Text("${year}年 ▾")}
                IconButton(onClick={year++;yearText=year.toString()},enabled=year<CALENDAR_LAST_YEAR,modifier=Modifier.semantics {contentDescription="下一年"}) {Text("›")}
            }
            if(choosingYear) {
                OutlinedTextField(value=yearText,onValueChange={value->if(value.length<=4 && value.all {it.isDigit()}) {yearText=value;value.toIntOrNull()?.takeIf {it in CALENDAR_FIRST_YEAR..CALENDAR_LAST_YEAR}?.let {year=it}}},label={Text("年份（$CALENDAR_FIRST_YEAR–$CALENDAR_LAST_YEAR）")},singleLine=true,colors=inkFieldColors(),modifier=Modifier.fillMaxWidth())
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                (year-2..year+2).filter {it in CALENDAR_FIRST_YEAR..CALENDAR_LAST_YEAR}.forEach {value->
                    TextButton(onClick={year=value;yearText=year.toString()},contentPadding=PaddingValues(2.dp),modifier=Modifier.weight(1f)) {Text(value.toString(),color=if(value==year)MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.labelSmall)}
                }
            }
            (1..12).chunked(3).forEach {months->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    months.forEach {value->
                        OutlinedButton(onClick={month=value},modifier=Modifier.weight(1f).heightIn(min=48.dp).semantics {contentDescription="$value 月"},shape=MaterialTheme.shapes.small,
                            contentPadding=PaddingValues(2.dp),colors=ButtonDefaults.outlinedButtonColors(containerColor=if(month==value)MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surface,contentColor=if(month==value)MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurface)) {Text("${value}月${if(month==value)" ✓" else ""}")}
                    }
                }
            }
            Text("已选${year}年${month}月",style=MaterialTheme.typography.bodySmall)
        }},confirmButton={ControlButton(onClick={target?.let(onConfirm)},enabled=target!=null) {Text("确定")}},dismissButton={ControlTextButton(onClick=onDismiss) {Text("取消")}})
}
