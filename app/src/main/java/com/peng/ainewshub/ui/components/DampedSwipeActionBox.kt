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
 * 带分段物理阻尼的左滑动作容器 —— 替代 Material3 [androidx.compose.material3.SwipeToDismissBox]，
 * 消除其内置 velocityThreshold 导致的轻甩误触：
 *  - 未达 [triggerThreshold] 时施加 0.55 阻尼（稳重防误触），越过阈值加重阻尼至 0.22（橡皮筋手感）；
 *  - 右推回退保持 1:1 跟手，方便反悔；
 *  - 跨过阈值瞬间给一次轻触觉反馈，底槽由中性浅灰切为 [activeContainerColor] 且文字轻微放大；
 *  - 松手仅按真实视觉位移判断是否触发 [onTrigger]，并弹簧回弹归位。
 */
@Composable
fun DampedSwipeActionBox(
    actionLabel: String,
    activeContainerColor: Color,
    activeContentColor: Color,
    onTrigger: () -> Unit,
    modifier: Modifier = Modifier,
    triggerThreshold: Dp = 96.dp,
    maxReveal: Dp = 148.dp,
    content: @Composable () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val currentOnTrigger by rememberUpdatedState(onTrigger)

    val triggerThresholdPx = with(density) { triggerThreshold.toPx() }
    val maxRevealPx = with(density) { maxReveal.toPx() }
    val offsetX = remember { Animatable(0f) }
    val reachedThreshold by remember(triggerThresholdPx) {
        derivedStateOf { -offsetX.value >= triggerThresholdPx }
    }
    LaunchedEffect(reachedThreshold) {
        if (reachedThreshold) haptics.tick()
    }

    val revealBgColor by animateColorAsState(
        targetValue = if (reachedThreshold) activeContainerColor else cs.surfaceContainerHigh,
        animationSpec = spring(stiffness = Motion.SPRING_STIFFNESS),
        label = "dampedSwipeBg"
    )
    val revealLabelColor by animateColorAsState(
        targetValue = if (reachedThreshold) activeContentColor else cs.onSurfaceVariant,
        animationSpec = spring(stiffness = Motion.SPRING_STIFFNESS),
        label = "dampedSwipeLabel"
    )
    val revealLabelScale by animateFloatAsState(
        targetValue = if (reachedThreshold) 1.06f else 0.94f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Motion.SPRING_STIFFNESS
        ),
        label = "dampedSwipeLabelScale"
    )

    val draggableState = rememberDraggableState { delta ->
        scope.launch {
            val current = offsetX.value
            val dampedDelta = if (delta < 0f) {
                val resistance = if (-current < triggerThresholdPx) 0.55f else 0.22f
                delta * resistance
            } else {
                delta
            }
            val next = (current + dampedDelta).coerceIn(-maxRevealPx, 0f)
            offsetX.snapTo(next)
        }
    }

    Box(
        modifier = modifier.draggable(
            state = draggableState,
            orientation = Orientation.Horizontal,
            onDragStopped = {
                val shouldTrigger = -offsetX.value >= triggerThresholdPx
                scope.launch {
                    offsetX.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Motion.SPRING_STIFFNESS
                        )
                    )
                }
                if (shouldTrigger) {
                    currentOnTrigger()
                }
            }
        )
    ) {
        if (offsetX.value < -0.5f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(revealBgColor)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Text(
                    text = actionLabel,
                    style = AppText.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = revealLabelColor,
                    modifier = Modifier.graphicsLayer {
                        scaleX = revealLabelScale
                        scaleY = revealLabelScale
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
