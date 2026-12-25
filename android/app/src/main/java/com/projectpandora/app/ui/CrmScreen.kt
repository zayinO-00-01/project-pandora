package com.projectpandora.app.ui

import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import com.projectpandora.app.R
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.ui.Alignment
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel
import com.projectpandora.app.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val crmServiceKinds = linkedMapOf("VISIT" to "企业参访", "BANQUET" to "私宴", "SALON" to "沙龙", "SHOW" to "演出观演", "OTHER" to "普通活动 / 其他服务")
internal val serviceStatuses = linkedMapOf("" to "全部", "PENDING" to "待接待", "ACTIVE" to "进行中", "COMPLETED" to "已完成", "CANCELLED" to "已取消")
private fun CrmService.phase()=if(status=="PENDING" && (confirmed || !latestNote.isNullOrBlank())) "ACTIVE" else status
private val paymentStatuses = mapOf("NOT_APPLICABLE" to "不涉及收款", "UNPAID" to "未支付", "PARTIAL" to "部分支付",
    "PAID" to "已支付", "PARTIAL_REFUND" to "部分退款", "REFUNDED" to "已退款")
private val products = mapOf("MEMBERSHIP" to "商城会员", "ANNUAL_CARD" to "演出年卡", "GENERAL" to "商城订单")
internal fun crmTime(value: String?) = value?.replace('T', ' ')?.take(16).orEmpty()

private enum class CrmAction { GRANT, CUSTOMER, SERVICE, COMPLETE, CANCEL, TRANSFER, NOTE, CORRECT, USE, REVERSE, CASHBACK }

@Composable
internal fun CompanyBusinessScreen(
    state: AppState, model: PandoraViewModel,
    initialServiceId: Long? = null, initialCustomerId: Long? = null, onExit: (() -> Unit)? = null, initialTab: Int=0,
    initialEmployeeId: Long? = null, initialKind:String?=null, onRefreshChanged: ((() -> Unit)?) -> Unit = {},

) {
    val session = state.session ?: return
    if (state.developmentPreview) {
        Box(Modifier.padding(horizontal = 16.dp)) {
            EmptyCard("公司客户与业务", "连接服务器并使用公司账号登录后，即可管理客户和服务。")
        }
        return
    }
    val api = remember(session.server) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()
    val tab=if(initialEmployeeId==null)initialTab else 1
    var routes by rememberSaveable(initialServiceId,initialCustomerId) {
        mutableStateOf(arrayListOf(initialServiceId?.let { "service/$it" } ?: initialCustomerId?.let { "customer/$it" } ?: "list"))
    }
    var search by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    var employeeId by rememberSaveable { mutableStateOf(initialEmployeeId) }
    val route = routes.last()
    var revision by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var customers by remember { mutableStateOf<List<CrmCustomer>>(emptyList()) }
    var services by remember { mutableStateOf<List<CrmService>>(emptyList()) }
    var members by remember { mutableStateOf<List<CrmMember>>(emptyList()) }
    var benefits by rememberSaveable(route) { mutableStateOf(false) }
    var collapsedCompanies by rememberSaveable(session.userId,session.server) { mutableStateOf(arrayListOf<Long>()) }
    var tierFilter by rememberSaveable {mutableIntStateOf(0)}
    var tiers by remember {mutableStateOf<Map<Long,RosterEntry>>(emptyMap())}
    var customer by remember(route) { mutableStateOf<CrmCustomerDetail?>(null) }
    var service by remember(route) { mutableStateOf<CrmServiceDetail?>(null) }
    var grantNotice by remember(route) { mutableStateOf<String?>(null) }
    var access by remember(route) { mutableStateOf<CustomerAccess?>(null) }
    var gaps by remember { mutableStateOf(emptyList<Long>()) }
    var onlyGaps by rememberSaveable { mutableStateOf(false) }
    var onlyHandover by rememberSaveable { mutableStateOf(false) }
    var orders by remember(route) { mutableStateOf<List<CrmOrder>>(emptyList()) }
    var autoRegister by rememberSaveable {mutableStateOf(initialKind!=null)}
    var action by remember(route) { mutableStateOf<CrmAction?>(null) }
    var orderTarget by remember(route) { mutableStateOf<CrmOrder?>(null) }
    var useTarget by remember(route) { mutableStateOf<CrmCardUse?>(null) }
    val updateRefresh by rememberUpdatedState(onRefreshChanged)
    DisposableEffect(Unit) {
        updateRefresh { if (!busy) revision++ }
        onDispose { updateRefresh(null) }
    }

    val lifecycle=LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle,route,session) {
        var paused=false
        val observer=LifecycleEventObserver { _, event ->
            if(event==Lifecycle.Event.ON_PAUSE) paused=true
            if(event==Lifecycle.Event.ON_RESUME && paused) {
                paused=false
                if(!busy && action==null && route.startsWith("customer/") && session.role!="FOUNDER") {
                    customer=null
                    revision++
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    fun open(kind: String, id: Long) {
        val next = "$kind/$id"
        val index = routes.indexOf(next)
        routes = if (index >= 0) ArrayList(routes.take(index + 1)) else ArrayList(routes + next)
    }
    fun back() {
        if (busy) return
        if (routes.size > 1) routes = ArrayList(routes.dropLast(1)) else onExit?.invoke()
    }
    fun form(next: CrmAction) { actionError = null; action = next }
    fun <T> save(job: () -> T, after: (T) -> Unit = {}) {
        if (busy) return
        busy = true
        actionError = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { job() }
                action = null
                after(result)
                revision++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message ?: "操作失败，请重试"
            } finally { busy = false }
        }
    }

    LaunchedEffect(customer?.customer?.grantEndsAt,customers) {
        val end=(customers.mapNotNull {it.grantEndsAt}+listOfNotNull(customer?.customer?.grantEndsAt)).minOrNull()
        if(end!=null) {
            val millis=(customers+listOfNotNull(customer?.customer)).filter{it.grantEndsAt==end}.mapNotNull{it.grantRemainingMillis}.minOrNull()
                ?: java.time.Duration.between(java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")),java.time.LocalDateTime.parse(end)).toMillis()
            delay(millis.coerceAtLeast(0));customer=null;customers=emptyList();revision++
        }
    }
    BackHandler(enabled = routes.size > 1 || onExit != null) { back() }
    LaunchedEffect(session, route, revision) {
        loading = true
        error = null
        try {
            when {
                route.startsWith("customer/") -> {
                    val id = route.substringAfter('/').toLong()
                    val fresh=withContext(Dispatchers.IO){api.crmCustomer(session,id)}
                    customer=fresh
                    val result = withContext(Dispatchers.IO) {
                        Pair(api.crmOrders(session, id), api.crmMembers(session))
                    }
                    if(session.role=="FOUNDER") access=withContext(Dispatchers.IO){api.customerAccess(session,id)}
                    customers=withContext(Dispatchers.IO){api.crmCustomers(session)}
                    tiers=withContext(Dispatchers.IO){api.roster(session).associateBy{it.id}}
                    orders = result.first
                    members = result.second
                }
                route.startsWith("service/") -> {
                    val id = route.substringAfter('/').toLong()
                    val result = withContext(Dispatchers.IO) {
                        Triple(api.crmService(session, id), api.crmCustomers(session), api.crmMembers(session))
                    }
                    val current=result.first.service
                    orders=if(current.status=="COMPLETED") withContext(Dispatchers.IO){api.crmOrders(session,current.customerId)} else emptyList()
                    service = result.first
                    customers = result.second
                    members = result.third
                }
                else -> {
                    val result = withContext(Dispatchers.IO) {
                        Triple(api.crmCustomers(session), if(tab==1)api.crmServices(session) else emptyList(), api.crmMembers(session))
                    }
                    if(session.role=="FOUNDER" && tab==0) gaps=withContext(Dispatchers.IO){api.financeGaps(session)}
                    if(tab==0) tiers=withContext(Dispatchers.IO){api.roster(session).associateBy{it.id}}
                    customers = result.first
                    services = result.second
                    members = result.third
                    if(autoRegister){autoRegister=false;form(CrmAction.SERVICE)}
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is ApiException && e.status in listOf(403, 404)) {
                customer = null
                service = null
                error = if (route.startsWith("service/")) "服务不存在或你已无权查看。" else e.message
            } else {
                error = e.message ?: "暂时无法读取客户与业务，请重试"
            }
        } finally { loading = false }
    }

    var shipping by remember(route,session.userId,session.server) { mutableStateOf(false) }

    var mallOpen by rememberSaveable(route,session.userId,session.server) { mutableStateOf(false) }
    val motion = windowMotion(Triple(route, shipping, mallOpen))
    val mallCustomer = customer
    if (mallOpen && mallCustomer != null) {
        Box(Modifier.fillMaxSize().then(motion)) {
            MallScreen(session,mallCustomer.customer,direct=true,rebateOrders=orders,orderContent={
                ShopRecords(session,api,mallCustomer.customer.id,orders.filter { it.product=="GENERAL" },mallCustomer.services)
            }) { mallOpen=false }
        }
        return
    }
    val selectedCustomer = customer?.customer
    if (shipping && session.role=="FOUNDER" && selectedCustomer!=null) {
        Box(Modifier.fillMaxSize().then(motion)) { MallScreen(session,selectedCustomer) { shipping=false } }
        return
    }

    Column(Modifier.fillMaxSize().then(motion).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            if(route!="list" || onExit!=null) IconButton(onClick=::back,enabled=!busy){Icon(Icons.AutoMirrored.Outlined.ArrowBack,"返回")}
            Text(when {
                route.startsWith("service/") -> "服务详情"
                route.startsWith("customer/") -> "客户档案"
                tab==0 -> "客户名册"
                initialEmployeeId!=null -> "员工服务跟进"
                else -> "客户服务"
            },modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
            if(route=="list" && tab==1) RegisterService(!loading && customers.any {it.canRegisterService}) {form(CrmAction.SERVICE)}
            if(route=="list" && tab==0 && session.role=="FOUNDER") TextButton(onClick={form(CrmAction.CUSTOMER)},enabled=!loading){Text("新建客户 ＋")}
            if(route.startsWith("customer/") && session.role!="FOUNDER") TextButton(onClick={revision++},enabled=!loading && !busy){Text("刷新授权")}
            if(route.startsWith("customer/") && customer?.customer?.editable==true)TextButton(onClick={form(CrmAction.CUSTOMER)},enabled=!loading){Text("编辑档案")}
        }
        if(action==null) actionError?.let { Text(it,color=MaterialTheme.colorScheme.error) }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Hint(it, true, onRetry = { revision++ }) }
        if (error != null && customer == null && service == null) return@Column

        when {
            route == "list" && tab == 0 -> {
                val term = search.trim()
                val visible = customers.filter {
                    (tierFilter==0 || (tiers[it.id]?.level?:1)==tierFilter) && (!onlyGaps || it.id in gaps) && (term.isEmpty() || listOf(it.name, it.companyName, it.phone,it.id.toString()).any { text -> text.contains(term, ignoreCase = true) })
                }
                val counts = remember(customers) {
                    customers.groupBy { it.parentId }.mapValues { (_, members) ->
                        members.count { it.kind == "COMPANY" } to members.count { it.kind == "PERSON" }
                    }
                }
                val branches = remember(visible) {
                    companyBranches(visible.filter { it.kind == "COMPANY" })
                }
                LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(search, { search = it.take(120) },
                                placeholder = { Text("搜索姓名、公司或电话") }, colors=inkFieldColors(), singleLine = true, modifier = Modifier.weight(1f))

                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            listOf("全部","普通","悦享","尊享").forEachIndexed { i,name ->
                                FilterChip(tierFilter==i,{tierFilter=i},{Text(name)})
                            }
                        }
                    }
                    if(session.role=="FOUNDER")item {FilterChip(onlyGaps,{onlyGaps=!onlyGaps},{Text("待安排财务 ${gaps.size}")})}
                    if (visible.isEmpty() && !loading) item {
                        EmptyCard(if (onlyGaps) "暂无待安排财务的客户" else if (term.isEmpty()) "暂无客户" else "未找到符合条件的客户", if(onlyGaps) "已有财务接手或款项已结清。" else "可新建个人或企业客户。")
                    }
                    for(corp in listOf(true,false)) {
                        val group=visible.filter{(it.kind=="COMPANY")==corp}
                        if(group.isEmpty()) continue
                        item { CrmHeading((if(corp)"公司客户" else "个人客户")+"  ·  "+group.size) }
                        if (corp) {
                            items(branches, key = { it.first().first.id }) { branch ->
                                CompanyRelationshipCard(branch, counts, tiers, collapsedCompanies,
                                    toggle = { id ->
                                        collapsedCompanies = ArrayList(
                                            if (id in collapsedCompanies) collapsedCompanies - id else collapsedCompanies + id
                                        )
                                    },
                                    open = { open("customer", it) })
                            }
                        } else items(group,key={it.id}) { row ->
                            val parent=customers.find{it.id==row.parentId}
                            Surface(onClick={open("customer",row.id)},shape=MaterialTheme.shapes.small,
                                color=MaterialTheme.colorScheme.surface, shadowElevation=1.dp) {
                                Row(Modifier.fillMaxWidth().padding(start=12.dp,end=12.dp,top=11.dp,bottom=11.dp),
                                    horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                                    CustomerSeal(row,40)
                                    Column(Modifier.weight(1f)) {
                                        Text(row.name,style=MaterialTheme.typography.titleMedium)
                                        Text(listOf(parent?.name ?: row.companyName.ifBlank{"独立个人客户"},row.jobTitle)
                                            .filter{it.isNotBlank()}.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                                    }
                                    TierMark(tiers[row.id])
                                }
                            }
                        }
                    }
                }
            }
            route == "list" -> {
                val visible = services.filter { row ->
                        listOf(row.customerName,row.owner.name,row.participants.joinToString { it.name },crmServiceKinds[row.kind].orEmpty(),row.description).any {it.contains(search.trim(),true)} &&
                        (!onlyHandover || row.handoverRequired) && (status.isEmpty() || row.phase()==status) &&
                        (employeeId == null || row.owner.id == employeeId || row.participants.any { it.id == employeeId })
                }
                LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            OutlinedTextField(search,{search=it.take(120)},placeholder={Text("搜索客户、服务或负责人")},singleLine=true,modifier=Modifier.weight(1f),colors=inkFieldColors())
                        }
                    }
                    item {
                        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.weight(1f)){CrmPicker("服务状态",serviceStatuses.getValue(status),serviceStatuses.entries.map{it.key to it.value}){status=it}}
                            Box(Modifier.weight(1f)){CrmPicker("涉及成员",members.firstOrNull{it.id==employeeId}?.name ?: "所有成员",listOf(null to "所有成员")+members.map{it.id to it.name}){employeeId=it}}
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            listOf("全部","普通","悦享","尊享").forEachIndexed { i,name ->
                                FilterChip(tierFilter==i,{tierFilter=i},{Text(name)})
                            }
                        }
                    }
                    if(session.role=="FOUNDER")item {FilterChip(onlyHandover,{onlyHandover=!onlyHandover;status="";employeeId=null},{Text("待交接 ${services.count {it.handoverRequired}}")})}
                    if (visible.isEmpty() && !loading) item {
                        EmptyCard("暂无服务记录", if (customers.isEmpty()) "先到「客户档案」新建客户。" else "可登记参访、私宴、沙龙等服务。")
                    }
                    visible.sortedWith(compareBy<CrmService> {it.status!="PENDING"}.thenBy {it.scheduledAt})
                        .groupBy { (it.status=="PENDING") to it.scheduledAt.take(10) }.forEach {(key,entries)->
                            item {Text((if(key.first)"" else "已结束 · ")+key.second,Modifier.fillMaxWidth().inkReadingSurface().padding(vertical=6.dp),style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.secondary)}
                            items(entries,key={it.id}) {row->ServiceListItem(row,false){open("service",row.id)}}
                        }
                }
            }
            customer != null -> customer?.let { detail ->
                val row = detail.customer
                val corp=row.kind=="COMPANY"
                val parent=customers.find{it.id==row.parentId}
                val purchases=orders.filter{it.product!="ANNUAL_CARD"}
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        // The membership card below the tabs carries the customer name.
                        TabRow(if(benefits)1 else 0) {
                            Tab(!benefits,{benefits=false},text={Text(if(corp)"公司信息" else "个人信息")})
                            Tab(benefits,{benefits=true},text={Text("订单与权益")})
                        }
                        MembershipPanel(session,api,row,orders,tiers[row.id],detail.services) { mallOpen=true }
                    }
                    if(!benefits) {
                    item {
                        OutlinedCard(Modifier.fillMaxWidth(),border=androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.16f)),
                            colors=CardDefaults.outlinedCardColors(containerColor=MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                                Row(verticalAlignment=Alignment.CenterVertically){
                                    Text("客户资料",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                                    Text("档案编号 "+row.id,style=MaterialTheme.typography.labelSmall)
                                }
                                HorizontalDivider()
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                                    CustomerSeal(row,56)
                                    Column(Modifier.weight(1f)){
                                        Text(row.name,style=MaterialTheme.typography.titleLarge)
                                        Text(row.companyName.ifBlank {customerKind(row.kind)},color=MaterialTheme.colorScheme.secondary)
                                    }
                                }
                                row.grantEndsAt?.let {Text("限时资料可查看至 "+crmTime(it),style=MaterialTheme.typography.labelSmall)}
                                if(!row.editable && row.grantEndsAt==null && "phone" !in row.allowedFields) {
                                    Text("当前仅可查看基础资料，完整电话需另行授权。",style=MaterialTheme.typography.bodySmall)
                                }
                                Text("基本资料",style=MaterialTheme.typography.titleMedium)
                                if(!corp) {
                                    ArchiveField("性别",row.gender)
                                    ArchiveField("职务",row.jobTitle)
                                    ArchiveField("身份证号",row.idNumber)
                                }
                                if(parent!=null) ArchiveField(if(corp)"上级公司" else "所属公司",parent.name+" ›",Modifier.clickable{open("customer",parent.id)})
                                else if(!corp) ArchiveField("所属公司",row.companyName.ifBlank{"独立个人客户"})
                                val related=customers.filter { it.parentId==row.id || (corp && row.parentId!=null && it.parentId==row.parentId && it.kind=="COMPANY" && it.id!=row.id) }
                                related.forEach { member ->
                                    val relation=when {member.kind=="PERSON"->"任职联系人";member.parentId==row.id->"下属公司";else->"同级公司"}
                                    ArchiveField(relation,member.name+" ›",Modifier.clickable{open("customer",member.id)})
                                }
                                HorizontalDivider()
                                Text("联系方式",style=MaterialTheme.typography.titleMedium)
                                if(row.kind=="COMPANY") ArchiveField("对接人",row.contactName)
                                ArchiveField("电话",row.phone)
                                ArchiveField("电子邮箱",row.email)
                                if(session.role=="FOUNDER") {
                                    val address=defaultMallAddress(session,row.id)
                                    ArchiveField("收货地址",address ?: "查看收货地址 ›",
                                        Modifier.clickable {shipping=true}.padding(vertical=8.dp))
                                    grantNotice?.let {Text(it,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.primary)}
                                    FilledTonalButton(enabled=!loading && access!=null && error==null,onClick={grantNotice=null;form(CrmAction.GRANT)},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){
                                        Icon(Icons.Outlined.Lock,null,Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("信息授权管理")
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Surface(color=if(row.annualPurchased)Color(0xff195750) else MaterialTheme.colorScheme.surface,shape=MaterialTheme.shapes.medium){
                            Text(if(row.annualPurchased)"演出年卡　　已购买 ✓"+(row.annualCardLevel?.let { " · L$it" } ?: "") else "演出年卡　　未购买",Modifier.fillMaxWidth().padding(18.dp),
                                color=if(row.annualPurchased)Color.White else MaterialTheme.colorScheme.onSurface,style=MaterialTheme.typography.titleLarge)
                        }
                        Row(Modifier.fillMaxWidth().inkReadingSurface().padding(horizontal=12.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text("返现记录",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                            if (purchases.any { it.canEditCashback }) {
                                TextButton(onClick={orderTarget=null;form(CrmAction.CASHBACK)}) { Text("填写返现") }
                            }
                        }
                    }
                    val rebates=customerCashbackRecords(orders)
                    if(rebates.isEmpty()) item { Text("暂无返现",Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(12.dp)) }
                    else item {
                        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("当前可见订单 · ${rebates.size} 笔返现", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            Text("合计 " + yuan(rebates.sumOf { it.cashbackCents ?: 0L }),
                                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    items(rebates) { order ->
                        var expanded by remember(order.id){mutableStateOf(false)}
                        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).clickable{expanded=!expanded}.padding(12.dp)){
                            if(expanded) {
                                Text(order.description.orEmpty()+"　"+crmTime(order.orderedAt))
                                Text("实付 "+yuan(order.paidCents))
                            }
                        Row(Modifier.fillMaxWidth()) {
                            Text("订单 "+order.number,Modifier.weight(1f))
                            Text(yuan(order.cashbackCents)+" ›",color=MaterialTheme.colorScheme.secondary)
                        }
                        }
                    }
                    } else {
                        if(purchases.isEmpty())item {Text("暂无可查看的订单")}
                        items(purchases,key={it.id}) { order ->
                            OrderCard(order){use->orderTarget=order;useTarget=use;form(CrmAction.REVERSE)}
                            if(order.canEditCashback) TextButton(onClick={orderTarget=order;form(CrmAction.CASHBACK)}) {
                                Text("填写返现")
                            }
                            if(order.entitlementStatus=="待确认类型" && api.canAssignTier) {
                                Row {
                                    listOf("JOY" to "悦享会员","PREMIUM" to "尊享会员").forEach { (code,title) ->
                                        TextButton(enabled=!busy,onClick={save({api.assignPlan(session,order.id,code)})}) {Text(title)}
                                    }
                                }
                            }
                        }
                    }
                }
            }
            service != null -> service?.let { detail ->
                val row = detail.service
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Surface(shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.surface) {
                            Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp)) {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Text(crmServiceKinds[row.kind] ?: row.kind,Modifier.weight(1f).padding(vertical=12.dp),style=MaterialTheme.typography.titleLarge)
                                    Text(serviceStatuses[row.phase()].orEmpty(),color=MaterialTheme.colorScheme.primary)
                                }
                                ServiceField("客户",row.customerName+" ›"){open("customer",row.customerId)}
                                ServiceField("计划时间",crmTime(row.scheduledAt),if(row.editable && row.status=="PENDING")"修改安排" else null){form(CrmAction.SERVICE)}
                                ServiceField("负责人",row.owner.name,if(row.canTransfer)"转交" else null){form(CrmAction.TRANSFER)}
                                ServiceField("参加条件",accessText(row))
                                if(!row.guests.isNullOrEmpty()) ServiceField("参加员工",row.guests.joinToString("、"){it.name})
                                ServiceField("接待人员",row.participants.joinToString("、"){it.name}.ifEmpty {"无"})
                                row.actualAt?.let { ServiceField("实际时间",crmTime(it)) }
                                ServiceField("收款",paymentStatuses[row.paymentStatus].orEmpty())
                                ServiceField("备注",row.description.ifBlank {"无"})
                            }
                        }
                    }
                    if(row.status=="PENDING" && !row.confirmed && (row.editable || session.role=="FOUNDER"))item {
                        TextButton(enabled=!busy,onClick={save({api.confirmArrangement(session,row.id)})}) {Text("确认接待安排")}
                    }
                    if(row.editable && row.status=="PENDING")item {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                            ControlTextButton(onClick={form(CrmAction.CANCEL)},modifier=Modifier.weight(1f)){Text("取消服务")}
                            Button(onClick={form(CrmAction.COMPLETE)},modifier=Modifier.weight(1.7f).heightIn(min=48.dp),
                                colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.secondary)){Text("✓  完成服务")}
                        }
                    }
                    if(row.status=="COMPLETED") item {
                        val consumed=orders.firstOrNull { o->o.uses.any{it.serviceId==row.id} }
                        if(consumed!=null) {
                            val use=consumed.uses.first{it.serviceId==row.id}
                            Text(if(use.reversedAt!=null) "核销已撤销" else if(row.kind in listOf("SALON","VISIT")) "已扣除 1 次沙龙／参访权益" else "权益已核销")
                            if(consumed.mayReverse && use.reversedAt==null) TextButton(onClick={
                                orderTarget=consumed;useTarget=use;form(CrmAction.REVERSE)
                            }) {Text("撤销核销")}
                        } else if(orders.any{it.matches(row,session.userId)}) {
                            TextButton(onClick={form(CrmAction.USE)}) {Text("核销本次权益")}
                        }
                    }
                    if(row.status=="COMPLETED" && (session.role=="FOUNDER" || row.owner.id==session.userId)) item {
                        ShopRecords(session,api,row.customerId,emptyList(),listOf(row),true)
                    }
                    if (row.canCorrect) item { ControlTextButton(onClick = { form(CrmAction.CORRECT) }) { Text("更正完成记录") } }
                    item {
                        Row(Modifier.fillMaxWidth().inkReadingSurface().padding(12.dp), verticalAlignment=Alignment.CenterVertically) {
                            Text("服务过程　"+detail.history.count{it.eventType=="NOTE"}+" 条上传",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                            if(row.status!="CANCELLED" && (row.owner.id==session.userId || row.participants.any{it.id==session.userId}))
                                Button(onClick={form(CrmAction.NOTE)}) { Text("＋ 上传服务内容") }
                        }
                    }
                    val timeline = detail.history.filter { it.eventType != "TASK_LINKED" }
                    if (timeline.isNotEmpty()) item { ServiceTimeline(timeline) }
                }
            }
        }
    }
    val dismiss = { if (!busy) action = null }
    val row = service?.service
    when (action) {
        CrmAction.GRANT -> customer?.let {detail-> access?.let {permission-> CrmGrantForm(detail.customer,members.filter{it.id!=session.userId},permission,busy,actionError,dismiss) {user,visible,fullContact,fields,start,end->
            val customerId=detail.customer.id
            val employee=members.first {it.id==user}.name
            save({
                api.grantCrmCustomer(session,customerId,user,visible,fullContact,fields,start,end)
                val saved=api.customerAccess(session,customerId)
                check(saved.matchesGrant(user,visible,fullContact,fields,start,end)) {"授权状态与选择不一致，请刷新档案后核对。"}
                saved
            }) { saved ->
                access=saved
                val range=if(!visible) "已收回权限" else listOfNotNull("档案可见",if(fullContact) "完整联系方式" else null,
                    if(fields.isNotEmpty()) "${fields.size} 项限时资料" else null).joinToString("、")
                grantNotice="$employee：$range"
            } }
        }}
        CrmAction.CUSTOMER -> CrmCustomerForm(customer?.customer, customers,busy, actionError, dismiss) { input ->
            val customerId = customer?.customer?.id
            save({ api.saveCrmCustomer(session, customerId, input) }) { saved ->
                customer = customer?.takeIf { it.customer.id == saved.id }?.copy(customer = saved)
                customers = if (customers.any { it.id == saved.id }) {
                    customers.map { if (it.id == saved.id) saved else it }
                } else customers + saved
                open("customer", saved.id)
            }
        }
        CrmAction.SERVICE -> CrmServiceForm(row, customer?.customer, customers, members, busy, actionError, dismiss, state, model, initialKind) { input ->
            save({ api.saveCrmService(session, row?.id, input) }) { open("service", it.service.id) }
        }
        CrmAction.COMPLETE -> if (row != null) CrmCompleteForm(busy, actionError, dismiss) { date ->
            save({ api.crmServiceStatus(session, row.id, "COMPLETED", date) })
        }
        CrmAction.CANCEL -> if (row != null) CrmConfirm("取消服务", "取消后会保留记录，已收款项由财务另行处理。", busy, actionError, dismiss) {
            save({ api.crmServiceStatus(session, row.id, "CANCELLED", null) })
        }
        CrmAction.TRANSFER -> if (row != null) CrmChoiceForm("转交负责人", "新负责人", (service?.transferCandidates ?: members).filter { candidate ->
            candidate.id != row.owner.id && row.guests.orEmpty().none { it.id == candidate.id }
        }.map { it.id to it.name },
            "转交原因", busy, actionError, dismiss) { owner, reason ->
            save({ api.crmTransfer(session, row.id, owner, reason) }) {
                if (routes.size > 1) routes = ArrayList(routes.dropLast(1))
                else onExit?.invoke()
            }
        }
        CrmAction.NOTE -> if (row != null) CrmTextForm("上传服务内容", "本次服务内容", 2000, busy, actionError, dismiss, row.customerName+" · "+crmServiceKinds[row.kind]+"\n上传人　"+(session.displayName ?: session.username)+"\n服务时间　提交成功时自动记录") {
            save({ api.crmFollowUp(session, row.id, it) })
        }
        CrmAction.CORRECT -> if (row != null) CrmCorrectionForm(row, customers, members, busy, actionError, dismiss) { cid, owner, date, description, reason ->
            save({ api.crmCorrect(session, row.id, cid, owner, date, description, reason) })
        }
        CrmAction.USE -> if(row!=null) {
            val choices=orders.filter{it.matches(row,session.userId)}
            CrmChoiceForm("核销本次权益","选择权益",choices.mapIndexed { index,o ->
                o.id to if(o.product=="ANNUAL_CARD") "年卡权益 "+(index+1) else o.plan.orEmpty()+" · "+o.number
            },null,busy,actionError,dismiss) {id,_->save({api.crmUseCard(session,id,row.id)})}
        }
        CrmAction.CASHBACK -> {
            val choices=orders.filter { it.canEditCashback }
            val selected=orderTarget
            if (selected==null) {
                CrmChoiceForm("填写返现","选择订单",choices.map { it.id to it.number },null,busy,actionError,dismiss) { id,_ ->
                    orderTarget=choices.firstOrNull { it.id==id }
                }
            } else {
                var amount by rememberSaveable(selected.id) {
                    mutableStateOf(java.math.BigDecimal.valueOf(selected.cashbackCents ?: 0L,2).toPlainString())
                }
                val cents=runCatching { amount.trim().toBigDecimal().movePointRight(2).longValueExact() }.getOrNull()
                CrmDialog("订单 ${selected.number}",busy,actionError,cents!=null && cents>=0,dismiss,{
                    save({ api.updateCrmCashback(session,selected.id,requireNotNull(cents)) }) { updated ->
                        orders=orders.map { if(it.id==updated.id) updated else it }
                    }
                }) {
                    OutlinedTextField(amount,{amount=it.take(16)},label={Text("返现金额（元）")},
                        modifier=Modifier.fillMaxWidth(),singleLine=true,colors=inkFieldColors(),
                        keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType=androidx.compose.ui.text.input.KeyboardType.Decimal))
                }
            }
        }
        CrmAction.REVERSE -> orderTarget?.let { order -> useTarget?.let { use ->
            CrmTextForm("撤销该次核销", "撤销原因", 500, busy, actionError, dismiss) {
                save({ api.crmReverseCard(session, order.id, use.id, it) })
            }
        } }
        null -> Unit
    }
}

internal fun customerCashbackRecords(orders:List<CrmOrder>) = orders.filter {
    it.product!="ANNUAL_CARD" && it.status!="REFUNDED" && (it.cashbackCents ?: 0L)>0
}

private fun yuan(cents:Long?)="¥ "+java.math.BigDecimal.valueOf(cents?:0,2).toPlainString()

internal fun companyTree(rows:List<CrmCustomer>):List<Pair<CrmCustomer,Int>> {
    val children=rows.groupBy{it.parentId}
    val ids=rows.map{it.id}.toSet()
    val seen=mutableSetOf<Long>()
    val result=mutableListOf<Pair<CrmCustomer,Int>>()
    fun visit(row:CrmCustomer,depth:Int) {
        if(!seen.add(row.id))return
        result.add(row to depth)
        children[row.id].orEmpty().forEach{visit(it,depth+1)}
    }
    rows.filter{it.parentId !in ids}.forEach{visit(it,0)}
    rows.forEach{visit(it,0)}
    return result
}

internal fun companyBranches(rows: List<CrmCustomer>): List<List<Pair<CrmCustomer, Int>>> {
    val branches = mutableListOf<MutableList<Pair<CrmCustomer, Int>>>()
    companyTree(rows).forEach { node ->
        if (node.second == 0) branches.add(mutableListOf())
        branches.last().add(node)
    }
    return branches
}

@Composable
internal fun CompanyRelationshipCard(
    nodes: List<Pair<CrmCustomer, Int>>,
    counts: Map<Long?, Pair<Int, Int>>,
    tiers: Map<Long, RosterEntry>,
    collapsed: List<Long>,
    toggle: (Long) -> Unit,
    open: (Long) -> Unit,
    selectableIds: Set<Long>? = null,
    selectedId: Long? = null,
) {
    val lastSibling = remember(nodes) {
        nodes.filter { it.second > 0 }.groupBy { it.first.parentId }
            .mapValues { (_, siblings) -> siblings.last().first.id }
    }
    val visible = remember(nodes, collapsed) {
        buildList {
            var hiddenBelow: Int? = null
            nodes.forEachIndexed { index, (customer, depth) ->
                if (hiddenBelow?.let { depth > it } == true) return@forEachIndexed
                hiddenBelow = null
                add(index)
                if (customer.id in collapsed) hiddenBelow = depth
            }
        }
    }
    val hasChildren = nodes.size > 1
    val line = MaterialTheme.colorScheme.primary.copy(alpha = .72f)
    val rootTint = MaterialTheme.colorScheme.primary.copy(alpha = .09f)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = if (selectableIds == null) 1.dp else 0.dp,
    ) {
        // Keep the name readable even in hierarchies deeper than the usual two or three levels.
        val picker = selectableIds != null
        val maxDepth = (visible.maxOfOrNull { nodes[it].second } ?: 1).coerceAtLeast(1)
        val step = if (picker) minOf(18f, 54f / maxDepth).dp else minOf(24f, 94f / maxDepth).dp
        val inset = if (picker) 8.dp else 12.dp
        val avatarSize = if (picker) 30 else 36
        val continuing = mutableListOf<Boolean>()
        Column {
            visible.forEach { index ->
                val (customer, depth) = nodes[index]
                val hasBranch = (nodes.getOrNull(index + 1)?.second ?: 0) > depth
                val expanded = hasBranch && customer.id !in collapsed
                val hasNextSibling = depth > 0 && lastSibling[customer.parentId] != customer.id
                while (continuing.size > depth) continuing.removeAt(continuing.lastIndex)
                val ancestorBranches = continuing.drop(1)
                continuing.add(hasNextSibling)
                val (companies, contacts) = counts[customer.id] ?: (0 to 0)
                val level = tiers[customer.id]?.level ?: 1
                val badgeInk = when (level) {
                    3 -> Color(0xff805230)
                    2 -> Color(0xff195750)
                    else -> Color(0xff495b65)
                }
                val selected = picker && selectedId == customer.id
                val enabled = selectableIds == null || customer.id in selectableIds
                val interaction = if (picker) {
                    Modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = { open(customer.id) })
                } else Modifier.clickable(onClick = { open(customer.id) })
                val background = when {
                    selected -> MaterialTheme.colorScheme.primary.copy(alpha = .15f)
                    depth == 0 && hasChildren -> rootTint
                    else -> Color.Transparent
                }
                Row(
                    Modifier.fillMaxWidth()
                        .background(background)
                        .drawBehind {
                            val x = (inset + avatarSize.dp / 2).toPx()
                            val offset = step.toPx()
                            val center = size.height / 2
                            val width = 1.5.dp.toPx()
                            ancestorBranches.forEachIndexed { slot, continues ->
                                if (continues) {
                                    val branch = x + slot * offset
                                    drawLine(line, Offset(branch, 0f), Offset(branch, size.height), width)
                                }
                            }
                            val current = x + depth * offset
                            if (depth > 0) {
                                val parent = current - offset
                                drawLine(line, Offset(parent, 0f), Offset(parent, if (hasNextSibling) size.height else center), width)
                                drawLine(line, Offset(parent, center), Offset(current, center), width)
                            }
                            if (expanded) drawLine(line, Offset(current, center), Offset(current, size.height), width)
                        }
                        .then(interaction)
                        .heightIn(min = if (picker) 52.dp else 58.dp)
                        .padding(start = inset + step * depth, end = inset, top = 6.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (picker) 6.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The opaque seal masks the half of the line underneath its face.
                    Box(Modifier.background(MaterialTheme.colorScheme.surface, CircleShape)) {
                        CustomerSeal(customer, avatarSize)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(customer.name, style = if (picker) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
                        val subtitle = when {
                            !picker || hasBranch -> "下属公司 $companies · 联系人 $contacts"
                            customer.kind == "PERSON" && depth > 0 -> "公司联系人"
                            customer.kind == "PERSON" -> "独立个人客户"
                            depth > 0 -> "下属公司"
                            else -> "独立公司"
                        }
                        Text(subtitle, style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!picker) Surface(color = badgeInk, contentColor = Color.White, shape = CircleShape,
                        modifier = Modifier.semantics { contentDescription = tierName(level) }) {
                        Text("L$level", Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium)
                    }
                    if (hasBranch) IconButton(onClick = { toggle(customer.id) },
                        modifier = Modifier.size(if (picker) 32.dp else 40.dp)) {
                        Icon(
                            if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            if (expanded) "收起${customer.name}的下属公司" else "展开${customer.name}的下属公司",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (picker && enabled) RadioButton(selected = selected, onClick = null, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

@Composable
private fun ServiceTimeline(events: List<CrmEvent>) {
    val track = MaterialTheme.colorScheme.primary.copy(alpha = .55f)
    val uploadDot = MaterialTheme.colorScheme.secondary
    val eventDot = MaterialTheme.colorScheme.primary
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.small,
    ) {
        Column {
            events.forEachIndexed { index, event ->
                key(event.id) {
                    Row(
                        Modifier.fillMaxWidth().drawBehind {
                            val x = 19.dp.toPx()
                            val y = 22.dp.toPx()
                            val radius = 4.dp.toPx()
                            val start = if (index == 0) y else 0f
                            val end = if (index == events.lastIndex) y else size.height
                            if (end > start) drawLine(track, Offset(x, start), Offset(x, end), 1.5.dp.toPx())
                            drawCircle(if (event.eventType == "NOTE") uploadDot else eventDot, radius, Offset(x, y))
                        }.padding(start = 36.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(event.actor, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                Text(crmTime(event.recordedAt), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(event.detail)
                        }
                    }
                }
            }
        }
    }
}

private fun customerKind(kind: String) = if (kind == "COMPANY") "企业客户" else "个人客户"

@Composable
private fun CrmHeading(title: String, detail: String? = null) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun CrmListItem(title: String, detail: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(vertical=14.dp,horizontal=4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp));HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun ServiceListItem(service: CrmService,showDate:Boolean=true,open: () -> Unit) {
    val (ink,icon)=when(service.kind) {
        "VISIT" -> Color(0xFF276458) to R.drawable.business_visit
        "SALON" -> Color(0xFFA34C2D) to R.drawable.business_salon
        "SHOW" -> Color(0xFF425F86) to R.drawable.business_ticket
        "BANQUET" -> Color(0xFF86632B) to R.drawable.business_order
        else -> Color(0xFF725D7C) to R.drawable.business_service
    }
    val time=crmTime(service.scheduledAt)
    Surface(onClick=open,shape=MaterialTheme.shapes.small,color=MaterialTheme.colorScheme.surface,shadowElevation=2.dp) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(Brush.horizontalGradient(listOf(ink.copy(alpha=.16f),Color.Transparent))),
            verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(ink))
            Column(Modifier.width(76.dp).padding(vertical=12.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Icon(painterResource(icon),null,Modifier.size(21.dp),tint=if(LocalAppearance.current.mode==Appearance.DARK)MaterialTheme.colorScheme.secondary else ink)
                Text(time.takeLast(5),style=MaterialTheme.typography.titleSmall)
            }
            VerticalDivider(Modifier.fillMaxHeight(.58f))
            Column(Modifier.weight(1f).padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text((crmServiceKinds[service.kind] ?: service.kind)+" · "+service.customerName,style=MaterialTheme.typography.titleSmall)
                if(showDate)Text(time.take(10),style=MaterialTheme.typography.bodySmall)
                Text("服务员工　"+(listOf(service.owner)+service.participants).distinctBy{it.id}.joinToString("、"){it.name},style=MaterialTheme.typography.bodySmall)
                service.latestNote?.let {Text(it,style=MaterialTheme.typography.bodySmall,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)}
                service.actualAt?.let {Text("实际 "+crmTime(it),style=MaterialTheme.typography.bodySmall)}
            }
            Text(serviceStatuses[service.phase()].orEmpty()+" ›",Modifier.padding(end=10.dp),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable private fun RegisterService(enabled:Boolean,onClick:()->Unit) {
    TextButton(onClick=onClick,enabled=enabled) {
        Text("登记服务")
        Icon(Icons.Outlined.Add,null,Modifier.size(19.dp))
    }
}

@Composable private fun CustomerSeal(customer:CrmCustomer,size:Int) {
    val ink=listOf(Color(0xFF29635B),Color(0xFF974B32),Color(0xFF3D5879),Color(0xFF765B83),Color(0xFF805920))[(customer.id%5).toInt()]
    Box(Modifier.size(size.dp).background(Brush.linearGradient(listOf(ink.copy(alpha=.08f),ink.copy(alpha=.28f))),CircleShape),contentAlignment=Alignment.Center){
        Text(customer.name.take(1),style=MaterialTheme.typography.titleLarge,color=if(LocalAppearance.current.mode==Appearance.DARK)MaterialTheme.colorScheme.onSurface else ink)
    }
}

@Composable
private fun OrderCard(order: CrmOrder, onReverse: (CrmCardUse) -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("${order.plan ?: products[order.product]} · ${order.entitlementStatus ?: paymentStatuses[order.status]}", style = MaterialTheme.typography.titleSmall)
            Text("${order.source} · ${order.number}")
            order.description?.takeIf{it.isNotBlank()}?.let {Text(it)}
            order.orderedAt?.let {Text("下单日期　"+it.take(10))}
            order.paidCents?.let {Text("实付　"+yuan(it))}
            order.cashbackCents?.takeIf{it>0}?.let {Text("合作返现　"+yuan(it),color=MaterialTheme.colorScheme.secondary)}
            order.expiresOn?.let { Text("有效期：${order.startsOn} 至 $it（不含当日）") }
            order.benefit?.let {Text(it)}
            order.remaining?.let { Text("剩余 $it / ${order.quota ?: 6} 次") }
            order.uses.forEach { use ->
                HorizontalDivider()
                Text(if (use.reversedAt == null) "已核销 · ${crmTime(use.usedAt)}" else "已撤销 · ${use.reverseReason}")
                if (order.mayReverse && use.reversedAt == null) ControlTextButton(onClick = { onReverse(use) }) { Text("撤销核销") }
            }
        }
    }
}

@Composable private fun ServiceField(label:String,value:String,action:String?=null,onClick:(()->Unit)?=null) {
    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
    Row(Modifier.fillMaxWidth().heightIn(min=46.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.width(68.dp),style=MaterialTheme.typography.bodyMedium)
        if(label=="客户" && onClick!=null) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick=onClick){Text(value)}
        } else {
            Text(value,Modifier.weight(1f).padding(vertical=8.dp),textAlign=androidx.compose.ui.text.style.TextAlign.End)
            if(action!=null && onClick!=null)TextButton(onClick=onClick,modifier=Modifier.widthIn(min=76.dp),contentPadding=PaddingValues(horizontal=6.dp)){
                Text(action,color=MaterialTheme.colorScheme.secondary)
            }
        }
    }
}
