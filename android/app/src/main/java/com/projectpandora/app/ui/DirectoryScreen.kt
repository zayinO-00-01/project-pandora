package com.projectpandora.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel
import com.projectpandora.app.data.*
import java.time.LocalDate

@Composable fun DirectoryScreen(state: AppState,model: PandoraViewModel,onRefreshChanged: ((()->Unit)?)->Unit={}) {
    val me=state.session ?: return
    val context=LocalContext.current
    val prefs=remember {context.getSharedPreferences("directory-stars",0)}
    val key="${me.server}:${me.userId}"
    var stars by remember(key) {mutableStateOf(prefs.getStringSet(key,emptySet()).orEmpty().toSet())}
    var query by rememberSaveable(me.userId) {mutableStateOf("")}
    var section by rememberSaveable(me.userId) {mutableStateOf("home")}
    var collapsedDepartments by rememberSaveable(key) { mutableStateOf(arrayListOf<String>()) }
    var selectedId by rememberSaveable(me.userId) {mutableStateOf<Long?>(null)}
    val selected=state.directory.firstOrNull {it.id==selectedId}
    val listState=rememberLazyListState()
    var logId by rememberSaveable(key,selectedId) {mutableStateOf<Long?>(null)}
    LaunchedEffect(state.directoryLoading,state.directory,selectedId) {
        if(!state.directoryLoading && selectedId!=null && selected==null)selectedId=null
    }
    val scopeLine=when(me.role) {
        "STAFF"->"直属上级和本部门同级同事"
        "TEAM_LEAD"->"直属上级、本部门员工和各部门团队长"
        else->"按部门查看全公司的业务联系人"
    }
    var calendarDate by rememberSaveable(key,selectedId) {mutableStateOf(today().toString())}
    val contactsById=state.directory.associateBy {it.id}
    fun canReadWork(person: DirectoryContact): Boolean {
        if(person.id==me.userId)return false
        person.canViewWork?.let {return it}
        if(me.role=="FOUNDER")return true
        if(!AppRoles.canViewDown(me.role))return false
        if(me.role=="DEPT_HEAD" && person.departmentId==me.userId)return true
        val seen=mutableSetOf<Long>()
        var parent=person.managerId
        while(parent!=null && seen.add(parent)) {
            if(parent==me.userId)return true
            parent=contactsById[parent]?.managerId
        }
        return false
    }
    DisposableEffect(selectedId,state.member?.id,me.userId) {
        onRefreshChanged {
            model.loadDirectory()
            if(selected!=null && state.member?.id==selected.id && canReadWork(selected))
                model.openMember(UserSummary(selected.id,selected.username,selected.displayName,selected.role))
        }
        onDispose {onRefreshChanged(null)}
    }
    fun back() {if(logId!=null)logId=null else if(selectedId!=null)selectedId=null else if(section!="home")section="home" else model.screen("day")}
    BackHandler(onBack=::back)
    val motion=windowMotion(Triple(section,selectedId,logId))
    if(logId!=null && selected!=null) {
        val log=state.memberLogs.firstOrNull {state.member?.id==selected.id && it.id==logId && it.status=="submitted"}
        LazyColumn(Modifier.fillMaxSize().then(motion).padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)) {
            item {SmallBackButton(onClick=::back)}
            item {ScreenHeading("日志详情",selected.displayName ?: selected.username)}
            if(log!=null)item {Column(Modifier.fillMaxWidth().inkReadingSurface().padding(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(logDateLabel(log.logDate,log.endDate),style=MaterialTheme.typography.titleMedium)
                Text("创建时间  ${timestamp(log.createdAt)}",style=MaterialTheme.typography.bodySmall)
                Text("最近修改  ${timestamp(log.updatedAt)}",style=MaterialTheme.typography.bodySmall)
                CompactLabelRow(contentTags(state,"log",log.id,log.label))
                Text(log.content)
            }} else item {Text("该日志已不可查看。",modifier=Modifier.inkReadingSurface())}
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize().then(motion).padding(horizontal=20.dp),state=listState,verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)) {
        item {Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            SmallBackButton(onClick=::back)

        }}
        if(state.directoryLoading)item {LinearProgressIndicator(Modifier.fillMaxWidth())}
        state.directoryError?.let {item {Hint("通讯录读取失败：$it",true,onRetry=model::loadDirectory)}}
        if(selected!=null) {
            item {Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface,modifier=Modifier.fillMaxWidth().panelOutline(MaterialTheme.shapes.large)) {Column(Modifier.padding(24.dp),verticalArrangement=Arrangement.spacedBy(14.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                ContactAvatar(selected,72)
                Text(selected.displayName ?: selected.username,style=MaterialTheme.typography.headlineSmall)
                Text(AppRoles.label(selected.role),color=MaterialTheme.colorScheme.secondary)
                val starred=selected.id.toString() in stars
                ControlOutlinedButton(onClick={
                    stars=if(starred)stars-selected.id.toString() else stars+selected.id.toString()
                    prefs.edit().putStringSet(key,stars).apply()
                }) {Text(if(starred)"★ 已星标 · 取消星标" else "☆ 添加为星标联系人")}
                HorizontalDivider()
                ContactInfo("账号",selected.username)
                ContactInfo("职位",AppRoles.label(selected.role))
                if(selected.role!="FOUNDER")ContactInfo("所属部门",selected.departmentName ?: "未分配部门")
                if(selected.role!="FOUNDER")ContactInfo("直属上级",directoryManagerLabel(selected))
                val manager=selected.managerId?.takeIf {selected.role!="FOUNDER"}?.let(contactsById::get)
                if(manager!=null)ControlTextButton(onClick={selectedId=manager.id}) {Text("查看上级联系人")}
                ContactInfo("工作联系电话",selected.phone)
            }}}
            if(me.role=="FOUNDER" && selected.id!=me.userId && selected.role in AppRoles.business && !state.developmentPreview)
                item {ControlOutlinedButton(onClick={model.dispatchToContact(selected.id)},enabled=!state.saving) {Text("派发任务给此人")}}
            if(canReadWork(selected) && !state.developmentPreview) {
                val loaded=state.member?.id==selected.id
                if(!loaded)item {ControlOutlinedButton(onClick={model.openMember(UserSummary(selected.id,selected.username,selected.displayName,selected.role))},enabled=!state.organizationLoading) {Text("查看日志和任务")}}
                if(loaded) {
                    if(state.organizationLoading)item {LinearProgressIndicator(Modifier.fillMaxWidth())}
                    else if(state.organizationError!=null)item {Hint(state.organizationError,true)}
                    else {
                        item {Text("已提交日志 · ${state.memberLogs.size}",style=MaterialTheme.typography.titleMedium,modifier=Modifier.inkReadingSurface())}
                        items(state.memberLogs,key={"contact-log-${it.id}"}) {log->
                            LogCard(log,state.saving,{logId=log.id},tags=contentTags(state,"log",log.id,log.label))
                        }
                        item {Text("任务月历 · ${state.memberTasks.size} 项",style=MaterialTheme.typography.titleMedium,modifier=Modifier.inkReadingSurface())}
                        val tasksByDay=orderedTasks(state.memberTasks).groupBy {taskDate(it)}
                        val workDay=LocalDate.parse(calendarDate)
                        item {WorkspaceCalendar(workDay,onDate={calendarDate=it.toString()}) {date->
                            val tasks=tasksByDay[date].orEmpty()
                            tasks.take(if(tasks.size>2)1 else 2).forEach {task->
                                CalendarItemChip(task.title,contentTags(state,"task",task.id,task.label),Modifier.clickable(enabled=!state.saving) {calendarDate=date.toString();model.openTask(task.id)})
                            }
                            if(tasks.size>2)CalendarOverflow(tasks.size-1) {calendarDate=date.toString()}
                        }}
                        val dayTasks=tasksByDay[workDay].orEmpty()
                        item {Text("${workDay.monthValue}月${workDay.dayOfMonth}日 · ${dayTasks.size} 项任务",style=MaterialTheme.typography.titleSmall,modifier=Modifier.inkReadingSurface())}
                        if(dayTasks.isEmpty())item {Text("当天暂无任务",color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.inkReadingSurface())}
                        items(dayTasks,key={"contact-task-${it.id}"}) {task->Column(Modifier.fillMaxWidth().inkReadingSurface().padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            ControlTextButton(onClick={model.openTask(task.id)}) {Text(task.title,style=MaterialTheme.typography.titleSmall)}
                            Text(taskFeedbackLabel(task))
                            if(task.detail.isNotBlank())Text(task.detail)
                            if(task.progressNote.isNotBlank())Text(task.progressNote)
                        }}
                    }
                }
            }
        } else {
            item {OutlinedTextField(query,{query=it},singleLine=true,label={Text("搜索姓名、账号或联系电话")},modifier=Modifier.fillMaxWidth(),colors=inkFieldColors())}
            if(section=="home" && query.isBlank()) {
                item {ScreenHeading("公司通讯录",scopeLine)}
                item {DirectoryEntry("组织内联系人", "按部门分组 · ${state.directory.size} 位") {section="organization"}}
                item {DirectoryEntry("★ 星标联系人","${state.directory.count {it.id.toString() in stars}} 位常用联系人 · 仅保存在本机") {section="starred"}}
            } else {
                val people=state.directory.filter {person->
                    (section!="starred" || person.id.toString() in stars) &&
                    (query.isBlank() || listOfNotNull(person.displayName,person.username,person.phone).any {it.contains(query.trim(),true)})
                }
                item {Text(if(query.isNotBlank())"搜索结果 · ${people.size} 位" else if(section=="starred")"星标联系人 · ${people.size} 位" else "组织内联系人 · ${people.size} 位",style=MaterialTheme.typography.titleMedium,modifier=Modifier.inkReadingSurface())}
                if(people.isEmpty() && !state.directoryLoading)item {EmptyCard("暂无匹配的联系人","可以搜索姓名，或在联系人详情中添加星标。")}
                people.groupBy {person->person.departmentId to (person.departmentName ?: if(person.role=="FOUNDER")"公司负责人" else "未分配部门")}.forEach {entry->
                    val group=entry.key.second
                    val members=entry.value
                    val departmentKey = entry.key.first?.let { "department:$it" } ?: "group:$group"
                    val expanded = query.isNotBlank() || departmentKey !in collapsedDepartments
                    item(key = departmentKey) {
                        if (query.isNotBlank()) {
                            Text("$group · ${members.size} 人", modifier = Modifier.inkReadingSurface())
                        } else {
                            Surface(
                                onClick = {
                                    collapsedDepartments = ArrayList(
                                        if (expanded) collapsedDepartments + departmentKey
                                        else collapsedDepartments - departmentKey
                                    )
                                },
                                modifier = Modifier.fillMaxWidth().semantics {
                                    stateDescription = if (expanded) "已展开" else "已折叠"
                                },
                                color = MaterialTheme.colorScheme.surface,
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Row(
                                    Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("$group · ${members.size} 人", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                    Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null)
                                }
                            }
                        }
                    }
                    if (expanded) items(members,key={it.id}) {person->Surface(onClick={selectedId=person.id},color=MaterialTheme.colorScheme.surface,shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                            ContactAvatar(person,42)
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Text(person.displayName ?: person.username,style=MaterialTheme.typography.titleSmall)
                                Text(AppRoles.label(person.role),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                val managerLabel=directoryManagerLabel(person)
                                if(person.role!="FOUNDER")Text("直属上级：$managerLabel",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(if(person.id.toString() in stars)"★  ›" else "›",color=MaterialTheme.colorScheme.secondary)
                        }
                    }}
                }
            }
        }
    }
}
@Composable private fun DirectoryEntry(title: String,subtitle: String,onClick: ()->Unit) {
    Surface(onClick=onClick,color=MaterialTheme.colorScheme.surface,shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth().panelOutline()) {
        Row(Modifier.padding(20.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {Text(title,style=MaterialTheme.typography.titleMedium);Text(subtitle,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
            Text("›",style=MaterialTheme.typography.titleLarge)
        }
    }
}
@Composable private fun ContactInfo(label: String,value: String?) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        Text(label,modifier=Modifier.width(100.dp),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value?.takeIf {it.isNotBlank()} ?: "未填写",style=MaterialTheme.typography.bodyMedium)
    }
}
@Composable internal fun ContactAvatar(contact: DirectoryContact,size: Int) {
    val photo=remember(contact.avatarData){decodeAvatarImage(contact.avatarData)}
    Surface(shape=CircleShape,color=MaterialTheme.colorScheme.secondaryContainer,modifier=Modifier.size(size.dp).semantics {contentDescription="${contact.displayName ?: contact.username}的头像"}) {
        Box(contentAlignment=Alignment.Center) {
            if(photo!=null)Image(photo,null,contentScale=ContentScale.Crop,modifier=Modifier.fillMaxSize().clip(CircleShape))
            else Text(contact.avatar?.takeIf {it.isNotBlank()} ?: (contact.displayName ?: contact.username).take(1),style=if(size<=32)MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleLarge)
        }
    }
}
