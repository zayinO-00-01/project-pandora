package com.projectpandora.app.ui

import androidx.activity.compose.BackHandler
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

internal val crmServiceKinds = linkedMapOf("VISIT" to "企业参访", "BANQUET" to "私宴", "SALON" to "沙龙", "SHOW" to "演出观演", "OTHER" to "其他服务")
internal val serviceStatuses = linkedMapOf("" to "全部", "PENDING" to "待服务", "COMPLETED" to "已完成", "CANCELLED" to "已取消")
private val paymentStatuses = mapOf("NOT_APPLICABLE" to "不涉及收款", "UNPAID" to "未支付", "PARTIAL" to "部分支付",
    "PAID" to "已支付", "PARTIAL_REFUND" to "部分退款", "REFUNDED" to "已退款")
private val products = mapOf("MEMBERSHIP" to "商城会员", "ANNUAL_CARD" to "演出年卡", "GENERAL" to "商城订单")
internal fun crmTime(value: String?) = value?.replace('T', ' ')?.take(16).orEmpty()

private enum class CrmAction { GRANT, CUSTOMER, SERVICE, COMPLETE, CANCEL, TRANSFER, NOTE, LINK, CORRECT, USE, REVERSE }

@Composable
internal fun CompanyBusinessScreen(
    state: AppState, model: PandoraViewModel,
    initialServiceId: Long? = null, initialCustomerId: Long? = null, onExit: (() -> Unit)? = null, initialTab: Int=0,
    initialEmployeeId: Long? = null, onRefreshChanged: ((() -> Unit)?) -> Unit = {},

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
    var customer by remember(route) { mutableStateOf<CrmCustomerDetail?>(null) }
    var service by remember(route) { mutableStateOf<CrmServiceDetail?>(null) }
    var access by remember(route) { mutableStateOf<CustomerAccess?>(null) }
    var gaps by remember { mutableStateOf(emptyList<Long>()) }
    var onlyGaps by rememberSaveable { mutableStateOf(false) }
    var onlyHandover by rememberSaveable { mutableStateOf(false) }
    var orders by remember(route) { mutableStateOf<List<CrmOrder>>(emptyList()) }
    var action by remember(route) { mutableStateOf<CrmAction?>(null) }
    var orderTarget by remember(route) { mutableStateOf<CrmOrder?>(null) }
    var useTarget by remember(route) { mutableStateOf<CrmCardUse?>(null) }
    val updateRefresh by rememberUpdatedState(onRefreshChanged)
    DisposableEffect(Unit) {
        updateRefresh { if (!busy) revision++ }
        onDispose { updateRefresh(null) }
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
                    val result = withContext(Dispatchers.IO) {
                        Triple(api.crmCustomer(session, id), api.crmOrders(session, id), api.crmMembers(session))
                    }
                    if(session.role=="FOUNDER") access=withContext(Dispatchers.IO){api.customerAccess(session,id)}
                    customer = result.first
                    orders = result.second
                    members = result.third
                }
                route.startsWith("service/") -> {
                    val id = route.substringAfter('/').toLong()
                    val result = withContext(Dispatchers.IO) {
                        Triple(api.crmService(session, id), api.crmCustomers(session), api.crmMembers(session))
                    }
                    service = result.first
                    customers = result.second
                    members = result.third
                }
                else -> {
                    val result = withContext(Dispatchers.IO) {
                        Triple(api.crmCustomers(session), api.crmServices(session), api.crmMembers(session))
                    }
                    if(session.role=="FOUNDER" && tab==0) gaps=withContext(Dispatchers.IO){api.financeGaps(session)}
                    customers = result.first
                    services = result.second
                    members = result.third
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

    val motion = windowMotion(route to shipping)
    val selectedCustomer = customer?.customer
    if (shipping && session.role=="FOUNDER" && selectedCustomer!=null) {
        Box(Modifier.fillMaxSize().then(motion)) { MallScreen(session,selectedCustomer) { shipping=false } }
        return
    }

    Column(Modifier.fillMaxSize().then(motion).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=::back,enabled=!busy){Icon(Icons.AutoMirrored.Outlined.ArrowBack,"返回")}
            Text(when {
                route.startsWith("service/") -> "服务详情"
                route.startsWith("customer/") || tab==0 -> "客户档案"
                initialEmployeeId!=null -> "我的业务记录"
                else -> "权益记录"
            },modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
            if(route=="list" && tab==1) RegisterService(!loading && customers.any {it.canRegisterService}) {form(CrmAction.SERVICE)}
            if(route=="list" && tab==0 && session.role=="FOUNDER") TextButton(onClick={form(CrmAction.CUSTOMER)},enabled=!loading){Text("新建客户 ＋")}
            if(customer?.customer?.editable==true)TextButton(onClick={form(CrmAction.CUSTOMER)},enabled=!loading){Text("编辑档案")}
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Hint(it, true, onRetry = { revision++ }) }
        if (error != null && customer == null && service == null) return@Column

        when {
            route == "list" && tab == 0 -> {
                val term = search.trim()
                val visible = customers.filter {
                    (!onlyGaps || it.id in gaps) && (term.isEmpty() || listOf(it.name, it.companyName, it.phone).any { text -> text.contains(term, ignoreCase = true) })
                }
                LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(search, { search = it.take(120) },
                                placeholder = { Text("搜索姓名、公司或电话") }, singleLine = true, modifier = Modifier.weight(1f))

                        }
                    }
                    if(session.role=="FOUNDER")item {FilterChip(onlyGaps,{onlyGaps=!onlyGaps},{Text("待安排财务 ${gaps.size}")})}
                    if (visible.isEmpty() && !loading) item {
                        EmptyCard(if (onlyGaps) "暂无待安排财务的客户" else if (term.isEmpty()) "暂无客户" else "未找到符合条件的客户", if(onlyGaps) "已有财务接手或款项已结清。" else "可新建个人或企业客户。")
                    }
                    visible.groupBy {it.companyName.ifBlank {"待补全公司"}}.forEach {(company,people)->
                        item(key="company/$company") {
                            Row(Modifier.fillMaxWidth().padding(top=12.dp,bottom=4.dp),verticalAlignment=Alignment.CenterVertically) {
                                Box(Modifier.size(4.dp,16.dp).background(MaterialTheme.colorScheme.primary))
                                Text(company,Modifier.weight(1f).padding(start=8.dp),style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.secondary)
                                Text(people.size.toString()+" 人",style=MaterialTheme.typography.labelMedium)
                            }
                        }
                        items(people,key={it.id}) {row->
                            Surface(onClick={open("customer",row.id)},color=MaterialTheme.colorScheme.surface,shadowElevation=1.dp) {
                                Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                                    CustomerSeal(row,42)
                                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                        Text(row.name,style=MaterialTheme.typography.titleMedium)
                                        Text(listOf(row.jobTitle,row.gender,row.phone).filter(String::isNotBlank).joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                                    }
                                    Text("›",style=MaterialTheme.typography.titleLarge)
                                }
                            }
                        }
                    }
                }
            }
            route == "list" -> {
                val visible = services.filter { row ->
                        listOf(row.customerName,row.owner.name,crmServiceKinds[row.kind].orEmpty(),row.description).any {it.contains(search.trim(),true)} &&
                        (!onlyHandover || row.handoverRequired) && (status.isEmpty() || row.status==status) &&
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
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                row.grantEndsAt?.let {Text("授权至 "+crmTime(it),style=MaterialTheme.typography.labelSmall)}
                                Text("基本资料",style=MaterialTheme.typography.titleMedium)
                                ArchiveField("姓名",row.name)
                                ArchiveField("性别",row.gender)
                                ArchiveField("公司",row.companyName)
                                ArchiveField("职务",row.jobTitle)
                                ArchiveField("身份证号",row.idNumber)
                                HorizontalDivider()
                                Text("联系方式",style=MaterialTheme.typography.titleMedium)
                                if(row.kind=="COMPANY") ArchiveField("对接人",row.contactName)
                                ArchiveField("电话",row.phone)
                                ArchiveField("电子邮箱",row.email)
                                if(session.role=="FOUNDER") {
                                    val address=defaultMallAddress(session,row.id)
                                    ArchiveField("收货地址",address ?: "查看收货地址 ›",
                                        Modifier.clickable {shipping=true}.padding(vertical=8.dp))
                                    FilledTonalButton(onClick={form(CrmAction.GRANT)},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){
                                        Icon(Icons.Outlined.Lock,null,Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("信息授权管理")
                                    }
                                }
                            }
                        }
                    }
                    item { CrmHeading("订单与权益") }
                    if (orders.isEmpty()) item { Text("暂无可查看的订单") }
                    items(orders, key = { "order/${it.id}" }) { order ->
                        OrderCard(order, detail.services.filter {row->orders.none {it.uses.any {u->u.serviceId==row.id}}}, session.userId, onUse = {
                            orderTarget = order; form(CrmAction.USE)
                        }, onReverse = { use ->
                            orderTarget = order; useTarget = use; form(CrmAction.REVERSE)
                        }, onService = { open("service", it) })
                    }
                    item {Row(Modifier.fillMaxWidth().inkReadingSurface(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                        CrmHeading("服务记录")
                        if(row.canRegisterService) RegisterService(!loading){form(CrmAction.SERVICE)}
                    }}
                    if (detail.services.isEmpty()) item { Text("暂无可查看的服务") }
                    items(detail.services, key = { "customerService/${it.id}" }) { item -> ServiceListItem(item) { open("service", item.id) } }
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
                                    Text(serviceStatuses[row.status].orEmpty(),color=MaterialTheme.colorScheme.primary)
                                }
                                ServiceField("客户",row.customerName+" ›"){open("customer",row.customerId)}
                                ServiceField("计划时间",crmTime(row.scheduledAt),if(row.editable && row.status=="PENDING")"修改安排" else null){form(CrmAction.SERVICE)}
                                ServiceField("负责人",row.owner.name,if(row.canTransfer)"转交" else null){form(CrmAction.TRANSFER)}
                                ServiceField("参与人",row.participants.joinToString("、"){it.name}.ifEmpty {"无"})
                                row.actualAt?.let { ServiceField("实际时间",crmTime(it)) }
                                ServiceField("收款",paymentStatuses[row.paymentStatus].orEmpty())
                                ServiceField("备注",row.description.ifBlank {"无"})
                            }
                        }
                    }
                    if(row.editable && row.status=="PENDING")item {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                            ControlTextButton(onClick={form(CrmAction.CANCEL)},modifier=Modifier.weight(1f)){Text("取消服务")}
                            Button(onClick={form(CrmAction.COMPLETE)},modifier=Modifier.weight(1.7f).heightIn(min=48.dp),
                                colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.secondary)){Text("✓  完成服务")}
                        }
                    }
                    if (row.canCorrect) item { ControlTextButton(onClick = { form(CrmAction.CORRECT) }) { Text("更正完成记录") } }
                    item {
                        Row(Modifier.fillMaxWidth().inkReadingSurface(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                            CrmHeading("跟进任务")
                            if(row.editable)ControlTextButton(onClick={form(CrmAction.LINK)}){Text("＋ 关联已有任务")}
                        }
                        if (detail.tasks.isEmpty()) Text("暂无关联任务")
                    }
                    items(detail.tasks, key = { "task/${it.id}" }) { task ->
                        CrmListItem(task.title, "打开任务") { model.openTask(task.id) }
                    }
                    item {
                        CrmHeading("记录与跟进")
                        if (row.editable) ControlTextButton(onClick = { form(CrmAction.NOTE) }) { Text("写跟进备注") }
                    }
                    items(detail.history, key = { "event/${it.id}" }) { event ->
                        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("${event.actor} · ${crmTime(event.recordedAt)}", style = MaterialTheme.typography.labelMedium)
                                Text(event.detail)
                            }
                        }
                    }
                }
            }
        }
    }
    val dismiss = { if (!busy) action = null }
    val row = service?.service
    when (action) {
        CrmAction.GRANT -> customer?.let {detail-> access?.let {permission-> CrmGrantForm(members.filter{it.id!=session.userId},permission,busy,actionError,dismiss) {user,visible,fullContact,fields,start,end->
            save({api.grantCrmCustomer(session,detail.customer.id,user,visible,fullContact,fields,start,end)}) }
        }}
        CrmAction.CUSTOMER -> CrmCustomerForm(customer?.customer, busy, actionError, dismiss) { input ->
            save({ api.saveCrmCustomer(session, customer?.customer?.id, input) }) { open("customer", it.id) }
        }
        CrmAction.SERVICE -> CrmServiceForm(row, customer?.customer, customers, members, busy, actionError, dismiss, state, model) { input ->
            save({ api.saveCrmService(session, row?.id, input) }) { open("service", it.service.id) }
        }
        CrmAction.COMPLETE -> if (row != null) CrmCompleteForm(busy, actionError, dismiss) { date ->
            save({ api.crmServiceStatus(session, row.id, "COMPLETED", date) })
        }
        CrmAction.CANCEL -> if (row != null) CrmConfirm("取消服务", "取消后会保留记录，已收款项由财务另行处理。", busy, actionError, dismiss) {
            save({ api.crmServiceStatus(session, row.id, "CANCELLED", null) })
        }
        CrmAction.TRANSFER -> if (row != null) CrmChoiceForm("转交负责人", "新负责人", (service?.transferCandidates ?: members).filter { it.id != row.owner.id }.map { it.id to it.name },
            "转交原因", busy, actionError, dismiss) { owner, reason ->
            save({ api.crmTransfer(session, row.id, owner, reason) }) {
                if (routes.size > 1) routes = ArrayList(routes.dropLast(1))
                else onExit?.invoke()
            }
        }
        CrmAction.NOTE -> if (row != null) CrmTextForm("跟进备注", "内容", 2000, busy, actionError, dismiss) {
            save({ api.crmFollowUp(session, row.id, it) })
        }
        CrmAction.LINK -> if (row != null) CrmChoiceForm("关联已有任务", "任务",
            state.tasks.filter { taskIsApproved(it) && !it.deleted && service?.tasks?.none { link -> link.id == it.id } == true }.map { it.id to it.title },
            null, busy, actionError, dismiss) { id, _ ->
            save({ api.crmLinkTask(session, row.id, id) })
        }
        CrmAction.CORRECT -> if (row != null) CrmCorrectionForm(row, customers, members, busy, actionError, dismiss) { cid, owner, date, description, reason ->
            save({ api.crmCorrect(session, row.id, cid, owner, date, description, reason) })
        }
        CrmAction.USE -> orderTarget?.let { order ->
            val choices = customer?.services.orEmpty().filter {
                order.matches(it,session.userId) &&
                    orders.none { entry -> entry.uses.any { use -> use.serviceId == it.id } }
            }
            CrmChoiceForm("确认核销", "已完成的服务", choices.map { it.id to "${crmTime(it.actualAt)} · ${it.description.take(28)}" },
                null, busy, actionError, dismiss) { id, _ -> save({ api.crmUseCard(session, order.id, id) }) }
        }
        CrmAction.REVERSE -> orderTarget?.let { order -> useTarget?.let { use ->
            CrmTextForm("撤销该次核销", "撤销原因", 500, busy, actionError, dismiss) {
                save({ api.crmReverseCard(session, order.id, use.id, it) })
            }
        } }
        null -> Unit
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
                Text("负责人　"+service.owner.name,style=MaterialTheme.typography.bodySmall)
                service.actualAt?.let {Text("实际 "+crmTime(it),style=MaterialTheme.typography.bodySmall)}
            }
            Text(serviceStatuses[service.status].orEmpty()+" ›",Modifier.padding(end=10.dp),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.secondary)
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
private fun OrderCard(order: CrmOrder, services: List<CrmService>, userId: Long,
                      onUse: () -> Unit, onReverse: (CrmCardUse) -> Unit, onService: (Long) -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("${order.plan ?: products[order.product]} · ${order.entitlementStatus ?: paymentStatuses[order.status]}", style = MaterialTheme.typography.titleSmall)
            Text("${order.source} · ${order.number}")
            order.expiresOn?.let { Text("有效期：${order.startsOn} 至 $it（不含当日）") }
            order.benefit?.let {Text(it)}
            order.remaining?.let { Text("剩余 $it / ${order.quota ?: 6} 次") }
            val visit = services.any {
                order.matches(it,userId) && order.uses.none { use -> use.serviceId == it.id }
            }
            if (order.usable && visit) ControlTextButton(onClick = onUse) { Text(if(order.product=="ANNUAL_CARD")"登记到场" else "使用会员权益") }
            order.uses.forEach { use ->
                HorizontalDivider()
                Text(if (use.reversedAt == null) "已核销 · ${crmTime(use.usedAt)}" else "已撤销 · ${use.reverseReason}")
                ControlTextButton(onClick = { onService(use.serviceId) }) { Text("查看服务记录") }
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
