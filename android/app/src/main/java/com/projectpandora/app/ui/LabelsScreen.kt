package com.projectpandora.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.projectpandora.app.R
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel
import com.projectpandora.app.data.*

internal val labelPalette=listOf(
    "#B9DAD0","#F3CCA8","#BCD3EF","#D8C5E8","#EAB8B8","#F2D984",
    "#C9D8B6","#F2C7D8","#B8DDE1","#DDD5CB","#D6DDB1","#C6CDEE",
    "#79B6A5","#DBA36E","#7DA4D4","#AD8CC3","#D78C8C","#D4B64F",
    "#285A59","#435473","#71624E","#6B537C","#964F62","#4E6D50")

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun LabelsScreen(state: AppState,model: PandoraViewModel) {
    var editor by remember {mutableStateOf(false)}
    var editing by remember {mutableStateOf<WorkLabel?>(null)}
    var name by remember {mutableStateOf("")}
    var color by remember {mutableStateOf(labelPalette.first())}
    var query by remember {mutableStateOf("")}
    var disabling by remember {mutableStateOf(false)}
    val founder=state.session?.role=="FOUNDER"
    fun open(label: WorkLabel?) {editing=label;name=label?.name ?: "";color=label?.color ?: labelPalette.first();editor=true}
    BackHandler(enabled=editor) {if(!state.saving)editor=false}
    LaunchedEffect(state.notice) {
        if(state.notice=="标签已保存" || state.notice=="标签已删除，关联标签已清除") {editor=false;disabling=false}
    }
    if(disabling && editing!=null)AlertDialog(onDismissRequest={if(!state.saving)disabling=false},title={Text("删除标签？")},
        text={Text("任务和日志中的此标签也会移除，记录本身保留。")},confirmButton={ControlTextButton(onClick={model.archiveLabel(editing!!.id)},enabled=!state.saving) {Text("删除")}},
        dismissButton={ControlTextButton(onClick={disabling=false},enabled=!state.saving) {Text("取消")}})
    @Composable fun Header() {
        Row(Modifier.fillMaxWidth().inkReadingSurface(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            SmallBackButton(onClick={if(editor)editor=false else model.screen("profile")},enabled=!state.saving)
            Text(if(!editor)"品牌标签" else if(editing==null)"新建标签" else "编辑标签",style=MaterialTheme.typography.titleLarge,modifier=Modifier.inkReadingSurface().weight(1f))
            if(founder && !editor)FilledTonalIconButton(onClick={open(null)},enabled=!state.saving,shape=MaterialTheme.shapes.small) {
                Icon(painterResource(R.drawable.console_add),"新建标签",modifier=Modifier.size(22.dp))
            }
            if(founder && editor)ControlButton(onClick={model.saveLabel(editing?.id,name.trim(),color)},
                enabled=!state.saving && !state.developmentPreview && name.isNotBlank() && Regex("#[0-9a-fA-F]{6}").matches(color)) {Text(if(editing==null)"创建" else "保存")}
        }
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        if(!editor) Header()
        if(state.developmentPreview)Text("示例标签 · 真实标签由创始人维护",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())
        state.labelError?.let {Hint(it,true,onRetry=model::loadWorkspaceExtras)}
        state.workspaceError?.let {Hint(it,true)}
        if(state.saving)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(editor && founder) ModalBottomSheet(onDismissRequest={if(!state.saving)editor=false}) {
            Column(Modifier.fillMaxWidth().padding(horizontal=20.dp)) {
                Header()
                state.labelError?.let {Hint(it,true)}
                LazyColumn(Modifier.weight(1f,fill=false),verticalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(bottom=32.dp)) {
            editing?.let {label->item {Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("原标签",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface());LabelBadge(label)
            }}}
            item {OutlinedTextField(value=name,onValueChange={name=it.take(64)},label={Text("标签名称")},singleLine=true,enabled=!state.saving,modifier=Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.small,colors=inkFieldColors())}
            item {Text("标签颜色",style=MaterialTheme.typography.titleSmall,modifier=Modifier.inkReadingSurface())}
            // Preserve older custom colors when editing; the user never needs to enter a hex value.
            val colors=(labelPalette+color).distinctBy {it.uppercase()}
            colors.chunked(4).forEachIndexed {row,values->item {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    values.forEachIndexed {column,value->
                        val chosen=color.equals(value,true)
                        Box(Modifier.size(52.dp).selectable(selected=chosen,enabled=!state.saving,role=Role.RadioButton,onClick={color=value})
                            .semantics {contentDescription="颜色${row*4+column+1}"},contentAlignment=Alignment.Center) {
                            Surface(color=labelColor(WorkLabel(0,"",value)),shape=CircleShape,modifier=Modifier.size(36.dp),
                                border=if(chosen)BorderStroke(2.dp,MaterialTheme.colorScheme.onSurface) else null) {
                                Box(contentAlignment=Alignment.Center) {if(chosen)Text("✓",color=labelTextColor(WorkLabel(0,"",value)))}
                            }
                        }
                    }
                }
            }}
            item {Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("效果预览",style=MaterialTheme.typography.titleSmall,modifier=Modifier.inkReadingSurface())
                LabelBadge(WorkLabel(0,name.trim().ifBlank {"新标签"},color))
            }}
            if(editing!=null)item {ControlTextButton(onClick={disabling=true},enabled=!state.saving && !state.developmentPreview) {Text("删除标签",color=MaterialTheme.colorScheme.error)}}
                }
            }
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(value=query,onValueChange={query=it},placeholder={Text("搜索标签")},singleLine=true,modifier=Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.small,colors=OutlinedTextFieldDefaults.colors(focusedContainerColor=MaterialTheme.colorScheme.surface,unfocusedContainerColor=MaterialTheme.colorScheme.surface,disabledContainerColor=MaterialTheme.colorScheme.surface,unfocusedBorderColor=MaterialTheme.colorScheme.onSurface.copy(alpha=.2f),focusedBorderColor=MaterialTheme.colorScheme.secondary))
            val visible=state.labels.filter {it.name.contains(query.trim(),true)}
            Text(if(query.isBlank())"共 ${state.labels.size} 个标签" else "找到 ${visible.size} 个标签",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())
            if(visible.isEmpty())Text(if(state.labels.isEmpty())"暂无标签" else "未找到匹配标签",style=MaterialTheme.typography.bodyMedium,modifier=Modifier.inkReadingSurface())
            if(founder && visible.isNotEmpty())Text("点击标签即可编辑名称和颜色",style=MaterialTheme.typography.bodySmall)
            LazyVerticalGrid(columns=GridCells.Adaptive(58.dp),modifier=Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp),contentPadding=PaddingValues(bottom=28.dp)) {
                items(visible,key={it.id}) {label->
                    Surface(onClick={open(label)},enabled=founder && !state.saving,color=androidx.compose.ui.graphics.Color.Transparent) {
                        Box(Modifier.heightIn(min=48.dp),contentAlignment=Alignment.Center) {
                            Surface(color=labelColor(label),shape=MaterialTheme.shapes.small) {
                                Text(label.name,color=labelTextColor(label),style=MaterialTheme.typography.labelMedium,maxLines=2,overflow=TextOverflow.Ellipsis,
                                    textAlign=androidx.compose.ui.text.style.TextAlign.Center,modifier=Modifier.widthIn(min=54.dp).padding(horizontal=6.dp,vertical=6.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
