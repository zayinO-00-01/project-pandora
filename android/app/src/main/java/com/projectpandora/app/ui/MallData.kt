package com.projectpandora.app.ui

import java.io.OutputStream
import java.time.LocalDateTime
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class Gift(val name:String,val category:String,val price:Int,val points:Int,val mixed:Int,val cash:Int)
internal val gifts = listOf(
    Gift("东北大米 5kg","粮油日用",69,1200,800,19), Gift("菜籽油 5L","粮油日用",129,2200,1500,29),
    Gift("小麦面粉 5kg","粮油日用",49,900,600,12), Gift("双人晚宴券","商务礼遇",999,18000,13000,199),
    Gift("iPhone 双机套装","数码",12999,218000,175000,2599), Gift("iPad","数码",3999,68000,52000,899)
)
internal data class Delivery(val kind:String,val name:String,val phone:String,val region:String,val street:String)
internal data class Sale(val buyer:String,val gift:String,val count:Int,val total:Int,val cash:Int,val points:Int,
    val delivery:Delivery?,val method:String,val state:String="待支付",val id:String="PD"+UUID.randomUUID().toString().replace("-", ""),
    val time:String=LocalDateTime.now().withNano(0).toString(),val paid:String="",val refunded:String="") {
    fun payment()=when(state){ "已退款" -> "已退款"; "已完成" -> "已支付"; else -> "未支付" }
    fun expired(now:LocalDateTime) = state=="待支付" && !now.isBefore(LocalDateTime.parse(time).plusMinutes(15))
}
internal data class Credit(val title:String,val amount:Int,val settled:Boolean)
internal data class Wallet(val addresses:List<Delivery> = emptyList(),val credits:List<Credit> = listOf(
    Credit("年度合作项目",80000,true),Credit("客户活动合作",46000,true),Credit("企业参访合作",24000,false)),val orders:List<Sale> = emptyList()) {
    fun earned(settled:Boolean) = credits.filter { it.settled==settled }.sumOf { it.amount/10 }
    fun frozen() = orders.filter { it.state=="待支付" }.sumOf { it.points }
    fun available() = earned(true)-frozen()-orders.filter { it.state=="已完成" }.sumOf { it.points }
    fun expire(now:LocalDateTime=LocalDateTime.now()) = copy(orders=orders.map { if(it.expired(now)) it.copy(state="已超时") else it })
    fun place(sale:Sale):Wallet {
        require(sale.points in 1..available() && sale.state=="待支付" && orders.none {it.id==sale.id})
        val result=copy(orders=listOf(sale)+orders)
        return if(sale.cash==0) result.update(sale.id,"已完成") else result
    }
    fun update(id:String,next:String,now:LocalDateTime=LocalDateTime.now()) = copy(orders=orders.map {
        when {
            it.expired(now) -> it.copy(state="已超时")
            it.id!=id -> it
            it.state=="待支付" && next=="已完成" -> it.copy(state=next,paid=now.withNano(0).toString())
            it.state=="待支付" && next=="已取消" -> it.copy(state=next)
            it.state=="已完成" && next=="已退款" -> it.copy(state=next,refunded=now.withNano(0).toString())
            else -> it
        }
    })
}

internal val orderColumns="序号 用户名称 会员到期日 会员备注 会员权益已省金额 活动参与次数 未中奖次数 订单编号 收货人 手机号 收货地址 交易单号 快递公司 快递单号 商品信息 订单金额 实付金额 订单状态 下单时间 支付状态".split(" ")
internal fun exportSales(stream:OutputStream, orders:List<Sale>, founder:Boolean) {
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
        part("xl/workbook.xml","""<workbook xmlns="$ns" xmlns:r="$rel"><sheets><sheet name="本机演示订单" sheetId="1" r:id="rId1"/><sheet name="积分支付明细" sheetId="2" r:id="rId2"/></sheets></workbook>""")
        part("xl/_rels/workbook.xml.rels",relationships((1..2).joinToString("") { """<Relationship Id="rId$it" Type="$rel/worksheet" Target="worksheets/sheet$it.xml"/>""" }))
        fun sheet(n:Int,headers:List<String>,fields:(Int,Sale)->List<Any?>) {
            part("xl/worksheets/sheet$n.xml",buildString {
                append("""<worksheet xmlns="$ns"><cols><col min="1" max="${headers.size}" width="24" customWidth="1"/></cols><sheetData>""")
                fun row(values:List<Any?>) {
                    append("<row>")
                    values.forEach { v ->
                        val text=v?.toString().orEmpty().filter { it>=' ' }.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
                        append(if(v is Number) "<c><v>$v</v></c>" else """<c t="inlineStr"><is><t>$text</t></is></c>""")
                    }; append("</row>")
                }
                row(headers); orders.forEachIndexed { i,s -> row(fields(i,s)) }; append("</sheetData></worksheet>")
            })
        }
        sheet(1,orderColumns) { i,s -> with(s) { listOf(i+1,buyer,null,null,null,null,null,id,delivery?.name,delivery?.phone,
            delivery?.let {it.region+it.street},if(paid.isEmpty()) null else "SIM-$id",null,null,"$gift × $count",total,if(paid.isEmpty()) 0 else cash,state,time.replace('T',' '),payment()) } }
        sheet(2,"订单编号 支付方式 已抵扣积分 冻结积分 退回积分 支付时间 退款时间 退款金额".split(" ")) { _,s -> with(s) {
            listOf(id,method,if(paid.isEmpty()) 0 else points,if(state=="待支付") points else 0,if(refunded.isEmpty()) 0 else points,paid,refunded,if(refunded.isEmpty()) 0 else cash) } }
    }
}
