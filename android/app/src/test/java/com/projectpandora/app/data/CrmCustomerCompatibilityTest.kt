package com.projectpandora.app.data
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
class CrmCustomerCompatibilityTest {
 @Test fun basicViewerCanRecognizeCustomerButNotContact() {
  val customer=CrmCustomer(9,"PERSON","林悦","何晓","****1234",false,allowedFields=setOf("gender")).forDisplay("STAFF")
  assertEquals("林悦",customer.name)
  assertEquals("****",customer.contactName)
  assertEquals("****1234",customer.phone)
 }
 @Test fun phoneEditPreservesCompanyAndContact() {
  val customer=CrmCustomer(7,"COMPANY","Pandora","Lee","13812345678",true).forDisplay("FOUNDER")
  val input=customer.formInput(customer.name,"13912345678","Pandora",customer.cooperation,customer.gender,"","","")
  assertEquals("COMPANY",input.kind)
  assertEquals("Lee",input.contactName)
  assertEquals("13912345678",input.phone)
 }

 @Test fun oldServerMissingFieldsDoesNotCrashCompanyGrouping() {
  val old=Gson().fromJson("""{"id":1,"kind":"PERSON","name":"测试","contactName":"","phone":"13812345678","editable":true}""",CrmCustomer::class.java)
  val founder=old.forDisplay("FOUNDER")
  assertEquals("待补全公司",founder.companyName.ifBlank {"待补全公司"})
  assertEquals("未填写",founder.gender)
  assertEquals(emptySet<String>(),founder.allowedFields)
  val staff=old.forDisplay("STAFF")
  assertEquals("****",staff.phone)
  assertEquals("****",staff.name)
 }
 @Test fun explicitNullsAreSafeAndGrantedFieldsRemainVisible() {
  val row=Gson().fromJson("""{"id":2,"name":"林悦","gender":"女","companyName":null,"jobTitle":null,"phone":"13812345678","allowedFields":["name"]}""",CrmCustomer::class.java).forDisplay("STAFF")
  assertEquals("林悦",row.name);assertEquals("女",row.gender);assertEquals("****",row.phone);assertEquals("****",row.companyName)
  assertEquals("",row.contactName.takeIf {"name" in row.allowedFields})
 }
}
