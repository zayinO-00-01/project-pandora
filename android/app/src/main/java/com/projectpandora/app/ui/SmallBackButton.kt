package com.projectpandora.app.ui
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
@Composable internal fun SmallBackButton(onClick: ()->Unit,modifier: Modifier=Modifier,enabled: Boolean=true) {
    val feedback=LocalControlFeedback.current
    FilledTonalIconButton(onClick={feedback();onClick()},enabled=enabled,modifier=modifier.size(40.dp),shape=MaterialTheme.shapes.small,
        colors=IconButtonDefaults.filledTonalIconButtonColors(containerColor=MaterialTheme.colorScheme.surface)) {
        Icon(Icons.AutoMirrored.Outlined.ArrowBack,"返回",modifier=Modifier.size(20.dp))
    }
}
