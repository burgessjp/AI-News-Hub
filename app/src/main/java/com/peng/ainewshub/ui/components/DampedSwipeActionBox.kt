package com.peng.ainewshub.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.theme.AppText
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 带分段物理阻尼的滑动动作容器 —— 替代 Material3 [androidx.compose.material3.SwipeToDismissBox]，
 * 消除其内置 velocityThreshold 导致的轻甩误触：
 *  - 默认支持左滑主动作，按需传入 [startActionLabel] + [onStartTrigger] 可开启对称的右滑动作；
 *  - 未达 [triggerThreshold] 时施加 0.55 阻尼（稳重防误触），越过阈值加重阻尼至 0.22（橡皮筋手感）；
 *  - 反向推回保持 1:1 跟手，方便反悔；
 *  - 跨过阈值瞬间给一次轻触觉反馈，底槽由中性浅灰切为对应激活色且文字轻微放大；
 *  - 松手仅按真实视觉位移判断是否触发回调，并弹簧回弹归位。
 */
@Composable
fun DampedSwipeActionBox(
    actionLabel: String,
    activeContainerColor: Color,
    activeContentColor: Color,
    onTrigger: () -> Unit,
    modifier: Modifier = Modifier,
    startActionLabel: String? = null,
    startActiveContainerColor: Color = activeContainerColor,
    startActiveContentColor: Color = activeContentColor,
    onStartTrigger: (() -> Unit)? = null,
    triggerThreshold: Dp = 96.dp,
    maxReveal: Dp = 148.dp,
    content: @Composable () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val currentOnTrigger by rememberUpdatedState(onTrigger)
    val currentOnStartTrigger by rememberUpdatedState(onStartTrigger)
    val hasStartAction = onStartTrigger != null && !startActionLabel.isNullOrEmpty()

    val triggerThresholdPx = with(density) { triggerThreshold.toPx() }
    val maxRevealPx = with(density) { maxReveal.toPx() }
    val offsetX = remember { Animatable(0f) }
    val reachedEndThreshold by remember(triggerThresholdPx) {
        derivedStateOf { -offsetX.value >= triggerThresholdPx }
    }
    val reachedStartThreshold by remember(triggerThresholdPx, hasStartAction) {
        derivedStateOf { hasStartAction && offsetX.value >= triggerThresholdPx }
    }
    LaunchedEffect(reachedEndThreshold) {
        if (reachedEndThreshold) haptics.tick()
    }
    LaunchedEffect(reachedStartThreshold) {
        if (reachedStartThreshold) haptics.tick()
    }

    val endBgColor by animateColorAsState(
        targetValue = if (reachedEndThreshold) activeContainerColor else cs.surfaceContainerHigh,
        animationSpec = spring(stiffness = Motion.SPRING_STIFFNESS),
        label = "dampedSwipeEndBg"
    )
    val endLabelColor by animateColorAsState(
        targetValue = if (reachedEndThreshold) activeContentColor else cs.onSurfaceVariant,
        animationSpec = spring(stiffness = Motion.SPRING_STIFFNESS),
        label = "dampedSwipeEndLabel"
    )
    val endLabelScale by animateFloatAsState(
        targetValue = if (reachedEndThreshold) 1.06f else 0.94f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Motion.SPRING_STIFFNESS
        ),
        label = "dampedSwipeEndLabelScale"
    )

    val startBgColor by animateColorAsState(
        targetValue = if (reachedStartThreshold) startActiveContainerColor else cs.surfaceContainerHigh,
        animationSpec = spring(stiffness = Motion.SPRING_STIFFNESS),
        label = "dampedSwipeStartBg"
    )
    val startLabelColor by animateColorAsState(
        targetValue = if (reachedStartThreshold) startActiveContentColor else cs.onSurfaceVariant,
        animationSpec = spring(stiffness = Motion.SPRING_STIFFNESS),
        label = "dampedSwipeStartLabel"
    )
    val startLabelScale by animateFloatAsState(
        targetValue = if (reachedStartThreshold) 1.06f else 0.94f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Motion.SPRING_STIFFNESS
        ),
        label = "dampedSwipeStartLabelScale"
    )

    val draggableState = rememberDraggableState { delta ->
        scope.launch {
            val current = offsetX.value
            val dampedDelta = when {
                current < 0f || (current == 0f && delta < 0f) -> {
                    if (delta < 0f) {
                        val resistance = if (-current < triggerThresholdPx) 0.55f else 0.22f
                        delta * resistance
                    } else {
                        delta
                    }
                }
                hasStartAction && (current > 0f || (current == 0f && delta > 0f)) -> {
                    if (delta > 0f) {
                        val resistance = if (current < triggerThresholdPx) 0.55f else 0.22f
                        delta * resistance
                    } else {
                        delta
                    }
                }
                else -> 0f
            }
            val maxRight = if (hasStartAction) maxRevealPx else 0f
            val next = (current + dampedDelta).coerceIn(-maxRevealPx, maxRight)
            offsetX.snapTo(next)
        }
    }

    Box(
        modifier = modifier.draggable(
            state = draggableState,
            orientation = Orientation.Horizontal,
            onDragStopped = {
                val shouldTriggerEnd = -offsetX.value >= triggerThresholdPx
                val shouldTriggerStart = hasStartAction && offsetX.value >= triggerThresholdPx
                scope.launch {
                    offsetX.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Motion.SPRING_STIFFNESS
                        )
                    )
                }
                when {
                    shouldTriggerEnd -> currentOnTrigger()
                    shouldTriggerStart -> currentOnStartTrigger?.invoke()
                }
            }
        )
    ) {
        if (offsetX.value < -0.5f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(endBgColor)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Text(
                    text = actionLabel,
                    style = AppText.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = endLabelColor,
                    modifier = Modifier.graphicsLayer {
                        scaleX = endLabelScale
                        scaleY = endLabelScale
                    }
                )
            }
        } else if (hasStartAction && offsetX.value > 0.5f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(startBgColor)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = startActionLabel.orEmpty(),
                    style = AppText.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = startLabelColor,
                    modifier = Modifier.graphicsLayer {
                        scaleX = startLabelScale
                        scaleY = startLabelScale
                    }
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
        ) {
            content()
        }
    }
}
