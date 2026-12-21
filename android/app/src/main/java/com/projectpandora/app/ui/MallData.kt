package com.projectpandora.app.ui

import java.io.OutputStream
import java.time.LocalDateTime
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class Gift(val id:Int,val name:String,val category:String,val price:Int,val points:Int,val mixed:Int,val cash:Int,val stock:Int)
internal data class Delivery(val kind:String,val name:String,val phone:String,val region:String,val street:String)
internal data class Sale(val buyer:String,val gift:String,val count:Int,val total:Int,val cash:Int,val points:Int,
    val delivery:Delivery?,val method:String,val state:String="待支付",val id:String="PD"+UUID.randomUUID().toString().replace("-", ""),
    val time:String=LocalDateTime.now().withNano(0).toString(),val paid:String="",val refunded:String="",val requestId:String="") {
    fun payment()=when(state){ "已退款" -> "已退款"; "已完成" -> "已支付"; else -> "未支付" }
}

internal data class MallEntry(val title:String,val delta:Int,val held:Int,val yuan:Int,val createdAt:String)
internal data class MallWallet(val addresses:List<Delivery>,val revision:Long,val orders:List<Sale>,val gifts:List<Gift>,
                              val ledger:List<MallEntry>,val available:Long,val earned:Long,val frozen:Long,val demo:Boolean)
internal data class MallWrite(val path:String,val requestId:String=UUID.randomUUID().toString(),
    val productId:Int?=null,val count:Int?=null,val method:String?=null,val delivery:Delivery?=null,
    val addresses:List<Delivery>?=null,val revision:Long?=null,val yuan:Int?=null)

internal val orderColumns="序号 用户名称 会员到期日 会员备注 会员权益已省金额 活动参与次数 未中奖次数 订单编号 收货人 手机号 收货地址 交易单号 快递公司 快递单号 商品信息 订单金额 实付金额 订单状态 下单时间 支付状态".split(" ")
internal fun writeCheckedOrders(stream:OutputStream,rows:List<CheckedRow>) {
    require(rows.isNotEmpty() && rows.all{it.missing.isEmpty() && it.cells.size==20 && it.cells.none(String::isBlank)})
    exportSales(stream,emptyList(),true,rows)
}
internal fun exportSales(stream:OutputStream, orders:List<Sale>, founder:Boolean,checked:List<CheckedRow>?=null) {
    require(founder)
    val rel="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    val ns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    val mime="application/vnd.openxmlformats-officedocument.spreadsheetml"
    ZipOutputStream(stream).use { zip ->
        fun part(path:String,xml:String) {
            zip.putNextEntry(ZipEntry(path)); zip.write(xml.toByteArray()); zip.closeEntry()
        }
        fun relationships(body:String)="""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">$body</Relationships>"""
        part("[Content_Types].xml","""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/xl/workbook.xml" ContentType="$mime.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="$mime.worksheet+xml"/><Override PartName="/xl/worksheets/sheet2.xml" ContentType="$mime.worksheet+xml"/></Types>""")
        part("_rels/.rels",relationships("""<Relationship Id="rId1" Type="$rel/officeDocument" Target="xl/workbook.xml"/>"""))
        part("xl/workbook.xml","""<workbook xmlns="$ns" xmlns:r="$rel"><sheets><sheet name="${if(checked==null)"积分商城订单" else "线上商城订单"}" sheetId="1" r:id="rId1"/><sheet name="${if(checked==null)"积分支付明细" else "回导明细"}" sheetId="2" state="${if(checked==null)"visible" else "hidden"}" r:id="rId2"/></sheets></workbook>""")
        part("xl/_rels/workbook.xml.rels",relationships((1..2).joinToString("") { """<Relationship Id="rId$it" Type="$rel/worksheet" Target="worksheets/sheet$it.xml"/>""" }))
        fun sheet(n:Int,headers:List<String>,fields:(Int,Sale)->List<Any?>) {
            part("xl/worksheets/sheet$n.xml",buildString {
                append("""<worksheet xmlns="$ns"><cols><col min="1" max="${headers.size}" width="24" customWidth="1"/></cols><sheetData>""")
                var line=0
                fun row(values:List<Any?>) {
                    line++
                    append("""<row r="$line">""")
                    values.forEachIndexed { column,v ->
                        val cell="${'A'+column}$line"
                        val text=v?.toString().orEmpty().filter { it>=' ' }.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
                        append(if(v is Number) """<c r="$cell"><v>$v</v></c>""" else """<c r="$cell" t="inlineStr"><is><t>$text</t></is></c>""")
                    }; append("</row>")
                }
                if(checked!=null && n==2) {
                    row("订单编号 原会员键 负责人编号 支付日期 退款日期 累计退款金额".split(" "))
                    checked.forEach { record -> record.reimport?.let { row(it) } }
                }
                else row(headers)
                if(checked!=null && n==1) checked.forEach { record ->
                    row(record.cells.mapIndexed { index, value ->
                        if(index in listOf(0,4,5,6,15,16)) value.toBigDecimal() else value
                    })
                }
                orders.forEachIndexed { i,s -> row(fields(i,s)) }; append("</sheetData></worksheet>")
            })
        }
        sheet(1,orderColumns) { i,s -> with(s) { listOf(i+1,buyer,null,null,null,null,null,id,delivery?.name,delivery?.phone,
            delivery?.let {it.region+it.street},if(paid.isEmpty()) null else "SIM-$id",null,null,"$gift × $count",total,if(paid.isEmpty()) 0 else cash,state,time.replace('T',' '),payment()) } }
        sheet(2,"订单编号 支付方式 已抵扣积分 冻结积分 退回积分 支付时间 退款时间 退款金额".split(" ")) { _,s -> with(s) {
            listOf(id,method,if(paid.isEmpty()) 0 else points,if(state=="待支付") points else 0,if(refunded.isEmpty()) 0 else points,paid,refunded,if(refunded.isEmpty()) 0 else cash) } }
    }
}
