package com.projectpandora.app.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel
import com.projectpandora.app.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val crmServiceKinds = linkedMapOf("VISIT" to "企业参访", "BANQUET" to "私宴", "SALON" to "沙龙", "SHOW" to "演出观演", "OTHER" to "其他服务")
private val serviceStatuses = linkedMapOf("" to "全部", "PENDING" to "待服务", "COMPLETED" to "已完成", "CANCELLED" to "已取消")
private val paymentStatuses = mapOf("NOT_APPLICABLE" to "不涉及收款", "UNPAID" to "未支付", "PARTIAL" to "部分支付",
    "PAID" to "已支付", "PARTIAL_REFUND" to "部分退款", "REFUNDED" to "已退款")
private val products = mapOf("MEMBERSHIP" to "商城会员", "ANNUAL_CARD" to "演出年卡", "GENERAL" to "商城订单")
internal fun crmTime(value: String?) = value?.replace('T', ' ')?.take(16).orEmpty()

private enum class CrmAction { CUSTOMER, VIEWERS, SERVICE, COMPLETE, CANCEL, TRANSFER, NOTE, LINK, CORRECT, USE, REVERSE }

@Composable
internal fun CompanyBusinessScreen(
    state: AppState, model: PandoraViewModel,
    initialServiceId: Long? = null, onExit: (() -> Unit)? = null,
    initialEmployeeId: Long? = null, onRefreshChanged: ((() -> Unit)?) -> Unit = {},
    onOpenStandaloneActivities: (() -> Unit)? = null,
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
    var tab by rememberSaveable { mutableIntStateOf(if (initialEmployeeId == null) 0 else 1) }
    var routes by rememberSaveable(initialServiceId) {
        mutableStateOf(arrayListOf(initialServiceId?.let { "service/$it" } ?: "list"))
    }
    var search by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    var handoverOnly by remember(session) { mutableStateOf(false) }
    var financeHandoverOnly by remember(session) { mutableStateOf(false) }
    var financeHandoverCustomers by remember(session) { mutableStateOf<Set<Long>?>(null) }
    var financeHandoverError by remember(session) { mutableStateOf(false) }
    val isFounder = session.role == "FOUNDER"
    var employeeId by rememberSaveable { mutableStateOf(initialEmployeeId) }
    val route = routes.last()
    var revision by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var customers by remember(session) { mutableStateOf<List<CrmCustomer>>(emptyList()) }
    var services by remember(session) { mutableStateOf<List<CrmService>>(emptyList()) }
    var members by remember(session) { mutableStateOf<List<CrmMember>>(emptyList()) }
    var customer by remember(session, route) { mutableStateOf<CrmCustomerDetail?>(null) }
    var service by remember(session, route) { mutableStateOf<CrmServiceDetail?>(null) }
    var orders by remember(session, route) { mutableStateOf<List<CrmOrder>>(emptyList()) }
    var action by remember(session, route) { mutableStateOf<CrmAction?>(null) }
    var orderTarget by remember(route) { mutableStateOf<CrmOrder?>(null) }
    var useTarget by remember(route) { mutableStateOf<CrmCardUse?>(null) }
    val updateRefresh by rememberUpdatedState(onRefreshChanged)
    val nextGrantEnd = (listOfNotNull(customer?.customer) + customers).mapNotNull { it.localGrantDeadline }.minOrNull()
    fun dropExpiredGrants() {
        val now = SystemClock.elapsedRealtime()
        customers = customers.filter { it.localGrantDeadline?.let { end -> end > now } != false }
        if (customer?.customer?.localGrantDeadline?.let { it <= now } == true) customer = null
    }
    LaunchedEffect(session, nextGrantEnd) {
        if (nextGrantEnd == null) return@LaunchedEffect
        delay((nextGrantEnd - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        dropExpiredGrants()
        revision++
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(session, lifecycle) {
        var stopped = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) stopped = true
            if (event == Lifecycle.Event.ON_START && stopped && !isFounder) {
                stopped = false
                dropExpiredGrants()
                customer = null
                customers = emptyList()
                revision++
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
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

    BackHandler(enabled = routes.size > 1 || onExit != null) { back() }
    LaunchedEffect(session, route, revision) {
        if (!isFounder || (route != "list" && !route.startsWith("customer/"))) return@LaunchedEffect
        financeHandoverError = false
        try {
            financeHandoverCustomers = withContext(Dispatchers.IO) {
                api.crmCustomersNeedingFinanceHandler(session).toSet()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            financeHandoverCustomers = null
            financeHandoverOnly = false
            financeHandoverError = true
        }
    }
    LaunchedEffect(session, route, revision) {
        loading = true
        error = null
        if (!isFounder) {
            if (route.startsWith("customer/")) customer = null
            if (route == "list") customers = emptyList()
        }
        try {
            when {
                route.startsWith("customer/") -> {
                    val id = route.substringAfter('/').toLong()
                    val result = withContext(Dispatchers.IO) {
                        Triple(api.crmCustomer(session, id), api.crmOrders(session, id), api.crmMembers(session))
                    }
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
        } finally {
            dropExpiredGrants()
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (route == "list") {
            TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                listOf("客户", "业务记录").forEachIndexed { index, label ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(label) })
                }
            }
        } else BackdropTextButton(onClick = ::back, enabled = !busy) { Text("‹ 返回") }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Hint(it, true, onRetry = { revision++ }) }
        if (error != null && customer == null && service == null) return@Column

        when {
            route == "list" && tab == 0 -> {
                val term = search.trim()
                val unassignedFinance = financeHandoverCustomers
                val visible = customers.filter {
                    (!financeHandoverOnly || unassignedFinance?.contains(it.id) == true) &&
                        (term.isEmpty() || listOf(it.name, it.contactName, it.phone).any { text -> text.contains(term, ignoreCase = true) })
                }
                LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        OutlinedTextField(search, { search = it.take(120) }, label = { Text("搜索客户") },
                            placeholder = { Text("名称、联系人或可见电话") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (session.role == "FOUNDER") {
                                ControlButton(onClick = { form(CrmAction.CUSTOMER) }, enabled = !loading) { Text("新建客户") }
                            }
                            ControlTextButton(onClick = { revision++ }, enabled = !loading) { Text("刷新") }
                        }
                        if (isFounder && unassignedFinance != null) {
                            FilterChip(selected = financeHandoverOnly,
                                onClick = { financeHandoverOnly = !financeHandoverOnly },
                                label = { Text("待安排财务（${unassignedFinance.size}）") })
                        }
                        if (financeHandoverError) Hint("暂时无法查询待安排财务的客户", true, onRetry = { revision++ })
                    }
                    if (visible.isEmpty() && !loading) item {
                        if (financeHandoverOnly) EmptyCard("没有符合条件的客户", "应收未结且无人经办的客户会列在这里。")
                        else EmptyCard(if (term.isEmpty()) "暂无客户" else "未找到符合条件的客户",
                            if (session.role == "FOUNDER") "可新建个人或企业客户。" else "请联系创始人开通所需客户的可见权限。")
                    }
                    items(visible, key = { it.id }) { row ->
                        CrmListItem(row.name, listOf(customerKind(row.kind), row.contactName, row.phone).filter(String::isNotBlank).joinToString(" · ")) {
                            open("customer", row.id)
                        }
                    }
                }
            }
            route == "list" -> {
                val visible = services.filter { row ->
                    if (handoverOnly) row.handoverRequired else
                        (status.isEmpty() || row.status == status) &&
                            (employeeId == null || row.owner.id == employeeId || row.participants.any { it.id == employeeId })
                }
                LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ControlButton(onClick = { form(CrmAction.SERVICE) }, enabled = !loading && customers.any { it.canRegisterService }) { Text("登记服务") }
                            ControlTextButton(onClick = { revision++ }, enabled = !loading) { Text("刷新") }
                        }
                        if (session.role == "FOUNDER") {
                            val handovers = services.count { it.handoverRequired }
                            FilterChip(selected = handoverOnly, onClick = { handoverOnly = !handoverOnly },
                                label = { Text("待交接（$handovers）") })
                        }
                        if (onOpenStandaloneActivities != null) {
                            ControlTextButton(onClick = onOpenStandaloneActivities) { Text("独立活动") }
                        }
                    }
                    if (!handoverOnly) item {
                        CrmPicker("服务状态", serviceStatuses.getValue(status), serviceStatuses.entries.map { it.key to it.value }) { status = it }
                    }
                    if (!handoverOnly) item {
                        CrmPicker("涉及成员", members.firstOrNull { it.id == employeeId }?.name ?: "所有成员",
                            listOf(null to "所有成员") + members.map { it.id to it.name }) { employeeId = it }
                    }
                    if (visible.isEmpty() && !loading) item {
                        if (handoverOnly) EmptyCard("暂无待交接服务", "需要重新安排负责人的未完成服务会列在这里。")
                        else EmptyCard("暂无服务记录", "可为有权查看的客户登记参访、私宴、沙龙等服务。")
                    }
                    items(visible, key = { it.id }) { row -> ServiceListItem(row) { open("service", row.id) } }
                }
            }
            customer != null -> customer?.let { detail ->
                val row = detail.customer
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        CrmHeading(row.name, customerKind(row.kind))
                        if (row.contactName.isNotBlank()) Text("联系人：${row.contactName}")
                        if (row.phone.isNotBlank()) Text("电话：${row.phone}")
                        listOf("所属公司" to row.companyName, "性别" to customerGender(row.gender),
                            "职务" to row.jobTitle, "身份证号" to row.idNumber, "邮箱" to row.email,
                            "合作状态" to customerCooperation(row.cooperation)).forEach { (label, value) ->
                            if (!value.isNullOrBlank()) Text("$label：$value")
                        }
                        row.grantEndsAt?.let { Text("字段授权至 ${crmTime(it)}", style = MaterialTheme.typography.bodySmall) }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (row.canRegisterService) ControlButton(onClick = { form(CrmAction.SERVICE) }, enabled = !loading) { Text("登记服务") }
                            if (row.editable) ControlTextButton(onClick = { form(CrmAction.CUSTOMER) }, enabled = !loading) { Text("编辑档案") }
                        }
                        if (session.role == "FOUNDER") {
                            if (financeHandoverCustomers?.contains(row.id) == true) {
                                Hint("此客户有未结应收。请在「可见权限」为已具备财务模块权限的员工开通访问。")
                            }
                            ControlTextButton(onClick = { form(CrmAction.VIEWERS) }, enabled = !loading) { Text("可见权限") }
                        }
                    }
                    item { CrmHeading("订单与权益") }
                    if (orders.isEmpty()) item { Text("暂无可查看的订单") }
                    items(orders, key = { "order/${it.id}" }) { order ->
                        OrderCard(order, detail.services, session.userId, onUse = {
                            orderTarget = order; form(CrmAction.USE)
                        }, onReverse = { use ->
                            orderTarget = order; useTarget = use; form(CrmAction.REVERSE)
                        }, onService = { open("service", it) })
                    }
                    item { CrmHeading("服务记录") }
                    if (detail.services.isEmpty()) item { Text("暂无可查看的服务") }
                    items(detail.services, key = { "customerService/${it.id}" }) { item -> ServiceListItem(item) { open("service", item.id) } }
                }
            }
            service != null -> service?.let { detail ->
                val row = detail.service
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        CrmHeading(crmServiceKinds[row.kind] ?: row.kind, "${serviceStatuses[row.status]} · ${paymentStatuses[row.paymentStatus]}")
                        BackdropTextButton(onClick = { open("customer", row.customerId) }) { Text(row.customerName + " ›") }
                        Text("负责人：${row.owner.name}")
                        if (row.handoverRequired) Hint("这条服务需要重新安排负责人。")
                        Text("参与人：" + row.participants.joinToString("、") { it.name }.ifEmpty { "无" })
                        Text("计划：${crmTime(row.scheduledAt)}")
                        row.actualAt?.let { Text("实际：${crmTime(it)}") }
                        Text(row.description, modifier = Modifier.padding(top = 8.dp))
                    }
                    if (row.editable && row.status == "PENDING") item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ControlButton(onClick = { form(CrmAction.COMPLETE) }) { Text("完成服务") }
                            ControlTextButton(onClick = { form(CrmAction.CANCEL) }) { Text("取消服务") }
                        }
                        ControlTextButton(onClick = { form(CrmAction.SERVICE) }) { Text("修改安排") }
                    }
                    if (row.canTransfer) item { ControlTextButton(onClick = { form(CrmAction.TRANSFER) }) { Text("转交负责人") } }
                    if (row.canCorrect) item { ControlTextButton(onClick = { form(CrmAction.CORRECT) }) { Text("更正完成记录") } }
                    item {
                        CrmHeading("跟进任务")
                        if (row.editable) ControlTextButton(onClick = { form(CrmAction.LINK) }) { Text("关联已有任务") }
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
        CrmAction.CUSTOMER -> CrmCustomerForm(customer?.customer, busy, actionError, dismiss) { input ->
            save({ api.saveCrmCustomer(session, customer?.customer?.id, input) }) { open("customer", it.id) }
        }
        CrmAction.VIEWERS -> if (session.role == "FOUNDER") customer?.customer?.let { selected ->
            key(session, selected.id) {
                CrmCustomerAccessDialog(api, session, selected, members) {
                    dismiss()
                    revision++
                }
            }
        }
        CrmAction.SERVICE -> CrmServiceForm(row, customer?.customer, customers, members, busy, actionError, dismiss) { input ->
            save({ api.saveCrmService(session, row?.id, input) }) { open("service", it.service.id) }
        }
        CrmAction.COMPLETE -> if (row != null) CrmCompleteForm(busy, actionError, dismiss) { date ->
            save({ api.crmServiceStatus(session, row.id, "COMPLETED", date) })
        }
        CrmAction.CANCEL -> if (row != null) CrmConfirm("取消服务", "取消后会保留记录，已收款项由财务另行处理。", busy, actionError, dismiss) {
            save({ api.crmServiceStatus(session, row.id, "CANCELLED", null) })
        }
        CrmAction.TRANSFER -> service?.let { detail ->
            val candidates = detail.transferCandidates ?: members.filter { it.id != detail.service.owner.id }
            CrmChoiceForm("转交负责人", "新负责人", candidates.map { it.id to it.name },
                "转交原因", busy, actionError, dismiss,
                emptyMessage = "暂无可接手的员工。请先由创始人开通该客户的可见权限。") { owner, reason ->
                save({ api.crmTransfer(session, detail.service.id, owner, reason) }) {
                    if (session.role != "FOUNDER") {
                        if (routes.size > 1) routes = ArrayList(routes.dropLast(1))
                        else onExit?.invoke()
                    }
                }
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
                it.kind == "SHOW" && it.status == "COMPLETED" && it.owner.id == session.userId &&
                    orders.none { entry -> entry.uses.any { use -> use.serviceId == it.id } }
            }
            CrmChoiceForm("确认到场并核销", "已完成的观演", choices.map { it.id to "${crmTime(it.actualAt)} · ${it.description.take(28)}" },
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

@Composable
private fun CrmCustomerAccessDialog(
    api: ApiClient, session: Session, customer: CrmCustomer, members: List<CrmMember>, onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var viewers by remember { mutableStateOf<Set<Long>?>(null) }
    var contactViewers by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var supported by remember { mutableStateOf(false) }
    var profileGrants by remember { mutableStateOf<Map<Long, CrmProfileGrant>>(emptyMap()) }
    var editingMember by remember { mutableStateOf<CrmMember?>(null) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(revision) {
        loading = true
        error = null
        try {
            val (visible, contacts, grants) = withContext(Dispatchers.IO) {
                Triple(api.crmCustomerViewers(session, customer.id).toSet(), api.crmCustomerContactViewers(session, customer.id).toSet(),
                    if (api.crmCustomerProfileSupported(session)) api.crmCustomerProfileGrants(session, customer.id) else null)
            }
            viewers = visible
            contactViewers = contacts
            supported = grants != null
            profileGrants = grants.orEmpty().associateBy { it.userId }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            viewers = null
            error = e.message ?: "无法读取可见权限"
        } finally {
            loading = false
        }
    }

    fun changeProfile(userId: Long, grant: CrmProfileGrant?) {
        if (saving || loading) return
        saving = true
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (grant == null) api.revokeCrmCustomerProfileGrant(session, customer.id, userId)
                    else api.setCrmCustomerProfileGrant(session, customer.id, grant)
                }
                profileGrants = if (grant == null) profileGrants - userId else profileGrants + (userId to grant)
                editingMember = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "无法更新字段授权，请重试"
            } finally { saving = false }
        }
    }

    fun changeAccess(userId: Long, granted: Boolean, contactOnly: Boolean = false) {
        if (saving || loading) return
        saving = true
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (contactOnly) api.setCrmCustomerContactViewer(session, customer.id, userId, granted)
                    else api.setCrmCustomerViewer(session, customer.id, userId, granted)
                }
                if (contactOnly) contactViewers = if (granted) contactViewers + userId else contactViewers - userId
                else {
                    viewers = viewers?.let { if (granted) it + userId else it - userId }
                    if (!granted) {
                        contactViewers = contactViewers - userId
                        profileGrants = profileGrants - userId
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "无法更新可见权限，请重试"
            } finally {
                saving = false
            }
        }
    }

    val editor = editingMember
    if (editor != null) {
        CrmProfileGrantForm(editor, profileGrants[editor.id], saving, error,
            { if (!saving) { editingMember = null; error = null } }) { changeProfile(editor.id, it) }
        return
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("可见权限") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(customer.name)
                if (loading || saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Hint(it, true, onRetry = if (viewers == null) ({ revision++ }) else null) }
                viewers?.let { granted ->
                    val employees = members.filter { it.id != session.userId }
                    val missing = (granted - employees.map { it.id }.toSet()).map { CrmMember(it, "员工 #$it") }
                    val term = query.trim()
                    val visible = (employees + missing)
                        .filter { it.name.contains(term, ignoreCase = true) || it.id.toString().contains(term) }
                        .sortedWith(compareBy<CrmMember> { it.id !in granted }.thenBy { it.name }.thenBy { it.id })
                    OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("搜索员工") }, singleLine = true)
                    if (visible.isEmpty()) Text(if (term.isEmpty()) "暂无可分配权限的员工" else "没有匹配的员工")
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(visible, key = { it.id }) { member ->
                            val hasAccess = member.id in granted
                            Column(Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text("${member.name}（#${member.id}）", Modifier.weight(1f))
                                    ControlTextButton(onClick = { changeAccess(member.id, !hasAccess) }, enabled = !saving) {
                                        Text(if (hasAccess) "收回权限" else "开通权限")
                                    }
                                }
                                if (hasAccess) {
                                    val hasContact = member.id in contactViewers
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("长期查看完整联系方式", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                        Switch(checked = hasContact, enabled = !saving && employees.any { it.id == member.id },
                                            onCheckedChange = { changeAccess(member.id, it, contactOnly = true) })
                                    }
                                    if (supported) {
                                        val grant = profileGrants[member.id]
                                        if (grant != null) Text("授权时段 ${crmTime(grant.startsAt)} 至 ${crmTime(grant.endsAt)}",
                                            style = MaterialTheme.typography.bodySmall)
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            ControlTextButton(onClick = { error = null; editingMember = member },
                                                enabled = !saving && employees.any { it.id == member.id }) {
                                                Text(if (grant == null) "限时字段授权" else "编辑限时授权")
                                            }
                                            if (grant != null) ControlTextButton(onClick = { changeProfile(member.id, null) }, enabled = !saving) {
                                                Text("撤销限时授权")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { ControlTextButton(onClick = onDismiss, enabled = !saving) { Text("完成") } },
    )
}

private fun customerKind(kind: String) = if (kind == "COMPANY") "企业客户" else "个人客户"

@Composable
private fun CrmHeading(title: String, detail: String? = null) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun CrmListItem(title: String, detail: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ServiceListItem(service: CrmService, open: () -> Unit) {
    val status = if (service.handoverRequired) "待交接" else serviceStatuses[service.status]
    CrmListItem("${crmServiceKinds[service.kind]} · ${service.customerName}",
        "$status · ${crmTime(service.actualAt ?: service.scheduledAt)} · ${service.owner.name}", open)
}

@Composable
private fun OrderCard(order: CrmOrder, services: List<CrmService>, userId: Long,
                      onUse: () -> Unit, onReverse: (CrmCardUse) -> Unit, onService: (Long) -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("${products[order.product]} · ${paymentStatuses[order.status]}", style = MaterialTheme.typography.titleSmall)
            Text("${order.source} · ${order.number}")
            order.expiresOn?.let { Text("有效期：${order.startsOn} 至 $it（不含当日）") }
            order.remaining?.let { Text("剩余 $it / 6 次") }
            val visit = services.any {
                it.owner.id == userId && it.kind == "SHOW" && it.status == "COMPLETED" && order.uses.none { use -> use.serviceId == it.id }
            }
            if (order.usable && visit) ControlTextButton(onClick = onUse) { Text("登记到场") }
            order.uses.forEach { use ->
                HorizontalDivider()
                Text(if (use.reversedAt == null) "已核销 · ${crmTime(use.usedAt)}" else "已撤销 · ${use.reverseReason}")
                ControlTextButton(onClick = { onService(use.serviceId) }) { Text("查看观演记录") }
                if (order.mayReverse && use.reversedAt == null) ControlTextButton(onClick = { onReverse(use) }) { Text("撤销核销") }
            }
        }
    }
}
