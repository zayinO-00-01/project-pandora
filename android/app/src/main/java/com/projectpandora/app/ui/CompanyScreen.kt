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

@Composable
internal fun CompanyScreen(
    state: AppState,
    model: PandoraViewModel,
    section: String,
    onTabChange: (String) -> Unit,
    onRefreshChanged: ((() -> Unit)?) -> Unit,
) {
    if(state.session==null) return
    val feedback = LocalControlFeedback.current
    val sections = rememberSaveableStateHolder()
    var businessTab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        BusinessNavigation(section) { next ->
            if (next != section || next==COMPANY_CRM) {
                feedback()
                businessTab = 0
                onTabChange(next)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().then(windowMotion(section to businessTab))) {
            when (section) {
                COMPANY_CRM -> Column(Modifier.fillMaxSize()) {
                    androidx.compose.material3.TabRow(selectedTabIndex=businessTab) {
                        listOf("会员管理","服务跟进").forEachIndexed { index,title ->
                            androidx.compose.material3.Tab(selected=businessTab==index,
                                onClick={feedback();businessTab=index},text={androidx.compose.material3.Text(title)})
                        }
                    }
                    key(businessTab) {
                        CompanyBusinessScreen(state,model,initialTab=businessTab,onRefreshChanged=onRefreshChanged)
                    }
                }
                else -> sections.SaveableStateProvider("calendar") { CalendarScreen(state, model) }
            }
        }
    }
}
