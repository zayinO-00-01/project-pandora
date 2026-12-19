package com.projectpandora.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.view.ContextThemeWrapper
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.projectpandora.app.data.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val businessZone = ZoneId.of("Asia/Shanghai")
private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")
private fun currentTime() = LocalDateTime.now(businessZone).withSecond(0).withNano(0)

@Composable
internal fun <T> CrmPicker(label: String, selected: String, options: List<Pair<T, String>>,
                           enabled: Boolean = true, change: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box(Modifier.fillMaxWidth()) {
            ControlOutlinedButton(onClick = { open = true }, enabled = enabled && options.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text("$selected  ▾", modifier = Modifier.weight(1f))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 320.dp)) {
                options.forEach { (key, text) ->
                    DropdownMenuItem(text = { Text(text) }, onClick = { open = false; change(key) })
                }
            }
        }
    }
}

@Composable
internal fun CrmDialog(title: String, busy: Boolean, error: String?, valid: Boolean, dismiss: () -> Unit,
                      submit: () -> Unit, fields: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        containerColor=MaterialTheme.colorScheme.surface,tonalElevation=0.dp,
        text = { Column(Modifier.heightIn(max=480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            fields()
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { ControlTextButton(onClick = submit, enabled = !busy && valid) { Text(if (busy) "正在保存…" else "确认") } },
        dismissButton = { IconButton(onClick = dismiss, enabled = !busy) { Text("←") } },
    )
}

@Composable
private fun CrmField(value: String, label: String, max: Int, enabled: Boolean, long: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.take(max)) }, label = { Text(label) }, enabled = enabled,
        colors=OutlinedTextFieldDefaults.colors(focusedContainerColor=androidx.compose.ui.graphics.Color.Transparent,unfocusedContainerColor=androidx.compose.ui.graphics.Color.Transparent,disabledContainerColor=androidx.compose.ui.graphics.Color.Transparent),modifier = Modifier.fillMaxWidth(), singleLine = !long, minLines = if (long) 3 else 1)
}

@Composable
private fun CrmDateTime(label: String, value: String, enabled: Boolean, change: (String) -> Unit) {
    var selected by remember(value) { mutableStateOf(LocalDateTime.parse(value).toLocalDate()) }
    var pending by remember {mutableStateOf(false)}
    Text(label,style=MaterialTheme.typography.titleSmall)
    val weeks=(selected.withDayOfMonth(1).dayOfWeek.value%7+selected.lengthOfMonth()+6)/7
    WorkspaceCalendar(selected,{selected=it;pending=true},compact=true,gridHeight=(weeks*64*androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)).dp) {day->
        if(day==LocalDateTime.parse(value).toLocalDate())Text(LocalDateTime.parse(value).format(clockFormat),style=MaterialTheme.typography.labelSmall)
    }
    if(pending) {
        var hour by remember {mutableIntStateOf(LocalDateTime.parse(value).hour)}
        var minute by remember {mutableIntStateOf(LocalDateTime.parse(value).minute)}
        AlertDialog(onDismissRequest={pending=false},title={Text("选择时刻")},text={Row {
            TimeWheel(hour,23,"小时",Modifier.weight(1f)){hour=it};Text(":");TimeWheel(minute,59,"分钟",Modifier.weight(1f)){minute=it}
        }},confirmButton={TextButton(onClick={change(selected.atTime(hour,minute).toString());pending=false},enabled=enabled){Text("确定")}},dismissButton={TextButton(onClick={pending=false}){Text("取消")}})
    }
}

@Composable
internal fun CrmCustomerForm(initial: CrmCustomer?, directory:List<CrmCustomer>, busy: Boolean, error: String?, dismiss: () -> Unit,
                             submit: (CrmCustomerInput) -> Unit) {
    var name by rememberSaveable {mutableStateOf(initial?.name.orEmpty())}
    var company by rememberSaveable {mutableStateOf(initial?.companyName.orEmpty())}
    var phone by rememberSaveable {mutableStateOf(initial?.phone.orEmpty())}
    var gender by rememberSaveable {mutableStateOf(initial?.gender ?: "未填写")}
    var identity by rememberSaveable {mutableStateOf(initial?.idNumber.orEmpty())}
    var email by rememberSaveable {mutableStateOf(initial?.email.orEmpty())}
    var job by rememberSaveable {mutableStateOf(initial?.jobTitle.orEmpty())}
    var cooperation by rememberSaveable {mutableStateOf(initial?.cooperation ?: "POTENTIAL")}
    var kind by rememberSaveable {mutableStateOf(initial?.kind ?: "PERSON")}
    var contact by rememberSaveable {mutableStateOf(initial?.contactName.orEmpty())}
    var parent by rememberSaveable {mutableLongStateOf(initial?.parentId ?: 0L)}
    var annual by rememberSaveable {mutableStateOf(initial?.annualPurchased==true)}
    val corp=kind=="COMPANY"
    val companies=directory.filter{it.kind=="COMPANY" && it.id!=initial?.id}
    val parentName=companies.find{it.id==parent}?.name
    CrmDialog("客户资料",busy,error,name.isNotBlank()&&(!corp || contact.isNotBlank()),dismiss,
        {submit(initial.formInput(name,phone,if(corp)name else parentName ?: company,cooperation,gender,identity,email,job)
            .copy(kind=kind,contactName=contact,parentId=parent,annualPurchased=annual))}) {
        if(initial==null) CrmPicker("客户类型",if(corp)"公司客户" else "个人客户",listOf("PERSON" to "个人客户","COMPANY" to "公司客户"),!busy){kind=it}
        CrmField(name,if(corp)"公司全称" else "姓名",120,!busy){name=it}
        if(corp) CrmField(contact,"对接人",120,!busy){contact=it}
        CrmPicker(if(corp)"上级公司" else "所属公司",parentName ?: "无关联公司",
            listOf(0L to "无关联公司")+companies.map{it.id to it.name},!busy){parent=it;company=""}
        if(!corp && parent==0L) CrmField(company,"其他公司名称（可选）",120,!busy){company=it}
        CrmPicker("已购买年卡",if(annual)"是" else "否",listOf(true to "是",false to "否"),!busy){annual=it}
        CrmPicker("合作状态",if(cooperation=="PARTNER")"已合作" else "潜在合作",listOf("POTENTIAL" to "潜在合作","PARTNER" to "已合作"),!busy){cooperation=it}
        if(!corp) CrmPicker("性别",gender,listOf("男" to "男","女" to "女","未填写" to "未填写"),!busy){gender=it}
        if(!corp) CrmField(job,"职务",80,!busy){job=it};CrmField(phone,"电话",30,!busy){phone=it}
        if(!corp) CrmField(identity,"身份证号",18,!busy){identity=it};CrmField(email,"电子邮箱",160,!busy){email=it}
    }
}

@Composable
internal fun CrmServiceForm(initial: CrmService?, customer: CrmCustomer?, customers: List<CrmCustomer>,
                            members: List<CrmMember>, busy: Boolean, error: String?, dismiss: () -> Unit,
                            state: com.projectpandora.app.AppState, model: com.projectpandora.app.PandoraViewModel, initialKind:String?, submit: (CrmServiceInput) -> Unit) {
    val available = (listOfNotNull(customer) + customers).distinctBy { it.id }
        .filter { it.canRegisterService || it.id == initial?.customerId }
    var customerId by rememberSaveable { mutableStateOf(initial?.customerId ?: customer?.id) }
    var kind by rememberSaveable { mutableStateOf(initial?.kind ?: initialKind ?: "VISIT") }
    var date by rememberSaveable { mutableStateOf(initial?.scheduledAt ?: currentTime().toString()) }
    var description by rememberSaveable { mutableStateOf(initial?.description.orEmpty()) }
    var people by rememberSaveable { mutableStateOf(ArrayList(initial?.participants.orEmpty().map { it.id })) }
    val session=state.session ?: return
    var level by rememberSaveable {mutableIntStateOf(initial?.showLevel ?: 2)}
    var card by rememberSaveable {mutableStateOf(initial?.cardType ?: "THEATRE")}
    var guests by rememberSaveable {mutableStateOf(ArrayList(initial?.guests.orEmpty().map{it.id}))}
    var choosingGuests by remember {mutableStateOf(false)}
    if(choosingGuests) {
        var search by remember {mutableStateOf("")}
        AlertDialog(onDismissRequest={choosingGuests=false},title={Text("选择参加员工")},text={
            Column {
                OutlinedTextField(search,{search=it},label={Text("搜索姓名")},singleLine=true)
                Column(Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState())) {
                    members.filter { it.id!=session.userId && it.id !in people && it.name.contains(search.trim(),true) }.forEach { person ->
                        Surface(onClick={guests=ArrayList(if(person.id in guests) guests-person.id else guests+person.id)}) {
                            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                                Checkbox(person.id in guests,null,Modifier.padding(12.dp))
                                Text(person.name)
                            }
                        }
                    }
                }
            }
        },confirmButton={TextButton(onClick={choosingGuests=false}){Text("完成 · "+guests.size+" 人")}})
    }
    var selectingPeople by remember {mutableStateOf(false)}
    if(selectingPeople)AssigneeDirectoryDialog(state,people,{id->people=ArrayList(if(id in people)people-id else people+id)},model::loadDispatchMembers,title="选择接待人员",candidates=state.dispatchMembers.filter{person->person.id !in guests && members.any{it.id==person.id}},limit=30){selectingPeople=false}
    val selected = customerId
    val day=date.take(10)
    var result by remember(selected,kind,day,level,card){mutableStateOf<Admission?>(null)}
    var failure by remember(selected,kind,day,level,card){mutableStateOf<String?>(null)}
    LaunchedEffect(selected,kind,day,level,card) {
        if(selected!=null) try {
            result=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ApiClient(session.server).admission(session,selected,kind,day,level,card)
            }
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){failure=e.message ?: "资格核验失败"}
    }
    CrmDialog(if (initial == null) "登记服务" else "修改服务安排", busy, error, selected != null && result?.reason=="" && description.isNotBlank(), dismiss,
        { selected?.let { submit(CrmServiceInput(it, kind, date, description, people.toSet(), guests.toSet(),level,card)) } }) {
        CrmPicker("客户", available.firstOrNull { it.id == selected }?.name ?: "请选择", available.map { it.id to it.name }, !busy) {
            customerId = it
        }
        CrmPicker("业务类型", crmServiceKinds.getValue(kind), crmServiceKinds.entries.map { it.key to it.value }, !busy) { kind = it; if(it!="OTHER") guests=arrayListOf() }
        if(kind=="SHOW") {
            CrmPicker("场次最低等级",tierName(level),(1..3).map{it to tierName(it)},!busy){level=it}
            val cards=listOf("THEATRE" to "剧场年卡","MUSIC" to "音乐年卡")
            CrmPicker("指定年卡",cards.first{it.first==card}.second,cards,!busy){card=it}
        }
        CrmDateTime("计划时间", date, !busy) { date = it }
        if(selected!=null) AdmissionSummary(kind,result,failure)
        if(kind=="OTHER") {
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Text("本公司员工",Modifier.weight(1f))
                TextButton(enabled=!busy,onClick={choosingGuests=true}){Text("选择参加对象 ＋")}
            }
            Text(members.filter{it.id in guests}.joinToString("、"){it.name}.ifEmpty{"未选员工"},style=MaterialTheme.typography.bodyMedium)
        }
        CrmField(description, "服务说明", 2000, !busy, long = true) { description = it }
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            Text("接待人员",Modifier.weight(1f));IconButton(onClick={selectingPeople=true;model.loadDispatchMembers()},enabled=!busy){Text("+")}
        }
        people.forEach {id->
            val person=state.dispatchMembers.firstOrNull{it.id==id} ?: UserSummary(id,"",members.firstOrNull{it.id==id}?.name ?: "原成员","STAFF")
            InputChip(selected=true,onClick={people=ArrayList(people-id)},label={Text(person.displayName ?: person.username)},leadingIcon={AssigneeAvatar(person,state,28)},trailingIcon={Text("×")})
        }
    }
}

@Composable
internal fun CrmCompleteForm(busy: Boolean, error: String?, dismiss: () -> Unit, submit: (String) -> Unit) {
    var date by rememberSaveable { mutableStateOf(currentTime().toString()) }
    CrmDialog("完成服务", busy, error, true, dismiss, { submit(date) }) {
        CrmDateTime("实际发生时间", date, !busy) { date = it }
        Text("完成后仍可添加跟进备注和关联任务。")
    }
}

@Composable
internal fun CrmCorrectionForm(row: CrmService, customers: List<CrmCustomer>, members: List<CrmMember>,
                               busy: Boolean, error: String?, dismiss: () -> Unit, submit: (Long, Long, String, String, String) -> Unit) {
    var customerId by rememberSaveable { mutableLongStateOf(row.customerId) }
    var ownerId by rememberSaveable { mutableLongStateOf(row.owner.id) }
    var date by rememberSaveable { mutableStateOf(row.actualAt ?: currentTime().toString()) }
    var desc by rememberSaveable { mutableStateOf(row.description) }
    var reason by rememberSaveable { mutableStateOf("") }
    CrmDialog("更正完成记录", busy, error, desc.isNotBlank() && reason.isNotBlank(), dismiss, { submit(customerId, ownerId, date, desc, reason) }) {
        val businessCustomers = (listOf(row.customerId to row.customerName) + customers.map { it.id to it.name }).distinctBy { it.first }
        val businessMembers = (listOf(row.owner.id to row.owner.name) + members.map { it.id to it.name }).distinctBy { it.first }
        CrmPicker("客户", businessCustomers.firstOrNull { it.first == customerId }?.second ?: "请选择", businessCustomers, !busy) { customerId = it }
        CrmPicker("负责人", businessMembers.firstOrNull { it.first == ownerId }?.second ?: "请选择", businessMembers, !busy) { ownerId = it }
        CrmDateTime("实际发生时间", date, !busy) { date = it }
        CrmField(desc, "服务说明", 2000, !busy, long = true) { desc = it }
        CrmField(reason, "更正原因", 400, !busy) { reason = it }
        Text("原客户、负责人、时间和说明都会保留。")
    }
}

@Composable
internal fun CrmChoiceForm(title: String, label: String, options: List<Pair<Long, String>>, reasonLabel: String?,
                           busy: Boolean, error: String?, dismiss: () -> Unit, submit: (Long, String) -> Unit) {
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    var reason by rememberSaveable { mutableStateOf("") }
    val id = selected
    val display = options.firstOrNull { it.first == id }?.second
    CrmDialog(title, busy, error, display != null && (reasonLabel == null || reason.isNotBlank()), dismiss,
        { id?.let { submit(it, reason) } }) {
        CrmPicker(label, display ?: (if (options.isEmpty()) "暂无可选记录" else "请选择"), options, !busy) { selected = it }
        if (reasonLabel != null) CrmField(reason, reasonLabel, 500, !busy) { reason = it }
    }
}

@Composable
internal fun CrmTextForm(title: String, label: String, max: Int, busy: Boolean, error: String?, dismiss: () -> Unit, hint:String?=null, submit: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    CrmDialog(title, busy, error, text.isNotBlank(), dismiss, { submit(text) }) {
        CrmField(text, label, max, !busy, long = true) { text = it }
        hint?.let { Text(it,style=MaterialTheme.typography.bodySmall) }
    }
}

@Composable
internal fun CrmConfirm(title: String, message: String, busy: Boolean, error: String?, dismiss: () -> Unit, submit: () -> Unit) {
    CrmDialog(title, busy, error, true, dismiss, submit) { Text(message) }
}

@Composable internal fun CrmGrantForm(members:List<CrmMember>,access:CustomerAccess,busy:Boolean,error:String?,dismiss:()->Unit,
    submit:(Long,Boolean,Boolean,Set<String>,String,String)->Unit) {
    var person by remember {mutableStateOf<Long?>(null)}
    val current=access.grants.firstOrNull {it.userId==person}
    var fields by remember(person) {mutableStateOf(current?.fields.orEmpty())}
    var start by remember(person) {mutableStateOf(crmTime(current?.startsAt))}
    var end by remember(person) {mutableStateOf(crmTime(current?.endsAt))}
    var visible by remember(person) {mutableStateOf(true)}
    var contact by remember(person) {mutableStateOf(person in access.contacts)}
    val valid=person!=null && (!visible || fields.isEmpty() || start.isNotBlank() && end.isNotBlank())
    CrmDialog("信息授权管理",busy,error,valid,dismiss,{
        submit(person!!,visible,contact,fields,start.replace(' ','T'),end.replace(' ','T'))
    }) {
        val sorted=members.sortedByDescending {it.id in access.viewers}
        CrmPicker("客户可见 · ${access.viewers.size} 人",members.firstOrNull{it.id==person}?.name ?: "选择员工",
            sorted.map{it.id to it.name+if(it.id in access.viewers)" · 已开通" else ""},!busy){person=it}
        if(person!=null) {
            if(person in access.viewers) Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Switch(visible,{visible=it},enabled=!busy);Text(" 客户可见")}
            if(!visible) Text("确认后将同时收回联系方式和限时字段权限。") else {
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(contact,{contact=it},enabled=!busy);Text("完整对接人及电话")}
                Text("限时资料",style=MaterialTheme.typography.titleSmall)
                listOf("name" to "对接人","companyName" to "公司","phone" to "电话","idNumber" to "身份证号","email" to "电子邮箱","jobTitle" to "职务","cooperation" to "合作状态").chunked(2).forEach {row->
                    Row(Modifier.fillMaxWidth()){row.forEach {(key,label)->Row(Modifier.weight(1f),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(key in fields,{checked->fields=if(checked)fields+key else fields-key},enabled=!busy);Text(label)}}}
                }
                if(fields.isNotEmpty()) {
                    TextButton(onClick={fields=emptySet()},enabled=!busy){Text("清除限时授权")}
                    TaskTimeCalendar(start,end,!busy,allowPast=true,endLabel="结束"){a,b->start=a;end=b}
                }
            }
        }
    }
}
