package com.projectpandora.app.ui

import com.google.gson.JsonObject
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.projectpandora.app.data.ApiClient
import com.projectpandora.app.data.ApiException
import com.projectpandora.app.data.Session

internal fun ApiClient.mall(session:Session,customerId:Long?,write:MallWrite?=null):MallWallet {
    val suffix=write?.path.orEmpty()
    require(suffix in listOf("","/orders","/addresses","/credits") || suffix.matches(Regex("/orders/PD[a-zA-Z0-9]+/(pay|cancel|refund)")))
    val path="/mall"+suffix+(customerId?.let {"?customerId=$it"} ?: "")
    val gson=Gson()
    val body=write?.let {gson.toJsonTree(it).asJsonObject.apply {remove("path")}}
    val data=mallRequest<JsonObject>(session,path,body,JsonObject::class.java)
    return runCatching {
        require(listOf("orders","ledger","gifts","addresses").all {data.get(it).isJsonArray})
        require(listOf("available","earned","frozen","revision","demo").all {data.get(it).isJsonPrimitive})
        gson.fromJson(data,MallWallet::class.java).also { w ->
            require(w.gifts.isNotEmpty() && w.gifts.all {it.id in 1..6 && it.points>0 && it.stock>=0})
        }
    }.getOrElse {throw ApiException(502,"商城数据不完整，请刷新重试")}
}
internal fun ApiClient.mallAddresses(session:Session,id:Long):List<Delivery> =
    mallRequest(session,"/mall/addresses?customerId=$id",null,object:TypeToken<List<Delivery>>(){}.type)
internal fun ApiClient.mallExport(session:Session):List<Sale> =
    mallRequest(session,"/mall/export",null,object:TypeToken<List<Sale>>(){}.type)
