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
import com.projectpandora.app.data.CrmOrder
import com.projectpandora.app.data.Session
import com.projectpandora.app.data.ApiClient
import com.projectpandora.app.data.ApiException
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
private fun mallMoney(cents:Long)="¥ "+java.math.BigDecimal.valueOf(cents,2).toPlainString()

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
@Composable internal fun defaultMallAddress(session:Session,id:Long):String? {
    if(session.role!="FOUNDER") return null
    var address by remember(session,id) { mutableStateOf<String?>("正在读取…") }
    LaunchedEffect(session,id) {
        address=try {
            val first=withContext(Dispatchers.IO) {ApiClient(session.server).mallAddresses(session,id).firstOrNull()}
            first?.let {it.kind+" · "+it.region+it.street+" ›"} ?: "添加收货地址  ›"
        } catch(e:CancellationException) {throw e}
        catch(_:Exception) {"读取失败，点击重试 ›"}
    }
    return address
}

@Composable internal fun MallScreen(session:Session,customer:CrmCustomer?=null,direct:Boolean=false,rebateOrders:List<CrmOrder> = emptyList(),orderContent:(@Composable ()->Unit)?=null,exit:()->Unit) {
    key(session,customer?.id) { ConnectedMall(session,customer,direct,rebateOrders,orderContent,exit) }
}

@Composable private fun ConnectedMall(session:Session,customer:CrmCustomer?,direct:Boolean,rebateOrders:List<CrmOrder>,orderContent:(@Composable ()->Unit)?,exit:()->Unit) {
    val context=LocalContext.current
    val founder=session.role=="FOUNDER"
    val api=remember { ApiClient(session.server) }
    val scope=rememberCoroutineScope()
    val cashbackMode=direct && customer!=null
    val homePage=if(cashbackMode) "线上商城" else "积分商城"
    val buyer=customer?.name ?: session.displayName?.ifBlank {null} ?: session.username
    val gson=remember { Gson() }
    val prefs=remember { context.getSharedPreferences("mall-outbox",0) }
    val account="${UUID.nameUUIDFromBytes(session.server.toByteArray())}:${session.userId}:${customer?.id ?: "personal"}"
    var pending by remember {mutableStateOf(prefs.getString(account,null)?.takeUnless { cashbackMode }?.let {gson.fromJson(it,MallWrite::class.java)})}
    var snapshot by remember {mutableStateOf<MallWallet?>(null)}
    var exporting by remember {mutableStateOf<List<Sale>?>(null)}
    var failure by remember {mutableStateOf<String?>(null)}
    var busy by remember {mutableStateOf(false)}
    var page by remember { mutableStateOf(if(customer!=null && !direct) "收货地址" else homePage) }
    var addressEntry by remember { mutableStateOf(customer!=null && !direct) }
    var editing by remember { mutableIntStateOf(-1) }
    fun load(write:MallWrite?=null,destination:String?=null) {
        if(busy || (write!=null && pending!=null && pending!=write)) return
        busy=true;failure=null
        scope.launch {
            try {
                if(write?.path=="/orders" || write?.path=="/credits") {
                    check(withContext(Dispatchers.IO){prefs.edit().putString(account,gson.toJson(write)).commit()})
                    pending=write
                }
                if(destination=="订单导出") {
                    exporting=withContext(Dispatchers.IO){api.mallExport(session)}
                } else {
                    val updated=withContext(Dispatchers.IO){api.mall(session,customer?.id?.takeIf { !cashbackMode || founder },write)}
                    snapshot=updated
                    if(pending!=null && (write==pending || updated.orders.any {it.requestId==pending?.requestId})) {
                        prefs.edit().remove(account).apply();pending=null
                    }
                }
                if(destination!=null)page=destination
            } catch(e:CancellationException) {throw e}
            catch(e:Exception) {
                if(write!=null && e is ApiException && e.status in listOf(400,403,404,409)) {
                    if(write==pending){prefs.edit().remove(account).apply();pending=null}
                    if(e.status==409 && write.path=="/addresses"){editing=-1;page="收货地址"}
                }
                failure=if(e is ApiException)e.message else "暂时无法连接商城，请稍后重试"
            } finally {busy=false}
        }
    }
    LaunchedEffect(Unit) {load()}
    val wallet=snapshot
    if(wallet==null) {
        BackHandler {exit()}
        Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) { SmallBackButton(onClick=exit); HeadingMall(page) }
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            failure?.let {Text(it);ActionMall("重试",!busy){load()}}
        }
        return
    }
    val gifts=wallet.gifts
    LaunchedEffect(wallet.orders) {
        while(!cashbackMode && wallet.frozen>0) {delay(15000);if(!busy && failure==null && page in listOf("积分商城","我的订单","积分明细"))load()}
    }
    var fromCheckout by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf("全部") }
    var index by remember { mutableIntStateOf(0) }
    var mixed by remember { mutableStateOf(false) }
    var qty by remember { mutableIntStateOf(1) }
    var method by remember { mutableStateOf("微信支付") }
    val gift=gifts.getOrNull(index) ?: gifts.first()
    val physical=gift.category!="商务礼遇"
    val points=(if(mixed) gift.mixed else gift.points)*qty
    val cash=if(mixed) gift.cash*qty else 0
    val address=wallet.addresses.firstOrNull()
    val canSubmit=!busy && pending==null
    fun back() { if(busy)return
        failure=null
        when(page) {
        homePage -> exit()
        "确认订单" -> page="商品详情"
        "编辑地址" -> page="收货地址"
        "收货地址" -> if(fromCheckout) page="确认订单" else if(addressEntry) exit() else page=homePage
        else -> page=homePage
    } }
    BackHandler { back() }
    val sheet=remember { BitmapFactory.decodeResource(context.resources,R.drawable.mall_goods) }
    val photos=remember(sheet) { val w=sheet.width/3; val h=sheet.height/2
        (0..5).map { Bitmap.createBitmap(sheet,it%3*w,it/3*h,w,h).asImageBitmap() } }
    Column(Modifier.fillMaxSize().then(windowMotion(page)).padding(horizontal=12.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            SmallBackButton(onClick={back()}); HeadingMall(page); Spacer(Modifier.weight(1f))
            if(page==homePage || (page=="我的订单" && !cashbackMode)) TextButton({load()},enabled=!busy) {Text("刷新")}
            if(!cashbackMode && founder && page==homePage) TextButton({load(destination="订单导出")},enabled=!busy) { Text("导出订单") }
            if(customer==null && page=="收货地址" && !fromCheckout) TextButton({addressEntry=false;page=homePage},enabled=!busy) {Text("$homePage ›")}
        }
        Text(buyer,color=clay,fontSize=12.sp)
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        failure?.let { message ->
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(message,Modifier.weight(1f),color=clay)
                TextButton({load()},enabled=!busy) {Text("重新查询")}
            }
        }
        pending?.takeUnless {busy}?.let { original ->
            Text("上次提交结果尚未确认，请使用原编号重试。",color=clay)
            ActionMall("核对并重试"){ load(original,if(original.path=="/orders") "我的订单" else "积分明细") }
        }
        key(page) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                when(page) {
                    homePage -> {
                        if(cashbackMode) {
                            val total=customerCashbackRecords(rebateOrders).sumOf { it.cashbackCents ?: 0L }
                            Column(Modifier.fillMaxWidth().background(pine,corners).clickable { page="返现明细" }.padding(18.dp)) {
                                Text("客户返现累计　　明细 ›",color=ivory)
                                Text(mallMoney(total),fontSize=32.sp,fontWeight=FontWeight.Bold,color=ivory)
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                                if(founder) TextButton({page="收货地址"}) { Text("收货地址") }
                                TextButton({page="我的订单"}) { Text("客户订单") }
                            }
                        } else {
                        Column(Modifier.fillMaxWidth().background(pine,corners).clickable {page="积分明细"}.padding(18.dp)) {
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text("可用积分",color=ivory); Text("明细 ›",color=ivory) }
                            Text("%,d".format(wallet.available),fontSize=34.sp,fontWeight=FontWeight.Bold,color=ivory)
                            Text("冻结 ${wallet.frozen}     累计 ${wallet.earned}",color=ivory,fontSize=13.sp)
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                            listOf("积分明细","收货地址","我的订单").forEach { dest -> TextButton({fromCheckout=false;page=dest}) { Text(dest) } }
                        }
                        }
                        Strip(listOf("全部","粮油日用","商务礼遇","数码"),category){category=it}
                        gifts.indices.filter { category=="全部" || gifts[it].category==category }.chunked(2).forEach { pair ->
                            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                pair.forEach { i -> val g=gifts[i]
                                    Column(Modifier.weight(1f).background(ivory,corners).clickable {index=i;qty=1;mixed=false;page="商品详情"}.padding(9.dp)) {
                                        Image(photos[g.id-1],g.name,Modifier.fillMaxWidth().aspectRatio(1f))
                                        Text(g.name,fontWeight=FontWeight.Bold)
                                        Text(if(cashbackMode) "¥${g.price}" else "${g.points} 积分",color=clay,fontWeight=FontWeight.Bold)
                                        Text("库存 ${g.stock}",fontSize=12.sp,color=pine)
                                        if(!cashbackMode && wallet.demo) Text("或 ${g.mixed} 分 + ¥${g.cash}",fontSize=12.sp,color=pine)
                                    }
                                }; if(pair.size==1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    "商品详情", "确认订单" -> {
                        if(cashbackMode) {
                            Panel {
                                Image(photos[gift.id-1],gift.name,Modifier.height(205.dp).align(Alignment.CenterHorizontally))
                                HeadingMall(gift.name)
                                Text("¥${gift.price} / 件　库存 ${gift.stock}")
                            }
                            ActionMall("查看客户订单"){page="我的订单"}
                        } else {
                        val checkout=page=="确认订单"
                        Panel {
                            Image(photos[gift.id-1],gift.name,Modifier.height(if(checkout) 96.dp else 205.dp).align(Alignment.CenterHorizontally))
                            HeadingMall(gift.name+if(checkout) " × $qty" else "")
                            Text("参考价 ¥${gift.price} / 件   ·   可用 ${wallet.available} 积分")
                            if(!checkout) {
                                listOf("全积分兑换    ${gift.points} 积分","积分优惠购    ${gift.mixed} 积分 + ¥${gift.cash}").take(if(wallet.demo)2 else 1).forEachIndexed { i,text ->
                                    Row(Modifier.fillMaxWidth().clickable {mixed=i==1},verticalAlignment=Alignment.CenterVertically) {
                                        RadioButton(mixed==(i==1),{mixed=i==1}); Text(text,fontSize=14.sp)
                                    }
                                }
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Text("数量"); TextButton({qty--},enabled=qty>1){Text("−")}; Text("$qty"); TextButton({qty++},enabled=qty<minOf(9,gift.stock)){Text("＋")}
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
                        val lack=points-wallet.available
                        ActionMall(when {gift.stock<qty -> "库存不足"; lack>0 -> "还差 $lack 积分"; !checkout -> "立即兑换"; mixed -> "提交订单"; else -> "确认积分兑换"},!busy && pending==null && qty<=gift.stock && lack<=0 && (!checkout || !physical || address!=null)) {
                            if(!checkout) page="确认订单" else {
                                load(MallWrite("/orders",productId=gift.id,count=qty,method=if(mixed) method else "积分兑换",
                                    delivery=if(physical) address else null),"我的订单")
                            }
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
                                TextButton({ load(MallWrite("/addresses",addresses=listOf(a)+(wallet.addresses-a),revision=wallet.revision),if(fromCheckout) "确认订单" else "收货地址") },enabled=canSubmit) { Text(if(fromCheckout) "选用" else "设为默认") }
                                TextButton({editing=i;page="编辑地址"},enabled=canSubmit) {Text("编辑")}
                                TextButton({load(MallWrite("/addresses",addresses=wallet.addresses-a,revision=wallet.revision))},enabled=canSubmit) {Text("删除",color=clay)}
                            }
                        } }
                        ActionMall("＋ 添加地址",canSubmit && wallet.addresses.size<20){editing=-1;page="编辑地址"}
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
                        ActionMall("保存为默认地址",canSubmit && name.isNotBlank() && phone.matches(Regex("1[3-9][0-9]{9}")) && region.isNotBlank() && street.isNotBlank()) {
                            val a=Delivery(kind,name.trim(),phone,region.trim(),street.trim())
                            load(MallWrite("/addresses",addresses=listOf(a)+wallet.addresses.filter {it!=old && it!=a},revision=wallet.revision),
                                if(fromCheckout) "确认订单" else "收货地址")
                        }
                    }
                    "返现明细" -> {
                        val rebates=customerCashbackRecords(rebateOrders)
                        if(rebates.isEmpty()) Text("暂无返现记录",Modifier.inkReadingSurface().padding(12.dp))
                        rebates.forEach { order -> Panel {
                            HeadingMall(mallMoney(order.cashbackCents ?: 0L))
                            Text("订单 ${order.number} · ${crmTime(order.orderedAt)}")
                            Text(order.description.orEmpty())
                        } }
                    }
                    "积分明细" -> {
                        HeadingMall("可用 ${wallet.available} 分 · 冻结 ${wallet.frozen} 分")
                        Text("商城兑换不重复积分，取消或超时释放冻结积分，退款退回原积分。")
                        if(founder && wallet.demo) {
                            var amount by remember(wallet.earned) { mutableStateOf("") }
                            OutlinedTextField(amount,{amount=it.filter(Char::isDigit).take(7)},Modifier.fillMaxWidth(),label={Text("合作金额（每满 10 元积 1 分）")},singleLine=true)
                            val yuan=amount.toIntOrNull() ?: 0
                            ActionMall("合作结算  +${yuan/10} 分",yuan>=10 && !busy && pending==null) {
                                load(MallWrite("/credits",yuan=yuan))
                            }
                        }
                        if(wallet.ledger.isEmpty()) Text("暂无积分变动")
                        wallet.ledger.forEach { item -> Panel {
                            Text(item.title+if(item.yuan>0) "  ¥${item.yuan}" else "")
                            Text(item.createdAt.replace('T',' '),fontSize=12.sp)
                            Text("可用 %+d 分    冻结 %+d 分".format(item.delta,item.held),color=pine)
                        } }
                    }
                    "我的订单" -> if(cashbackMode) { orderContent?.invoke() } else {
                        if(wallet.orders.isEmpty()) Text("暂无订单")
                        wallet.orders.forEach { s -> Panel {
                            HeadingMall("${s.gift} × ${s.count} · ${s.state}")
                            Text("${s.points} 积分 + ¥${s.cash}   ${s.method}")
                            Text(s.time.replace('T',' ')+"\n"+s.id,fontSize=12.sp)
                            s.delivery?.let {Text("${it.name}   ${it.phone}\n${it.region}${it.street}")}
                            if(s.state=="待支付") {
                                if(wallet.demo) ActionMall("确认订单 · ${s.method} ¥${s.cash}",canSubmit){load(MallWrite("/orders/${s.id}/pay"))}
                                TextButton({load(MallWrite("/orders/${s.id}/cancel"))},enabled=canSubmit) { Text("取消订单并释放积分") }
                            } else if(s.state=="已完成") {
                                if(s.delivery==null) repeat(s.count){Text("兑换码  ${s.id.takeLast(10)}-${it+1}",color=pine)}
                                if(wallet.demo) TextButton({load(MallWrite("/orders/${s.id}/refund"))},enabled=canSubmit) {Text("全额退款并退回积分")}
                            }
                        } }
                    }
                    "订单导出" -> if(founder) {
                        ExportPanel(exporting.orEmpty(),founder)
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
        HeadingMall("商城订单 · ${filtered.size} 笔")
        Text("仅含当前账号创建的个人及客户订单。包含收货信息，不含身份证号。")
        Strip(listOf("全部日期","近7天","近30天"),period){period=it}
        Strip(listOf("全部","待支付","已完成","已取消","已超时","已退款"),status){status=it}
        Strip(listOf("全部支付","已支付","未支付","已退款"),payment){payment=it}
        Text("订单模板 · ${orderColumns.size} 列\n"+orderColumns.joinToString("、"),fontSize=12.sp)
        Text("附表 · 积分支付明细，含冻结、抵扣和退款记录")
        ActionMall("导出 Excel",founder && filtered.isNotEmpty()) {launcher.launch("商城订单-${LocalDate.now()}.xlsx")}
    }
}
