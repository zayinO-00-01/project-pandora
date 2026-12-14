package com.projectpandora.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.projectpandora.app.R
import com.projectpandora.app.data.CrmCustomer
import com.projectpandora.app.data.Session
import kotlinx.coroutines.*
import java.time.LocalDate
import java.util.UUID

private val pine=Color(0xff155950)
private val clay=Color(0xffac4825)
private val ivory=Color(0xfffaf5ea)
private val corners=RoundedCornerShape(14.dp)

@Composable private fun Panel(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().background(ivory,corners).border(1.dp,Color(0x25245449),corners).padding(14.dp),
        verticalArrangement=Arrangement.spacedBy(7.dp),content=content)
}
@Composable private fun HeadingMall(title:String) { Text(title,fontWeight=FontWeight.Bold,fontSize=18.sp,color=pine) }
@Composable private fun Strip(options:List<String>,active:String,select:(String)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        options.forEach { label -> FilterChip(active==label,{select(label)},{Text(label)},
            colors=FilterChipDefaults.filterChipColors(selectedContainerColor=pine,selectedLabelColor=Color.White)) }
    }
}
@Composable private fun ActionMall(label:String,enabled:Boolean=true,click:()->Unit) {
    Button(click,Modifier.fillMaxWidth(),enabled=enabled,shape=RoundedCornerShape(10.dp),colors=ButtonDefaults.buttonColors(containerColor=clay)) { Text(label) }
}
private fun Session.mallKey()="mall-v1-"+UUID.nameUUIDFromBytes(server.toByteArray())+"-$userId"

@Composable internal fun defaultMallAddress(session:Session,id:Long):Delivery? {
    if(session.role!="FOUNDER") return null
    val context=LocalContext.current
    return remember(session.server,session.userId,id) {
        context.getSharedPreferences(session.mallKey(),0).getString(id.toString(),null)?.let {
            Gson().fromJson(it,Wallet::class.java).addresses.firstOrNull()
        }
    }
}

@Composable internal fun MallScreen(session:Session,customer:CrmCustomer?=null,direct:Boolean=false,exit:()->Unit) {
    val context=LocalContext.current
    val founder=session.role=="FOUNDER"
    val prefs=remember(session.server,session.userId) { context.getSharedPreferences(session.mallKey(),0) }
    val account=customer?.id?.toString() ?: "personal"
    val buyer=customer?.name ?: session.displayName?.ifBlank {null} ?: session.username
    val gson=remember { Gson() }
    var wallet by remember(prefs,account) { mutableStateOf(prefs.getString(account,null)?.let { gson.fromJson(it,Wallet::class.java).expire() } ?: Wallet()) }
    fun save(w:Wallet) { prefs.edit().putString(account,gson.toJson(w)).apply(); wallet=w }
    LaunchedEffect(prefs,account) { while(true) { delay(1000); val fresh=wallet.expire(); if(fresh!=wallet) save(fresh) } }
    var page by remember { mutableStateOf(if(customer!=null && !direct) "收货地址" else "积分商城") }
    var fromCheckout by remember { mutableStateOf(false) }
    var editing by remember { mutableIntStateOf(-1) }
    var category by remember { mutableStateOf("全部") }
    var index by remember { mutableIntStateOf(0) }
    var mixed by remember { mutableStateOf(false) }
    var qty by remember { mutableIntStateOf(1) }
    var method by remember { mutableStateOf("微信支付") }
    val gift=gifts[index]
    val physical=gift.category!="商务礼遇"
    val points=(if(mixed) gift.mixed else gift.points)*qty
    val cash=if(mixed) gift.cash*qty else 0
    val address=wallet.addresses.firstOrNull()
    fun back() { when(page) {
        "积分商城" -> exit()
        "确认订单" -> page="商品详情"
        "编辑地址" -> page="收货地址"
        "收货地址" -> if(fromCheckout) page="确认订单" else if(customer!=null && !direct) exit() else page="积分商城"
        else -> page="积分商城"
    } }
    BackHandler { back() }
    val sheet=remember { BitmapFactory.decodeResource(context.resources,R.drawable.mall_goods) }
    val photos=remember(sheet) { val w=sheet.width/3; val h=sheet.height/2
        gifts.indices.map { Bitmap.createBitmap(sheet,it%3*w,it/3*h,w,h).asImageBitmap() } }
    Column(Modifier.fillMaxSize().then(windowMotion(page)).padding(horizontal=12.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            SmallBackButton(onClick={back()}); HeadingMall(page); Spacer(Modifier.weight(1f))
            if(founder && page=="积分商城") TextButton({page="订单导出"}) { Text("导出订单") }
            if(page=="收货地址" && customer==null) TextButton({fromCheckout=false;page="积分商城"}) {Text("积分商城 ›")}
        }
        Text("$buyer · 本机演示，不实际扣款或发货",color=clay,fontSize=12.sp)
        key(page) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                when(page) {
                    "积分商城" -> {
                        Column(Modifier.fillMaxWidth().background(pine,corners).clickable {page="积分明细"}.padding(18.dp)) {
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text("可用积分",color=ivory); Text("明细 ›",color=ivory) }
                            Text("%,d".format(wallet.available()),fontSize=34.sp,fontWeight=FontWeight.Bold,color=ivory)
                            Text("待入账 ${wallet.earned(false)}     冻结 ${wallet.frozen()}     累计 ${wallet.earned(true)}",color=ivory,fontSize=13.sp)
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                            listOf("积分明细","收货地址","我的订单").forEach { dest -> TextButton({fromCheckout=false;page=dest}) { Text(dest) } }
                        }
                        Strip(listOf("全部","粮油日用","商务礼遇","数码"),category){category=it}
                        gifts.indices.filter { category=="全部" || gifts[it].category==category }.chunked(2).forEach { pair ->
                            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                pair.forEach { i -> val g=gifts[i]
                                    Column(Modifier.weight(1f).background(ivory,corners).clickable {index=i;qty=1;mixed=false;page="商品详情"}.padding(9.dp)) {
                                        Image(photos[i],g.name,Modifier.fillMaxWidth().aspectRatio(1f))
                                        Text(g.name,fontWeight=FontWeight.Bold)
                                        Text("${g.points} 积分",color=clay,fontWeight=FontWeight.Bold)
                                        Text("或 ${g.mixed} 分 + ¥${g.cash}",fontSize=12.sp,color=pine)
                                    }
                                }; if(pair.size==1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    "商品详情", "确认订单" -> {
                        val checkout=page=="确认订单"
                        Panel {
                            Image(photos[index],gift.name,Modifier.height(if(checkout) 96.dp else 205.dp).align(Alignment.CenterHorizontally))
                            HeadingMall(gift.name+if(checkout) " × $qty" else "")
                            Text("参考价 ¥${gift.price} / 件   ·   可用 ${wallet.available()} 积分")
                            if(!checkout) {
                                listOf("全积分兑换    ${gift.points} 积分","积分优惠购    ${gift.mixed} 积分 + ¥${gift.cash}").forEachIndexed { i,text ->
                                    Row(Modifier.fillMaxWidth().clickable {mixed=i==1},verticalAlignment=Alignment.CenterVertically) {
                                        RadioButton(mixed==(i==1),{mixed=i==1}); Text(text,fontSize=14.sp)
                                    }
                                }
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Text("数量"); TextButton({qty--},enabled=qty>1){Text("−")}; Text("$qty"); TextButton({qty++},enabled=qty<9){Text("＋")}
                                }
                            }
                        }
                        if(checkout) {
                            if(physical) Panel {
                                HeadingMall("收货信息"); address?.let { Text("${it.name}   ${it.phone}\n${it.region}${it.street}") }
                                TextButton({fromCheckout=true;page="收货地址"}) { Text(if(address==null) "添加收货地址 ›" else "更换收货地址 ›") }
                            } else Text("电子券将显示在我的订单中")
                            if(mixed) { Strip(listOf("微信支付","支付宝"),method){method=it};Text("提交后冻结积分，15 分钟内未支付自动释放。") }
                        }
                        Text("合计 $points 积分"+if(mixed) " + ¥$cash" else "",color=clay,fontWeight=FontWeight.Bold)
                        val lack=points-wallet.available()
                        ActionMall(when {lack>0 -> "还差 $lack 积分"; !checkout -> "立即兑换"; mixed -> "提交模拟订单"; else -> "确认积分兑换"},lack<=0 && (!checkout || !physical || address!=null)) {
                            if(!checkout) page="确认订单" else {
                                save(wallet.place(Sale(buyer,gift.name,qty,gift.price*qty,cash,points,if(physical) address else null,if(mixed) method else "积分兑换")))
                                page="我的订单"
                            }
                        }
                    }
                    "收货地址" -> {
                        if(customer!=null) Text("客户档案 · ${customer.name}")
                        if(address==null) Text("暂无收货地址，可添加公司或家庭地址。")
                        wallet.addresses.forEachIndexed { i,a -> Panel {
                            HeadingMall(a.kind+if(i==0) " · 默认" else "")
                            Text("${a.name}   ${a.phone}\n${a.region}${a.street}")
                            Row {
                                TextButton({ save(wallet.copy(addresses=listOf(a)+(wallet.addresses-a)));if(fromCheckout) back() }) { Text(if(fromCheckout) "选用" else "设为默认") }
                                TextButton({editing=i;page="编辑地址"}) {Text("编辑")}
                                TextButton({save(wallet.copy(addresses=wallet.addresses-a))}) {Text("删除",color=clay)}
                            }
                        } }
                        ActionMall("＋ 添加地址"){editing=-1;page="编辑地址"}
                    }
                    "编辑地址" -> {
                        val old=wallet.addresses.getOrNull(editing)
                        var kind by remember { mutableStateOf(old?.kind ?: "公司") }
                        var name by remember { mutableStateOf(old?.name ?: buyer) }
                        var phone by remember { mutableStateOf(old?.phone ?: customer?.phone?.takeUnless { '*' in it }.orEmpty()) }
                        var region by remember { mutableStateOf(old?.region.orEmpty()) }
                        var street by remember { mutableStateOf(old?.street.orEmpty()) }
                        Strip(listOf("公司","家庭"),kind){kind=it}
                        OutlinedTextField(name,{name=it.take(40)},Modifier.fillMaxWidth(),label={Text("收货人")},singleLine=true)
                        OutlinedTextField(phone,{phone=it.filter(Char::isDigit).take(11)},Modifier.fillMaxWidth(),label={Text("11 位手机号")},singleLine=true)
                        OutlinedTextField(region,{region=it.take(80)},Modifier.fillMaxWidth(),label={Text("省 / 市 / 区县")},singleLine=true)
                        OutlinedTextField(street,{street=it.take(160)},Modifier.fillMaxWidth(),label={Text("街道、楼栋及门牌号")})
                        ActionMall("保存为默认地址",name.isNotBlank() && phone.matches(Regex("1[3-9][0-9]{9}")) && region.isNotBlank() && street.isNotBlank()) {
                            val a=Delivery(kind,name.trim(),phone,region.trim(),street.trim())
                            save(wallet.copy(addresses=listOf(a)+wallet.addresses.filter { it!=old && it!=a }))
                            page=if(fromCheckout) "确认订单" else "收货地址"
                        }
                    }
                    "积分明细" -> {
                        HeadingMall("可用 ${wallet.available()} 分 · 冻结 ${wallet.frozen()} 分")
                        Text("每笔合作实收满 10 元积 1 分，零头不累计。商城兑换不重复积分，退款退回原积分。")
                        var amount by remember { mutableStateOf("") }
                        OutlinedTextField(amount,{amount=it.filter(Char::isDigit).take(7)},Modifier.fillMaxWidth(),label={Text("模拟合作金额（整元）")},singleLine=true)
                        val yuan=amount.toIntOrNull() ?: 0
                        ActionMall("模拟合作结算  +${yuan/10} 分",yuan>=10) {
                            save(wallet.copy(credits=listOf(Credit("合作结算 · ${LocalDate.now()}",yuan,true))+wallet.credits));amount=""
                        }
                        wallet.credits.forEachIndexed { i,c -> Panel {
                            Text("${c.title}   ¥${c.amount}")
                            Text(if(c.settled) "+${c.amount/10} 积分" else "待入账 ${c.amount/10} 积分",color=pine)
                            if(!c.settled) TextButton({save(wallet.copy(credits=wallet.credits.mapIndexed { j,v -> if(i==j) v.copy(settled=true) else v }))}) { Text("模拟确认到账") }
                        } }
                        wallet.orders.forEach { s -> Text(s.gift+" · "+s.state+"   "+when(s.state){
                            "已完成" -> "−${s.points} 分"; "待支付" -> "冻结 ${s.points} 分"; "已退款" -> "退回 ${s.points} 分"; else -> "释放 ${s.points} 分" }) }
                    }
                    "我的订单" -> {
                        if(wallet.orders.isEmpty()) Text("暂无订单")
                        wallet.orders.forEach { s -> Panel {
                            HeadingMall("${s.gift} × ${s.count} · ${s.state}")
                            Text("${s.points} 积分 + ¥${s.cash}   ${s.method}")
                            Text(s.time.replace('T',' ')+"\n"+s.id,fontSize=12.sp)
                            s.delivery?.let {Text("${it.name}   ${it.phone}\n${it.region}${it.street}")}
                            if(s.state=="待支付") {
                                ActionMall("模拟${s.method} ¥${s.cash}"){save(wallet.update(s.id,"已完成"))}
                                TextButton({save(wallet.update(s.id,"已取消"))}) { Text("取消订单并释放积分") }
                            } else if(s.state=="已完成") {
                                if(s.delivery==null) repeat(s.count){Text("演示券码  ${s.id.takeLast(10)}-${it+1}",color=pine)}
                                TextButton({save(wallet.update(s.id,"已退款"))}) {Text("模拟全额退款并退回积分")}
                            }
                        } }
                    }
                    "订单导出" -> if(founder) {
                        val sales=remember(prefs,wallet) { prefs.all.values.filterIsInstance<String>().flatMap { gson.fromJson(it,Wallet::class.java).expire().orders }.sortedByDescending { it.time } }
                        ExportPanel(sales,founder)
                    }
                }
            }
        }
    }
}

@Composable private fun ExportPanel(sales:List<Sale>,founder:Boolean) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var status by remember {mutableStateOf("全部")}
    var payment by remember {mutableStateOf("全部支付")}
    var period by remember {mutableStateOf("全部日期")}
    val days=when(period){"近7天"->7L;"近30天"->30L;else->null}
    val filtered=sales.filter { (status=="全部" || it.state==status) && (payment=="全部支付" || it.payment()==payment) &&
        (days==null || !LocalDate.parse(it.time.take(10)).isBefore(LocalDate.now().minusDays(days-1))) }
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri ->
        if(uri!=null && founder) scope.launch {
            val result=withContext(Dispatchers.IO) {runCatching {
                checkNotNull(context.contentResolver.openOutputStream(uri)).use {exportSales(it,filtered,founder)}
            }}
            Toast.makeText(context,if(result.isSuccess) "已导出 ${filtered.size} 笔订单" else "导出失败，请重新选择保存位置",Toast.LENGTH_LONG).show()
        }
    }
    Panel {
        HeadingMall("本机订单 · ${filtered.size} 笔")
        Text("仅含当前账号在本机创建的个人及客户演示订单。包含收货信息，不含身份证号。")
        Strip(listOf("全部日期","近7天","近30天"),period){period=it}
        Strip(listOf("全部","待支付","已完成","已取消","已超时","已退款"),status){status=it}
        Strip(listOf("全部支付","已支付","未支付","已退款"),payment){payment=it}
        Text("订单模板 · ${orderColumns.size} 列\n"+orderColumns.joinToString("、"),fontSize=12.sp)
        Text("附表 · 积分支付明细，含冻结、抵扣和退款记录")
        ActionMall("导出 Excel",founder && filtered.isNotEmpty()) {launcher.launch("商城演示订单-${LocalDate.now()}.xlsx")}
    }
}
