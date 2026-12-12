package com.peng.ainewshub.ui.overview

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.SourceSummary
import com.peng.ainewshub.data.repo.SummaryContent
import com.peng.ainewshub.data.repo.SummaryItem
import com.peng.ainewshub.data.repo.SummaryRepository
import com.peng.ainewshub.data.source.SourceFreshness
import com.peng.ainewshub.ui.UiState
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.AppBottomSheet
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.components.LocalFeedQuickAction
import com.peng.ainewshub.ui.components.ShimmerBox
import com.peng.ainewshub.ui.components.ShimmerHost
import com.peng.ainewshub.ui.more.sourceMeta
import com.peng.ainewshub.ui.summary.hasUnseenDigest
import com.peng.ainewshub.ui.summary.renderItemLine
import com.peng.ainewshub.ui.summary.renderRichLine
import com.peng.ainewshub.ui.summary.sourceAccentOf
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText

/**
 * 分源摘要共享件 —— 「今天」根屏(TodayScreen)与「过刊」页(HistoryHubScreen)
 * 共用的分源速览组件([SourceDeckSwitcher])与全量弹层([SourceListSheet])。
 */

/** 分源预览面板最多平铺的摘要条数:更多条目经「查看全部」弹 [SourceListSheet]。 */
internal const val SOURCE_SECTION_MAX_ITEMS = 3

/**
 * 分源速览目录切换器 —— 方案 A 现代报刊社论流形态:
 * 顶部横向源目录芯片条(6dp 低噪色点 + 源名 + 可选未读点),选中源在下方轻暖纸底板
 * 原地展示前 3 条预览与「查看全部 N 条 ›」出口,免除 8 张宽卡长距离横滑。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SourceDeckSwitcher(
    sourceKeys: List<String>,
    sourceStates: Map<String, UiState<SourceSummary>>,
    readUrls: Set<String>,
    onOpenSheetOrSource: (String) -> Unit,
    onRetry: (String) -> Unit,
    onOpenUrl: (url: String, title: String, source: String) -> Unit,
    modifier: Modifier = Modifier,
    seen: Map<String, Long> = emptyMap(),
    onSeen: ((source: String, fingerprint: Long) -> Unit)? = null,
    showFullListAction: Boolean = true
) {
    if (sourceKeys.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val onQuickAction = LocalFeedQuickAction.current

    var selectedKey by rememberSaveable(sourceKeys) { mutableStateOf(sourceKeys.first()) }
    val activeKey = if (selectedKey in sourceKeys) selectedKey else sourceKeys.first()
    val activeState = sourceStates[activeKey] ?: UiState.Loading

    // 当前选中的源进入展示即写入该源指纹,熄灭未读小点
    val activeFingerprint = (activeState as? UiState.Success)?.data?.fetchedAtMs
    if (onSeen != null && activeFingerprint != null && seen[activeKey] != activeFingerprint) {
        LaunchedEffect(activeKey, activeFingerprint) {
            onSeen(activeKey, activeFingerprint)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // 报刊分栏文字目录条:8 源全量测量 + IntrinsicSize.Max 锁定整排高度,
        // 避免 LazyRow 左右滑动滑入/滑出中英文 Tab 时行框高度跳变导致整页抖动。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .height(IntrinsicSize.Max)
                .padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            sourceKeys.forEach { key ->
                val selected = key == activeKey
                val state = sourceStates[key] ?: UiState.Loading
                val hasUnseen = onSeen != null && !selected && hasUnseenDigest(state, seen[key])
                val isStale = state is UiState.Success && SourceFreshness.isStale(state.data.fetchedAtMs)
                val accent = sourceAccentOf(key)
                val meta = sourceMeta(key)
                val tabTextColor by animateColorAsState(
                    targetValue = if (selected) cs.onSurface else cs.onSurfaceVariant,
                    animationSpec = tween(Motion.SHORT, easing = Motion.EmphasizedDecel),
                    label = "source_tab_text"
                )
                val indicatorColor by animateColorAsState(
                    targetValue = if (selected) cs.onSurface else Color.Transparent,
                    animationSpec = tween(Motion.SHORT, easing = Motion.EmphasizedDecel),
                    label = "source_tab_indicator"
                )

                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(IntrinsicSize.Max)
                        .clickable { selectedKey = key }
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                        Text(
                            text = meta.title,
                            style = AppText.titleCompact,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = tabTextColor,
                            maxLines = 1
                        )
                        if (isStale) {
                            Text(
                                text = "!",
                                style = AppText.caption,
                                fontWeight = FontWeight.Bold,
                                color = cs.error
                            )
                        } else if (hasUnseen) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(cs.primary)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(indicatorColor)
                    )
                }
            }
        }
        HairlineDivider(startIndent = 18.dp, endIndent = 18.dp)

        // 选中源无框纸面预览区:设最小高度避免切到空态/骨架时页面大幅塌陷;
        // 由 AnimatedContent 自身处理尺寸过渡,不再外叠 animateContentSize 避免双重重排。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 196.dp)
                .padding(top = 4.dp)
        ) {
            AnimatedContent(
                targetState = activeKey,
                transitionSpec = {
                    fadeIn(tween(Motion.SHORT, easing = Motion.EmphasizedDecel)) togetherWith
                        fadeOut(tween(Motion.SHORT, easing = Motion.EmphasizedAccel))
                },
                label = "source_preview_switch"
            ) { targetKey ->
                val targetState = sourceStates[targetKey] ?: UiState.Loading
                val structuredCount =
                    ((targetState as? UiState.Success)?.data?.content as? SummaryContent.Structured)?.items?.size ?: 0
                val targetSourceLabel = SummaryRepository.titleOf(context, targetKey)

                Column(modifier = Modifier.fillMaxWidth()) {
                    when (targetState) {
                is UiState.Loading -> {
                    ShimmerHost {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            repeat(3) { i ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    ShimmerBox(modifier = Modifier.size(18.dp, 12.dp), cornerRadius = 4.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        ShimmerBox(
                                            modifier = Modifier
                                                .fillMaxWidth(if (i == 2) 0.72f else 0.94f)
                                                .height(13.dp),
                                            cornerRadius = 4.dp
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        ShimmerBox(
                                            modifier = Modifier
                                                .fillMaxWidth(0.64f)
                                                .height(10.dp),
                                            cornerRadius = 4.dp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                is UiState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.summary_error_title),
                            style = AppText.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSurface
                        )
                        Text(
                            text = targetState.message,
                            style = AppText.caption,
                            color = cs.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.common_retry),
                            style = AppText.caption,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.primary,
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.extraSmall)
                                .clickable { onRetry(targetKey) }
                                .padding(vertical = 4.dp)
                        )
                    }
                }
                is UiState.Success -> when (val content = targetState.data.content) {
                    is SummaryContent.Structured -> {
                        val items = content.items.take(SOURCE_SECTION_MAX_ITEMS)
                        items.forEachIndexed { index, item ->
                            val isRead = item.url.isNotBlank() && item.url in readUrls
                            val titleColor = if (isRead) cs.onSurface.copy(alpha = AppAlpha.readDim) else cs.onSurface
                            val descColor = if (isRead) {
                                cs.onSurfaceVariant.copy(alpha = AppAlpha.readDim)
                            } else cs.onSurfaceVariant

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (item.url.isNotBlank()) {
                                            Modifier.combinedClickable(
                                                onClick = { onOpenUrl(item.url, item.title, targetSourceLabel) },
                                                onLongClick = onQuickAction?.let { act ->
                                                    { act(item.url, item.title, targetSourceLabel) }
                                                }
                                            )
                                        } else Modifier
                                    )
                                    .padding(horizontal = 18.dp, vertical = 11.dp)
                            ) {
                                Text(
                                    text = "%02d".format(index + 1),
                                    style = AppText.caption,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier
                                        .width(22.dp)
                                        .padding(top = 2.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = AppText.titleCompact,
                                        fontWeight = FontWeight.SemiBold,
                                        color = titleColor,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.desc.isNotBlank()) {
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = item.desc,
                                            style = AppText.bodySmall,
                                            color = descColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (index < items.lastIndex) {
                                HairlineDivider(startIndent = 18.dp, endIndent = 18.dp)
                            }
                        }
                        if (items.isNotEmpty()) {
                            HairlineDivider(startIndent = 18.dp, endIndent = 18.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenSheetOrSource(targetKey) }
                                    .padding(horizontal = 18.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (structuredCount > 0) {
                                        pluralStringResource(
                                            R.plurals.today_source_view_all,
                                            structuredCount,
                                            structuredCount
                                        )
                                    } else {
                                        stringResource(R.string.today_source_view_all_plain)
                                    } + " ›",
                                    style = AppText.caption,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary
                                )
                            }
                        }
                    }
                    is SummaryContent.Plain -> {
                        val lines = content.text.lines()
                            .filter { it.isNotBlank() }
                            .take(SOURCE_SECTION_MAX_ITEMS)
                        lines.forEachIndexed { index, raw ->
                            val rich = remember(raw) { renderRichLine(raw) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 11.dp)
                            ) {
                                Text(
                                    text = "%02d".format(index + 1),
                                    style = AppText.caption,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier
                                        .width(22.dp)
                                        .padding(top = 2.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = rich,
                                    style = AppText.bodySmall,
                                    color = cs.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (index < lines.lastIndex) {
                                HairlineDivider(startIndent = 18.dp, endIndent = 18.dp)
                            }
                        }
                        if (lines.isNotEmpty()) {
                            HairlineDivider(startIndent = 18.dp, endIndent = 18.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenSheetOrSource(targetKey) }
                                    .padding(horizontal = 18.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Text(
                                    text = stringResource(R.string.today_source_view_all_plain) + " ›",
                                    style = AppText.caption,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary
                                )
                            }
                        }
                    }
                    is SummaryContent.Unavailable -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { base ->
                                    if (showFullListAction) base.clickable { onOpenSheetOrSource(targetKey) } else base
                                }
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.summary_unavailable_title),
                                style = AppText.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onSurface
                            )
                            if (showFullListAction) {
                                Text(
                                    text = stringResource(R.string.summary_view_full_list) + " ›",
                                    style = AppText.caption,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary
                                )
                            }
                        }
                    }
                }
            }
                }
            }
        }
    }
}

/**
 * 分源全量弹层 —— 「今天」页与「过刊」页「查看全部 N 条 ›」点开的承载层。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourceListSheet(
    source: String,
    content: SummaryContent,
    readUrls: Set<String>,
    onDismiss: () -> Unit,
    onOpenUrl: (url: String, title: String, source: String) -> Unit,
    onLongClickItem: ((url: String, title: String, source: String) -> Unit)? = null,
    onOpenFullList: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    AppBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
            ) {
                Text(
                    text = sourceMeta(source).title,
                    style = AppText.titleSection,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onOpenFullList != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.today_source_full_list) + " ›",
                        style = AppText.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.primary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay))
                            .clickable {
                                onDismiss()
                                onOpenFullList()
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            val accent = sourceAccentOf(source)
            when (content) {
                is SummaryContent.Structured -> content.items.forEachIndexed { i, item ->
                    SourceSummaryItemRow(
                        index = i,
                        item = item,
                        accent = accent,
                        isRead = item.url.isNotBlank() && item.url in readUrls,
                        onClick = {
                            onDismiss()
                            onOpenUrl(item.url, item.title, SummaryRepository.titleOf(context, source))
                        },
                        onLongClick = if (onLongClickItem != null && item.url.isNotBlank()) {
                            { onLongClickItem(item.url, item.title, SummaryRepository.titleOf(context, source)) }
                        } else null
                    )
                }
                is SummaryContent.Plain -> content.text.lines()
                    .filter { it.isNotBlank() }
                    .forEachIndexed { i, line ->
                        SourcePlainLineRow(index = i, line = line, accent = accent)
                    }
                is SummaryContent.Unavailable -> Unit
            }
        }
    }
}

/**
 * v2 结构化条目行(分源全量弹层内):序号(源强调色,24dp 槽)+ 富文本行,
 * 已读弱化,可点直达原文。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SourceSummaryItemRow(
    index: Int,
    item: SummaryItem,
    accent: Color,
    isRead: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val bodySmall = AppText.bodySmall
    val line = remember(item.title, item.desc, isRead, bodySmall, cs.onSurfaceVariant) {
        val descColor =
            if (isRead) cs.onSurfaceVariant.copy(alpha = AppAlpha.readDim) else cs.onSurfaceVariant
        val descStyle = SpanStyle(
            color = descColor,
            fontSize = bodySmall.fontSize,
            letterSpacing = bodySmall.letterSpacing
        )
        renderItemLine(item.title, item.desc, descStyle)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (item.url.isNotBlank()) {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                } else Modifier
            )
            .padding(horizontal = 18.dp, vertical = 6.dp)
    ) {
        Text(
            text = "%02d".format(index + 1),
            style = AppText.caption,
            fontWeight = FontWeight.Bold,
            color = accent,
            modifier = Modifier
                .width(24.dp)
                .padding(top = 3.dp)
        )
        Spacer(Modifier.size(10.dp))
        Text(
            text = line,
            style = AppText.body,
            color = if (isRead) cs.onSurface.copy(alpha = AppAlpha.readDim) else cs.onSurface
        )
    }
}

/** v1 纯文本行(历史快照兼容):序号(同 24dp 槽)+ **加粗** 标记富文本,只读。 */
@Composable
internal fun SourcePlainLineRow(
    index: Int,
    line: String,
    accent: Color
) {
    val rich = remember(line) { renderRichLine(line) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 6.dp)
    ) {
        Text(
            text = "%02d".format(index + 1),
            style = AppText.caption,
            fontWeight = FontWeight.Bold,
            color = accent,
            modifier = Modifier
                .width(24.dp)
                .padding(top = 3.dp)
        )
        Spacer(Modifier.size(10.dp))
        Text(
            text = rich,
            style = AppText.body,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
