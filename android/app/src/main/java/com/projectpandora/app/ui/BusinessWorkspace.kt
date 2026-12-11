package com.projectpandora.app.ui

import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import com.projectpandora.app.R
import com.projectpandora.app.AppState
import com.projectpandora.app.data.*

private data class BusinessExample(val id: String,val kind: String,val title: String,val subtitle: String,val detail: String,val activityDate: String?=null,
    val ownerId: Long?=null,val participants: List<String> = emptyList())
private val businessExamples=listOf(
    BusinessExample("customer-1","客户与会员","星河科技","企业客户 · 参访与沙龙","联系人：示例陈女士\n业务负责人：示例客户运营\n近期业务：秋季企业参访\n跟进记录：已确认参加意向，待确认人数。"),
    BusinessExample("customer-2","客户与会员","林女士","个人会员 · 商城与演出","会员类型：年度会员（示例）\n资格：有效\n演出年卡：剩余 6 次（示例）\n近期参与：会员沙龙\n待服务：权益使用说明回访。"),
    BusinessExample("service-1","权益与服务","会员权益使用回访","林女士 · 待确认","服务内容：说明会员权益和年卡使用方式。\n关联业务：会员服务\n本次确认只用于界面演示。"),
    BusinessExample("service-2","权益与服务","企业参访接待确认","星河科技 · 待确认","服务内容：确认参访人数、路线与现场接待。\n关联业务：企业参访\n本次确认只用于界面演示。"),
    BusinessExample("event-1","业务活动","企业参访 · 秋季交流","负责人：示例陈经理","业务类型：企业参访\n参与客户：星河科技（示例）\n参与员工：客户运营、现场接待（示例）\n准备情况：待确认参访人数及场地。"),
    BusinessExample("event-2","业务活动","周末会员沙龙","负责人：示例王组长","业务类型：会员沙龙\n参与客户：年度会员（示例）\n参与员工：活动运营、会员服务（示例）\n准备情况：待确认活动物料。")
)

@Composable private fun PreviewNotice() {
    Surface(color=MaterialTheme.colorScheme.secondaryContainer,shape=MaterialTheme.shapes.small,modifier=Modifier.fillMaxWidth()) {
        Text("新业务功能预览 · 以下为示例数据",style=MaterialTheme.typography.labelSmall,modifier=Modifier.padding(10.dp))
    }
}
@Composable private fun BusinessRow(title: String,subtitle: String,onClick: ()->Unit) {
    Surface(onClick=onClick,color=MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.onSurface,
        shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth().panelOutline()) {
        Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(title,style=MaterialTheme.typography.titleSmall)
                Text(subtitle,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›",color=MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable internal fun BusinessNavigation(selected: String,onSelect: (String)->Unit) {
    val labels=listOf(COMPANY_CALENDAR,COMPANY_CRM,COMPANY_HR)
    val icons=listOf(R.drawable.console_calendar,R.drawable.console_duties,R.drawable.console_person)
    Surface(modifier=Modifier.padding(horizontal=16.dp,vertical=6.dp).fillMaxWidth(),
        color=MaterialTheme.colorScheme.surfaceVariant,shape=MaterialTheme.shapes.medium,
        border=BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.22f)),shadowElevation=2.dp) {
        Row(Modifier.padding(4.dp).selectableGroup(),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            labels.forEachIndexed {index,label->
                val active=selected==label
                Surface(modifier=Modifier.weight(1f).selectable(selected=active,role=Role.Tab,onClick={onSelect(label)}),
                    shape=MaterialTheme.shapes.small,color=if(active)Color(0xFF285653) else MaterialTheme.colorScheme.surface,
                    contentColor=if(active)Color.White else MaterialTheme.colorScheme.onSurface) {
                    Column(Modifier.heightIn(min=54.dp).padding(horizontal=4.dp,vertical=4.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Icon(painterResource(icons[index]),null,modifier=Modifier.size(19.dp))
                        Text(label,style=MaterialTheme.typography.labelMedium,textAlign=androidx.compose.ui.text.style.TextAlign.Center,maxLines=2)
                        Box(Modifier.width(22.dp).height(2.dp).background(if(active)MaterialTheme.colorScheme.primary else Color.Transparent,MaterialTheme.shapes.small))
                    }
                }
            }
        }
    }
}

@Composable internal fun StandaloneBusinessScreen(state: AppState,onRefreshChanged: ((()->Unit)?)->Unit,onExit: ()->Unit,personalOnly: Boolean=false) {
    var category by rememberSaveable {mutableStateOf(if(personalOnly)"业务活动" else "")}
    var query by rememberSaveable {mutableStateOf("")}
    var selectedId by rememberSaveable {mutableStateOf<String?>(null)}
    var creating by remember {mutableStateOf(false)}
    var activityTitle by rememberSaveable {mutableStateOf("")}
    var activityType by rememberSaveable {mutableStateOf("")}
    var activityDescription by rememberSaveable {mutableStateOf("")}
    var selectedPeople by rememberSaveable {mutableStateOf(arrayListOf<Long>())}
    var pickingPeople by remember {mutableStateOf(false)}
    val extraActivities=remember {mutableStateListOf<BusinessExample>()}
    val confirmed=remember {mutableStateMapOf<String,Boolean>()}
    val session=state.session ?: return
    val preview=state.developmentPreview
    val scope=rememberCoroutineScope()
    var records by remember {mutableStateOf<List<BusinessRecord>>(emptyList())}
    var loaded by remember {mutableStateOf(preview)}
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf<String?>(null)}
    var activityDate by rememberSaveable {mutableStateOf(today().toString())}
    var requestId by rememberSaveable {mutableStateOf(java.util.UUID.randomUUID().toString())}
    val api=remember(session.server,preview) {if(preview)null else ApiClient(session.server)}
    fun failure(e: Exception)=if(e is ApiException && e.status==404)"当前服务器尚未部署客户业务接口，请更新后端后重试" else e.message ?: "业务请求失败，请重试"
    fun reload() {if(!preview && !busy)scope.launch {
        busy=true;error=null
        try {records=withContext(Dispatchers.IO) {requireNotNull(api).businessRecords(session,personalOnly)};loaded=true}
        catch(e: kotlinx.coroutines.CancellationException){throw e}
        catch(e: Exception){error=failure(e)}
        finally {busy=false}
    }}
    DisposableEffect(busy,preview) {
        onRefreshChanged(if(!preview && !busy)({reload()}) else null)
        onDispose {onRefreshChanged(null)}
    }
    LaunchedEffect(Unit) {reload()}
    val examples=if(preview) {
        if(personalOnly)extraActivities else businessExamples+extraActivities
    } else records.filter { !personalOnly || it.kind=="activity" && (it.ownerId==session.userId || session.userId in it.participantIds.orEmpty()) }
        .map {
            val subtitle=if(it.ownerName!=null && it.kind=="activity")listOf(it.subtitle.takeUnless { text->text.startsWith("负责人：") }.orEmpty(),"负责人：${it.ownerName}")
                .filter(String::isNotBlank).joinToString(" · ") else it.subtitle
            BusinessExample(it.id.toString(),when(it.kind){"customer"->"客户与会员";"service"->"权益与服务";else->"业务活动"},
                it.title,subtitle,it.detail,it.activityDate,it.ownerId,it.participants.orEmpty().map { person->person.name ?: "#${person.id}" })
        }
    fun isConfirmed(entry: BusinessExample)=if(preview)confirmed[entry.id]==true else records.any {it.id.toString()==entry.id && it.status=="confirmed"}
    val selected=examples.firstOrNull {it.id==selectedId}
    BackHandler(enabled=!personalOnly && category.isNotEmpty()) {category="";query=""}
    Column(Modifier.fillMaxSize()) {
        if(!personalOnly)BackdropTextButton(onClick=onExit,modifier=Modifier.padding(horizontal=16.dp)) {Text("‹ 返回客户与活动")}
        LazyColumn(Modifier.weight(1f).padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(top=6.dp,bottom=24.dp)) {
                val dashboard=!personalOnly && category.isEmpty() && query.isBlank()
                if(!personalOnly && category.isNotEmpty())item {Text(category,style=MaterialTheme.typography.titleMedium,modifier=Modifier.inkReadingSurface())}
                if(!personalOnly || preview)item {Text(if(preview)"示例数据 · 本地预览" else "业务记录 · 按组织权限显示",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())}
                if(busy)item {LinearProgressIndicator(Modifier.fillMaxWidth())}
                error?.let {message->item {Hint(message,true,onRetry={reload()})}}
                item {Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query,{query=it},placeholder={Text(if(personalOnly)"搜索活动" else "搜索客户、会员或活动")},singleLine=true,modifier=Modifier.weight(1f),colors=OutlinedTextFieldDefaults.colors(focusedContainerColor=MaterialTheme.colorScheme.surface,unfocusedContainerColor=MaterialTheme.colorScheme.surface,disabledContainerColor=MaterialTheme.colorScheme.surface,unfocusedBorderColor=MaterialTheme.colorScheme.onSurface.copy(alpha=.2f)))
                    FilledTonalIconButton(onClick={error=null;creating=true},enabled=!busy,shape=MaterialTheme.shapes.small) {Icon(painterResource(R.drawable.console_add),"新建业务活动",modifier=Modifier.size(22.dp))}
                }}
                if(!personalOnly && category.isNotEmpty())item {SmallBackButton(onClick={category="";query=""})}
                if(dashboard) {
                    item {BusinessEntryGrid {category=it}}
                    if(loaded)item {BusinessSectionTitle("我的待办","查看全部") {category="待办事项"}}
                    if(loaded)item {Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        BusinessTodoTile("待跟进客户",examples.count {it.kind=="客户与会员"},false,Modifier.weight(1f)) {category="客户档案"}
                        BusinessTodoTile("待确认服务",examples.count {it.kind=="权益与服务" && !isConfirmed(it)},true,Modifier.weight(1f)) {category="待确认服务"}
                    }}
                    if(loaded)item {BusinessSectionTitle("近期活动","全部活动") {category="业务活动"}}
                }
                val visible=examples.filter {entry->
                    (if(dashboard)entry.kind=="业务活动" else businessMatches(entry,category,isConfirmed(entry))) &&
                    (query.isBlank() || (entry.title+entry.subtitle+entry.detail+entry.participants.joinToString(" ")).contains(query.trim(),true))
                }
                items(visible,key={it.id}) {entry->
                    if(entry.kind=="业务活动")BusinessActivityCard(entry,entry.activityDate?.let {java.time.LocalDate.parse(it)} ?: today().plusDays(examples.filter {it.kind=="业务活动"}.indexOf(entry).toLong()+1),
                        badge=if(!personalOnly)"准备中" else if(entry.ownerId==session.userId)"负责" else "参与") {selectedId=entry.id}
                    else BusinessRow(entry.title,entry.subtitle+if(isConfirmed(entry))if(preview)" · 已确认（演示）" else " · 已确认" else "") {selectedId=entry.id}
                }
                if(visible.isEmpty())item {Surface(color=MaterialTheme.colorScheme.surface,shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth()) {
                    Text(if(!loaded)if(busy)"正在读取业务数据…" else "尚未读取业务数据，请重试" else if(category=="商城订单")"商城订单尚未接入" else "暂无匹配记录",modifier=Modifier.padding(24.dp),color=MaterialTheme.colorScheme.onSurfaceVariant)
                }}
        }
    }
    selected?.let {entry->AlertDialog(onDismissRequest={if(!busy)selectedId=null},title={Text(entry.title)},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        if(preview)Text("示例数据",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
        if(entry.kind=="业务活动"){
            Text("活动日期：${entry.activityDate ?: today().plusDays(examples.filter {it.kind=="业务活动"}.indexOf(entry).toLong()+1)}")
            if(entry.subtitle.isNotBlank())Text(entry.subtitle)
            if(entry.participants.isNotEmpty())Text("参与人：${entry.participants.joinToString("、")}")
        }
        if(entry.detail.isNotBlank())Text(entry.detail)
        error?.let {Text(it,color=MaterialTheme.colorScheme.error)}
    }},confirmButton={ControlTextButton(enabled=!busy,onClick={
        if(entry.kind!="权益与服务" || isConfirmed(entry))selectedId=null
        else if(preview){confirmed[entry.id]=true;selectedId=null}
        else scope.launch {
            busy=true;error=null
            try {
                val updated=withContext(Dispatchers.IO){requireNotNull(api).confirmBusinessRecord(session,records.first {it.id.toString()==entry.id})}
                records=records.map {if(it.id==updated.id)updated else it};selectedId=null
            } catch(e: kotlinx.coroutines.CancellationException){throw e}
            catch(e: Exception){error=failure(e)} finally {busy=false}
        }
    }) {Text(if(entry.kind=="权益与服务" && !isConfirmed(entry))if(preview)"确认服务（演示）" else "确认服务" else "关闭")}},dismissButton={if(entry.kind=="权益与服务")ControlTextButton(enabled=!busy,onClick={selectedId=null}) {Text("取消")}})}
    val dateValid=runCatching {java.time.LocalDate.parse(activityDate)}.isSuccess
    fun closeCreated() {
        activityTitle="";activityType="";activityDescription="";selectedPeople=arrayListOf()
        requestId=java.util.UUID.randomUUID().toString();category="业务活动";query="";creating=false
    }
    if(creating && !pickingPeople)AlertDialog(onDismissRequest={if(!busy)creating=false},title={Text(if(preview)"新建业务活动 · 演示" else "新建业务活动")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        if(preview)Text("演示活动仅在本次预览中展示。",style=MaterialTheme.typography.bodySmall)
        val owner=session.displayName?.takeIf {it.isNotBlank()} ?: session.username
        Text("负责人：$owner",style=MaterialTheme.typography.bodyMedium)
        OutlinedTextField(activityTitle,{activityTitle=it.take(80)},label={Text("活动名称")},singleLine=true,enabled=!busy,colors=inkFieldColors())
        OutlinedTextField(activityDate,{activityDate=it.take(10)},label={Text("活动日期（YYYY-MM-DD）")},singleLine=true,enabled=!busy,isError=!dateValid,colors=inkFieldColors())
        OutlinedTextField(activityType,{activityType=it.take(80)},label={Text("活动类型")},singleLine=true,enabled=!busy,colors=inkFieldColors())
        OutlinedTextField(activityDescription,{activityDescription=it.take(5000)},label={Text("活动说明")},maxLines=4,enabled=!busy,colors=inkFieldColors(),
            supportingText=if(activityType.isBlank() && activityDescription.isBlank())({Text("类型和说明至少填一项")}) else null)
        if(!preview)ControlTextButton(onClick={pickingPeople=true},enabled=!busy) {Text("参与人 · 已选 ${selectedPeople.size} 人")}
        error?.let {Text(it,color=MaterialTheme.colorScheme.error)}
    }},confirmButton={ControlTextButton(onClick={
        if(preview){
            extraActivities.add(BusinessExample("local-${extraActivities.size}","业务活动",activityTitle.trim(),activityType.trim(),activityDescription.trim(),activityDate,session.userId))
            closeCreated()
        }
        else scope.launch {
            busy=true;error=null
            try {
                val created=withContext(Dispatchers.IO){requireNotNull(api).createBusinessRecord(session,BusinessRecordInput(requestId,"activity",
                    activityTitle.trim(),activityType.trim(),activityDescription.trim(),activityDate,selectedPeople))}
                records=listOf(created)+records.filterNot {it.id==created.id};closeCreated()
            } catch(e: kotlinx.coroutines.CancellationException){throw e}
            catch(e: Exception){error=failure(e)} finally {busy=false}
        }
    },enabled=activityTitle.isNotBlank() && dateValid && (activityType.isNotBlank() || activityDescription.isNotBlank()) && !busy) {Text(if(busy)"保存中…" else if(preview)"添加演示活动" else "创建活动")}},dismissButton={ControlTextButton(enabled=!busy,onClick={creating=false}) {Text("取消")}})
    if(pickingPeople && api!=null)ActivityPeopleDialog(api,session,selectedPeople,
        onConfirm={selectedPeople=ArrayList(it);pickingPeople=false},onDismiss={pickingPeople=false})
}

@Composable private fun ActivityPeopleDialog(api: ApiClient,session: Session,selected: List<Long>,onConfirm: (List<Long>)->Unit,onDismiss: ()->Unit) {
    var chosen by remember {mutableStateOf(selected.toSet())}
    var query by remember {mutableStateOf("")}
    var contacts by remember {mutableStateOf<List<DirectoryContact>>(emptyList())}
    var loading by remember {mutableStateOf(true)}
    var error by remember {mutableStateOf<String?>(null)}
    var reload by remember {mutableIntStateOf(0)}
    LaunchedEffect(reload) {
        loading=true;error=null
        try {
            contacts=withContext(Dispatchers.IO) {api.directory(session)}
            chosen=chosen.intersect(contacts.map {it.id}.toSet())
        }
        catch(e: kotlinx.coroutines.CancellationException){throw e}
        catch(e: Exception){error=e.message ?: "未能读取通讯录"}
        finally {loading=false}
    }
    val visible=contacts.filter {person->listOfNotNull(person.displayName,person.username).any {it.contains(query.trim(),true)}}
    AlertDialog(onDismissRequest=onDismiss,title={Text("选择参与人")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query,{query=it},label={Text("搜索姓名或账号")},singleLine=true,modifier=Modifier.fillMaxWidth())
            Text("已选 ${chosen.size} 人",style=MaterialTheme.typography.labelSmall)
            if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let {Hint(it,true,onRetry={reload++})}
            LazyColumn(Modifier.heightIn(max=260.dp)) {
                if(visible.isEmpty() && !loading && error==null)item {Text("没有匹配的参与人")}
                items(visible,key={it.id}) {person->
                    val checked=person.id in chosen
                    Surface(onClick={chosen=if(checked)chosen-person.id else chosen+person.id},
                        enabled=!loading && (checked || chosen.size<30),color=MaterialTheme.colorScheme.surface) {
                        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(checked=checked,onCheckedChange=null,modifier=Modifier.padding(horizontal=8.dp))
                            Text(person.displayName?.takeIf {it.isNotBlank()} ?: person.username,modifier=Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    },confirmButton={ControlTextButton(onClick={onConfirm(chosen.toList())}) {Text("完成选择")}},
        dismissButton={ControlTextButton(onClick=onDismiss) {Text("取消")}})
}

@Composable fun BusinessHomeReminders() {
    var selected by remember {mutableStateOf<String?>(null)}
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("我的工作提醒",style=MaterialTheme.typography.titleMedium,modifier=Modifier.inkReadingSurface().weight(1f))
            Text("示例",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())
        }
        Surface(color=MaterialTheme.colorScheme.surface,shape=MaterialTheme.shapes.medium,
            border=BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.1f))) {
            Row(Modifier.height(IntrinsicSize.Min)) {
                listOf("会员服务","活动跟进").forEachIndexed {index,title->
                    if(index>0)VerticalDivider(Modifier.padding(vertical=12.dp),color=MaterialTheme.colorScheme.onSurface.copy(alpha=.1f))
                    Surface(onClick={selected=title},color=Color.Transparent,modifier=Modifier.weight(1f)) {
                        Row(Modifier.heightIn(min=56.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                            Icon(painterResource(if(index==0)R.drawable.console_person else R.drawable.console_calendar),null,tint=MaterialTheme.colorScheme.secondary,modifier=Modifier.size(18.dp))
                            Text(title,style=MaterialTheme.typography.bodyMedium,modifier=Modifier.weight(1f))
                            Text("2项",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary,modifier=Modifier.semantics {contentDescription="2项示例提醒"})
                        }
                    }
                }
            }
        }
    }
    selected?.let {title->AlertDialog(onDismissRequest={selected=null},title={Text(title)},text={Text(
        if(title=="会员服务")"示例提醒：会员权益回访、企业参访接待待确认。\n可在公司 → 客户与活动 → 服务跟进中查看。"
        else "示例提醒：企业参访、会员沙龙待跟进。\n可在公司 → 客户与活动中查看近期活动。"
    )},confirmButton={ControlTextButton(onClick={selected=null}) {Text("知道了")}})}
}

@Composable fun BusinessProfileEntries() {
    var selected by remember {mutableStateOf<String?>(null)}
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("我的工作",style=MaterialTheme.typography.titleMedium,modifier=Modifier.inkReadingSurface())
        Surface(color=MaterialTheme.colorScheme.surface,shape=MaterialTheme.shapes.medium,
            border=BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.22f)),shadowElevation=2.dp) {
            Column {
                val titles=listOf("我参与的业务","我的客户跟进","我的服务记录")
                val subtitles=listOf("活动参与与负责记录","客户联系与后续安排","权益使用与服务确认")
                val icons=listOf(R.drawable.console_duties,R.drawable.console_person,R.drawable.console_log)
                titles.forEachIndexed {index,title->
                    Surface(onClick={selected=title},color=Color.Transparent,contentColor=MaterialTheme.colorScheme.onSurface) {
                        Row(Modifier.fillMaxWidth().heightIn(min=76.dp).padding(horizontal=14.dp,vertical=12.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Surface(color=MaterialTheme.colorScheme.secondaryContainer.copy(alpha=.5f),shape=MaterialTheme.shapes.small) {
                                Box(Modifier.size(38.dp),contentAlignment=Alignment.Center) {
                                    Icon(painterResource(icons[index]),null,tint=MaterialTheme.colorScheme.secondary,modifier=Modifier.size(23.dp))
                                }
                            }
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                Text(title,style=MaterialTheme.typography.titleSmall)
                                Text(subtitles[index],style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(20.dp))
                        }
                    }
                    if(index<titles.lastIndex)HorizontalDivider(Modifier.padding(start=64.dp,end=14.dp),color=MaterialTheme.colorScheme.onSurface.copy(alpha=.12f))
                }
            }
        }
    }
    selected?.let {title->AlertDialog(onDismissRequest={selected=null},title={Text(title)},text={Text("示例：企业参访 · 秋季交流\n示例：会员服务回访\n\n正式版本仅展示本人获授权的业务记录。")},confirmButton={ControlTextButton(onClick={selected=null}) {Text("关闭")}})}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun BusinessLogAssociation() {
    var open by remember {mutableStateOf(false)}
    var selected by rememberSaveable {mutableStateOf<String?>(null)}
    var query by rememberSaveable {mutableStateOf("")}
    var category by rememberSaveable {mutableStateOf("客户与会员")}
    Column(Modifier.fillMaxWidth().inkReadingSurface(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("关联业务",style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
            IconButton(onClick={open=true}) {Icon(painterResource(R.drawable.console_add),"选择关联业务",modifier=Modifier.size(20.dp))}
        }
        Text("预览 · 暂不保存到正式日志",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(selected!=null)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(selected!!,modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
            IconButton(onClick={selected=null}) {Text("×")}
        }
    }
    if(open) {
        var pending by remember {mutableStateOf(selected)}
        ModalBottomSheet(onDismissRequest={open=false},containerColor=MaterialTheme.colorScheme.surface,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=20.dp).padding(bottom=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("关联业务",style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
                    IconButton(onClick={open=false}) {Text("×")}
                }
                Text("预览 · 暂不保存",style=MaterialTheme.typography.labelSmall)
                OutlinedTextField(query,{query=it},placeholder={Text("搜索客户、活动或服务")},singleLine=true,modifier=Modifier.fillMaxWidth(),colors=inkFieldColors())
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf("客户与会员" to "客户","业务活动" to "活动","权益与服务" to "服务").forEach {(key,label)->
                        FilterChip(selected=category==key,onClick={category=key},label={Text(label)},modifier=Modifier.weight(1f))
                    }
                }
                val matches=businessExamples.filter {it.kind==category && (it.title+it.subtitle).contains(query,true)}
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=280.dp)) {
                    items(matches,key={it.id}) {entry->
                        Surface(onClick={pending=entry.title},color=Color.Transparent) {
                            Row(Modifier.fillMaxWidth().heightIn(min=64.dp).padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {Text(entry.title,style=MaterialTheme.typography.bodyLarge);Text(entry.subtitle,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                                RadioButton(selected=pending==entry.title,onClick=null)
                            }
                        }
                        HorizontalDivider()
                    }
                    if(matches.isEmpty())item {Text("暂无匹配记录",modifier=Modifier.padding(16.dp))}
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    Text(if(pending==null)"未选择" else "已选 1 项",style=MaterialTheme.typography.bodySmall)
                    ControlButton(onClick={selected=pending;open=false},enabled=pending!=null) {Text("确定")}
                }
            }
        }
    }
}

@Composable internal fun PersonnelTile(title: String,subtitle: String,icon: Int,modifier: Modifier,enabled: Boolean=true,onClick: ()->Unit) {
    OutlinedCard(onClick=onClick,enabled=enabled,modifier=modifier.heightIn(min=108.dp),shape=MaterialTheme.shapes.medium,
        border=BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.16f)),
        colors=CardDefaults.outlinedCardColors(containerColor=MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Icon(painterResource(icon),null,modifier=Modifier.size(22.dp),tint=MaterialTheme.colorScheme.secondary)
            Text(title,style=MaterialTheme.typography.titleSmall)
            Text(subtitle,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun businessMatches(entry: BusinessExample,category: String,confirmed: Boolean): Boolean {
    val text=entry.title+entry.subtitle+entry.detail
    return when(category) {
        "" -> true
        "客户档案" -> entry.kind=="客户与会员"
        "会员管理" -> entry.kind=="客户与会员" && "会员" in text
        "演出年卡" -> entry.kind=="客户与会员" && "年卡" in text
        "权益记录","服务跟进","权益与服务" -> entry.kind=="权益与服务"
        "待确认服务" -> entry.kind=="权益与服务" && !confirmed
        "待办事项" -> entry.kind=="客户与会员" || entry.kind=="权益与服务" && !confirmed
        "商城订单" -> false // shortcut: 尚未接入商城，接入订单接口后替换空状态。
        "业务活动" -> entry.kind=="业务活动"
        else -> entry.kind=="业务活动" && category.removeSuffix("活动") in text
    }
}

@Composable private fun BusinessEntryGrid(onSelect: (String)->Unit) {
    val entries=listOf("客户档案","会员管理","演出年卡","权益记录","服务跟进","商城订单","演出活动","企业参访","沙龙活动")
    val icons=listOf(R.drawable.console_person,R.drawable.business_member,R.drawable.business_ticket,
        R.drawable.console_log,R.drawable.business_service,R.drawable.business_order,
        R.drawable.console_calendar,R.drawable.business_visit,R.drawable.business_salon)
    Surface(color=MaterialTheme.colorScheme.surface,shape=MaterialTheme.shapes.medium,
        border=BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.14f)),shadowElevation=1.dp) {
        Column(Modifier.padding(5.dp)) {
            entries.chunked(3).forEachIndexed {row,labels->
                if(row>0)HorizontalDivider(color=MaterialTheme.colorScheme.onSurface.copy(alpha=.1f))
                Row(Modifier.height(IntrinsicSize.Min)) {
                    labels.forEachIndexed {column,label->
                        if(column>0)VerticalDivider(color=MaterialTheme.colorScheme.onSurface.copy(alpha=.1f))
                        val index=row*3+column
                        Surface(onClick={onSelect(label)},modifier=Modifier.weight(1f),color=Color.Transparent,shape=MaterialTheme.shapes.small) {
                            Column(Modifier.heightIn(min=72.dp).padding(horizontal=3.dp,vertical=7.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Surface(color=if(index%2==0)MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primary.copy(alpha=.1f).compositeOver(MaterialTheme.colorScheme.surface),shape=MaterialTheme.shapes.small) {
                                    Box(Modifier.size(28.dp),contentAlignment=Alignment.Center) {
                                        Icon(painterResource(icons[index]),null,tint=MaterialTheme.colorScheme.secondary,modifier=Modifier.size(23.dp))
                                    }
                                }
                                Text(label,style=MaterialTheme.typography.labelLarge,textAlign=TextAlign.Center,maxLines=1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun BusinessSectionTitle(title: String,action: String,onClick: ()->Unit) {
    Row(Modifier.fillMaxWidth().padding(top=6.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(title,style=MaterialTheme.typography.titleMedium,modifier=Modifier.inkReadingSurface().weight(1f))
        ControlTextButton(onClick=onClick) {Text("$action ›",color=MaterialTheme.colorScheme.secondary)}
    }
}

@Composable private fun BusinessTodoTile(title: String,count: Int,warm: Boolean,modifier: Modifier,onClick: ()->Unit) {
    Surface(onClick=onClick,modifier=modifier,shape=MaterialTheme.shapes.medium,
        color=if(warm)MaterialTheme.colorScheme.primary.copy(alpha=.1f).compositeOver(MaterialTheme.colorScheme.surface) else MaterialTheme.colorScheme.secondaryContainer,
        contentColor=MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.padding(horizontal=12.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(count.toString().padStart(2,'0'),style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
                Icon(if(warm)Icons.Outlined.CheckCircle else Icons.Outlined.Person,null,modifier=Modifier.size(23.dp))
            }
            Text(title,style=MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable private fun BusinessActivityCard(entry: BusinessExample,date: java.time.LocalDate,badge: String,onClick: ()->Unit) {
    Surface(onClick=onClick,color=MaterialTheme.colorScheme.surface,shape=MaterialTheme.shapes.medium,
        border=BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.14f)),shadowElevation=1.dp,modifier=Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Surface(color=MaterialTheme.colorScheme.secondaryContainer,shape=MaterialTheme.shapes.small) {
                Column(Modifier.width(47.dp).padding(vertical=7.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text("${date.monthValue}月",style=MaterialTheme.typography.labelSmall)
                    Text(date.dayOfMonth.toString(),style=MaterialTheme.typography.titleLarge)
                }
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(entry.title,style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(entry.subtitle,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            Surface(color=MaterialTheme.colorScheme.secondaryContainer,shape=MaterialTheme.shapes.extraSmall) {
                Text(badge,style=MaterialTheme.typography.labelSmall,modifier=Modifier.padding(horizontal=6.dp,vertical=4.dp))
            }
        }
    }
}
