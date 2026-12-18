package com.projectpandora.app.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel
import com.projectpandora.app.data.*
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.*

@Composable internal fun MyBusiness(state:AppState,model:PandoraViewModel,onRefreshChanged:((()->Unit)?)->Unit) {
    val session=state.session ?: return
    val api=remember(session){ApiClient(session.server)}
    var activities by rememberSaveable {mutableStateOf(false)}
    var detail by rememberSaveable {mutableStateOf<Long?>(null)}
    val listState=androidx.compose.foundation.lazy.rememberLazyListState()
    if(detail!=null) {
        CompanyBusinessScreen(state,model,initialServiceId=detail,onRefreshChanged=onRefreshChanged,onExit={detail=null})
        return
    }
    var services by remember {mutableStateOf(emptyList<CrmService>())}
    var events by remember {mutableStateOf(emptyList<BusinessRecord>())}
    var revision by remember {mutableIntStateOf(0)}
    var error by remember {mutableStateOf<String?>(null)}
    var busy by remember {mutableStateOf(false)}
    var adding by remember {mutableStateOf(false)}
    var opened by remember {mutableStateOf<BusinessRecord?>(null)}
    DisposableEffect(Unit){onRefreshChanged({revision++});onDispose{onRefreshChanged(null)}}
    LaunchedEffect(revision,session){
        busy=true;error=null
        try {
            services=withContext(Dispatchers.IO){api.crmServices(session)}.filter {row->row.owner.id==session.userId || row.participants.any {it.id==session.userId}}.sortedByDescending {it.scheduledAt}
            events=withContext(Dispatchers.IO){api.myActivities(session)}.sortedByDescending {it.activityDate}
        } catch(e:CancellationException){throw e} catch(e:Exception){services=emptyList();events=emptyList();error=e.message} finally{busy=false}
    }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(!activities,{activities=false},{Text("服务记录 ${services.size}")})
            FilterChip(activities,{activities=true},{Text("独立活动 ${events.size}")})
            Spacer(Modifier.weight(1f))
            if(activities) TextButton(onClick={adding=true}){Text("登记活动")}
        }
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Hint(it,true,onRetry={revision++}) }
        if(activities) LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(!busy && events.isEmpty()) item {Text("暂无参与的独立活动")}
            items(events,key={it.id}) {e->BusinessRow(e.title,"${e.activityDate} · "+(if(e.ownerId==session.userId)"我负责" else "我参与")+" · "+e.subtitle){opened=e}}
        } else LazyColumn(state=listState,verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(!busy && services.isEmpty()) item {Text("暂无参与的服务")}
            items(services,key={it.id}) {s->BusinessRow(s.customerName+" · "+crmServiceKinds[s.kind].orEmpty(),
                crmTime(s.scheduledAt)+" · "+(if(s.owner.id==session.userId)"我负责" else "我参与")+" · "+serviceStatuses[s.status].orEmpty()){detail=s.id}}
        }
    }
    opened?.let { e->AlertDialog(onDismissRequest={opened=null},title={Text(e.title)},text={Text(listOfNotNull(e.activityDate,e.subtitle,e.detail,"负责人："+e.ownerName.orEmpty(),"参与人："+e.participants.orEmpty().joinToString("、"){it.name}.ifEmpty{"无"}).joinToString("\n"))},confirmButton={TextButton(onClick={opened=null}){Text("关闭")}}) }
    if(adding) ActivityForm(session,api,{adding=false}){adding=false;revision++}
}

@Composable private fun ActivityForm(session:Session,api:ApiClient,dismiss:()->Unit,done:()->Unit){
    val context=LocalContext.current
    var name by rememberSaveable {mutableStateOf("")}
    var description by rememberSaveable {mutableStateOf("")}
    var date by rememberSaveable {mutableStateOf(today().toString())}
    var participants by remember {mutableStateOf(setOf<Long>())}
    var contacts by remember {mutableStateOf(emptyList<DirectoryContact>())}
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf<String?>(null)}
    val scope=rememberCoroutineScope()
    val number=rememberSaveable {UUID.randomUUID().toString()}
    LaunchedEffect(session){try{contacts=withContext(Dispatchers.IO){api.directory(session)}.filter {it.id!=session.userId}}catch(e:CancellationException){throw e}catch(e:Exception){error=e.message}}
    CrmDialog("登记独立活动",busy,error,name.isNotBlank() && description.isNotBlank(),{if(!busy)dismiss()},{
        if(!busy)scope.launch {
            busy=true;error=null
            val input=BusinessRecordInput(number,"activity",name.trim(),"独立活动",description.trim(),date,participants)
            try{withContext(Dispatchers.IO){api.createBusinessRecord(session,input)};done()}
            catch(e:CancellationException){throw e}catch(e:Exception){error=e.message}finally{busy=false}
        }
    }) {
        OutlinedTextField(name,{name=it.take(80)},label={Text("活动名称")},enabled=!busy,singleLine=true)
        TextButton(onClick={val d=LocalDate.parse(date);DatePickerDialog(context,{_,y,m,v->date=LocalDate.of(y,m+1,v).toString()},d.year,d.monthValue-1,d.dayOfMonth).show()},enabled=!busy){Text("活动日期  $date")}
        OutlinedTextField(description,{description=it.take(500)},label={Text("活动说明")},enabled=!busy)
        CrmPicker("参与人（再次选择可移除）","已选 ${participants.size} 人",contacts.map {it.id to (if(it.id in participants)"✓ " else "")+(it.displayName ?: it.username)},!busy){id->
            if(id in participants)participants=participants-id else if(participants.size<30)participants=participants+id
        }
        Text(contacts.filter{it.id in participants}.joinToString("、"){it.displayName ?: it.username})
    }
}
