package com.peng.ainewshub.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText

/**
 * 通用空状态 —— 场景化参数版。
 *
 * 视觉(沿用"精致低对比"规格):
 *  - 图标置于 primary 半透明圆形背景里(72dp,更友好)
 *  - 标题用 titleLarge,副标题 bodySmall + onSurfaceVariant + 居中
 *  - 可选动作按钮(actionLabel + onAction 同时非空才显示,primary 色)
 *
 * 场景化用法(图标语义约定):
 *  全 App 去图标改版:空/错误态统一「※」排版符号替代 Material 图标
 */
@Composable
fun EmptyState(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            StateIconBadge(isError = false)
            Text(
                text = title,
                style = AppText.titleSection,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            if (actionLabel != null && onAction != null) {
                StateActionButton(label = actionLabel, onClick = onAction)
            }
        }
    }
}

/**
 * 通用错误状态 —— 带重试按钮,场景化参数版。
 *
 * 默认即「加载/网络错误」场景:「※」+ 「加载失败」标题;
 * 各调用点按场景覆盖 [title](如「日报加载失败」),[message] 展示底层错误详情。
 */
@Composable
fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    title: String = stringResource(R.string.common_load_failed),
    modifier: Modifier = Modifier,
    primaryActionLabel: String = stringResource(R.string.common_retry),
    onPrimaryAction: () -> Unit = onRetry,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    tertiaryActionLabel: String? = null,
    onTertiaryAction: (() -> Unit)? = null
) {
    Box(modifier = modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            StateIconBadge(isError = true)
            Text(
                text = title,
                style = AppText.titleSection,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            val hasSecondary = !secondaryActionLabel.isNullOrBlank() && onSecondaryAction != null
            val hasTertiary = !tertiaryActionLabel.isNullOrBlank() && onTertiaryAction != null
            if (hasSecondary && hasTertiary) {
                StateActionButton(label = primaryActionLabel, onClick = onPrimaryAction)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onSecondaryAction!!) {
                        Text(
                            text = secondaryActionLabel!!,
                            style = AppText.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    TextButton(onClick = onTertiaryAction!!) {
                        Text(
                            text = tertiaryActionLabel!!,
                            style = AppText.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StateActionButton(label = primaryActionLabel, onClick = onPrimaryAction)
                    if (hasSecondary) {
                        TextButton(onClick = onSecondaryAction!!) {
                            Text(
                                text = secondaryActionLabel!!,
                                style = AppText.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 通用加载中。 */
@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        androidx.compose.material3.CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary
        )
    }
}

/**
 * 区块内嵌提示 —— 单页多区块(「今天」的分源区块 / 「热词」的关注段)里某一区块的
 * 空态/错误态:与整页 [EmptyState]/[ErrorState] 同语言但体量收一档(小图标无底衬、
 * 标题 bodySmall),嵌入列表 item 不撑满整屏、不打断其余区块的渲染。
 * [actionLabel] 与 [onAction] 同时非空才渲染动作(重试/查看类文字按钮)。
 */
@Composable
fun SectionNotice(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 「※」排版符号替代图标:报刊「注意/附注」记号,与纸墨语言同源
        Text(
            text = "※",
            style = MaterialTheme.typography.titleMedium,
            color = cs.onSurfaceVariant
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = cs.onSurface
        )
        if (message != null) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * 状态图标徽章 —— 双层同心柔底圆环 + 线性图标(空态 Inbox / 错误态 CloudOff)。
 */
@Composable
private fun StateIconBadge(isError: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val outerBg = if (isError) cs.error.copy(alpha = AppAlpha.badgeOverlay) else cs.surfaceContainerLow
    val innerBg = if (isError) cs.errorContainer else cs.surfaceContainerHigh
    val iconTint = if (isError) cs.onErrorContainer else cs.onSurfaceVariant
    val ringColor = if (isError) cs.error.copy(alpha = AppAlpha.badgeOutline) else cs.outlineVariant
    Box(
        modifier = Modifier
            .size(76.dp)
            .clip(CircleShape)
            .background(outerBg)
            .border(0.8.dp, ringColor, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(innerBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isError) Icons.Outlined.CloudOff else Icons.Outlined.Inbox,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/** 状态页动作按钮 —— 胶囊圆润实底 + 弹性按压,与 AppDialog 确认键同源。 */
@Composable
private fun StateActionButton(label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Motion.SPRING_POP_DAMPING,
            stiffness = Motion.SPRING_STIFFNESS
        ),
        label = "state_btn_scale"
    )
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = CircleShape,
        color = cs.primary,
        contentColor = cs.onPrimary,
        border = BorderStroke(0.5.dp, cs.primary),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .height(40.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 22.dp)
        ) {
            Text(
                text = label,
                style = AppText.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
