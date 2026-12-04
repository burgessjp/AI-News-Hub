package com.peng.ainewshub.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.theme.LocalAppDarkTheme

private const val CARD_PRESSED_SCALE = 0.985f

/**
 * 统一卡片样式 —— "精致低对比"风格的核心。
 *
 * 分层策略:
 *  - 颜色: 默认 surfaceContainerLow;功能页可传 [functionalCardColor] 配合 [functionalPageColor] 形成阶梯分层
 *  - 描边: 1dp outlineVariant(关键,让卡片边界清晰,不靠阴影)
 *  - 无阴影(MD3 现代风倾向描边分层而非 elevation 阴影)
 *
 * 所有卡片(新闻/日报条目/快讯/归档/链接卡)统一走这里,
 * 保证全 App 视觉一致。
 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    border: BorderStroke? = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = shape,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(content = content)
    }
}

/**
 * 可点击版本 —— 带 ripple 与克制的弹性按压缩放反馈(0.985x)。
 */
@Composable
fun AppClickableCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    border: BorderStroke? = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    pressScale: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val resolvedInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by resolvedInteractionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressScale && pressed) CARD_PRESSED_SCALE else 1f,
        animationSpec = spring(
            dampingRatio = Motion.SPRING_POP_DAMPING,
            stiffness = Motion.SPRING_STIFFNESS
        ),
        label = "card_press_scale"
    )
    Surface(
        onClick = onClick,
        modifier = if (pressScale) {
            modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
        } else {
            modifier
        },
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = shape,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        interactionSource = resolvedInteractionSource
    ) {
        Column(content = content)
    }
}

/**
 * 工具/设置等功能页的页面底色(浅色暖纸底、深色墨底),与 [functionalCardColor] 构成清晰的表面阶梯。
 */
@Composable
fun functionalPageColor(): Color {
    val cs = MaterialTheme.colorScheme
    return if (LocalAppDarkTheme.current) cs.surface else cs.surfaceContainerLow
}

/**
 * 工具/设置等功能页的分组卡片底色(浅色纯纸白、深色提亮墨灰),浮在 [functionalPageColor] 之上。
 */
@Composable
fun functionalCardColor(): Color {
    val cs = MaterialTheme.colorScheme
    return if (LocalAppDarkTheme.current) cs.surfaceContainer else cs.surfaceContainerLowest
}
