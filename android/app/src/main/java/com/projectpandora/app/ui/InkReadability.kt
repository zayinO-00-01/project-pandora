package com.projectpandora.app.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp

/** Protect only the reading block; the feather follows it while scrolling and never handles input. */
@Composable internal fun Modifier.inkReadingSurface(): Modifier {
    val paper=MaterialTheme.colorScheme.surface
    return drawBehind {
        drawRect(paper)
    }
}

@Composable internal fun inkFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor=MaterialTheme.colorScheme.surface,
    unfocusedContainerColor=MaterialTheme.colorScheme.surface,
    disabledContainerColor=MaterialTheme.colorScheme.surface,
    disabledTextColor=MaterialTheme.colorScheme.onSurfaceVariant,
    disabledLabelColor=MaterialTheme.colorScheme.onSurfaceVariant)
