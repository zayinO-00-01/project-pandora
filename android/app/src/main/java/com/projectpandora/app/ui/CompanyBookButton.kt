package com.projectpandora.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable internal fun CompanyBookButton(label: String,icon: Int,enabled: Boolean,onClick: ()->Unit) {
    val feedback=LocalControlFeedback.current
    Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) {
        Surface(onClick={feedback();onClick()},enabled=enabled,modifier=Modifier.size(44.dp).semantics {contentDescription=label},
            color=MaterialTheme.colorScheme.surface,shape=MaterialTheme.shapes.small,
            border=BorderStroke(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.18f))) {
            Column(Modifier.fillMaxSize().padding(2.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                Icon(painterResource(icon),null,modifier=Modifier.size(24.dp),tint=androidx.compose.ui.graphics.Color.Unspecified)
                Text(label,style=MaterialTheme.typography.labelSmall.copy(fontSize=8.sp,lineHeight=10.sp),maxLines=1,softWrap=false)
            }
        }
    }
}
