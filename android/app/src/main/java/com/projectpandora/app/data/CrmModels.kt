package com.projectpandora.app.data

internal data class RosterEntry(val id:Long,val name:String,val level:Int,val cards:List<String>,val expiresOn:String?=null,val remaining:Int?=null,val quota:Int?=null)
internal data class Admission(val level:Int,val required:Int,val available:Int,val reason:String)
internal data class CrmMember(val id: Long, val name: String)
internal data class CrmCustomer(
    val id: Long, val kind: String, val name: String, val contactName: String, val phone: String, val editable: Boolean,
    val canRegisterService: Boolean = false,
    val companyName: String = "", val cooperation: String = "POTENTIAL", val gender: String = "未填写",
    val idNumber: String = "", val email: String = "", val jobTitle: String = "",
    val allowedFields: Set<String> = emptySet(), val grantEndsAt: String? = null, val grantRemainingMillis: Long? = null, val parentId:Long?=null, val annualPurchased:Boolean=false,val annualCardLevel:Int?=null,
)
internal data class CrmCustomerInput(val kind: String, val name: String, val contactName: String, val phone: String, val companyName: String, val cooperation: String, val gender: String, val idNumber: String, val email: String, val jobTitle: String, val parentId:Long?=null,val annualPurchased:Boolean?=null,val annualCardLevel:Int?=null)
internal fun CrmCustomer?.formInput(name: String, phone: String, company: String, cooperation: String,
                                    gender: String, identity: String, email: String, job: String) =
    CrmCustomerInput(this?.kind ?: "PERSON", name, this?.contactName.orEmpty(), phone, company, cooperation, gender, identity, email, job)

internal data class CrmCustomerDetail(val customer: CrmCustomer, val services: List<CrmService>)
internal data class CrmService(
    val id: Long, val customerId: Long, val customerName: String, val owner: CrmMember, val kind: String, val status: String,
    val scheduledAt: String, val actualAt: String?, val description: String, val participants: List<CrmMember>,
    val paymentStatus: String, val editable: Boolean, val canTransfer: Boolean, val canCorrect: Boolean, val handoverRequired:Boolean=false,
    val showLevel:Int?=null,val cardType:String?=null,val guests:List<CrmMember>?=null,
    val confirmed:Boolean=false,val latestNote:String?=null,
)
internal data class CrmServiceInput(
    val customerId: Long, val kind: String, val scheduledAt: String, val description: String, val participantIds: Set<Long>,
    val guestIds:Set<Long>?=null,val showLevel:Int?=null,val cardType:String?=null,
)
internal data class CrmEvent(val id: Long, val actor: String, val eventType: String, val detail: String, val recordedAt: String)
internal data class CrmTask(val id: Long, val title: String)
internal data class CrmServiceDetail(val service: CrmService, val history: List<CrmEvent>, val tasks: List<CrmTask>, val transferCandidates:List<CrmMember>?=null)
internal data class CrmCardUse(val id: Long, val serviceId: Long, val usedAt: String, val reversedAt: String?, val reverseReason: String?)
internal data class CrmOrder(
    val id: Long, val source: String, val number: String, val product: String, val status: String, val startsOn: String?,
    val expiresOn: String?, val remaining: Int?, val usable: Boolean, val mayReverse: Boolean, val uses: List<CrmCardUse>,
    val plan:String?=null, val benefit:String?=null,val quota:Int?=null,val entitlementStatus:String?=null,val eligibleKinds:List<String>?=null,
    val paidCents:Long?=null,val cashbackCents:Long?=null,val orderedAt:String?=null,val description:String?=null,
    val canEditCashback:Boolean=false,
)

// Gson bypasses Kotlin defaults when older servers omit newly added fields.
internal fun CrmCustomer.forDisplay(role: String): CrmCustomer {
    val fields=allowedFields.orEmpty()
    fun protected(value: String?,key: String)=if(role=="FOUNDER" || key in fields)value.orEmpty() else "****"
    return copy(kind=kind.orEmpty(),name=if("gender" in fields)name.orEmpty() else protected(name,"name"),contactName=if("contactName" in fields)contactName.orEmpty() else protected(contactName,"name"),
        phone=if(phone.orEmpty().startsWith("****")) phone.orEmpty() else protected(phone,"phone"),companyName=protected(companyName,"companyName"),
        cooperation=cooperation.orEmpty().ifBlank {"POTENTIAL"},gender=gender.orEmpty().ifBlank {"未填写"},
        idNumber=protected(idNumber,"idNumber"),email=protected(email,"email"),jobTitle=protected(jobTitle,"jobTitle"),allowedFields=fields)
}

internal data class Entitlement(val customerId:Long,val customerName:String,val order:CrmOrder)
internal data class CrmDashboard(val followCustomerIds:List<Long>,val pendingServiceIds:List<Long>,val confirmedServiceIds:List<Long>,
    val services:List<CrmService>,val entitlements:List<Entitlement>,val canAssignPlan:Boolean)
internal data class FieldGrant(val userId:Long,val fields:Set<String>,val startsAt:String,val endsAt:String)
internal data class CustomerAccess(val viewers:List<Long>,val contacts:List<Long>,val grants:List<FieldGrant>)
internal fun CrmOrder.matches(row:CrmService,user:Long):Boolean {
    val date=row.actualAt?.take(10) ?: return false
    return usable && (row.kind!="SHOW" || row.cardType==null || (row.cardType=="MUSIC")==(benefit=="音乐年卡")) && row.owner.id==user && row.status=="COMPLETED" &&
        row.kind in (eligibleKinds ?: listOf("SHOW")) && date>=startsOn.orEmpty() && date<expiresOn.orEmpty()
}

internal fun CustomerAccess.matchesGrant(userId:Long,visible:Boolean,contact:Boolean,fields:Set<String>,start:String,end:String):Boolean {
    val grant=grants.firstOrNull { it.userId==userId }
    if(!visible) return userId !in viewers && userId !in contacts && grant==null
    if(userId !in viewers || (userId in contacts)!=contact) return false
    if(fields.isEmpty()) return grant==null
    return grant!=null && grant.fields==fields && grant.startsAt.take(16)==start.take(16) && grant.endsAt.take(16)==end.take(16)
}
