package com.projectpandora.app.data

import com.google.gson.GsonBuilder
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import java.io.IOException
import java.lang.reflect.Type
import java.net.HttpURLConnection
import java.net.URI
import java.net.SocketTimeoutException
import java.time.LocalDate

class ApiException(val status: Int, message: String, val replaced: Boolean = false): Exception(message)

// CRM and the mall also issue requests outside the main view model.
private val failures = kotlinx.coroutines.flow.MutableSharedFlow<Pair<Session,ApiException>>(
    extraBufferCapacity=8, onBufferOverflow=kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
internal val sessionFailures: kotlinx.coroutines.flow.SharedFlow<Pair<Session,ApiException>> = failures

private fun checkSession(status: Int, response: String, session: Session?) {
    if (status != 401 || session == null) return
    val replaced = runCatching { JsonParser.parseString(response).asJsonObject.get("error")?.asString }.getOrNull() == "SESSION_REPLACED"
    val error = ApiException(401, if (replaced) "您的账号已在其他设备登录，请重新登录。" else "登录已过期，请重新登录。", replaced)
    failures.tryEmit(session to error)
    throw error
}
object ServerAddress {
    fun normalize(raw: String): String {
        val uri=try {URI(raw.trim())} catch(_:Exception) {throw IllegalArgumentException("请输入完整的 http:// 或 https:// 服务器地址")}
        require(uri.scheme in listOf("http","https") && !uri.host.isNullOrBlank()) {"请输入完整的 http:// 或 https:// 服务器地址"}
        require(uri.rawUserInfo==null && uri.rawQuery==null && uri.rawFragment==null) {"服务器地址不要包含用户名、密码、查询参数或 #"}
        require(uri.port==-1 || uri.port in 1..65535) {"端口必须为 1–65535"}
        require(uri.path.trimEnd('/') in listOf("","/api/v1")) {"请填写服务器根地址，或以 /api/v1 结尾"}
        return "${uri.scheme.lowercase()}://${uri.rawAuthority.lowercase()}/api/v1"
    }
}
object LogValidation {
    fun error(date: String, content: String, status: String, endDate: String? = null,creating: Boolean = true): String? {
        val parsed=try {LocalDate.parse(date)} catch(_:Exception) {return "请选择有效的日志日期"}
        if(creating && parsed>today())return "日志日期不能晚于今天"
        if(creating && !canWriteLog(date))return "仅可创建今天、昨天和前天的日报"
        if(creating && !canWriteLogRange(date,endDate))return "日报只能选择一天，不支持连续多日记录"
        if(content.isBlank())return "工作记录不能为空"
        if(content.length>5000)return "工作记录不能超过5000字"
        if(status !in listOf("draft","submitted"))return "无效的日志状态"
        return null
    }
}
object TaskValidation {
    fun error(progress: String, note: String, status: String? = null): String? {
        if(status!=null && status !in setOf("todo","doing","done"))return "请选择工作状态"
        if(progress.isBlank()) {
            if(status==null)return "请选择工作状态"
        } else {
            if(!progress.matches(Regex("[0-9]+")) || progress.toIntOrNull() !in 0..100)return "百分比请填 0–100 的整数，或留空"
            if(status!=null && !percentageFits(status,progress.toInt()))return "百分比与工作状态不一致，可以清空百分比后提交"
        }
        if(note.isBlank())return "请填写进度说明"
        if(note.length>2000)return "进度说明不能超过2000字"
        return null
    }
    fun percentageFits(status: String, value: Int)=when(status) {"todo"->value==0;"doing"->value in 0..99;"done"->value==100;else->false}
}
/** Synchronous transport; callers use Dispatchers.IO. Redirects never forward a token. */
class ApiClient(address: String) {
    val server=ServerAddress.normalize(address)
    private val json=GsonBuilder().serializeNulls().create()
    internal fun <T> mallRequest(session:Session,path:String,body:Any?,type:Type):T {
        require(path=="/mall" || path.startsWith("/mall/") || path.startsWith("/mall?"))
        return request(path,if(body==null) "GET" else "POST",body,session,type)
    }
    fun businessRecords(session: Session): List<BusinessRecord> = request("/business","GET",null,session,object:TypeToken<List<BusinessRecord>>(){}.type)
    fun createBusinessRecord(session: Session,input: BusinessRecordInput): BusinessRecord = request("/business","POST",input,session,BusinessRecord::class.java)
    fun confirmBusinessRecord(session: Session,record: BusinessRecord): BusinessRecord = request("/business/${record.id}/confirm","POST",mapOf("baseRevision" to record.revision),session,BusinessRecord::class.java)
    private inline fun <reified T> crmList(session: Session, path: String): List<T> =
        request("/crm$path", "GET", null, session, object : TypeToken<List<T>>() {}.type)
    private var customerProfileVersion=0
    internal var canAssignTier=false
        private set
    private fun requireCustomerProfileServer(session: Session, annualCardLevel: Boolean = false) {
        val minimumVersion = if (annualCardLevel) 2 else 1
        if (customerProfileVersion >= minimumVersion) return
        val capabilities=request<com.google.gson.JsonObject>("/crm/capabilities","GET",null,session,com.google.gson.JsonObject::class.java)
        val version = capabilities.get("customerProfileVersion")?.asInt ?: 0
        if (version < minimumVersion) {
            val feature = if (annualCardLevel) "年卡等级保存" else "完整客户资料"
            throw ApiException(409,"当前服务器尚未升级${feature}接口，本次未保存。")
        }
        canAssignTier=session.role=="FOUNDER" || capabilities.getAsJsonArray("permissions")?.any{it.asString=="SHOP_IMPORT"}==true
        customerProfileVersion=version
    }
    internal fun roster(session:Session):List<RosterEntry> = crmList(session,"/roster")
    internal fun admission(session:Session,id:Long,kind:String,day:String,level:Int,card:String):Admission =
        request("/crm/customers/$id/admission?kind=$kind&day=$day&showLevel=$level&cardType=$card","GET",null,session,Admission::class.java)
    internal fun crmMembers(session: Session): List<CrmMember> = crmList(session, "/members")
    internal fun crmDashboard(session:Session):CrmDashboard = request("/crm/dashboard","GET",null,session,CrmDashboard::class.java)
    internal fun confirmArrangement(session:Session,id:Long) = requestVoid("/crm/services/$id/confirm","POST",session)
    internal fun financeGaps(session:Session):List<Long> = crmList(session,"/customers/needing-finance-handler")
    internal fun assignPlan(session:Session,id:Long,plan:String):CrmOrder =
        request("/crm/orders/$id/plan","PUT",mapOf("plan" to plan),session,CrmOrder::class.java)
    internal fun customerAccess(session:Session,id:Long)=CustomerAccess(crmList(session,"/customers/$id/viewers"),
        crmList(session,"/customers/$id/contact-viewers"),crmList(session,"/customers/$id/grants"))
    internal fun grantCrmCustomer(session:Session,id:Long,userId:Long,visible:Boolean,contact:Boolean,fields:Set<String>,start:String,end:String) {
        request<com.google.gson.JsonObject>("/crm/customers/$id/access/$userId","PUT",mapOf("visible" to visible,
            "fullContact" to contact,"fields" to fields,"startsAt" to start,"endsAt" to end),session,com.google.gson.JsonObject::class.java)
    }
    internal fun myActivities(session:Session):List<BusinessRecord> =
        request<List<BusinessRecord>>("/business?mine=true","GET",null,session,object:TypeToken<List<BusinessRecord>>(){}.type).filter {it.kind=="activity"}
    internal fun crmCustomers(session: Session): List<CrmCustomer> = run {requireCustomerProfileServer(session);crmList<CrmCustomer>(session, "/customers").map {it.forDisplay(session.role)}}
    internal fun crmServices(session: Session): List<CrmService> = crmList(session, "/services")
    internal fun crmOrders(session: Session, id: Long): List<CrmOrder> = crmList(session, "/customers/$id/orders")
    internal fun crmCustomer(session: Session, id: Long): CrmCustomerDetail =
        run {requireCustomerProfileServer(session);request<CrmCustomerDetail>("/crm/customers/$id", "GET", null, session, CrmCustomerDetail::class.java).let {it.copy(customer=it.customer.forDisplay(session.role))}}
    internal fun crmService(session: Session, id: Long): CrmServiceDetail =
        request("/crm/services/$id", "GET", null, session, CrmServiceDetail::class.java)
    internal fun saveCrmCustomer(session: Session, id: Long?, input: CrmCustomerInput): CrmCustomer {
        requireCustomerProfileServer(session, annualCardLevel = input.annualCardLevel != null)
        val path = if (id == null) "/crm/customers" else "/crm/customers/$id"
        val saved = request<CrmCustomer>(path, if (id == null) "POST" else "PUT", input, session, CrmCustomer::class.java)
        if ((input.annualPurchased != null && saved.annualPurchased != input.annualPurchased) ||
            (input.annualCardLevel != null && saved.annualCardLevel != input.annualCardLevel)) {
            throw ApiException(409, "服务器返回的年卡资料和填写内容不一致，请刷新档案后重试。")
        }
        return saved.forDisplay(session.role)
    }
    internal fun saveCrmService(session: Session, id: Long?, input: CrmServiceInput): CrmServiceDetail =
        request("/crm/services" + (id?.let { "/$it" } ?: ""), if (id == null) "POST" else "PUT", input, session, CrmServiceDetail::class.java)
    internal fun crmServiceStatus(session: Session, id: Long, status: String, actualAt: String?): CrmServiceDetail =
        request("/crm/services/$id/status", "PUT", mapOf("status" to status, "actualAt" to actualAt), session, CrmServiceDetail::class.java)
    internal fun crmTransfer(session: Session, id: Long, ownerId: Long, reason: String): ActionResult =
        request("/crm/services/$id/transfer", "POST", mapOf("ownerId" to ownerId, "reason" to reason), session, ActionResult::class.java)
    internal fun crmFollowUp(session: Session, id: Long, text: String): CrmServiceDetail =
        request("/crm/services/$id/notes", "POST", mapOf("text" to text), session, CrmServiceDetail::class.java)
    internal fun crmCorrect(session: Session, id: Long, customerId: Long, ownerId: Long, actualAt: String, description: String, reason: String): ActionResult =
        request("/crm/services/$id/corrections", "POST",
            mapOf("customerId" to customerId, "ownerId" to ownerId, "actualAt" to actualAt, "description" to description, "reason" to reason),
            session, ActionResult::class.java)
    internal fun updateCrmCashback(session: Session, orderId: Long, cents: Long): CrmOrder =
        request("/crm/orders/$orderId/cashback","PUT",mapOf("cents" to cents),session,CrmOrder::class.java)
    internal fun crmUseCard(session: Session, orderId: Long, serviceId: Long): CrmOrder =
        request("/crm/orders/$orderId/uses", "POST", mapOf("serviceId" to serviceId), session, CrmOrder::class.java)
    internal fun crmReverseCard(session: Session, orderId: Long, useId: Long, reason: String): CrmOrder =
        request("/crm/orders/$orderId/uses/$useId/reverse", "POST", mapOf("reason" to reason), session, CrmOrder::class.java)
    fun todos(session: Session): List<DailyTodo> = request("/personal-todos","GET",null,session,object:TypeToken<List<DailyTodo>>(){}.type)
    fun saveTodo(session: Session,todo: DailyTodo,creating: Boolean,original: DailyTodo?=null): DailyTodo {
        val body=mutableMapOf<String,Any?>("title" to todo.title,"date" to todo.date,"completed" to todo.completed,
            "startAt" to todo.startAt,"endAt" to todo.endAt)
        todo.labelIds?.let {body["labelIds"]=it}
        if(creating)body["requestId"]=todo.id
        original?.let {body["base"]=mapOf("title" to it.title,"date" to it.date,"completed" to it.completed,
            "startAt" to it.startAt,"endAt" to it.endAt,"labelIds" to it.labels.orEmpty().map {label->label.id})}
        return request("/personal-todos"+if(creating)"" else "/${todo.id}",if(creating)"POST" else "PUT",body,session,DailyTodo::class.java)
    }
    fun deleteTodo(session: Session,id: String): DailyTodo = request("/personal-todos/$id","DELETE",null,session,DailyTodo::class.java)
    fun login(username: String, password: String): Session {
        val result: LoginResponse=request("/auth/login","POST",mapOf("username" to username,"password" to password,"client" to "ANDROID"),null,LoginResponse::class.java)
        if(result.role=="ADMIN")throw ApiException(403,"系统管理员请使用 Web 管理端，App 仅供业务账号使用")
        if(result.token.isNullOrBlank() || result.userId<=0 || result.role !in AppRoles.business)throw ApiException(502,"登录响应不完整，请检查服务地址")
        return Session(server,result.token,result.userId,result.role,result.displayName,username)
    }
    fun contentLabels(session: Session): List<ContentLabels> = request("/content-labels","GET",null,session,object:TypeToken<List<ContentLabels>>(){}.type)
    fun saveContentLabels(session: Session,kind: String,id: Long,ids: List<Long>): ContentLabels = request("/content-labels/$kind/$id","PUT",mapOf("labelIds" to ids),session,ContentLabels::class.java)
    fun labels(session: Session): List<WorkLabel> = request("/labels","GET",null,session,object:TypeToken<List<WorkLabel>>(){}.type)
    fun reviews(session: Session): List<TaskReview> = request("/task-reviews","GET",null,session,object:TypeToken<List<TaskReview>>(){}.type)
    fun decideTask(session: Session,id: Long,status: String): TaskReview = request("/task-reviews/$id","PUT",mapOf("status" to status),session,TaskReview::class.java)
    fun editTask(session: Session,id: Long,input: TaskCreateInput): DispatchTask = request("/tasks/$id","PUT",input,session,DispatchTask::class.java)
    fun rescheduleTask(session: Session,id: Long,dueAt: String,startAt: String?): DispatchTask =
        request("/tasks/$id/due-date","PUT",buildMap {put("dueAt",dueAt);if(startAt!=null)put("startAt",startAt)},session,DispatchTask::class.java)
    fun saveKeyword(session: Session,taskId: Long,id: Long?,text: String): ActionResult = request(if(id==null)"/tasks/$taskId/keywords" else "/tasks/$taskId/keywords/$id",if(id==null)"POST" else "PUT",mapOf("text" to text),session,ActionResult::class.java)
    fun deleteKeyword(session: Session,taskId: Long,id: Long): ActionResult = request("/tasks/$taskId/keywords/$id","DELETE",null,session,ActionResult::class.java)
    fun saveLabel(session: Session,id: Long?,name: String,color: String): WorkLabel = request(if(id==null)"/labels" else "/labels/$id",if(id==null)"POST" else "PUT",mapOf("name" to name,"color" to color),session,WorkLabel::class.java)
    fun archiveLabel(session: Session,id: Long): ActionResult = request("/labels/$id","DELETE",null,session,ActionResult::class.java)
    fun accountProfile(session: Session): MyProfile = request("/profile","GET",null,session,MyProfile::class.java)
    fun avatar(session: Session,data: String): MyProfile = request("/profile/avatar","PUT",mapOf("avatarData" to data),session,MyProfile::class.java)
    fun password(session: Session,current: String,new: String): ActionResult = request("/profile/password","PUT",mapOf("currentPassword" to current,"newPassword" to new),session,ActionResult::class.java)
    fun directory(session: Session): List<DirectoryContact> = request("/directory","GET",null,session,object:TypeToken<List<DirectoryContact>>(){}.type)
    fun users(session: Session): List<UserSummary> = request("/users","GET",null,session,object:TypeToken<List<UserSummary>>(){}.type)
    fun updateOwnProfile(session: Session,input: OwnProfileInput): Profile = request("/users/me","PUT",input,session,Profile::class.java)
    fun profile(session: Session): Profile = request("/users/me","GET",null,session,Profile::class.java)
    fun changePassword(session: Session, currentPassword: String, newPassword: String) {
        require(newPassword.length in 6..72) {"新密码需为 6-72 位"}
        val ignored: Map<String,Any?> = request("/users/me/password","PUT",mapOf("currentPassword" to currentPassword,"newPassword" to newPassword),session,object:TypeToken<Map<String,Any?>>(){}.type)
        ignored.size
    }
    fun updateAvatar(session: Session, avatar: String): Profile = request("/users/me/avatar","PUT",mapOf("avatar" to avatar),session,Profile::class.java)
    fun organization(session: Session): Organization = request("/users/organization","GET",null,session,Organization::class.java)
    fun viewRequests(session: Session): List<ViewRequest> = request("/view-requests","GET",null,session,object:TypeToken<List<ViewRequest>>(){}.type)
    fun requestView(session: Session,targetId: Long,reason: String): ViewRequest = request("/view-requests","POST",mapOf("targetId" to targetId,"reason" to reason),session,ViewRequest::class.java)
    fun decideView(session: Session,id: Long,status: String): ViewRequest = request("/view-requests/$id","PUT",mapOf("status" to status),session,ViewRequest::class.java)
    fun memberLogs(session: Session,userId: Long): List<WorkLog> = request("/logs?userId=$userId","GET",null,session,object:TypeToken<List<WorkLog>>(){}.type)
    fun memberTasks(session: Session,userId: Long): List<DispatchTask> = request("/tasks?userId=$userId","GET",null,session,object:TypeToken<List<DispatchTask>>(){}.type)
    fun logs(session: Session): List<WorkLog> = request("/logs","GET",null,session,object:TypeToken<List<WorkLog>>(){}.type)
    fun integrity(session: Session): IntegrityResponse = request("/logs/integrity","GET",null,session,IntegrityResponse::class.java)
    fun task(session: Session,id: Long): DispatchTask = request("/tasks/$id","GET",null,session,DispatchTask::class.java)
    fun taskNote(session: Session,id: Long): TaskNote = request("/tasks/$id/note","GET",null,session,TaskNote::class.java)
    fun saveTaskNote(session: Session,id: Long,content: String): TaskNote {
        require(content.length<=2000) {"备注不能超过2000字"}
        return request("/tasks/$id/note","PUT",mapOf("content" to content),session,TaskNote::class.java)
    }
    fun tasks(session: Session): List<DispatchTask> = request("/tasks","GET",null,session,object:TypeToken<List<DispatchTask>>(){}.type)
    internal fun calendarSummary(session: Session, from: java.time.LocalDate, to: java.time.LocalDate): List<CalendarDaySummary> =
        request("/tasks/calendar?from=$from&to=$to","GET",null,session,object:TypeToken<List<CalendarDaySummary>>(){}.type)
    internal fun calendarAgenda(session: Session, date: java.time.LocalDate, page: Int): CalendarAgendaPage =
        request("/tasks/calendar/day?date=$date&page=$page","GET",null,session,CalendarAgendaPage::class.java)
    fun createTasks(session: Session,inputs: List<TaskCreateInput>): List<DispatchTask> {
        if(!AppRoles.canCreateTask(session.role))throw ApiException(403,"仅业务成员可创建任务")
        require(inputs.isNotEmpty() && inputs.size<=100 && inputs.map {it.assigneeId}.distinct().size==inputs.size)
        inputs.forEach {(TaskDispatchValidation.inputError(it,session.userId) ?: TaskDispatchValidation.creationDateError(it))?.let {error->throw IllegalArgumentException(error)}}
        val result: List<DispatchTask> = request("/tasks/batch","POST",mapOf("tasks" to inputs),session,object:TypeToken<List<DispatchTask>>(){}.type)
        if(result.size!=inputs.size || result.map {it.assigneeId}.toSet()!=inputs.map {it.assigneeId}.toSet())throw ApiException(502,"批量任务响应不完整，请刷新确认")
        return result
    }
    fun createTask(session: Session,input: TaskCreateInput): DispatchTask {
        if(!AppRoles.canCreateTask(session.role))throw ApiException(403,"仅业务成员可创建任务")
        (TaskDispatchValidation.inputError(input,session.userId) ?: TaskDispatchValidation.creationDateError(input))?.let {throw IllegalArgumentException(it)}
        val result: DispatchTask=request("/tasks","POST",input,session,DispatchTask::class.java)
        if(result.id<=0 || result.assigneeId!=input.assigneeId || result.createdBy!=session.userId || result.responsibleIds()!=(input.assigneeIds ?: listOf(input.assigneeId)).toSet())throw ApiException(502,"服务器返回的任务信息不一致，请刷新确认后重试")
        return result
    }
    fun withdrawTask(session: Session,id: Long): DispatchTask = request("/tasks/$id/withdraw","POST",null,session,DispatchTask::class.java)
    fun pendingTaskApprovals(session: Session): List<DispatchTask> = request("/tasks/pending-approvals","GET",null,session,object:TypeToken<List<DispatchTask>>(){}.type)
    fun decideTaskApproval(session: Session,id: Long,decision: String,note: String): DispatchTask {
        if(!AppRoles.canViewDown(session.role))throw ApiException(403,"仅直属上级可以审核任务")
        require(id>0 && decision in setOf("approved","rejected") && note.length<=500) {"请填写有效的审核决定和意见"}
        val result: DispatchTask=request("/tasks/$id/approval","PUT",mapOf("decision" to decision,"note" to note.trim()),session,DispatchTask::class.java)
        if(result.id!=id || result.approvalStatus!=decision)throw ApiException(502,"审核响应不一致，请刷新确认")
        return result
    }
    fun saveProgress(session: Session, id: Long, input: TaskProgressInput): DispatchTask {
        require(id>0) {"无效的任务编号"}
        TaskValidation.error(input.progress?.toString().orEmpty(),input.progressNote,input.status)?.let {throw IllegalArgumentException(it)}
        val feedback=input.copy(status=input.status ?: legacyTaskStatus(input.progress))
        val result: DispatchTask = request("/tasks/$id/progress","PUT",feedback,session,DispatchTask::class.java)
        if(result.id!=id)throw ApiException(502,"服务器返回的任务编号不一致，请刷新后重试")
        return result
    }
    fun companyNotices(session: Session): List<CompanyNotice> = request("/company-notices","GET",null,session,object:TypeToken<List<CompanyNotice>>(){}.type)
    fun saveCompanyNote(session: Session,id: Long,content: String): CompanyNotice {
        require(id>0 && content.length<=2000)
        return request("/company-notices/$id/note","PUT",mapOf("content" to content),session,CompanyNotice::class.java)
    }
    fun personalPriorities(session: Session): PersonalPrioritySnapshot = request("/priorities/personal","GET",null,session,PersonalPrioritySnapshot::class.java)
    fun savePersonalPriorities(session: Session,input: PersonalPrioritiesInput): PersonalPrioritySnapshot {
        require(input.items.size<=10 && input.items.all {it.title.isNotBlank() && it.title.length<=120 && it.detail.length<=2000})
        val result: PersonalPrioritySnapshot=request("/priorities/personal","PUT",input,session,PersonalPrioritySnapshot::class.java)
        val valid=runCatching {
            result.revision>input.revision && result.items.size==input.items.size && result.items.map {it.id}.distinct().size==result.items.size &&
                result.items.sortedBy {it.sortOrder}.zip(input.items).all {(saved,sent)->saved.id>0 &&
                    (sent.id==null || sent.id<0 || saved.id==sent.id) && saved.title==sent.title.trim() && saved.detail.orEmpty()==sent.detail}
        }.getOrDefault(false)
        if(!valid)throw ApiException(502,"保存结果暂未确认，修改已保留，请刷新后检查")
        return result
    }
    fun panels(session: Session): PanelMap = request("/panels/map","GET",null,session,PanelMap::class.java)
    fun taskReviews(session: Session): List<DispatchTask> = request("/tasks/reviews","GET",null,session,object:TypeToken<List<DispatchTask>>(){}.type)
    fun requestCompletion(session: Session,id: Long): DispatchTask {
        require(id>0) {"无效的任务编号"}
        val result: DispatchTask=request("/tasks/$id/complete","POST",emptyMap<String,String>(),session,DispatchTask::class.java)
        val valid = if (session.role == "FOUNDER") {
            result.status == "done" && result.reviewStatus == "none" && result.progress == 100
        } else {
            result.reviewStatus == "pending_done" && result.status != "done"
        }
        if (result.id != id || result.createdBy != session.userId || !valid)
            throw ApiException(502,"完成申请响应不一致，请刷新确认")
        return result
    }
    fun approveTask(session: Session, id: Long, note: String): DispatchTask {
        require(id>0) {"无效的任务编号"}
        return request("/tasks/$id/approve","POST",mapOf("note" to note),session,DispatchTask::class.java)
    }
    fun rejectTask(session: Session, id: Long, note: String): DispatchTask {
        require(id>0) {"无效的任务编号"}
        if(note.isBlank())throw IllegalArgumentException("请填写驳回理由")
        return request("/tasks/$id/reject","POST",mapOf("note" to note),session,DispatchTask::class.java)
    }
    fun changeTask(session: Session, id: Long, input: TaskCreateInput): DispatchTask {
        require(id>0) {"无效的任务编号"}
        TaskDispatchValidation.inputError(input,session.userId)?.let {throw IllegalArgumentException(it)}
        return request("/tasks/$id","PUT",input,session,DispatchTask::class.java)
    }
    fun deleteTask(session: Session, id: Long) {
        require(id>0) {"无效的任务编号"}
        requestVoid("/tasks/$id","DELETE",session)
    }
    fun notifications(session: Session): NotificationList = request("/notifications","GET",null,session,NotificationList::class.java)
    fun readNotification(session: Session, id: Long) {
        require(id>0) {"无效的消息编号"}
        requestVoid("/notifications/$id/read","POST",session)
    }
    fun readAllNotifications(session: Session) { requestVoid("/notifications/read-all","POST",session) }
    fun save(session: Session, id: Long?, input: LogInput): WorkLog {
        LogValidation.error(input.logDate,input.content,input.status,input.endDate,creating=id==null)?.let {throw IllegalArgumentException(it)}
        if(id!=null) {
            require(id>0) {"无效的日志编号"}
        }

        return request(if(id==null)"/logs" else "/logs/$id",if(id==null)"POST" else "PUT",input,session,WorkLog::class.java)
    }
    fun submit(session: Session, id: Long): WorkLog {
        require(id>0) {"无效的日志编号"}
        return request("/logs/$id/submit","POST",null,session,WorkLog::class.java)
    }
    private fun requestVoid(path: String, method: String, session: Session) {
        if(session.role !in AppRoles.business)throw ApiException(403,"此账号不能使用 App 业务接口")
        require(session.server==server) {"服务器已改变，请重新登录"}
        val connection=URI(server+path).toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout=8000;connection.readTimeout=8000
            connection.instanceFollowRedirects=false
            connection.requestMethod=method
            connection.setRequestProperty("Accept","application/json")
            connection.setRequestProperty("Authorization","Bearer ${session.token}")
            val status=connection.responseCode
            if(status !in 200..299) {
                val response=connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use {it.readText()} ?: ""
                checkSession(status,response,session)
                val serverMessage=runCatching {JsonParser.parseString(response).asJsonObject.get("message")?.asString}.getOrNull()
                throw ApiException(status,serverMessage ?: when(status) {
                    403->"无权操作这条记录"
                    404->"暂时找不到这项内容，请刷新"
                    else->"暂时无法完成操作，请稍后重试"
                })
            }
        } catch(e:SocketTimeoutException) {throw ApiException(0,"连接超时，请确认服务器已启动，手机与电脑在同一网络")}
          catch(e:IOException) {throw ApiException(0,"连接失败，请检查服务器地址、同一 Wi-Fi 和电脑防火墙")}
          finally {connection.disconnect()}
    }
    private fun <T> request(path: String, method: String, body: Any?, session: Session?, type: Type): T {
        if(session!=null && session.role !in AppRoles.business)throw ApiException(403,"此账号不能使用 App 业务接口")
        require(session==null || session.server==server) {"服务器已改变，请重新登录"}
        val connection=URI(server+path).toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout=8000;connection.readTimeout=8000
            connection.instanceFollowRedirects=false
            connection.requestMethod=method
            connection.setRequestProperty("Accept","application/json")
            session?.let {connection.setRequestProperty("Authorization","Bearer ${it.token}")}
            if(body!=null) {
                connection.doOutput=true
                connection.setRequestProperty("Content-Type","application/json; charset=utf-8")
                connection.outputStream.use {it.write(json.toJson(body).toByteArray(Charsets.UTF_8))}
            }
            val status=connection.responseCode
            val stream=if(status in 200..299)connection.inputStream else connection.errorStream
            val response=stream?.bufferedReader(Charsets.UTF_8)?.use {it.readText()} ?: ""
            if(status !in 200..299) {
                checkSession(status,response,session)
                val serverMessage=runCatching {JsonParser.parseString(response).asJsonObject.get("message")?.asString}.getOrNull()
                throw ApiException(status,serverMessage ?: when(status) {
                    401->"账号密码错误或登录已过期，请重新登录"
                    403->"无权操作这条记录"
                    404->"暂时找不到这项内容，请刷新；仍有问题请联系管理员"
                    in 300..399->"服务发生跳转，请直接填写正确服务器地址"
                    else->"暂时无法完成操作，请稍后重试"
                })
            }
            try {return json.fromJson<T>(response,type) ?: throw JsonParseException("empty")}
            catch(_:JsonParseException) {throw ApiException(502,"暂时无法读取工作内容，请检查连接设置或联系管理员")}
        } catch(e:SocketTimeoutException) {throw ApiException(0,"连接超时，请确认服务器已启动，手机与电脑在同一网络")}
          catch(e:IOException) {throw ApiException(0,"连接失败，请检查服务器地址、同一 Wi-Fi 和电脑防火墙")}
          finally {connection.disconnect()}
    }
}
