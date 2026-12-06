package com.peng.ainewshub.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.theme.LocalAppDarkTheme

private const val DIALOG_BTN_PRESSED_SCALE = 0.97f

/**
 * 全 App 统一对话框 —— 替代默认 MD3 [androidx.compose.material3.AlertDialog]。
 *
 * 视觉语言:
 *  - [functionalCardColor] 干净纸面底 + 1dp outlineVariant 描边 + 24dp 圆角
 *  - 清晰标题 + 正文槽位 + 底部等宽圆角双按钮(取消柔底 / 确认实底,危险操作走 error 色)
 */
@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = onDismissRequest,
    tertiaryText: String? = null,
    onTertiary: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    destructive: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val visibleState = remember { MutableTransitionState(false) }
    LaunchedEffect(Unit) { visibleState.targetState = true }
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        AnimatedVisibility(
            visibleState = visibleState,
            enter = fadeIn(tween(Motion.SHORT, easing = Motion.EmphasizedDecel)) +
                scaleIn(
                    initialScale = 0.95f,
                    animationSpec = spring(
                        dampingRatio = Motion.SPRING_POP_DAMPING,
                        stiffness = Motion.SPRING_STIFFNESS
                    )
                )
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .widthIn(max = 400.dp),
                shape = MaterialTheme.shapes.large,
                color = functionalCardColor(),
                contentColor = cs.onSurface,
                border = BorderStroke(1.dp, cs.outlineVariant),
                tonalElevation = 0.dp,
                shadowElevation = 10.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 20.dp)
                ) {
                    Text(
                        text = title,
                        style = AppText.titleItem,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onSurface
                    )
                    Spacer(Modifier.height(12.dp))
                    content()
                    Spacer(Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (dismissText != null && onDismiss != null) {
                            AppActionButton(
                                text = dismissText,
                                onClick = onDismiss,
                                style = AppActionButtonStyle.Secondary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        AppActionButton(
                            text = confirmText,
                            onClick = onConfirm,
                            enabled = confirmEnabled,
                            style = if (destructive) AppActionButtonStyle.Destructive else AppActionButtonStyle.Primary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (tertiaryText != null && onTertiary != null) {
                        Spacer(Modifier.height(8.dp))
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .clickable(onClick = onTertiary)
                                .padding(vertical = 8.dp)
                        ) {
                            Text(
                                text = tertiaryText,
                                style = AppText.bodySmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 弹层 / 卡片主次按钮样式 —— Dialog 与 BottomSheet 共用。 */
enum class AppActionButtonStyle {
    Primary,
    Secondary,
    Destructive
}

/**
 * 全 App 统一操作按钮 —— 44dp 高度、小圆角、弹性按压微缩放，
 * 用于 Dialog 与 BottomSheet 内部主/次/危险操作，替代散落的原生 Button/OutlinedButton。
 */
@Composable
fun AppActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: AppActionButtonStyle = AppActionButtonStyle.Primary,
    enabled: Boolean = true
) {
    val cs = MaterialTheme.colorScheme
    val containerColor = when {
        !enabled -> cs.surfaceContainerHigh
        style == AppActionButtonStyle.Primary -> cs.primary
        style == AppActionButtonStyle.Destructive -> cs.error
        else -> cs.surfaceContainerHigh
    }
    val contentColor = when {
        !enabled -> cs.onSurfaceVariant.copy(alpha = AppAlpha.readDim)
        style == AppActionButtonStyle.Primary -> cs.onPrimary
        style == AppActionButtonStyle.Destructive -> cs.onError
        else -> cs.onSurface
    }
    val border = if (enabled && style == AppActionButtonStyle.Secondary) {
        BorderStroke(0.8.dp, cs.outlineVariant)
    } else {
        null
    }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) DIALOG_BTN_PRESSED_SCALE else 1f,
        animationSpec = spring(
            dampingRatio = Motion.SPRING_POP_DAMPING,
            stiffness = Motion.SPRING_STIFFNESS
        ),
        label = "app_action_btn_scale"
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        contentColor = contentColor,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .height(44.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 14.dp)
        ) {
            Text(
                text = text,
                style = AppText.bodySmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 全 App 统一底部弹层 —— 统一 [functionalCardColor] 底色、24dp 顶部圆角与纤细拖拽条。
 *
 * 外层预留状态栏高度 + 8dp 顶部呼吸间距，避免长内容展开时顶入状态栏或遮挡圆角。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    content: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = Modifier
            .statusBarsPadding()
            .padding(top = 8.dp)
            .then(modifier),
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = functionalCardColor(),
        contentColor = cs.onSurface,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(cs.outlineVariant)
                )
            }
        },
        content = content
    )
}

/**
 * 全 App 统一溢出弹出菜单 —— 软圆角 + 1dp outlineVariant 描边 + 柔和阴影,
 * 替代原生尖锐无边框的 [DropdownMenu]。
 */
@Composable
fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 6.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val isDark = LocalAppDarkTheme.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.widthIn(min = 176.dp),
        offset = offset,
        shape = MaterialTheme.shapes.medium,
        containerColor = functionalCardColor(),
        tonalElevation = 0.dp,
        shadowElevation = if (isDark) 8.dp else 6.dp,
        border = BorderStroke(1.dp, cs.outlineVariant),
        content = content
    )
}

/**
 * 搭配 [AppDropdownMenu] 使用的菜单行 —— 支持可选线性图标、高亮选中态与舒适行高。
 */
@Composable
fun AppDropdownMenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    highlighted: Boolean = false,
    destructive: Boolean = false,
    trailing: (@Composable () -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val fg = when {
        destructive -> cs.error
        highlighted -> cs.primary
        else -> cs.onSurface
    }
    val iconTint = when {
        destructive -> cs.error
        highlighted -> cs.primary
        else -> cs.onSurfaceVariant
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(12.dp))
        }
        Text(
            text = text,
            style = AppText.bodySmall,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        }
    }
}
