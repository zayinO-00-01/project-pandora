package com.projectpandora.app.data
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
class BusinessRecordApiTest {
 @Test fun realBusinessWritesUseServerIdAndRevisionAndDoNotFallbackOnFailure() {
  MockWebServer().use {server->
   val record="""{"id":7,"ownerId":1,"kind":"service","title":"Call","subtitle":"","detail":"","status":"pending","revision":3}"""
   server.enqueue(MockResponse().setBody("[$record]"));server.enqueue(MockResponse().setBody(record));server.enqueue(MockResponse().setResponseCode(403).setBody("""{"message":"denied"}"""));server.start()
   val api=ApiClient(server.url("/").toString());val me=Session(api.server,"token",1,"STAFF",null,"staff")
   val loaded=api.businessRecords(me);assertEquals(7L,loaded.single().id);assertEquals("/api/v1/business",server.takeRequest().path)
   api.createBusinessRecord(me,BusinessRecordInput("request-1","activity","Meeting",activityDate="2026-12-01"))
   val create=server.takeRequest();assertEquals("POST",create.method);assertTrue(create.body.readUtf8().contains("request-1"))
   try {api.confirmBusinessRecord(me,loaded.single());fail("must not succeed locally")}catch(e:ApiException){assertEquals(403,e.status)}
   val confirm=server.takeRequest();assertEquals("/api/v1/business/7/confirm",confirm.path);assertTrue(confirm.body.readUtf8().contains("3"))
  }
 }
}
