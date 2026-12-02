package com.peng.ainewshub.ui.overview

import android.content.Context
import androidx.compose.ui.platform.LocalContext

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.OverviewDigest
import com.peng.ainewshub.data.repo.OverviewEntry
import com.peng.ainewshub.data.repo.SummaryRepository
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.AppCard
import com.peng.ainewshub.ui.components.RowOverflowMenu
import com.peng.ainewshub.ui.components.RankBadge
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.summary.sourceAccentOf
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.theme.TrackingWide
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 总览内容共享件 —— 「今天」根屏(TodayScreen)与「过刊」页(HistoryHubScreen)
 * 共用的渲染实现。
 *
 * 原 OverviewScreen 根屏已随 v1.4.0 日刊化并入 [TodayScreen](综述 Hero + Top10 +
 * 分源摘要区块的垂直日报);本文件只保留逐 item 共享渲染件:
 *  - [OverviewLead] / [TopEntryRow] / [OverviewFooter]:TodayScreen 与过刊页逐 item 复用
 *
 * 结构(编辑风,去卡片化):
 *  - 首屏 digest Hero:刊期标签行(日期/刊名/数据截至)+ 衬线 digest 正文
 *    (digest 空串退化为纯文本刊期行)——首屏焦点即 AI 综合产物
 *    (权重反转:渐变焦点从单条新闻收口到综述,对齐「渐变只用于 AI 特性」纪律)
 *  - Top10 平铺列表:无卡片容器、无头条特殊位,行间不画线、靠行距分层;
 *    breaking 条目带红色「头条 ·」内联前缀,描述位由推荐理由顶替 AI 一句话
 *  - 页脚:生成时间 / 基于源数 / 缺源标注(刊名/「数据截至」已由首屏 Hero 承载,不重复)
 */

/**
 * 首屏 digest Hero —— 跨源「今日综述」的页面焦点区(权重反转:原头条渐变 Hero 已去除,
 * 渐变焦点从单条新闻收口到 AI 综合产物,对齐 Color.kt「渐变只用于 AI 特性」纪律)。
 *
 * 视觉(纸墨日报):报纸红刊期行「M月d日 · 周x · 刊名 · 数据截至」(日期/时效
 * 信息收拢于此,报头不再有日期副标题)→ 衬线正文。
 *
 * digest 折叠:长综述默认收 [DIGEST_COLLAPSED_LINES] 行,仅溢出时出现「展开/收起」
 * (onTextLayout 检测,短综述不渲染按钮);展开/收起带高度过渡(animateContentSize)。
 * 折叠态宿主可注入([expanded]/[onToggleExpanded]):今天页上提到 VM,push Web 页
 * 返回后保持;缺省(过刊页)为页内瞬态 remember。
 *
 * digest 空串但 dataFetchedAt > 0(旧归档)退化为纯文本刊期行。
 */
@Composable
internal fun OverviewLead(
    digest: OverviewDigest,
    expanded: Boolean? = null,
    onToggleExpanded: ((Boolean) -> Unit)? = null,
    // true(过刊页等):卡片头部展示刊期行;false(今天页):刊期已上移报头副标,展示「AI 今日综述」标签
    showEditionHeader: Boolean = true
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    if (digest.digest.isNotBlank()) {
        // 折叠态:有宿主(今天页 VM)走宿主,无宿主(过刊页)页内瞬态
        var localExpanded by remember { mutableStateOf(false) }
        val hostExpanded = expanded
        val hostToggle = onToggleExpanded
        val isExpanded = hostExpanded ?: localExpanded
        val toggle: () -> Unit = if (hostExpanded != null && hostToggle != null) {
            { hostToggle(!hostExpanded) }
        } else {
            { localExpanded = !localExpanded }
        }
        // 折叠态检测溢出:仅在折叠布局回调里读 hasVisualOverflow,展开后不回写
        var digestOverflowed by remember { mutableStateOf(false) }
        val headerLabel = if (showEditionHeader) {
            digestHeadline(context, digest)
        } else {
            stringResource(R.string.today_digest_title)
        }
        // 现代编辑杂志风综述轻卡片:surfaceContainerLow + 1dp 描边 + 红竖线锚点
        AppCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(stiffness = Motion.SPRING_STIFFNESS))
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 3.dp, height = 12.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(cs.primary)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = headerLabel,
                        style = AppText.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.primary,
                        letterSpacing = TrackingWide,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = digest.digest,
                    style = AppText.body,
                    color = cs.onSurface,
                    maxLines = if (isExpanded) Int.MAX_VALUE else DIGEST_COLLAPSED_LINES,
                    overflow = TextOverflow.Ellipsis,
                    // 溢出检测两态都覆盖:折叠态看视觉溢出;展开态比行数
                    onTextLayout = {
                        digestOverflowed = if (isExpanded) {
                            it.lineCount > DIGEST_COLLAPSED_LINES
                        } else {
                            it.hasVisualOverflow
                        }
                    }
                )
                // 展开/收起:仅长综述渲染(短文无按钮);文案按钮 + onClickLabel 供读屏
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
                            .clip(MaterialTheme.shapes.small)
                            .clickable(onClickLabel = toggleLabel) { toggle() }
                            .padding(end = 12.dp, top = 6.dp, bottom = 2.dp)
                    )
                }
            }
        }
    } else if (digest.dataFetchedAt > 0 && showEditionHeader) {
        // 旧归档无 digest 字段:退化为纯文本刊期行,不占版面
        Text(
            text = digestHeadline(context, digest),
            style = AppText.caption,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
        )
    }
}

/** digest 折叠行数(展开后不限):收紧至 3 行,首屏更快露出今日头条。 */
private const val DIGEST_COLLAPSED_LINES = 3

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
 * 头版焦点卡(Breaking 专属)—— 现代编辑杂志风的首屏高权重卡片:
 * 顶部 3dp 报纸红领口线 + 柔红「头条」徽章 + 来源色点/指标 + 大号标题(titleItem) + 推荐理由。
 * 支持已读弱化、新上榜淡红闪现与长按动作菜单。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BreakingHeroCard(
    entry: OverviewEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isRead: Boolean = false,
    isFresh: Boolean = false,
    // 多条头条横滑时的序号胶囊(如 "1/3"),单条通栏时为 null
    positionLabel: String? = null,
    cardPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 5.dp)
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val freshAlpha = remember { Animatable(0f) }
    LaunchedEffect(isFresh) {
        if (isFresh) {
            freshAlpha.snapTo(1f)
            freshAlpha.animateTo(0f, tween(1200, easing = Motion.EmphasizedDecel))
        }
    }
    val sourceTitle = SummaryRepository.titleOf(context, entry.source)
    val sourceAccent = sourceAccentOf(entry.source)
    val bodyText = entry.breakingReason.ifBlank { entry.comment }
    val isCarousel = positionLabel != null

    Box(modifier = modifier.padding(cardPadding)) {
        AppCard(modifier = Modifier.fillMaxWidth()) {
            // 顶部报纸红领口线:建立头版焦点识别
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(cs.primary)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (freshAlpha.value > 0.01f) {
                            Modifier.background(cs.primary.copy(alpha = AppAlpha.badgeOverlay * freshAlpha.value))
                        } else Modifier
                    )
                    .combinedClickable(
                        onClick = onClick,
                        onLongClick = if (entry.url.isNotBlank()) {
                            { haptics.tick(); menuOpen = true }
                        } else null
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp)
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
                        color = cs.primary,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.extraSmall)
                            .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(sourceAccent)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = sourceTitle,
                            style = AppText.caption,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!positionLabel.isNullOrBlank()) {
                        Text(
                            text = positionLabel,
                            style = AppText.caption,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(cs.surfaceContainerHigh)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = entry.title,
                    style = AppText.titleItem,
                    color = if (isRead) cs.onSurface.copy(alpha = AppAlpha.readDim) else cs.onSurface,
                    maxLines = if (isCarousel) 2 else 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (bodyText.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = bodyText,
                        style = AppText.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = if (isCarousel) 3 else 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (entry.metrics.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = entry.metrics,
                        style = AppText.caption,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.extraSmall)
                            .background(cs.surfaceContainerHigh)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }
        RowOverflowMenu(
            expanded = menuOpen,
            onDismiss = { menuOpen = false },
            title = entry.title,
            url = entry.url
        )
    }
}

/**
 * 热点行(今日重点 / 过刊共用):[RankBadge] + 标题 + 精简短评 + 来源色点/指标。
 * [isFresh](今天页传入):本批次新上榜的行,闪一次报纸红淡底后褪去。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TopEntryRow(
    rank: Int,
    entry: OverviewEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    // 已读(打开过原文)时标题降透明弱化;推荐理由等强调不受影响
    isRead: Boolean = false,
    // 新上榜(本批次首次出现):触发报纸红淡底闪现
    isFresh: Boolean = false,
    // 水平内边距:卡片容器内用 14dp,过刊页平铺用 18dp
    horizontalPadding: Dp = 18.dp
) {
    val cs = MaterialTheme.colorScheme
    // 长按动作菜单(分享/复制链接/浏览器打开);无链接行不启用
    var menuOpen by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    // 新上榜闪现:1 → 0 单程衰减(1.2s),只在 isFresh 置位的那次组合触发
    val freshAlpha = remember { Animatable(0f) }
    LaunchedEffect(isFresh) {
        if (isFresh) {
            freshAlpha.snapTo(1f)
            freshAlpha.animateTo(0f, tween(1200, easing = Motion.EmphasizedDecel))
        }
    }
    // 过刊页仍可能直接走 TopEntryRow 渲染 breaking 条目,保留内联前缀兜底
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
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (freshAlpha.value > 0.01f) {
                        Modifier.background(cs.primary.copy(alpha = AppAlpha.badgeOverlay * freshAlpha.value))
                    } else Modifier
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = if (entry.url.isNotBlank()) {
                        { haptics.tick(); menuOpen = true }
                    } else null
                )
                .padding(horizontal = horizontalPadding, vertical = 12.dp)
        ) {
            RankBadge(rank = rank, modifier = Modifier.padding(top = 1.dp))
            Spacer(Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = AppText.titleCompact,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isRead) cs.onSurface.copy(alpha = AppAlpha.readDim) else cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val bodyText = when {
                    entry.breaking && entry.breakingReason.isNotBlank() -> entry.breakingReason
                    else -> entry.comment
                }
                if (bodyText.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = bodyText,
                        style = AppText.bodySmall,
                        color = cs.onSurfaceVariant,
                        // 收紧至 2 行:拉大标题与短评视觉层次,扫读更轻快
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(8.dp))
                val sourceTitle = SummaryRepository.titleOf(LocalContext.current, entry.source)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(sourceAccent)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = sourceTitle,
                            style = AppText.caption,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (entry.metrics.isNotBlank()) {
                        Text(
                            text = entry.metrics,
                            style = AppText.caption,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = 156.dp)
                                .clip(MaterialTheme.shapes.extraSmall)
                                .background(cs.surfaceContainerHigh)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
        // 长按动作菜单(分享/复制链接/浏览器打开)
        RowOverflowMenu(
            expanded = menuOpen,
            onDismiss = { menuOpen = false },
            title = entry.title,
            url = entry.url
        )
    }
}

/** 页脚:生成时间 / 基于源数 / 缺源标注(「数据截至」已在首屏 digest Hero 展示,此处不重复)。 */
@Composable
internal fun OverviewFooter(digest: OverviewDigest) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    // 各片段在进 buildString 前算好(stringResource 只能在 @Composable 上下文调)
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
