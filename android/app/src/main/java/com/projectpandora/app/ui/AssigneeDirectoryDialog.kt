package com.projectpandora.app.ui
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.projectpandora.app.AppState
import com.projectpandora.app.data.*
@Composable fun AssigneeDirectoryDialog(state: AppState,selected: List<Long>,toggle: (Long)->Unit,retry: ()->Unit,title: String="选择责任人",candidates: List<UserSummary> = state.dispatchMembers,limit: Int=100,emptyText: String="没有匹配的责任人",onDismiss: ()->Unit) {
 var query by remember {mutableStateOf("")}
 val contacts=candidates.filter {query.isBlank() || listOfNotNull(it.displayName,it.username).any {v->v.contains(query.trim(),true)}}.distinctBy {it.id}
 AlertDialog(containerColor=MaterialTheme.colorScheme.surface,onDismissRequest=onDismiss,title={Text(title)},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
  OutlinedTextField(query,{query=it},label={Text("搜索姓名或账号")},singleLine=true,modifier=Modifier.fillMaxWidth(),colors=inkFieldColors())
  Text("已选 ${selected.size} 人",style=MaterialTheme.typography.labelSmall)
  if(state.dispatchLoading || state.directoryLoading)LinearProgressIndicator(Modifier.fillMaxWidth())
  state.dispatchError?.let {Hint(it,true,onRetry=retry)}
  state.directoryError?.let {Hint("头像读取失败：$it",true,onRetry=retry)}
  LazyColumn(Modifier.heightIn(max=340.dp)) {
   if(contacts.isEmpty() && !state.dispatchLoading)item {Text(emptyText)}
   contacts.groupBy {it.role}.forEach {(role,people)->
    item {Text(AppRoles.label(role),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.secondary,modifier=Modifier.padding(vertical=8.dp))}
    items(people,key={it.id}) {person->Surface(onClick={toggle(person.id)},enabled=!state.saving && (person.id in selected || selected.size<limit),color=androidx.compose.ui.graphics.Color.Transparent) {
     Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
      Checkbox(checked=person.id in selected,onCheckedChange=null)
      AssigneeAvatar(person,state,32)
      Column(Modifier.weight(1f)) {Text(person.displayName ?: person.username);Text(AppRoles.label(person.role),style=MaterialTheme.typography.labelSmall)}
     }
    }}
   }
  }
 }},confirmButton={ControlTextButton(onClick=onDismiss){Text("完成选择")}},dismissButton={ControlTextButton(onClick=onDismiss){Text("取消")}})
}

internal fun assigneeAvatarContact(person: UserSummary,state: AppState): DirectoryContact {
    state.directory.firstOrNull {it.id==person.id}?.let {return it}
    val profile=state.profile?.takeIf {it.id==person.id}
    val own=state.myProfile?.takeIf {it.id==person.id}
    return DirectoryContact(person.id,person.username,person.displayName,person.role,null,null,null,
        profile?.avatar,own?.avatarData ?: profile?.avatarImage)
}

@Composable internal fun AssigneeAvatar(person: UserSummary,state: AppState,size: Int) {
    ContactAvatar(assigneeAvatarContact(person,state),size)
}
