package com.projectpandora.app.ui

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import com.projectpandora.app.data.*
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.MockResponse
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class MallDataTest {
    @Test fun walletBalanceIsNotTheCumulativeSavings() {
        val payload="""{"availableCashbackCents":321,"saved":900,"entries":[],"draws":[],"assigned":[]}"""
        val summary=com.google.gson.Gson().fromJson(payload, ShopSummary::class.java)
        assertEquals(321L,summary.availableCashbackCents)
        assertNull(com.google.gson.Gson().fromJson("{}",ShopSummary::class.java).availableCashbackCents)
    }
    @Test fun checkedWorksheetPreservesIdentifiersAndRejectsMissingFields() {
        val values=MutableList(20){"0"}
        values[13]="001234567890123456"
        values[14]="茶 & 水"
        val out=ByteArrayOutputStream()
        writeCheckedOrders(out,listOf(CheckedRow(values,emptyList())))
        ZipInputStream(out.toByteArray().inputStream()).use { zip ->
            while(zip.nextEntry?.name!="xl/worksheets/sheet1.xml") require(zip.available()>0)
            val doc=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(zip)
            val cells=doc.getElementsByTagName("c")
            assertEquals(40,cells.length)
            assertEquals("H2",cells.item(27).attributes.getNamedItem("r")?.nodeValue)
            assertEquals(values[13],cells.item(33).textContent)
            assertEquals(values[14],cells.item(34).textContent)
        }
        values[9]=" "
        assertTrue(runCatching{writeCheckedOrders(out,listOf(CheckedRow(values,emptyList())))}.isFailure)
    }
    private val sale=Sale("客户A & B","大米",1,69,19,800,null,"微信支付")
    private val snapshot="""{"available":11800,"earned":12600,"frozen":800,"revision":1,"demo":true,"addresses":[],"ledger":[],"gifts":[{"id":1,"stock":7,"name":"大米","price":69,"points":1200,"mixed":800,"cash":19,"category":"粮油日用"}],"orders":[]}"""
    @Test fun retriesSendSameOrderIdWithoutClientPrices() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503));server.enqueue(MockResponse().setBody(snapshot));server.start()
            val api=ApiClient(server.url("/").toString()); val session=Session(api.server,"test",7,"STAFF",null,"staff")
            val order=MallWrite("/orders",productId=1,count=1,method="支付宝")
            val failure=runCatching { api.mall(session,null,order) }.exceptionOrNull()
            assertEquals(503,(failure as ApiException).status)
            val result=api.mall(session,null,order)
            assertEquals(11800L,result.available);assertEquals(7,result.gifts.single().stock)
            val first=server.takeRequest();val second=server.takeRequest()
            assertEquals("/api/v1/mall/orders",first.path);assertEquals("POST",first.method)
            val text=first.body.readUtf8();assertEquals(text,second.body.readUtf8())
            assertTrue(text.contains(order.requestId));assertFalse(text.contains("points"))
        }
    }
    @Test fun serverFailureNeverCreatesASampleBalance() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("{}"));server.start()
            val api=ApiClient(server.url("/").toString());val session=Session(api.server,"test",7,"STAFF",null,"staff")
            assertTrue(runCatching {api.mall(session,null)}.isFailure)
        }
    }
    @Test fun customerScopeAndRefundAreExplicit() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(snapshot));server.start()
            val api=ApiClient(server.url("/").toString());val session=Session(api.server,"test",7,"FOUNDER",null,"founder")
            api.mall(session,28L,MallWrite("/orders/PD123/refund"))
            val call=server.takeRequest();assertEquals("/api/v1/mall/orders/PD123/refund?customerId=28",call.path)
            assertEquals("Bearer test",call.getHeader("Authorization"))
        }
    }
    @Test fun founderExportMatchesOrderTemplate() {
        val out=ByteArrayOutputStream()
        assertTrue(runCatching { exportSales(out,listOf(sale),false) }.isFailure)
        assertEquals(0,out.size()); exportSales(out,listOf(sale),true)
        val sheets=mutableListOf<String>()
        ZipInputStream(out.toByteArray().inputStream()).use { zip ->
            while(true) {
                val entry=zip.nextEntry ?: break
                val xml=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(zip.readBytes().inputStream())
                if(entry.name.startsWith("xl/worksheets/")) {
                    sheets.add(entry.name)
                    if(sheets.size==1) {
                        val rows=xml.getElementsByTagName("row")
                        val cells=rows.item(0).childNodes
                        assertEquals("序号 用户名称 会员到期日 会员备注 会员权益已省金额 活动参与次数 未中奖次数 订单编号 收货人 手机号 收货地址 交易单号 快递公司 快递单号 商品信息 订单金额 实付金额 订单状态 下单时间 支付状态",(0 until cells.length).joinToString(" "){cells.item(it).textContent})
                        assertEquals(20,rows.item(1).childNodes.length);assertEquals(sale.buyer,rows.item(1).childNodes.item(1).textContent)
                    }
                }
            }
        }
        assertEquals(2,sheets.size)
    }
}
