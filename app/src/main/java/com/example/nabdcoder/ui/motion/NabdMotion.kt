package com.example.nabdcoder.ui.motion

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay

/** Shared, restrained transitions for NabdCoder's Arabic-first UI. */
fun routeEnter(isRtl: Boolean, isPop: Boolean = false): EnterTransition {
    val forwardDirection = if (isRtl) 1 else -1
    val direction = if (isPop) -forwardDirection else forwardDirection
    return slideInHorizontally(
        initialOffsetX = { width -> width * direction / 32 },
        animationSpec = spring(
            dampingRatio = 0.94f,
            stiffness = Spring.StiffnessMediumLow,
        ),
    ) + fadeIn(animationSpec = tween(durationMillis = 140))
}

fun routeExit(isRtl: Boolean, isPop: Boolean = false): ExitTransition {
    val forwardDirection = if (isRtl) 1 else -1
    val direction = if (isPop) forwardDirection else -forwardDirection
    return slideOutHorizontally(
        targetOffsetX = { width -> width * direction / 32 },
        animationSpec = spring(
            dampingRatio = 0.96f,
            stiffness = Spring.StiffnessMediumLow,
        ),
    ) + fadeOut(animationSpec = tween(durationMillis = 110))
}

/** Reveals state-led content without a bounce or a decorative looping animation. */
@Composable
fun MotionSection(
    visible: Boolean,
    modifier: Modifier = Modifier,
    delayMillis: Int = 0,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    val cascadeDelayMillis = delayMillis.coerceIn(0, 120)
    val visibility = remember { MutableTransitionState(false) }
    LaunchedEffect(visible, cascadeDelayMillis) {
        val systemScale = currentCoroutineContext()[MotionDurationScale]
            ?.scaleFactor
            ?.takeIf { it.isFinite() }
            ?.coerceAtLeast(0f)
            ?: 1f
        val scaledDelayMillis = (cascadeDelayMillis * systemScale).toLong()
        if (visible && scaledDelayMillis > 0L) delay(scaledDelayMillis)
        visibility.targetState = visible
    }
    AnimatedVisibility(
        visibleState = visibility,
        modifier = modifier,
        enter = fadeIn(animationSpec = tween(durationMillis = 150)) +
            expandVertically(
                expandFrom = Alignment.Top,
                animationSpec = spring(
                    dampingRatio = 0.94f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                clip = false,
            ),
        exit = fadeOut(animationSpec = tween(durationMillis = 100)) +
            shrinkVertically(
                shrinkTowards = Alignment.Top,
                animationSpec = spring(
                    dampingRatio = 1f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                clip = false,
            ),
        label = "nabd-motion-section",
        content = content,
    )
}
