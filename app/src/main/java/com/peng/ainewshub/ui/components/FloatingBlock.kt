package com.peng.ainewshub.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.ui.anim.Motion

private const val FLOATING_PRESSED_SCALE = 0.92f

/** 供子格通知外层 [FloatingBlock] 当前按压状态,让整颗浮块连同边框与阴影整体弹性缩放。 */
private val LocalFloatingBlockPressChange = staticCompositionLocalOf<((Boolean) -> Unit)?> { null }

/**
 * 浮动操作胶囊 —— 圆形/胶囊微浮块 + 轻描边 + 克制阴影,与顶栏操作胶囊首尾呼应。
 */
@Composable
fun FloatingBlock(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var pressedCount by remember { mutableIntStateOf(0) }
    val scale by animateFloatAsState(
        targetValue = if (pressedCount > 0) FLOATING_PRESSED_SCALE else 1f,
        animationSpec = spring(
            dampingRatio = Motion.SPRING_POP_DAMPING,
            stiffness = Motion.SPRING_STIFFNESS
        ),
        label = "floating_block_scale"
    )
    Surface(
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        shape = CircleShape,
        color = functionalCardColor(),
        contentColor = cs.onSurface,
        border = BorderStroke(0.8.dp, cs.outlineVariant),
        tonalElevation = 0.dp,
        shadowElevation = 4.dp
    ) {
        CompositionLocalProvider(
            LocalFloatingBlockPressChange provides { pressed ->
                pressedCount = (pressedCount + if (pressed) 1 else -1).coerceAtLeast(0)
            }
        ) {
            Row(
                modifier = Modifier.heightIn(min = 46.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}

/**
 * 浮动胶囊里的一格:46dp 圆形/胶囊触控区,按压时联动外层 [FloatingBlock] 整体弹性缩放。
 */
@Composable
fun FloatingBlockCell(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val onPressChange = LocalFloatingBlockPressChange.current
    DisposableEffect(pressed, onPressChange) {
        if (pressed) onPressChange?.invoke(true)
        onDispose {
            if (pressed) onPressChange?.invoke(false)
        }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .widthIn(min = 46.dp)
            .height(46.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp)
    ) {
        content()
    }
}
