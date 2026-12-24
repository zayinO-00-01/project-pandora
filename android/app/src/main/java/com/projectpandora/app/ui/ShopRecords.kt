package com.projectpandora.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.projectpandora.app.data.*
import java.time.*
import java.math.BigDecimal
import kotlinx.coroutines.*

internal data class RecordStep(val orderId:Long,val stage:String,val actor:String,val happened:String,
    val detail:String,val reference:String,val address:String,val phone:String,val memo:String,
    val discount:Long,val deduction:Long,val units:Int,val reversed:Long=0)
internal data class Drawing(val serviceId:Long,val roundNo:Int,val outcome:String)
internal data class ShopSummary(val entries:List<RecordStep>,val draws:List<Drawing>,val visits:Long,val misses:Long,val saved:Long,val assigned:List<Long>,val availableCashbackCents:Long?=null)
internal data class CheckedRow(val cells:List<String>,val missing:List<String>,val reimport:List<String>?=null)
private fun money(v:Long)="¥ "+BigDecimal.valueOf(v,2).toPlainString()
private val tones=listOf(Color(0xff495b65),Color(0xff195750),Color(0xff805230))
private const val records="/mall/records/"

@Composable internal fun TierMark(member:RosterEntry?) {
    val level=member?.level?:1
    Column {
    Surface(color=tones[level-1],shape=RoundedCornerShape(9.dp)) {
        Text("L$level · "+tierName(level),Modifier.padding(9.dp,7.dp),color=Color.White,style=MaterialTheme.typography.labelLarge)
    }
    member?.expiresOn?.let { day->
        val soon=day<=LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(30).toString()
        Text("余 ${member.remaining}/${member.quota} 次",style=MaterialTheme.typography.labelMedium)
        Text(day+" 到期",color=if(soon)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.labelSmall)
    }
    }
}

@Composable internal fun MembershipPanel(session:Session,api:ApiClient,customer:CrmCustomer,orders:List<CrmOrder>,current:RosterEntry?,services:List<CrmService>,onOpenMall:()->Unit) {
    val level=(current?.level ?: 1).coerceIn(1,3)
    var guide by remember(customer.id) { mutableStateOf(false) }
    val palette=when(level) {
        3 -> listOf(Color(0xFF382B25),Color(0xFF71462F),Color(0xFF945933))
        2 -> listOf(Color(0xFF102F32),Color(0xFF17534F),Color(0xFF22685E))
        else -> listOf(Color(0xFFFDF8EC),Color(0xFFF0E6D2),Color(0xFFE6D7BB))
    }
    val ink=if(level==1) Color(0xFF293E40) else Color(0xFFFFF6E1)
    val foil=if(level==1) Color(0xFF78522F) else Color(0xFFFFDDA0)
    val shape=RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().padding(top=22.dp,bottom=14.dp)) {
        Surface(onClick=onOpenMall, shape=shape, shadowElevation=6.dp,
            color=palette.first(),contentColor=ink,
            border=BorderStroke(0.8.dp,Brush.linearGradient(listOf(foil.copy(.6f),foil.copy(.08f),foil.copy(.4f))))) {
            Column(Modifier.fillMaxWidth().background(Brush.linearGradient(palette))
                .drawWithCache {
                    val glow=Brush.radialGradient(listOf(foil.copy(.21f),Color.Transparent),
                        center=Offset(size.width*.83f,0f),radius=size.width*.5f)
                    val lines=Path()
                    repeat(6) { i ->
                        val shift=i*5.dp.toPx()
                        lines.moveTo(size.width*.49f,size.height+shift)
                        lines.cubicTo(size.width*.69f,size.height-29.dp.toPx()+shift,
                            size.width*.82f,size.height-4.dp.toPx()+shift,size.width,size.height-38.dp.toPx()+shift)
                    }
                    val stroke=Stroke(width=.75.dp.toPx())
                    onDrawBehind {
                        drawRect(glow)
                        drawPath(lines,foil.copy(alpha=.36f),style=stroke)
                    }
                }.padding(horizontal=19.dp,vertical=20.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(customer.name,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,
                            maxLines=2,overflow=TextOverflow.Ellipsis)
                        Spacer(Modifier.height(5.dp))
                        Text(tierName(level)+(current?.expiresOn?.let{"  ·  $it 到期"} ?: ""),
                            color=ink,style=MaterialTheme.typography.bodyMedium)
                        if (customer.annualPurchased) {
                            Spacer(Modifier.height(5.dp))
                            Text(customer.annualCardLevel?.let { "演出年卡 · L$it" } ?: "演出年卡 · 等级未登记",
                                color=foil,style=MaterialTheme.typography.labelLarge)
                        }
                    }
                    Box(Modifier.size(52.dp).background(foil.copy(.09f),CircleShape)
                        .border(1.dp,foil.copy(.86f),CircleShape).padding(4.dp)
                        .border(.5.dp,foil.copy(.38f),CircleShape),contentAlignment=Alignment.Center) {
                        Text("L$level",color=foil,fontFamily=FontFamily.Serif,fontWeight=FontWeight.Bold,fontSize=21.sp)
                    }
                }
                Spacer(Modifier.height(20.dp))
                val quota=current?.quota
                val remaining=current?.remaining
                if(level>1 && quota!=null && quota>0 && remaining!=null) {
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(ink.copy(.2f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth((remaining.toFloat()/quota).coerceIn(0f,1f))
                            .clip(CircleShape).background(Brush.horizontalGradient(listOf(Color(0xFFE3AE65),foil))))
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(when {
                        level==1 -> "公开活动 · 无赠送次数"
                        remaining!=null && quota!=null -> "沙龙 / 参访　余 $remaining / $quota 次"
                        else -> "沙龙 / 参访共享权益"
                    },Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    Text("进入线上商城  ›",color=foil,style=MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        TextButton(onClick={guide=!guide},modifier=Modifier.align(Alignment.End)) {
            Text(if(guide) "收起等级对比" else "等级对比")
        }
        androidx.compose.animation.AnimatedVisibility(visible=guide) {
            Surface(Modifier.fillMaxWidth().padding(top=10.dp),shape=MaterialTheme.shapes.medium) {
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                    listOf("公开活动","6 个月 · 沙龙、参访共享 3 次","12 个月 · 共享 6 次，另享私宴资格").forEachIndexed { index, benefits ->
                        Text("L${index+1}  "+tierName(index+1)+"　"+benefits,
                            fontWeight=if(index+1==level) FontWeight.Bold else FontWeight.Normal,
                            style=MaterialTheme.typography.bodyMedium)
                    }
                    Text("演出另验场次等级与对应年卡。",style=MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    ShopRecords(session,api,customer.id,orders.filter{it.product=="GENERAL"},services,onOpenMall=onOpenMall)
}

@Composable internal fun ShopRecords(session:Session,api:ApiClient,id:Long,orders:List<CrmOrder>,services:List<CrmService>,onlyDraw:Boolean=false,onOpenMall:(()->Unit)?=null,refreshKey:Int=0) {
    var data by remember(id,session){mutableStateOf<ShopSummary?>(null)}
    var revision by remember {mutableIntStateOf(0)}
    var error by remember {mutableStateOf<String?>(null)}

    var busy by remember {mutableStateOf(false)}
    var edit by remember {mutableStateOf<CrmOrder?>(null)}
    var reverse by remember{mutableStateOf<RecordStep?>(null)}
    var draw by remember {mutableStateOf<CrmService?>(null)}
    var export by remember {mutableStateOf<List<CheckedRow>?>(null)}
    val scope=rememberCoroutineScope()
    val resolver=LocalContext.current.contentResolver
    var notice by remember {mutableStateOf("")}
    fun runJob(task:suspend ()->Unit) {
        if(busy)return
        busy=true
        error=null
        scope.launch {
            try { task() }
            catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message ?: "请刷新后重试"}
            finally {busy=false}
        }
    }
    LaunchedEffect(id,revision,refreshKey,session){
        error=null
        try { data=withContext(Dispatchers.IO){api.mallRequest<ShopSummary>(session,records+id,null,ShopSummary::class.java)} }
        catch(e:CancellationException){throw e}
        catch(e:Exception){error=e.message ?: "暂时无法读取履约记录"}
    }
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")){uri->
        val valid=export.orEmpty().filter{it.missing.isEmpty()}
        if(uri!=null && valid.isNotEmpty()) runJob {
            withContext(Dispatchers.IO){checkNotNull(resolver.openOutputStream(uri)).use{writeCheckedOrders(it,valid)}}
            notice="已导出 ${valid.size} 笔订单"
            export=null
        }
    }
    if(onOpenMall!=null) {
        Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(12.dp)) {
                data?.let { stats ->
                    stats.availableCashbackCents?.let { Text("当前可用返现 ${money(it)}") }
                    Text("本期已省 ${money(stats.saved)}　参与 ${stats.visits} 次　未中奖 ${stats.misses} 次",
                        style=MaterialTheme.typography.bodyMedium)
                }
                TextButton(onClick=onOpenMall) { Text("线上商城 · ${orders.size} 笔 ›") }
            }
        }
        return
    }
    val stats=data
    if(error!=null && edit==null && draw==null && reverse==null) {
        Surface(color=MaterialTheme.colorScheme.surface,shape=RoundedCornerShape(12.dp)) {
            TextButton(onClick={revision++},enabled=!busy) { Text("履约记录加载或操作失败 · $error · 重试") }
        }
    } else if(stats==null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if(onlyDraw) {
        if(stats==null) return
        TextButton(onClick={draw=services.first()}){Text("登记活动抽奖结果 ›")}
    } else {
        Surface(color=MaterialTheme.colorScheme.surface,shape=RoundedCornerShape(12.dp)){
            Column(Modifier.fillMaxWidth().padding(12.dp)){
                stats?.availableCashbackCents?.let { Text("当前可用返现 ${money(it)}") }
                stats?.let { Text("本期已省 ${money(it.saved)}　参与 ${it.visits} 次　未中奖 ${it.misses} 次",style=MaterialTheme.typography.bodyMedium) }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    Text("订单 · ${orders.size} 笔",Modifier.align(Alignment.CenterVertically))
                    if(session.role=="FOUNDER") TextButton(enabled=!busy,onClick={runJob{
                        export=withContext(Dispatchers.IO){api.mallRequest<Array<CheckedRow>>(session,records+"export",null,Array<CheckedRow>::class.java).toList()}
                    }}){Text("全店导出")}
                }
                if(notice.isNotEmpty())Text(notice)
                Column {
                    if(orders.isEmpty())Text("暂无商城订单")
                    var filter by remember{mutableStateOf("全部")}
                    val stages=listOf("待核对","待领货","待寄件","已寄出","已签收")
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        (listOf("全部","待付款","已退款")+stages).forEach{value->FilterChip(filter==value,{filter=value},{Text(value)})}
                    }
                    orders.forEach { o->
                        val history=stats?.entries.orEmpty().filter{it.orderId==o.id}
                        val status=when{
                            o.status=="REFUNDED"->"已退款"
                            o.paidCents==null->"待付款"
                            stats==null->"履约状态暂不可用"
                            o.id !in stats.assigned->"仅查看订单"
                            else->stages.getOrElse(history.size) { "履约状态待核对" }
                        }
                        if(filter!="全部" && status!=filter)return@forEach
                        HorizontalDivider()
                        Text(status,color=MaterialTheme.colorScheme.secondary)
                        Text(o.number+"　"+o.description.orEmpty(),style=MaterialTheme.typography.titleMedium)
                        Text(crmTime(o.orderedAt)+"　实付 "+(o.paidCents?.let(::money)?:"待支付"))
                        history.forEach { e->
                            Text(e.stage+" · "+e.actor+"　"+crmTime(e.happened),color=MaterialTheme.colorScheme.primary)
                            Text(when(e.stage){
                                "核对"->"收货人 ${e.detail}　${e.phone}\n${e.address}\n会员备注　${e.memo}\n交易单号　${e.reference}\n会员优惠 ${money(e.discount)}　返现抵扣 ${money(e.deduction)}"
                                "领货"->"交货人 ${e.detail}　${e.units} 件"
                                "寄件"->e.detail+"　"+e.reference
                                else->"签收人 "+e.detail
                            },style=MaterialTheme.typography.bodySmall)
                        }
                        if(o.status=="PARTIAL_REFUND")history.firstOrNull{it.stage=="核对" && it.discount>0}?.let{payment->
                            TextButton(onClick={reverse=payment}){Text("部分退款 · 已冲回 "+money(payment.reversed)+" ›")}
                        }
                        val next=listOf("核对订单","登记领货","登记寄件","登记签收").getOrNull(history.size)
                        if(o.status=="REFUNDED")Text("已退款")
                        else if(next!=null && o.paidCents!=null && o.id in stats?.assigned.orEmpty())TextButton(onClick={edit=o;error=null}){Text(next+" ›")}
                    }
                    services.filter{stats!=null && it.status=="COMPLETED" && (session.role=="FOUNDER" || it.owner.id==session.userId)}.forEach{ service->
                        TextButton(onClick={draw=service}){Text(crmTime(service.actualAt)+" · 活动抽奖记录 ›")}
                    }
                }
            }
        }
    }
    export?.let { rows->
        val valid=rows.count{it.missing.isEmpty()}
        AlertDialog(onDismissRequest={export=null},title={Text("全店导出核对 · $valid / ${rows.size} 笔")},
            text={Column(Modifier.verticalScroll(rememberScrollState())){
                Text("仅导出 20 列完整的订单。以下订单待补录")
                rows.filter{it.missing.isNotEmpty()}.forEach{row->
                    Text(row.cells[7]+"　"+(20-row.missing.size)+"/20\n"+row.missing.joinToString("、"){orderColumns[it.first()-'A']})
                }
            }},confirmButton={TextButton(enabled=valid>0&&!busy,onClick={launcher.launch("线上商城订单.xlsx")}){Text("导出 $valid 笔")}},
            dismissButton={TextButton(onClick={export=null}){Text("关闭")}})
    }
    reverse?.let { payment->
        var value by remember{mutableStateOf("")}
        val cents=runCatching{BigDecimal(value).movePointRight(2).longValueExact()}.getOrNull()
        CrmDialog("更正累计冲回",busy,error,cents!=null && cents in 0L..payment.discount,{reverse=null;error=null},{
            runJob {
                withContext(Dispatchers.IO){api.mallRequest<Any>(session,records+"reversal",mapOf("orderId" to payment.orderId,"cents" to cents),Any::class.java)}
                reverse=null;revision++
            }
        }){
            Text("本单会员优惠 "+money(payment.discount))
            OutlinedTextField(value,{value=it},label={Text("累计冲回金额（元）")})
        }
    }
    draw?.let { service->
        var round by remember{mutableStateOf("1")}
        var result by remember{mutableStateOf("")}
        CrmDialog("活动抽奖结果",busy,error,result.isNotEmpty() && round.toIntOrNull()!=null,{draw=null;error=null},{
            runJob {
                withContext(Dispatchers.IO){api.mallRequest<Drawing>(session,records+"draw",Drawing(service.id,round.toInt(),result),Drawing::class.java)}
                draw=null;revision++
            }
        }){
            stats?.draws.orEmpty().filter{it.serviceId==service.id}.forEach{Text("第 ${it.roundNo} 轮　${it.outcome}")}
            OutlinedTextField(round,{round=it.filter(Char::isDigit).take(3)},label={Text("轮次 · 相同轮次覆盖原结果")})
            listOf("中奖","未中奖","待开奖","无抽奖").forEach{option->FilterChip(result==option,{result=option},{Text(option)})}
        }
    }
    edit?.let { order->
        val stage=listOf("核对","领货","寄件","签收")[stats?.entries.orEmpty().count{it.orderId==order.id}]
        StepForm(order,stage,busy,error,{edit=null;error=null}){input->runJob{
            withContext(Dispatchers.IO){api.mallRequest<RecordStep>(session,records+"step",input,RecordStep::class.java)}
            edit=null;revision++
        }}
    }
}

@Composable private fun StepForm(o:CrmOrder,stage:String,busy:Boolean,error:String?,dismiss:()->Unit,save:(RecordStep)->Unit){
    val values=remember{mutableStateMapOf<String,String>()}
    val context=LocalContext.current
    val scanner=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        result.data?.getStringExtra("SCAN_RESULT")?.takeIf{result.resultCode==android.app.Activity.RESULT_OK}?.let{values["ref"]=it}
    }
    val time=remember{if(stage=="核对")"" else LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0).toString()}
    fun cents(key:String)=runCatching{BigDecimal(values[key]).movePointRight(2).longValueExact()}.getOrNull()
    val stamp=values["time"]?:time
    val valid=runCatching{LocalDateTime.parse(stamp.trim().replace(' ','T'))}.isSuccess &&
        (stage!="核对" || (cents("discount")!=null && cents("deduction")!=null))
    CrmDialog(stage+" · "+o.number,busy,error,valid,dismiss,{
        save(RecordStep(o.id,stage,"",stamp.trim().replace(' ','T'),values["detail"].orEmpty(),values["ref"].orEmpty(),
            values["address"].orEmpty(),values["phone"].orEmpty(),values["memo"].orEmpty(),cents("discount")?:0,
            cents("deduction")?:0,values["units"]?.toIntOrNull()?:0))
    }){
        @Composable fun field(key:String,label:String,initial:String=""){
            OutlinedTextField(values[key]?:initial,{values[key]=it.take(300)},label={Text(label)},singleLine=true)
        }
        Text(o.description.orEmpty()+"　实付 "+money(o.paidCents?:0))
        field("time",if(stage=="核对")"付款时间 yyyy-MM-dd HH:mm" else "实际时间 yyyy-MM-dd HH:mm",time)
        when(stage){
            "核对"->{
                field("detail","收货人");field("phone","收货手机号");field("address","收货地址")
                field("memo","会员备注 · 无备注请填无");field("ref","交易单号")
                field("discount","会员优惠（元）");field("deduction","返现抵扣（元）")
            }
            "领货"->{field("detail","公司交货人");field("units","实际领取件数")}
            "寄件"->{
                Row(Modifier.horizontalScroll(rememberScrollState())){
                    listOf("顺丰速运","京东物流","中通快递","圆通速递","申通快递","韵达快递").forEach{company->
                        TextButton(onClick={values["detail"]=company}){Text(company)}
                    }
                }
                field("detail","快递公司");field("ref","快递单号")
                TextButton(onClick={
                    try {scanner.launch(android.content.Intent("com.google.zxing.client.android.SCAN").putExtra("SCAN_MODE","ONE_D_MODE"))}
                    catch(_:android.content.ActivityNotFoundException){android.widget.Toast.makeText(context,"未安装兼容扫码应用，请手动填写单号",android.widget.Toast.LENGTH_LONG).show()}
                }){Text("扫描快递面单")}
            }
            else->field("detail","实际签收人")
        }
    }
}