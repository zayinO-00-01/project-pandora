package com.projectpandora.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.TransformOrigin

private const val ZOOM_MS=560
private const val FADE_MS=480
private const val INITIAL_SCALE=.60f

/** Native Compose motion follows the system animator duration scale, including disabled animations. */
fun overviewTransition(origin: TransformOrigin): ContentTransform =
    (fadeIn(tween(FADE_MS,easing=FastOutSlowInEasing)) + scaleIn(initialScale=INITIAL_SCALE,transformOrigin=origin,animationSpec=tween(ZOOM_MS,easing=FastOutSlowInEasing))) togetherWith
        (fadeOut(tween(180)) + scaleOut(targetScale=0.97f,animationSpec=tween(280)))

/** Only animate internal navigation. The outer AnimatedContent handles initial entry. */
@Composable internal fun windowMotion(route: Any): Modifier {
    var mounted by remember { mutableStateOf(false) }
    val zoom = remember(route) { Animatable(if (mounted) INITIAL_SCALE else 1f) }
    val opacity = remember(route) { Animatable(if (mounted) 0f else 1f) }
    LaunchedEffect(route) {
        mounted=true
        if (zoom.value < 1f) zoom.animateTo(1f,tween(ZOOM_MS,easing=FastOutSlowInEasing))
    }
    LaunchedEffect(route,opacity) {
        if (opacity.value < 1f) opacity.animateTo(1f,tween(FADE_MS,easing=FastOutSlowInEasing))
    }
    return Modifier.graphicsLayer {
        scaleX=zoom.value
        scaleY=zoom.value
        alpha=opacity.value
    }
}
