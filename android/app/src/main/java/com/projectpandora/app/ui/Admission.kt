package com.projectpandora.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.projectpandora.app.data.*

internal fun tierName(level:Int)=when(level){3->"尊享会员";2->"悦享会员";else->"普通会员"}
internal fun accessText(row:CrmService)=when(row.kind) {
    "SHOW" -> "L"+(row.showLevel?:2)+" 起　·　"+if(row.cardType=="MUSIC") "音乐年卡" else "剧场年卡"
    "BANQUET" -> "L3　尊享会员"
    "VISIT","SALON" -> "L2 起　悦享及以上"
    else -> "L1 起　员工可参加"
}

@Composable internal fun TierGuide(filter:Int,select:(Int)->Unit) {
    Column {
        Text("会员等级",style=MaterialTheme.typography.titleLarge)
        listOf("开放日、公益讲座、普通体验","增加主题沙龙、企业参访","增加私宴、专场交流").forEachIndexed { index,line ->
            val level=index+1
            val ink=listOf(Color(0xff455679),Color(0xff235952),Color(0xff895832))[index]
            Surface(onClick={select(if(filter==level)0 else level)},color=Color.Transparent) {
                Row(Modifier.fillMaxWidth().padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text("L"+level,Modifier.background(ink,androidx.compose.foundation.shape.CircleShape).padding(10.dp),color=Color.White)
                    Column(Modifier.weight(1f).padding(start=14.dp)) {
                        Text(tierName(level),style=MaterialTheme.typography.titleSmall)
                        Text(line,style=MaterialTheme.typography.bodySmall)
                    }
                    if(filter==level) Text("✓ 已选")
                }
            }
        }
        Text("演出按场次核验等级和年卡。点击等级可筛选，再次点击取消。",style=MaterialTheme.typography.bodySmall)
        Text("会员名册",Modifier.padding(top=16.dp),style=MaterialTheme.typography.titleMedium)
    }
}

@Composable internal fun AdmissionSummary(kind:String,result:Admission?,error:String?) {
    val show=kind=="SHOW"
    val ink=if(show) Color(0xff7d3922) else MaterialTheme.colorScheme.onSurface
    Column(if(show) Modifier.fillMaxWidth().background(Color(0xfff3e3cc),MaterialTheme.shapes.small).padding(14.dp)
        else Modifier.fillMaxWidth().padding(vertical=6.dp)) {
        Text(if(show)"演出入场凭证" else "参加资格",color=ink,style=MaterialTheme.typography.titleMedium)
        if(show) Text("﹣".repeat(18),maxLines=1,color=ink)
        if(result!=null) {
            Text((if(show) "演出核验等级 L${result.level}" else tierName(result.level))+"　·　需 L"+result.required+" 或以上",color=ink)
            if(show) Text(if(result.available>0 || result.reason.isEmpty() || result.reason.startsWith("年卡等级不足")) "已购买年卡" else "请核对年卡资格",color=ink)
            if(result.reason.isBlank()) Text("✓ 符合参加条件",color=ink)
        }
        (error ?: result?.reason?.takeIf{it.isNotBlank()})?.let { Text(it,color=MaterialTheme.colorScheme.error) }
        if(result==null && error==null) LinearProgressIndicator()
    }
}
