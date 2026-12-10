package com.projectpandora.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel
import com.projectpandora.app.R
import com.projectpandora.app.data.AppRoles

internal const val COMPANY_CALENDAR = "任务日历"
internal const val COMPANY_CRM = "客户与活动"
internal const val COMPANY_HR = "员工人事"

@Composable
internal fun CompanyScreen(
    state: AppState,
    model: PandoraViewModel,
    section: String,
    onTabChange: (String) -> Unit,
    onRefreshChanged: ((() -> Unit)?) -> Unit,
) {
    val session = state.session ?: return
    val feedback = LocalControlFeedback.current
    val sections = rememberSaveableStateHolder()
    var personalWork by rememberSaveable { mutableStateOf(false) }
    var standaloneActivities by rememberSaveable { mutableStateOf(false) }
    fun exitBusinessRecords() {
        if (personalWork) {
            personalWork = false
            onTabChange(COMPANY_HR)
        }
        standaloneActivities = false
    }
    BackHandler(enabled = section == COMPANY_CRM && (personalWork || standaloneActivities)) { exitBusinessRecords() }
    Column(Modifier.fillMaxSize()) {
        BusinessNavigation(section) { next ->
            if (next != section) {
                feedback()
                personalWork = false
                standaloneActivities = false
                onTabChange(next)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                COMPANY_CRM -> Column(Modifier.fillMaxSize()) {
                    if (personalWork) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            Text("我的业务记录", style = MaterialTheme.typography.titleMedium, modifier = Modifier.inkReadingSurface())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = !standaloneActivities, onClick = { standaloneActivities = false }, label = { Text("服务记录") })
                                FilterChip(selected = standaloneActivities, onClick = { standaloneActivities = true }, label = { Text("独立活动") })
                            }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val key = when {
                            personalWork && standaloneActivities -> "my-activities"
                            personalWork -> "my-work"
                            standaloneActivities -> "standalone-activities"
                            else -> "business"
                        }
                        sections.SaveableStateProvider(key) {
                            if (standaloneActivities) {
                                StandaloneBusinessScreen(state, onRefreshChanged, onExit = ::exitBusinessRecords, personalOnly = personalWork)
                            } else {
                                CompanyBusinessScreen(state, model, initialEmployeeId = session.userId.takeIf { personalWork },
                                    onRefreshChanged = onRefreshChanged,
                                    onOpenStandaloneActivities = if (personalWork) null else ({ standaloneActivities = true }))
                            }
                        }
                    }
                }
                COMPANY_HR -> sections.SaveableStateProvider("employees") {
                    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PersonnelTile("公司通讯录", "部门与岗位", R.drawable.console_person, Modifier.weight(1f)) {
                                    model.screen("directory")
                                }
                                PersonnelTile("组织与工作", "下属与工作记录", R.drawable.console_calendar, Modifier.weight(1f),
                                    AppRoles.canViewDown(session.role)) { model.screen("organization") }
                            }
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PersonnelTile("本人档案", "个人与岗位资料", R.drawable.console_log, Modifier.weight(1f)) {
                                    model.screen("archive")
                                }
                                PersonnelTile("消息通知", "查看合同到期等提醒", R.drawable.console_bell, Modifier.weight(1f)) {
                                    model.screen("notifications")
                                }
                            }
                        }
                        item {
                            Text("我的工作", style = MaterialTheme.typography.titleMedium, modifier = Modifier.inkReadingSurface())
                            PersonnelTile("我的业务记录", "负责或参与的服务与活动", R.drawable.console_duties, Modifier.fillMaxWidth()) {
                                sections.removeState("my-work")
                                sections.removeState("my-activities")
                                personalWork = true
                                standaloneActivities = false
                                onTabChange(COMPANY_CRM)
                            }
                        }
                    }
                }
                else -> sections.SaveableStateProvider("calendar") { CalendarScreen(state, model) }
            }
        }
    }
}
