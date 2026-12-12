package com.peng.ainewshub.ui.overview

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.OverviewDigest
import com.peng.ainewshub.data.repo.OverviewEntry
import com.peng.ainewshub.data.repo.SummaryRepository
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.summary.sourceAccentOf
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.theme.TrackingWide
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 总览内容共享件 —— 「今天」根屏(TodayScreen)与「过刊」页(HistoryHubScreen)
 * 共用的现代报刊社论流渲染实现:
 *  - [OverviewLead]:去卡片化的左红线社论引文带(默认 3 行,溢出可展开);
 *  - [BreakingEditorialSection]:顶部 2dp 墨黑刊线头版焦区(首条大标题 + 次条紧凑副头条);
 *  - [TopEntryRow]:无框纸面编排条目行(眉行序号/源/指标 + 全宽 16sp 标题 + 2 行短评);
 *  - [OverviewFooter]:页脚落款。
 */

/**
 * 首屏 AI 今日综述 —— 去卡片化的报刊社论引文带:
 * 左侧 2dp 报纸红竖线 + 小标 + 衬线正文,直接铺在纸面上,视觉重心克制不压首屏。
 */
@Composable
internal fun OverviewLead(
    digest: OverviewDigest,
    expanded: Boolean? = null,
    onToggleExpanded: ((Boolean) -> Unit)? = null,
    // true(过刊页):展示刊期行;false(今天页):刊期已上移报头副标,展示「AI 今日综述」标签
    showEditionHeader: Boolean = true
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    if (digest.digest.isNotBlank()) {
        var localExpanded by remember { mutableStateOf(false) }
        val hostExpanded = expanded
        val hostToggle = onToggleExpanded
        val isExpanded = hostExpanded ?: localExpanded
        val toggle: () -> Unit = if (hostExpanded != null && hostToggle != null) {
            { hostToggle(!hostExpanded) }
        } else {
            { localExpanded = !localExpanded }
        }
        var digestOverflowed by remember { mutableStateOf(false) }
        val headerLabel = if (showEditionHeader) {
            digestHeadline(context, digest)
        } else {
            stringResource(R.string.today_digest_title)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 12.dp)
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(cs.primary)
            )
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .animateContentSize(spring(stiffness = Motion.SPRING_STIFFNESS))
            ) {
                Text(
                    text = headerLabel,
                    style = AppText.caption,
                    fontWeight = FontWeight.Bold,
                    color = cs.primary,
                    letterSpacing = TrackingWide,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = digest.digest,
                    style = AppText.body,
                    color = cs.onSurface,
                    maxLines = if (isExpanded) Int.MAX_VALUE else DIGEST_COLLAPSED_LINES,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = {
                        digestOverflowed = if (isExpanded) {
                            it.lineCount > DIGEST_COLLAPSED_LINES
                        } else {
                            it.hasVisualOverflow
                        }
                    }
                )
                if (digestOverflowed) {
                    val toggleLabel = stringResource(
                        if (isExpanded) R.string.overview_digest_collapse else R.string.overview_digest_expand
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = toggleLabel,
                        style = AppText.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.primary,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.extraSmall)
                            .clickable(onClickLabel = toggleLabel) { toggle() }
                            .padding(end = 12.dp, top = 4.dp, bottom = 2.dp)
                    )
                }
            }
        }
    } else if (digest.dataFetchedAt > 0 && showEditionHeader) {
        Text(
            text = digestHeadline(context, digest),
            style = AppText.caption,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
        )
    }
}

/** digest 折叠行数(展开后不限):收紧至 3 行,首屏更快露出头版与重点。 */
private const val DIGEST_COLLAPSED_LINES = 3

/** 新上榜条目淡红闪现衰减时长(ms),克制提示不抢视线。 */
private const val FRESH_FLASH_MS = 800

/**
 * 综述区刊期行:「M月d日 · 周x · 数据截至 HH:mm」。
 * 供「今天」页报头副标与过刊页综述头共用,日期取数据自身批次时间。
 */
internal fun digestHeadline(context: Context, digest: OverviewDigest): String {
    val basis = when {
        digest.generatedAt > 0 -> digest.generatedAt
        digest.dataFetchedAt > 0 -> digest.dataFetchedAt
        else -> System.currentTimeMillis()
    }
    val datePart = runCatching {
        SimpleDateFormat(context.getString(R.string.date_fmt_month_day_week), Locale.getDefault()).format(Date(basis))
    }.getOrDefault("")
    if (digest.dataFetchedAt <= 0) return datePart
    val asOf = runCatching {
        SimpleDateFormat(context.getString(R.string.date_fmt_clock), Locale.getDefault()).format(Date(digest.dataFetchedAt))
    }.getOrDefault("")
    val asOfPart = if (asOf.isEmpty()) "" else context.getString(R.string.overview_data_until, asOf)
    return when {
        datePart.isEmpty() -> asOfPart
        asOfPart.isEmpty() -> datePart
        else -> "$datePart · $asOfPart"
    }
}

/**
 * 报刊头版焦区(Breaking 专属)—— 顶部 2dp 墨黑刊线建立全页唯一高权重锚点,
 * 去除冗余大节头与独立圆角卡片:
 *  - 首条(Lead Story):实心朱红方章 + 来源 + 20sp 大号衬线标题 + 推荐理由 + 纯文本指标;
 *  - 第 2 条及以上(副头条):虚/发丝线分隔的紧凑横排,避免横向轮播截断长标题。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BreakingEditorialSection(
    entries: List<OverviewEntry>,
    readUrls: Set<String>,
    onClickEntry: (OverviewEntry) -> Unit,
    modifier: Modifier = Modifier,
    onLongClickEntry: ((OverviewEntry) -> Unit)? = null,
    freshFlags: List<Boolean> = emptyList()
) {
    if (entries.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val lead = entries.first()
    val leadFresh = freshFlags.getOrElse(0) { false }
    val subEntries = entries.drop(1)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
    ) {
        // 顶部 2dp 墨黑刊线(左右 18dp 缩进,与纸面流左缘严格对齐)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .height(2.dp)
                .background(cs.onSurface)
        )

        BreakingLeadRow(
            entry = lead,
            isRead = lead.url in readUrls,
            isFresh = leadFresh,
            onClick = { onClickEntry(lead) },
            onLongClick = onLongClickEntry?.let { cb -> { cb(lead) } }
        )

        subEntries.forEachIndexed { idx, sub ->
            HairlineDivider(startIndent = 18.dp, endIndent = 18.dp)
            BreakingSubRow(
                entry = sub,
                isRead = sub.url in readUrls,
                isFresh = freshFlags.getOrElse(idx + 1) { false },
                onClick = { onClickEntry(sub) },
                onLongClick = onLongClickEntry?.let { cb -> { cb(sub) } }
            )
        }

        HairlineDivider(startIndent = 18.dp, endIndent = 18.dp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BreakingLeadRow(
    entry: OverviewEntry,
    isRead: Boolean,
    isFresh: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val freshAlpha = remember { Animatable(0f) }
    LaunchedEffect(isFresh) {
        if (isFresh) {
            freshAlpha.snapTo(1f)
            freshAlpha.animateTo(0f, tween(FRESH_FLASH_MS, easing = Motion.EmphasizedDecel))
        }
    }
    val sourceTitle = SummaryRepository.titleOf(context, entry.source)
    val sourceAccent = sourceAccentOf(entry.source)
    val bodyText = entry.breakingReason.ifBlank { entry.comment }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (freshAlpha.value > 0.01f) {
                    Modifier.background(cs.primary.copy(alpha = AppAlpha.badgeOverlay * freshAlpha.value))
                } else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.overview_breaking_tag),
                style = AppText.caption,
                fontWeight = FontWeight.Bold,
                color = cs.onPrimary,
                modifier = Modifier
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(cs.primary)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(sourceAccent)
            )
            Text(
                text = sourceTitle,
                style = AppText.caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (entry.metrics.isNotBlank()) {
                Text(
                    text = entry.metrics,
                    style = AppText.caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 156.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = entry.title,
            style = AppText.titleSection,
            fontWeight = FontWeight.Bold,
            color = if (isRead) cs.onSurface.copy(alpha = AppAlpha.readDim) else cs.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        if (bodyText.isNotBlank()) {
            Spacer(Modifier.height(7.dp))
            Text(
                text = bodyText,
                style = AppText.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BreakingSubRow(
    entry: OverviewEntry,
    isRead: Boolean,
    isFresh: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val freshAlpha = remember { Animatable(0f) }
    LaunchedEffect(isFresh) {
        if (isFresh) {
            freshAlpha.snapTo(1f)
            freshAlpha.animateTo(0f, tween(FRESH_FLASH_MS, easing = Motion.EmphasizedDecel))
        }
    }
    val sourceTitle = SummaryRepository.titleOf(context, entry.source)
    val sourceAccent = sourceAccentOf(entry.source)
    val metaLine = buildString {
        append(sourceTitle)
        if (entry.metrics.isNotBlank()) append(" · ${entry.metrics}")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (freshAlpha.value > 0.01f) {
                    Modifier.background(cs.primary.copy(alpha = AppAlpha.badgeOverlay * freshAlpha.value))
                } else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = stringResource(R.string.overview_breaking_tag),
            style = AppText.caption,
            fontWeight = FontWeight.Bold,
            color = cs.primary,
            modifier = Modifier.padding(top = 3.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                style = AppText.titleItem,
                fontWeight = FontWeight.SemiBold,
                color = if (isRead) cs.onSurface.copy(alpha = AppAlpha.readDim) else cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(sourceAccent)
                )
                Text(
                    text = metaLine,
                    style = AppText.caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 热点行(今日重点 / 过刊共用)—— 现代报刊无框纸面编排:
 * 顶行眉标(01 · 源色点 + 源名 · 右置纯文本指标)+ 全宽 16sp 衬线标题 + 2 行无衬线短评。
 * 释放原本被独立卡片边框与左侧 36dp 槽位占用的有效行宽,扫读视线连贯。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TopEntryRow(
    rank: Int,
    entry: OverviewEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    isRead: Boolean = false,
    isFresh: Boolean = false,
    horizontalPadding: Dp = 18.dp
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val freshAlpha = remember { Animatable(0f) }
    LaunchedEffect(isFresh) {
        if (isFresh) {
            freshAlpha.snapTo(1f)
            freshAlpha.animateTo(0f, tween(FRESH_FLASH_MS, easing = Motion.EmphasizedDecel))
        }
    }
    val tagText = stringResource(R.string.overview_breaking_tag)
    val title = remember(entry.title, entry.breaking, tagText, cs.primary) {
        buildAnnotatedString {
            if (entry.breaking) {
                withStyle(
                    SpanStyle(
                        color = cs.primary,
                        fontWeight = FontWeight.Bold
                    )
                ) { append("$tagText · ") }
            }
            append(entry.title)
        }
    }
    val sourceAccent = sourceAccentOf(entry.source)
    val sourceTitle = SummaryRepository.titleOf(context, entry.source)
    val rankColor = if (rank in 1..2) cs.primary else cs.onSurfaceVariant

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (freshAlpha.value > 0.01f) {
                    Modifier.background(cs.primary.copy(alpha = AppAlpha.badgeOverlay * freshAlpha.value))
                } else Modifier
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = horizontalPadding, vertical = 14.dp)
    ) {
        // 第 1 行:序号 · 源色点 + 源名(左)+ 纯文本指标(右)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "%02d".format(rank),
                style = AppText.caption,
                fontWeight = FontWeight.Bold,
                color = rankColor,
                maxLines = 1
            )
            Text(
                text = "·",
                style = AppText.caption,
                color = cs.onSurfaceVariant.copy(alpha = AppAlpha.readDim)
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(sourceAccent)
            )
            Text(
                text = sourceTitle,
                style = AppText.caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (entry.metrics.isNotBlank()) {
                Text(
                    text = entry.metrics,
                    style = AppText.caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 156.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        // 第 2 行:全宽 16sp 衬线标题
        Text(
            text = title,
            style = AppText.titleItem,
            fontWeight = FontWeight.SemiBold,
            color = if (isRead) cs.onSurface.copy(alpha = AppAlpha.readDim) else cs.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        // 第 3 行:2 行无衬线短评
        val bodyText = when {
            entry.breaking && entry.breakingReason.isNotBlank() -> entry.breakingReason
            else -> entry.comment
        }
        if (bodyText.isNotBlank()) {
            Spacer(Modifier.height(5.dp))
            Text(
                text = bodyText,
                style = AppText.bodySmall,
                color = if (isRead) {
                    cs.onSurfaceVariant.copy(alpha = AppAlpha.readDim)
                } else {
                    cs.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 页脚:生成时间 / 基于源数 / 缺源标注(「数据截至」已在首屏/报头展示,此处不重复)。 */
@Composable
internal fun OverviewFooter(digest: OverviewDigest) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val generatedText = stringResource(R.string.overview_generated_at, formatClock(digest.generatedAt))
    val sourceCount = SummaryRepository.SOURCE_KEYS.size
    val basedOnText = pluralStringResource(R.plurals.overview_based_on_sources, sourceCount, sourceCount)
    val listSeparator = stringResource(R.string.overview_list_separator)
    val missingText = if (digest.missingSources.isNotEmpty()) {
        stringResource(
            R.string.overview_missing_sources,
            digest.missingSources.joinToString(listSeparator) { SummaryRepository.titleOf(context, it) }
        )
    } else {
        null
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = generatedText,
            style = AppText.caption,
            color = cs.onSurfaceVariant
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = buildString {
                append(basedOnText)
                if (missingText != null) append(" · $missingText")
            },
            style = AppText.caption,
            color = cs.onSurfaceVariant
        )
    }
}

/** 生成时刻格式化为「HH:mm」。 */
private fun formatClock(ms: Long): String =
    runCatching { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms)) }.getOrDefault("")
