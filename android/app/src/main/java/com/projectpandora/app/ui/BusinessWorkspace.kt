package com.projectpandora.app.ui

import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import com.projectpandora.app.R
import com.projectpandora.app.AppState
import com.projectpandora.app.data.*

@Composable internal fun BusinessNavigation(selected: String,onSelect: (String)->Unit) {
    val labels=listOf(COMPANY_CALENDAR,COMPANY_CRM)
    val icons=listOf(R.drawable.console_calendar,R.drawable.console_duties)
    Surface(modifier=Modifier.padding(horizontal=16.dp,vertical=6.dp).fillMaxWidth(),
        color=MaterialTheme.colorScheme.surfaceVariant,shape=MaterialTheme.shapes.medium,
        border=BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.22f)),shadowElevation=2.dp) {
        Row(Modifier.padding(4.dp).selectableGroup(),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            labels.forEachIndexed {index,label->
                val active=selected==label
                Surface(modifier=Modifier.weight(1f).selectable(selected=active,role=Role.Tab,onClick={onSelect(label)}),
                    shape=MaterialTheme.shapes.small,color=if(active)Color(0xFF285653) else MaterialTheme.colorScheme.surface,
                    contentColor=if(active)Color.White else MaterialTheme.colorScheme.onSurface) {
                    Column(Modifier.heightIn(min=54.dp).padding(horizontal=4.dp,vertical=4.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Icon(painterResource(icons[index]),null,modifier=Modifier.size(19.dp))
                        Text(label,style=MaterialTheme.typography.labelMedium,textAlign=androidx.compose.ui.text.style.TextAlign.Center,maxLines=2)
                        Box(Modifier.width(22.dp).height(2.dp).background(if(active)MaterialTheme.colorScheme.primary else Color.Transparent,MaterialTheme.shapes.small))
                    }
                }
            }
        }
    }
}
