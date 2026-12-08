package com.peng.ainewshub.ui.webview

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText

/**
 * 顶部进度细线 —— 仅用于页面加载与整页翻译进度（与阅读滚动进度视觉彻底分离）。
 */
@Composable
internal fun TopProgressBar(
    visible: Boolean,
    progress: () -> Float
) {
    val cs = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(Motion.SHORT)),
        exit = fadeOut(tween(Motion.MEDIUM))
    ) {
        LinearProgressIndicator(
            progress = progress,
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
            color = cs.primary,
            trackColor = Color.Transparent,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {}
        )
    }
}

/**
 * 沉浸阅读百分比角标 —— 仅在用户滚动阅读且顶/底栏收起时于右上角短暂浮现，
 * 停滚后自动淡出，与顶部页面加载/翻译红线彻底区分。
 */
@Composable
internal fun ReadingProgressBadge(
    visible: Boolean,
    percent: Int,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(Motion.SHORT)),
        exit = fadeOut(tween(Motion.MEDIUM)),
        modifier = modifier
    ) {
        Surface(
            shape = CircleShape,
            color = cs.surfaceContainer.copy(alpha = AppAlpha.bottomBarSurface),
            shadowElevation = 2.dp,
            border = BorderStroke(0.8.dp, cs.outlineVariant)
        ) {
            Text(
                text = "${percent.coerceIn(0, 100)}%",
                style = AppText.caption.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Medium,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
            )
        }
    }
}

/**
 * WebView 底部工具栏 —— 精简为 5 个高频拇指操作:
 * 后退 / 阅读模式 / 翻译(三态循环) / 收藏 / 分享。
 * 低频的「前进」「刷新」归入顶栏「更多」菜单。
 */
@Composable
internal fun WebBottomBar(
    canGoBack: Boolean,
    readerActive: Boolean,
    readerLoading: Boolean,
    translateEnabled: Boolean,
    translating: Boolean,
    hasInlineTranslation: Boolean,
    translateMode: TranslateDisplayMode,
    isFavorited: Boolean,
    onBack: () -> Unit,
    onToggleReader: () -> Unit,
    onTranslate: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val translateLabel = when {
        translating -> stringResource(R.string.webview_bar_translating)
        hasInlineTranslation -> when (translateMode) {
            TranslateDisplayMode.Bilingual -> stringResource(R.string.webview_tr_mode_bilingual)
            TranslateDisplayMode.TranslatedOnly -> stringResource(R.string.webview_tr_mode_translated)
            TranslateDisplayMode.OriginalOnly -> stringResource(R.string.webview_tr_mode_original)
        }
        else -> stringResource(R.string.webview_bar_translate)
    }
    val translateHighlight = translating ||
        (hasInlineTranslation && translateMode != TranslateDisplayMode.OriginalOnly)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(cs.surface)
            .navigationBarsPadding()
    ) {
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(cs.outlineVariant)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            WebBarItem(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                label = stringResource(R.string.webview_bar_back),
                enabled = canGoBack,
                onClick = onBack,
                modifier = Modifier.weight(1f)
            )
            WebBarItem(
                icon = Icons.Outlined.AutoStories,
                label = stringResource(
                    if (readerActive) R.string.webview_bar_exit_reader else R.string.webview_bar_reader
                ),
                enabled = !readerLoading,
                highlight = readerActive,
                onClick = {
                    haptics.tick()
                    onToggleReader()
                },
                modifier = Modifier.weight(1f)
            )
            WebBarItem(
                icon = Icons.Outlined.Translate,
                label = translateLabel,
                enabled = translateEnabled && !readerLoading,
                highlight = translateHighlight,
                onClick = {
                    haptics.tick()
                    onTranslate()
                },
                modifier = Modifier.weight(1f)
            )
            WebBarItem(
                icon = if (isFavorited) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                label = stringResource(
                    if (isFavorited) R.string.webview_action_unfavorite
                    else R.string.webview_action_favorite
                ),
                enabled = true,
                highlight = isFavorited,
                onClick = onToggleFavorite,
                modifier = Modifier.weight(1f)
            )
            WebBarItem(
                icon = Icons.Outlined.Share,
                label = stringResource(R.string.common_share),
                enabled = true,
                onClick = onShare,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * 原位双语翻译悬浮控制条 —— 随底栏一同显隐,不遮挡阅读正文。
 *
 * - 翻译中: 展示进度 `x/y` + 「取消」
 * - 已有译文: 展示「双语 / 译文 / 原文」三态直达 + 「复制译文」
 */
@Composable
internal fun InlineTranslateBar(
    translating: Boolean,
    progress: Pair<Int, Int>?,
    mode: TranslateDisplayMode,
    hasTranslatedContent: Boolean,
    remainingBlocks: Int = 0,
    onContinueTranslate: (() -> Unit)? = null,
    onSelectMode: (TranslateDisplayMode) -> Unit,
    onCopyTranslated: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .clip(CircleShape)
            .background(cs.surface.copy(alpha = AppAlpha.barOverlay))
            .border(1.dp, cs.outlineVariant, CircleShape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        if (translating) {
            val statusText = if (progress != null) {
                stringResource(R.string.webview_translate_progress, progress.first, progress.second)
            } else {
                stringResource(R.string.webview_bar_translating)
            }
            Text(
                text = statusText,
                style = AppText.caption,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Text(
                text = stringResource(R.string.common_cancel),
                style = AppText.caption,
                fontWeight = FontWeight.SemiBold,
                color = cs.primary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        } else {
            TranslateModePill(
                label = stringResource(R.string.webview_tr_mode_bilingual),
                selected = mode == TranslateDisplayMode.Bilingual,
                onClick = { onSelectMode(TranslateDisplayMode.Bilingual) }
            )
            TranslateModePill(
                label = stringResource(R.string.webview_tr_mode_translated),
                selected = mode == TranslateDisplayMode.TranslatedOnly,
                onClick = { onSelectMode(TranslateDisplayMode.TranslatedOnly) }
            )
            TranslateModePill(
                label = stringResource(R.string.webview_tr_mode_original),
                selected = mode == TranslateDisplayMode.OriginalOnly,
                onClick = { onSelectMode(TranslateDisplayMode.OriginalOnly) }
            )
            if (remainingBlocks > 0 && onContinueTranslate != null) {
                Spacer(
                    modifier = Modifier
                        .width(1.dp)
                        .height(14.dp)
                        .background(cs.outlineVariant)
                )
                Text(
                    text = stringResource(R.string.webview_tr_continue),
                    style = AppText.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.primary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onContinueTranslate)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            if (hasTranslatedContent) {
                Spacer(
                    modifier = Modifier
                        .width(1.dp)
                        .height(14.dp)
                        .background(cs.outlineVariant)
                )
                Text(
                    text = stringResource(R.string.webview_tr_copy),
                    style = AppText.caption,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onCopyTranslated)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun TranslateModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val textColor by animateColorAsState(
        targetValue = if (selected) cs.primary else cs.onSurfaceVariant,
        animationSpec = tween(Motion.SHORT, easing = Motion.EmphasizedDecel),
        label = "trModePillText"
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) cs.surfaceContainerHigh else Color.Transparent,
        animationSpec = tween(Motion.SHORT, easing = Motion.EmphasizedDecel),
        label = "trModePillBg"
    )
    Text(
        text = label,
        style = AppText.caption,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = textColor,
        modifier = Modifier
            .clip(CircleShape)
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp)
    )
}

/**
 * 底部工具栏单项:轻量线框图标 + 紧凑小字标签,激活态配主色柔和胶囊底 + 弹性按压微缩放,
 * 禁用态用 outline 色压低,触摸区 ≥48dp。
 */
@Composable
private fun WebBarItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlight: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) 0.94f else 1f,
        animationSpec = spring(
            dampingRatio = Motion.SPRING_POP_DAMPING,
            stiffness = Motion.SPRING_STIFFNESS
        ),
        label = "webBarItemScale"
    )
    val targetColor = when {
        highlight -> cs.primary
        enabled -> cs.onSurfaceVariant
        else -> cs.outline
    }
    val color by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(Motion.SHORT, easing = Motion.EmphasizedDecel),
        label = "webBarItemColor"
    )
    val targetBg = if (highlight) cs.primary.copy(alpha = AppAlpha.badgeOverlay) else Color.Transparent
    val bgColor by animateColorAsState(
        targetValue = targetBg,
        animationSpec = tween(Motion.SHORT, easing = Motion.EmphasizedDecel),
        label = "webBarItemBg"
    )
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .padding(horizontal = 2.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(MaterialTheme.shapes.small)
            .background(bgColor)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            AnimatedContent(
                targetState = icon to highlight,
                transitionSpec = {
                    (fadeIn(tween(Motion.SHORT, easing = Motion.EmphasizedDecel)) +
                        scaleIn(
                            initialScale = 0.78f,
                            animationSpec = spring(
                                dampingRatio = Motion.SPRING_POP_DAMPING,
                                stiffness = Motion.SPRING_STIFFNESS
                            )
                        )) togetherWith (fadeOut(tween(Motion.SHORT / 2, easing = Motion.EmphasizedAccel)) +
                        scaleOut(targetScale = 0.82f, animationSpec = tween(Motion.SHORT / 2)))
                },
                label = "webBarIconPop"
            ) { (targetIcon, _) ->
                Icon(
                    imageVector = targetIcon,
                    contentDescription = label,
                    tint = color,
                    modifier = Modifier.size(19.dp)
                )
            }
            Text(
                text = label,
                style = AppText.caption,
                fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal,
                color = color,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
        }
    }
}
