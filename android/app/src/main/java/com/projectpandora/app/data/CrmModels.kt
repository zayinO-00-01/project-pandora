package com.projectpandora.app.data

internal data class CrmMember(val id: Long, val name: String)
internal data class CrmCustomer(
    val id: Long, val kind: String, val name: String, val contactName: String, val phone: String, val editable: Boolean,
    val canRegisterService: Boolean = false,
    val companyName: String = "", val cooperation: String = "POTENTIAL", val gender: String = "未填写",
    val idNumber: String = "", val email: String = "", val jobTitle: String = "",
    val allowedFields: Set<String> = emptySet(), val grantEndsAt: String? = null, val grantRemainingMillis: Long? = null,
)
internal data class CrmCustomerInput(val kind: String, val name: String, val contactName: String, val phone: String, val companyName: String, val cooperation: String, val gender: String, val idNumber: String, val email: String, val jobTitle: String)
internal fun CrmCustomer?.formInput(name: String, phone: String, company: String, cooperation: String,
                                    gender: String, identity: String, email: String, job: String) =
    CrmCustomerInput(this?.kind ?: "PERSON", name, this?.contactName.orEmpty(), phone, company, cooperation, gender, identity, email, job)

internal data class CrmCustomerDetail(val customer: CrmCustomer, val services: List<CrmService>)
internal data class CrmService(
    val id: Long, val customerId: Long, val customerName: String, val owner: CrmMember, val kind: String, val status: String,
    val scheduledAt: String, val actualAt: String?, val description: String, val participants: List<CrmMember>,
    val paymentStatus: String, val editable: Boolean, val canTransfer: Boolean, val canCorrect: Boolean,
)
internal data class CrmServiceInput(
    val customerId: Long, val kind: String, val scheduledAt: String, val description: String, val participantIds: Set<Long>,
)
internal data class CrmEvent(val id: Long, val actor: String, val eventType: String, val detail: String, val recordedAt: String)
internal data class CrmTask(val id: Long, val title: String)
internal data class CrmServiceDetail(val service: CrmService, val history: List<CrmEvent>, val tasks: List<CrmTask>)
internal data class CrmCardUse(val id: Long, val serviceId: Long, val usedAt: String, val reversedAt: String?, val reverseReason: String?)
internal data class CrmOrder(
    val id: Long, val source: String, val number: String, val product: String, val status: String, val startsOn: String?,
    val expiresOn: String?, val remaining: Int?, val usable: Boolean, val mayReverse: Boolean, val uses: List<CrmCardUse>,
)

// Gson bypasses Kotlin defaults when older servers omit newly added fields.
internal fun CrmCustomer.forDisplay(role: String): CrmCustomer {
    val fields=allowedFields.orEmpty()
    fun protected(value: String?,key: String)=if(role=="FOUNDER" || key in fields)value.orEmpty() else "****"
    return copy(kind=kind.orEmpty(),name=protected(name,"name"),contactName=protected(contactName,"name"),
        phone=protected(phone,"phone"),companyName=protected(companyName,"companyName"),
        cooperation=cooperation.orEmpty().ifBlank {"POTENTIAL"},gender=gender.orEmpty().ifBlank {"未填写"},
        idNumber=protected(idNumber,"idNumber"),email=protected(email,"email"),jobTitle=protected(jobTitle,"jobTitle"),allowedFields=fields)
}
