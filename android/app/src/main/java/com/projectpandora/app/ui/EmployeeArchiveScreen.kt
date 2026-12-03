package com.projectpandora.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.projectpandora.app.PandoraViewModel
import com.projectpandora.app.AppState
import com.projectpandora.app.data.*

@Composable internal fun EmployeeArchiveScreen(state: AppState,model: PandoraViewModel) {
    var editing by remember {mutableStateOf(false)}
    val profile=state.profile
    if(editing && profile!=null)EditOwnProfile(profile,state,model) {editing=false}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            SmallBackButton(onClick={model.screen("day")})
            ControlTextButton(onClick={editing=true},enabled=profile!=null && !state.saving && !state.developmentPreview) {Text("编辑")}
        }
        if(state.profileLoading)LinearProgressIndicator(Modifier.fillMaxWidth())
        state.profileError?.let {Hint(it,true)}
        if(profile!=null)OutlinedCard(Modifier.fillMaxWidth(),border=BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.16f)),colors=CardDefaults.outlinedCardColors(containerColor=MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("员工档案",style=MaterialTheme.typography.headlineSmall,modifier=Modifier.weight(1f))
                    Text("档案编号 ${profile.id}",style=MaterialTheme.typography.labelSmall)
                }
                HorizontalDivider()
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                    ContactAvatar(assigneeAvatarContact(UserSummary(profile.id,profile.username,profile.displayName,profile.role),state),56)
                    Column {
                        Text(profile.displayName ?: profile.username,style=MaterialTheme.typography.titleLarge)
                        Text(AppRoles.label(profile.role),color=MaterialTheme.colorScheme.secondary)
                    }
                }
                Text("任职信息",style=MaterialTheme.typography.titleMedium)
                val department=profile.departmentName ?: if(profile.role=="FOUNDER")"不隶属部门"
                    else state.directory.firstOrNull {it.id==profile.id}?.departmentName
                ArchiveField("所属部门",department)
                ArchiveField("岗位",profile.jobTitle)
                ArchiveField("工作职责",profile.responsibilities)
                ArchiveField("入职日期",profile.hireDate)
                if(profile.role!="FOUNDER")ArchiveField("直属上级",profile.managerName ?: if(profile.role=="FOUNDER")"无直属上级" else null)
                HorizontalDivider()
                Text("基本资料与联系方式",style=MaterialTheme.typography.titleMedium)
                ArchiveField("出生日期",profile.birthDate)
                ArchiveField("性别",profileGenderLabel(profile.gender))
                ArchiveField("账号手机号",profile.phone)
                ArchiveField("紧急联系人",profileContactName(profile.emergencyContact))
                ArchiveField("紧急电话",profile.emergencyPhone)
                ArchiveField("联系地址",profileAddress(profile.address))
                HorizontalDivider()
                Text("档案材料",style=MaterialTheme.typography.titleMedium)
                Text("合同材料 · 待开放",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text("仅显示当前账号获准查看的资料。",style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable private fun ArchiveField(label: String,value: String?) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Text(label,modifier=Modifier.width(90.dp),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value?.takeIf {it.isNotBlank()} ?: "未填写",modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
    }
}
