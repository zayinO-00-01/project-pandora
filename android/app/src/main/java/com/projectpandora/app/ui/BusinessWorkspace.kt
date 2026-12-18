package com.projectpandora.app.ui

import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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

private data class BusinessExample(val id: String,val kind: String,val title: String,val subtitle: String,val detail: String)
private val businessExamples=listOf(
    BusinessExample("customer-1","客户与会员","星河科技","企业客户 · 参访与沙龙","联系人：陈女士\n业务负责人：客户运营\n近期业务：秋季企业参访\n跟进记录：已确认参加意向，待确认人数。"),
    BusinessExample("customer-2","客户与会员","林女士","个人会员 · 商城与演出","会员类型：年度会员\n资格：有效\n演出年卡：剩余 6 次\n近期参与：会员沙龙\n待服务：权益使用说明回访。"),
    BusinessExample("service-1","权益与服务","会员权益使用回访","林女士 · 待确认","服务内容：说明会员权益和年卡使用方式。\n关联业务：会员服务"),
    BusinessExample("service-2","权益与服务","企业参访接待确认","星河科技 · 待确认","服务内容：确认参访人数、路线与现场接待。\n关联业务：企业参访"),
)

@Composable private fun PreviewNotice() {
    Surface(color=MaterialTheme.colorScheme.secondaryContainer,shape=MaterialTheme.shapes.small,modifier=Modifier.fillMaxWidth()) {
        Text("客户与服务",style=MaterialTheme.typography.labelSmall,modifier=Modifier.padding(10.dp))
    }
}
@Composable internal fun BusinessRow(title: String,subtitle: String,onClick: ()->Unit) {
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

@Composable internal fun StandaloneBusinessScreen(state: AppState,onRefreshChanged: ((()->Unit)?)->Unit,onService:(Long)->Unit,onCustomer:(Long)->Unit,openRecords: (Int)->Unit) {
    var category by rememberSaveable {mutableStateOf("")}
    var query by rememberSaveable {mutableStateOf("")}
    var selectedId by rememberSaveable {mutableStateOf<String?>(null)}
    var services by remember {mutableStateOf<List<CrmService>>(emptyList())}
    val confirmed=remember {mutableStateMapOf<String,Boolean>()}
    val session=state.session ?: return
    var shopping by rememberSaveable(session.server,session.userId) { mutableStateOf(false) }
    val motion=windowMotion(category to shopping)
    if (shopping) {
        Box(Modifier.fillMaxSize().then(motion)) { MallScreen(session) { shopping=false } }
        return
    }
    val preview=state.developmentPreview
    val scope=rememberCoroutineScope()
    var data by remember {mutableStateOf<CrmDashboard?>(null)}
    var records by remember {mutableStateOf<List<BusinessRecord>>(emptyList())}
    var loaded by remember {mutableStateOf(preview)}
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf<String?>(null)}

    val api=remember(session.server,preview) {if(preview)null else ApiClient(session.server)}
    fun failure(e: Exception)=if(e is ApiException && e.status==404)"当前服务器尚未部署客户业务接口，请更新后端后重试" else e.message ?: "业务请求失败，请重试"
    fun reload() {if(!preview && !busy)scope.launch {
        busy=true;error=null
        try {
            val client=requireNotNull(api)
            val result=withContext(Dispatchers.IO){client.crmDashboard(session)}
            data=result
            services=result.services
            loaded=true
            records=withContext(Dispatchers.IO){client.businessRecords(session)}
        }
        catch(e: kotlinx.coroutines.CancellationException){throw e}
        catch(e: Exception){data=null;services=emptyList();records=emptyList();loaded=false;error=failure(e)}
        finally {busy=false}
    }}
    DisposableEffect(busy,preview) {
        onRefreshChanged(if(!preview && !busy)({reload()}) else null)
        onDispose {onRefreshChanged(null)}
    }
    LaunchedEffect(Unit) {reload()}
    val examples=if(preview)businessExamples else records.filterNot {it.kind=="activity"}.map {BusinessExample(it.id.toString(),if(it.kind=="customer")"客户与会员" else "权益与服务",it.title,it.subtitle,it.detail)}
    val activities=services.mapNotNull {row->
        runCatching {java.time.LocalDateTime.parse(row.scheduledAt)}.getOrNull()?.let {it to row}
    }.sortedBy {it.first}
    fun isConfirmed(entry: BusinessExample)=if(preview)confirmed[entry.id]==true else records.any {it.id.toString()==entry.id && it.status=="confirmed"}
    val follow=services.filter {it.status=="PENDING" && it.customerId in data?.followCustomerIds.orEmpty()}.distinctBy {it.customerId}
    val awaiting=services.filter {it.id in data?.pendingServiceIds.orEmpty()}
    val selected=examples.firstOrNull {it.id==selectedId}
    BackHandler(enabled=category.isNotEmpty()) {category="";query=""}
    Column(Modifier.fillMaxSize().then(motion)) {
        LazyColumn(Modifier.weight(1f).padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(top=6.dp,bottom=24.dp)) {
                val dashboard=category.isEmpty() && query.isBlank()
                if(category.isNotEmpty())item {Text(category,style=MaterialTheme.typography.titleMedium,modifier=Modifier.inkReadingSurface())}
                if(preview)item {Text("业务概览",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())}
                if(busy)item {LinearProgressIndicator(Modifier.fillMaxWidth())}
                error?.let {message->item {Hint(message,true,onRetry={reload()})}}
                if(!dashboard)item {Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query,{query=it},placeholder={Text("搜索客户、会员或活动")},singleLine=true,modifier=Modifier.weight(1f),colors=OutlinedTextFieldDefaults.colors(focusedContainerColor=MaterialTheme.colorScheme.surface,unfocusedContainerColor=MaterialTheme.colorScheme.surface,disabledContainerColor=MaterialTheme.colorScheme.surface,unfocusedBorderColor=MaterialTheme.colorScheme.onSurface.copy(alpha=.2f)))

                }}
                if(category.isNotEmpty())item {
                    SmallBackButton(onClick={category="";query=""})
                }
                if(dashboard) {
                    item {BusinessEntryGrid { when(it) {
                        "积分商城" -> shopping=true
                        "客户档案" -> if(preview)category=it else openRecords(0)
                        "权益记录" -> if(preview)category=it else openRecords(1)
                        else -> category=it
                    } }}
                    if(loaded)item {BusinessSectionTitle("我的待办","查看全部") {category="待办事项"}}
                    if(loaded)item {Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        BusinessTodoTile("待跟进客户",if(preview)examples.size else follow.size,false,Modifier.weight(1f)) {category="待跟进客户"}
                        BusinessTodoTile("待确认服务",if(preview)0 else awaiting.size,true,Modifier.weight(1f)) {category="待确认服务"}
                    }}
                    item {BusinessSectionTitle("近期活动","全部活动") {if(preview)category="权益记录" else openRecords(1)}}
                }
                val kinds=mapOf("演出活动" to "SHOW","企业参访" to "VISIT","沙龙活动" to "SALON")
                if(!preview && category in listOf("会员管理","演出年卡")) {
                    val product=if(category=="会员管理")"MEMBERSHIP" else "ANNUAL_CARD"
                    val rows=data?.entitlements.orEmpty().filter {it.order.product==product &&
                        (it.customerName+it.order.plan.orEmpty()+it.order.entitlementStatus.orEmpty()).contains(query.trim(),true)}
                    if(rows.isEmpty() && !busy)item { Text("暂无匹配权益") }
                    items(rows,key={"benefit/${it.order.id}"}) { entry ->
                        val o=entry.order
                        BusinessRow(entry.customerName+" · "+(o.plan ?: category)+" · "+o.entitlementStatus,
                            listOfNotNull(o.benefit,o.remaining?.let {"剩余 $it/${o.quota} 次"},o.expiresOn?.let {"到期日 $it（不含）"}).joinToString("  ")) {onCustomer(entry.customerId)}
                        if(o.entitlementStatus=="待确认类型" && data?.canAssignPlan==true) Row {
                            listOf("JOY" to "悦享 · 半年3次","PREMIUM" to "尊享 · 一年6次").forEach { (code,title) ->
                                TextButton(enabled=!busy,onClick={scope.launch {
                                    busy=true
                                    try {withContext(Dispatchers.IO){requireNotNull(api).assignPlan(session,o.id,code)}}
                                    catch(e:Exception){error=failure(e);return@launch} finally{busy=false}
                                    reload()
                                }}) {Text(title)}
                            }
                        }
                    }
                } else if(!preview && category in listOf("待办事项","待跟进客户","待确认服务","服务跟进")) {
                    val people=if(category=="待办事项" || category=="待跟进客户") follow.filter {it.customerName.contains(query.trim(),true)} else emptyList()
                    val rows=when(category){
                        "待跟进客户" -> emptyList()
                        "服务跟进" -> services.filter {it.status=="PENDING"}
                        else -> awaiting
                    }.filter {(it.customerName+it.owner.name+it.description).contains(query.trim(),true)}.sortedBy {it.scheduledAt}
                    if(people.isNotEmpty())item {Text("待跟进客户 · ${people.size}")}
                    items(people,key={"customer/${it.customerId}"}) {row->BusinessRow(row.customerName,"查看服务与跟进记录"){onCustomer(row.customerId)}}
                    if(category=="待办事项" && rows.isNotEmpty())item {Text("待确认服务 · ${rows.size}")}
                    items(rows,key={"pending/${it.id}"}) {row->
                        val confirmed=row.id in data?.confirmedServiceIds.orEmpty()
                        BusinessRow(row.customerName+" · "+crmServiceKinds[row.kind].orEmpty()+if(confirmed)" · 已确认" else " · 待确认",
                            crmTime(row.scheduledAt)+"  "+row.owner.name+"\n"+row.description){onService(row.id)}
                        if(!confirmed && (row.editable || session.role=="FOUNDER")) TextButton(enabled=!busy,onClick={scope.launch {
                            busy=true
                            try {withContext(Dispatchers.IO){requireNotNull(api).confirmArrangement(session,row.id)}}
                            catch(e:Exception){error=failure(e);return@launch} finally{busy=false}
                            reload()
                        }}) {Text("确认安排")}
                    }
                    if(people.isEmpty() && rows.isEmpty() && !busy)item {Text("暂无匹配记录")}
                    if(category=="服务跟进") {
                        val history=examples.filter {it.kind=="权益与服务" && (it.title+it.subtitle).contains(query.trim(),true)}
                        if(history.isNotEmpty())item { Text("历史服务") }
                        items(history,key={"legacy/${it.id}"}) {e-> BusinessRow(e.title,if(isConfirmed(e))"已确认" else e.subtitle){selectedId=e.id} }
                    }
                } else if(dashboard || category in kinds) {
                    val entries=if(dashboard)activities.filter {it.second.status=="PENDING" && !it.first.toLocalDate().isBefore(today())}.take(5)
                        else activities.filter {(_,service)->service.kind==kinds[category] && (service.customerName+service.owner.name+service.description).contains(query.trim(),true)}
                    items(entries,key={"service/"+it.second.id}) {(date,row)->
                        BusinessActivityCard(row,date) {onService(row.id)}
                    }
                    if(loaded && entries.isEmpty())item {Text(if(dashboard)"暂无近期活动" else "暂无匹配记录",Modifier.inkReadingSurface().padding(16.dp))}
                } else {
                    val visible=examples.filter {entry->
                        businessMatches(entry,category,isConfirmed(entry)) &&
                    (query.isBlank() || (entry.title+entry.subtitle+entry.detail).contains(query.trim(),true))
                }
                items(visible,key={it.id}) {entry->
                    BusinessRow(entry.title,entry.subtitle+if(isConfirmed(entry))" · 已确认" else "") {selectedId=entry.id}
                }
                if(visible.isEmpty())item {Surface(color=MaterialTheme.colorScheme.surface,shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth()) {
                    Text(if(!loaded)if(busy)"正在读取业务数据…" else "尚未读取业务数据，请重试" else "暂无匹配记录",modifier=Modifier.padding(24.dp),color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                }}
        }
    }
    selected?.let {entry->AlertDialog(onDismissRequest={if(!busy)selectedId=null},title={Text(entry.title)},text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        if(preview)Text("业务详情",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
        Text(entry.detail)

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
    }) {Text(if(entry.kind=="权益与服务" && !isConfirmed(entry))"确认服务" else "关闭")}},dismissButton={if(entry.kind=="权益与服务")ControlTextButton(enabled=!busy,onClick={selectedId=null}) {Text("取消")}})}


}

@Composable fun BusinessHomeReminders() {
    var selected by remember {mutableStateOf<String?>(null)}
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("我的工作提醒",style=MaterialTheme.typography.titleMedium,modifier=Modifier.inkReadingSurface().weight(1f))
            Text("业务提醒",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())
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
                            Text("2项",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary,modifier=Modifier.semantics {contentDescription="2项提醒"})
                        }
                    }
                }
            }
        }
    }
    selected?.let {title->AlertDialog(onDismissRequest={selected=null},title={Text(title)},text={Text(
        if(title=="会员服务")"会员权益回访、企业参访接待待确认。\n可在公司 → 客户与活动 → 服务跟进中查看。"
        else "企业参访、会员沙龙待跟进。\n可在公司 → 客户与活动中查看近期活动。"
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
    selected?.let {title->AlertDialog(onDismissRequest={selected=null},title={Text(title)},text={Text("企业参访 · 秋季交流\n会员服务回访")},confirmButton={ControlTextButton(onClick={selected=null}) {Text("关闭")}})}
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
        else -> false
    }
}

@Composable private fun BusinessEntryGrid(onSelect: (String)->Unit) {
    val entries=listOf("客户档案","会员管理","演出年卡","权益记录","服务跟进","积分商城","演出活动","企业参访","沙龙活动")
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
                                Surface(color=Color.Transparent,shape=MaterialTheme.shapes.small) {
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

@Composable private fun BusinessActivityCard(row: CrmService,date: java.time.LocalDateTime,onClick: ()->Unit) {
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
                Text((crmServiceKinds[row.kind] ?: row.kind)+" · "+row.customerName,style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(crmTime(row.scheduledAt).takeLast(5)+"　负责人 "+row.owner.name,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            Surface(color=MaterialTheme.colorScheme.secondaryContainer,shape=MaterialTheme.shapes.extraSmall) {
                Text(serviceStatuses[row.status] ?: row.status,style=MaterialTheme.typography.labelSmall,modifier=Modifier.padding(horizontal=6.dp,vertical=4.dp))
            }
        }
    }
}
