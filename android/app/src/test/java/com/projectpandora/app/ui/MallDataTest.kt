package com.projectpandora.app.ui

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class MallDataTest {
    private val sale=Sale("客户A & B","大米",1,69,19,800,null,"微信支付")
    private val time=LocalDateTime.parse(sale.time)
    @Test fun pendingAndRefundAreIdempotent() {
        val w=Wallet().place(sale)
        assertEquals(11800,w.available()); assertEquals(800,w.frozen())
        val paid=w.update(sale.id,"已完成",time.plusMinutes(14))
        assertEquals(11800,paid.available()); assertEquals(0,paid.frozen())
        val refund=paid.update(sale.id,"已退款")
        assertEquals(12600,refund.available()); assertEquals(refund,refund.update(sale.id,"已退款"))
    }
    @Test fun cannotPayAtTimeoutOrAfterCancellation() {
        val w=Wallet().place(sale)
        val late=w.update(sale.id,"已完成",time.plusMinutes(15))
        assertEquals("已超时",late.orders.single().state); assertEquals(12600,late.available())
        val cancel=w.update(sale.id,"已取消")
        assertEquals(cancel,cancel.update(sale.id,"已完成")); assertEquals(12600,cancel.available())
    }
    @Test fun pointsOnlyAndInsufficientBalance() {
        val w=Wallet().place(sale.copy(cash=0,points=1200))
        assertEquals(11400,w.available()); assertEquals("已完成",w.orders.single().state)
        assertTrue(runCatching { Wallet().place(sale.copy(points=12601)) }.isFailure)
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
