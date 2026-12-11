package com.projectpandora.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.projectpandora.app.data.*

fun labelColor(label: WorkLabel?): Color = runCatching {Color(android.graphics.Color.parseColor(label?.color ?: "#F5F0E5"))}.getOrDefault(Color(0xFFF5F0E5))
fun labelTextColor(label: WorkLabel?): Color {
    val c=labelColor(label)
    return if(0.2126*c.red+0.7152*c.green+0.0722*c.blue>0.55)Color(0xFF162C30) else Color.White
}
@Composable fun LabelBadge(label: WorkLabel?,compact: Boolean=false) {
    if(label!=null)Surface(color=labelColor(label),contentColor=labelTextColor(label),shape=androidx.compose.foundation.shape.CircleShape) {
        Text(label.name,modifier=Modifier.padding(horizontal=if(compact)6.dp else 8.dp,vertical=if(compact)2.dp else 4.dp),
            maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style=MaterialTheme.typography.labelSmall.let {if(compact)it.copy(fontSize=10.sp,lineHeight=12.sp) else it})
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CompactLabelRow(labels: List<WorkLabel>,modifier: Modifier=Modifier,compact: Boolean=false,scrollable: Boolean=false,onClick: ((WorkLabel)->Unit)?=null) {
    val unique=labels.distinctBy {it.id}
    val badge: @Composable (WorkLabel)->Unit={label->
        if(onClick==null)LabelBadge(label,compact)
        else Box(Modifier.clickable(onClickLabel="筛选${label.name}",role=androidx.compose.ui.semantics.Role.Button) {onClick(label)}) {LabelBadge(label,compact)}
    }
    if(scrollable) {
        Row(modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            unique.forEach {badge(it)}
        }
    } else if(unique.isNotEmpty()) {
        FlowRow(modifier,horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            unique.forEach {badge(it)}
        }
    }
}
@Composable fun LabelPicker(labels: List<WorkLabel>,selected: Long?,enabled: Boolean,onSelect: (Long)->Unit) {
    var open by remember {mutableStateOf(false)}
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text("品牌标签",style=MaterialTheme.typography.labelLarge)
        Box {
            ControlOutlinedButton(onClick={open=true},enabled=enabled,modifier=Modifier.fillMaxWidth()) {Text(labels.firstOrNull {it.id==selected}?.name ?: if(selected!=null && selected>0)"保留已有标签" else "不使用标签")}
            DropdownMenu(expanded=open,onDismissRequest={open=false}) {
                DropdownMenuItem(text={Text("不使用标签")},onClick={onSelect(0);open=false})
                labels.forEach {label->DropdownMenuItem(text={LabelBadge(label)},onClick={onSelect(label.id);open=false})}
            }
        }
        if(labels.isEmpty())Text("暂无可选标签，由创始人在“我的”中维护。",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable internal fun CalendarOverflow(count: Int,onClick: ()->Unit) = CalendarOverflow(count.toLong(),onClick)

@Composable internal fun CalendarOverflow(count: Long,onClick: ()->Unit) {
    if(count<=0)return
    Text("+$count",modifier=Modifier.fillMaxWidth().inkReadingSurface().clickable(onClickLabel="查看当天另外 $count 项",onClick=onClick)
        .padding(horizontal=3.dp),color=MaterialTheme.colorScheme.secondary,
        style=MaterialTheme.typography.labelSmall.copy(fontSize=10.sp,lineHeight=14.sp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CalendarLabelNames(labels: List<WorkLabel>,onClick: (() -> Unit)?=null) {
    if(labels.isEmpty())return
    FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        labels.distinctBy {it.id}.forEach {label->if(onClick==null)LabelBadge(label) else Box(Modifier.clickable(onClick=onClick)) {LabelBadge(label)}}
    }
}

fun contentTags(state: com.projectpandora.app.AppState,kind: String,id: Long,fallback: WorkLabel?=null): List<WorkLabel> = state.contentLabels.firstOrNull {it.kind==kind && it.contentId==id}?.labels ?: listOfNotNull(fallback)
@OptIn(ExperimentalLayoutApi::class)
@Composable fun LabelLines(labels: List<WorkLabel>,modifier: Modifier=Modifier) {
    FlowRow(modifier,horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {labels.distinctBy {it.id}.forEach {label->Box(Modifier.size(width=20.dp,height=3.dp).background(labelColor(label),MaterialTheme.shapes.small).semantics {contentDescription="标签：${label.name}"})}}
}
internal fun toggleLabelSelection(ids: List<Long>,id: Long): List<Long> =
    if(id in ids)ids-id else if(ids.size<12)ids+id else ids

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun MultiLabelPicker(labels: List<WorkLabel>,selected: List<Long>,enabled: Boolean,historical: List<WorkLabel> = emptyList(),onChange: (List<Long>)->Unit) {
    var open by remember {mutableStateOf(false)}
    val feedback=LocalControlFeedback.current
    var pending by remember {mutableStateOf<List<Long>>(emptyList())}
    var query by remember {mutableStateOf("")}
    val configuration=LocalConfiguration.current
    val tileHeight=64.dp*maxOf(1f,configuration.fontScale)
    val sheetMaxHeight=configuration.screenHeightDp.dp*.85f
    fun resolved(ids: List<Long>)=resolveSelectedLabels(labels,historical,ids)
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().inkReadingSurface(),verticalAlignment=Alignment.CenterVertically) {
            Text("标签 · 已选 ${selected.size} 个",style=MaterialTheme.typography.labelLarge,modifier=Modifier.weight(1f))
            ControlTextButton(onClick={pending=selected.distinct();query="";open=true},enabled=enabled,
                modifier=Modifier.size(36.dp),contentPadding=PaddingValues(0.dp)) {
                Text("+",modifier=Modifier.semantics {contentDescription="选择标签"},style=MaterialTheme.typography.titleLarge)
            }
        }
        CompactLabelRow(resolved(selected),compact=true)
    }
    if(open)ModalBottomSheet(onDismissRequest={open=false},containerColor=MaterialTheme.colorScheme.surface,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().heightIn(max=sheetMaxHeight).imePadding().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("选择标签",style=MaterialTheme.typography.titleLarge)
                    Text("可多选 · 最多12个",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick={open=false},modifier=Modifier.semantics {contentDescription="关闭标签选择"}) {Text("×",style=MaterialTheme.typography.titleLarge)}
            }
            OutlinedTextField(value=query,onValueChange={query=it},placeholder={Text("搜索标签")},singleLine=true,modifier=Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.small,colors=OutlinedTextFieldDefaults.colors(focusedContainerColor=MaterialTheme.colorScheme.surface,unfocusedContainerColor=MaterialTheme.colorScheme.surface,disabledContainerColor=MaterialTheme.colorScheme.surface,unfocusedBorderColor=MaterialTheme.colorScheme.onSurface.copy(alpha=.25f),focusedBorderColor=MaterialTheme.colorScheme.secondary))
            val visible=labels.distinctBy {it.id}.filter {it.active && it.name.contains(query.trim(),true)}
            if(visible.isEmpty())Text(if(labels.isEmpty())"暂无可选标签，请由创始人维护。" else "未找到匹配标签",style=MaterialTheme.typography.bodySmall)
            val rows=((visible.size+2)/3).coerceAtLeast(1)
            LazyVerticalGrid(columns=GridCells.Fixed(3),modifier=Modifier.weight(1f,fill=false).heightIn(max=tileHeight*rows+8.dp*rows),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(vertical=4.dp)) {
                items(visible,key={it.id}) {label->
                    val chosen=label.id in pending
                    val canToggle=enabled && (chosen || pending.size<12)
                    Surface(shape=MaterialTheme.shapes.medium,
                        color=if(chosen)MaterialTheme.colorScheme.secondary.copy(alpha=.08f).compositeOver(MaterialTheme.colorScheme.surface) else MaterialTheme.colorScheme.surface,
                        border=BorderStroke(if(chosen)2.dp else 1.dp,if(chosen)MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface.copy(alpha=.15f)),
                        modifier=Modifier.toggleable(value=chosen,enabled=canToggle,role=Role.Checkbox,onValueChange={pending=toggleLabelSelection(pending,label.id)})) {
                        Box(Modifier.fillMaxWidth().height(tileHeight),contentAlignment=Alignment.Center) {
                            Surface(color=labelColor(label),shape=MaterialTheme.shapes.small,modifier=Modifier.padding(horizontal=12.dp,vertical=14.dp)) {
                                Text(label.name,color=labelTextColor(label),style=MaterialTheme.typography.labelMedium,maxLines=2,overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(horizontal=6.dp,vertical=4.dp))
                            }
                            if(chosen)Surface(color=MaterialTheme.colorScheme.secondary,contentColor=MaterialTheme.colorScheme.onSecondary,shape=CircleShape,
                                modifier=Modifier.align(Alignment.TopEnd).padding(4.dp).size(14.dp)) {
                                Box(contentAlignment=Alignment.Center) {Text("✓",style=MaterialTheme.typography.labelSmall.copy(fontSize=10.sp))}
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color=MaterialTheme.colorScheme.onSurface.copy(alpha=.12f))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("已选 ${pending.size} 个",style=MaterialTheme.typography.titleSmall,modifier=Modifier.weight(1f))
                ControlTextButton(onClick={pending=emptyList()},enabled=enabled && pending.isNotEmpty()) {Text("清空")}
            }
            if(pending.isNotEmpty())Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                resolved(pending).forEach {label->
                    Surface(onClick={pending=pending-label.id},enabled=enabled,color=labelColor(label),contentColor=labelTextColor(label),shape=MaterialTheme.shapes.small,
                        modifier=Modifier.semantics {contentDescription="移除${label.name}"}) {
                        Row(Modifier.heightIn(min=48.dp).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Text(label.name,style=MaterialTheme.typography.labelMedium);Text("×")
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom=12.dp),verticalAlignment=Alignment.CenterVertically) {
                ControlTextButton(onClick={open=false}) {Text("取消")}
                Spacer(Modifier.weight(1f))
                Button(onClick={feedback();onChange(pending);open=false},enabled=enabled,modifier=Modifier.heightIn(min=48.dp),shape=MaterialTheme.shapes.small,colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.secondary,contentColor=MaterialTheme.colorScheme.onSecondary)) {Text("完成（${pending.size}）")}
            }
        }
    }
}

@Composable internal fun CalendarItemChip(title: String,tags: List<WorkLabel>,modifier: Modifier=Modifier) {
    val main=tags.firstOrNull()
    Row(modifier.fillMaxWidth().padding(vertical=1.dp)
        .background(main?.let(::labelColor) ?: MaterialTheme.colorScheme.surfaceVariant,MaterialTheme.shapes.extraSmall),
        verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
        Text(title,modifier=Modifier.weight(1f).padding(horizontal=3.dp,vertical=1.dp),maxLines=1,
            overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style=MaterialTheme.typography.labelSmall.copy(fontSize=9.5F.sp,lineHeight=13.5F.sp),
            color=main?.let(::labelTextColor) ?: MaterialTheme.colorScheme.onSurfaceVariant)
        tags.drop(1).forEach {tag->Box(Modifier.padding(end=1.dp).size(width=2.dp,height=10.dp).background(labelColor(tag)))}
    }
}

internal fun resolveSelectedLabels(active: List<WorkLabel>,historical: List<WorkLabel>,ids: List<Long>): List<WorkLabel> {
    val known=(historical+active).associateBy {it.id}
    return ids.map {known[it] ?: WorkLabel(it,"已停用标签","#D0D5D5",active=false)}
}
