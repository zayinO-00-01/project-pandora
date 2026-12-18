package com.projectpandora.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import com.projectpandora.app.AppState
import com.projectpandora.app.PandoraViewModel

internal const val COMPANY_CALENDAR = "任务日历"
internal const val COMPANY_CRM = "客户与活动"
internal const val COMPANY_HR = "我的业务"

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
    var customerId by rememberSaveable { mutableStateOf<Long?>(null) }
    var serviceId by rememberSaveable { mutableStateOf<Long?>(null) }
    var businessTab by rememberSaveable { mutableIntStateOf(-1) }
    Column(Modifier.fillMaxSize()) {
        BusinessNavigation(section) { next ->
            if (next != section || next==COMPANY_CRM) {
                feedback()
                customerId = null
                serviceId=null
                businessTab = -1
                onTabChange(next)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().then(windowMotion(Triple(section,businessTab,customerId)))) {
            when (section) {
                COMPANY_CRM -> if(businessTab<0) {
                    sections.SaveableStateProvider("activity-home") {
                        StandaloneBusinessScreen(state,onRefreshChanged,onService={serviceId=it;businessTab=1},onCustomer={customerId=it;businessTab=0}) { businessTab=it }
                    }
                } else {
                    key(customerId,businessTab) {
                        CompanyBusinessScreen(state,model,initialTab=businessTab, initialServiceId=serviceId,
                            initialCustomerId=customerId,
                            onRefreshChanged=onRefreshChanged,onExit={
                                customerId=null
                                serviceId=null
                                businessTab=-1
                            })
                    }
                }
                COMPANY_HR -> sections.SaveableStateProvider("my-business:${session.userId}") {
                    MyBusiness(state,model,onRefreshChanged)
                }
                else -> sections.SaveableStateProvider("calendar") { CalendarScreen(state, model) }
            }
        }
    }
}
