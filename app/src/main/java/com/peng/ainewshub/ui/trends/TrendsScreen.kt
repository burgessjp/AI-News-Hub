package com.peng.ainewshub.ui.trends

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.SummaryRepository
import com.peng.ainewshub.data.repo.TrendKeyword
import com.peng.ainewshub.data.repo.TrendsDigest
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.AppCard
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.components.LocalFeedQuickAction
import com.peng.ainewshub.ui.components.RankBadge
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.theme.AppText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 热词内容共享件 —— 「热词」二级页(HotwordsScreen)与「历史热词」日期页
 * (TrendsDateScreen)共用的渲染实现。
 *
 * 本文件只保留共享渲染件:
 *  - [TrendsContent]:整页渲染(caption + 榜单 + 页脚,自持 LazyColumn)
 *  - [TrendsCaptionRow] / [KeywordRow]:逐 item 复用
 *
 * 热词榜行结构(编辑风,去卡片化):[RankBadge] + 排名变化小字(较昨日:+N/-N/持平/
 * 新上榜)+ 热词 + 命中统计 + 14 日 sparkline(Canvas 手绘,不引图表库)+ 涨跌箭头;
 * 行间 0.5dp 发丝线。点击词条整行展开 ≤3 条代表条目(浅底通栏带,标题点击进
 * 内置 WebView);展开区尾部动作行:「查看全部命中 ›」带词进本地搜索
 *(由调用方传入回调驱动,历史日期页保持 null 不渲染)。
 */

/**
 * 热词榜内容渲染 —— 热词二级页与「历史热词」日期页共用。
 *
 * [onOpenCloud]:词云页入口,仅热词页传入(caption 行右侧出现「词云 ›」
 * 链接);历史日期页保持 null 不显示入口。
 * [onSearchTerm]:展开区尾部动作行(带词查全部命中),仅热词页传入;
 * 历史日期页保持默认 null → 动作行整体不渲染。
 * [header]:页首自定义行(热词页的「历史热词」入口行),caption 行之上;
 * 历史日期页保持 null 不渲染。
 * [expandedTerm]/[onToggleTerm]:当前展开的词条与切换回调 —— 热词页上提
 * ViewModel(进二级页返回保持),历史日期页传页内瞬态。
 */
@Composable
internal fun TrendsContent(
    digest: TrendsDigest,
    listState: LazyListState,
    onOpenUrl: (url: String, title: String, source: String) -> Unit,
    onOpenCloud: (() -> Unit)? = null,
    onSearchTerm: ((String) -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
    expandedTerm: String? = null,
    onToggleTerm: (String?) -> Unit = {}
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize()
    ) {
        // 页首自定义行(热词页「历史热词」入口行),在时效 caption 之上
        if (header != null) {
            item(key = "header", contentType = "header") { header() }
        }

        // 顶部时效 caption:窗口 + 数据截至(归档每日跑批,先交代新鲜度);
        // 热词页在行尾带「词云 ›」入口链接(顶栏无 actions,入口收进内容区)
        item(key = "caption", contentType = "caption") {
            TrendsCaptionRow(digest = digest, onOpenCloud = onOpenCloud)
        }

        val keywords = digest.keywords
        if (keywords.isNotEmpty()) {
            item(key = "keywords-card", contentType = "keywords-card") {
                AppCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    keywords.forEachIndexed { index, keyword ->
                        Column(
                            modifier = Modifier.animateContentSize(
                                spring(stiffness = Motion.SPRING_STIFFNESS)
                            )
                        ) {
                            KeywordRow(
                                rank = index + 1,
                                keyword = keyword,
                                expanded = expandedTerm == keyword.term,
                                onToggle = {
                                    haptics.tick()
                                    onToggleTerm(if (expandedTerm == keyword.term) null else keyword.term)
                                },
                                onOpenUrl = onOpenUrl,
                                onSearchTerm = onSearchTerm
                            )
                            if (index < keywords.lastIndex) {
                                HairlineDivider(startIndent = 50.dp, endIndent = 14.dp)
                            }
                        }
                    }
                }
            }
        }

        // generatedAt 缺省 0(异常数据)时不渲染页脚,避免显示成 1970 年的时刻
        if (digest.generatedAt > 0) {
            item(key = "footer", contentType = "footer") { TrendsFooter(digest = digest) }
        }
    }
}

/** 页脚:生成时间。TrendsContent 与 HotwordsScreen 共用(generatedAt ≤ 0 由调用侧把关)。 */
@Composable
internal fun TrendsFooter(digest: TrendsDigest) {
    Text(
        text = stringResource(R.string.trends_generated_at, formatClock(digest.generatedAt)),
        style = AppText.caption,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 12.dp)
    )
}

/**
 * 时效 caption 行:「近 N 天热词 · 数据截至 M月d日」,根屏在行尾带「词云 ›」入口
 * ([onOpenCloud] 非空时)。TrendsContent 与 HotwordsScreen 共用。
 */
@Composable
internal fun TrendsCaptionRow(
    digest: TrendsDigest,
    onOpenCloud: (() -> Unit)? = null
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(
                R.string.trends_window_caption,
                digest.windowDays,
                formatDay(context, digest.days.lastOrNull().orEmpty())
            ),
            style = AppText.caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        if (onOpenCloud != null) {
            Row(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClick = onOpenCloud)
                    // 触控边距撑到 ~40dp 高(caption 裸行仅 ~20dp,太薄)
                    .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.trends_cloud_entry),
                    style = AppText.caption,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "›",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * 热词行:[RankBadge] + 排名变化小字 + 热词/命中统计 + sparkline + 涨跌箭头。
 * 展开时下方带出代表条目浅底通栏带(对齐总览 breaking 色带语言:无卡片、色带边缘分隔)。
 */
@Composable
internal fun KeywordRow(
    rank: Int,
    keyword: TrendKeyword,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenUrl: (url: String, title: String, source: String) -> Unit,
    // 展开区动作穿线(可空语义见 TrendsContent;null → KeywordItems 不渲染动作行)
    onSearchTerm: ((String) -> Unit)?
) {
    val cs = MaterialTheme.colorScheme
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 代表条目为空时禁点(展开无内容,不给无反馈的点击)
                .clickable(enabled = keyword.items.isNotEmpty(), onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 排名徽章 + 其下排名变化小字,至少 32dp 宽防止「持平」/大字号贴边溢出
            Column(
                modifier = Modifier.widthIn(min = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                RankBadge(rank = rank)
                Spacer(Modifier.height(2.dp))
                RankChangeLabel(keyword = keyword)
            }
            Spacer(Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = keyword.display,
                    style = AppText.body,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.trends_hits_meta, keyword.total, keyword.daysActive),
                    style = AppText.caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Spacer(Modifier.size(12.dp))
            Sparkline(
                values = keyword.daily,
                color = cs.primary,
                modifier = Modifier.size(width = 64.dp, height = 24.dp)
            )
            Spacer(Modifier.size(8.dp))
            TrendArrow(trend = keyword.trend)
        }
        if (expanded && keyword.items.isNotEmpty()) {
            KeywordItems(
                keyword = keyword,
                onOpenUrl = onOpenUrl,
                onSearchTerm = onSearchTerm
            )
        }
    }
}

/** 涨跌箭头:up=primary ↗ / down=tertiary ↘ / flat=弱色 –(近 3 日 vs 前 3 日命中和)。 */
@Composable
private fun TrendArrow(trend: String) {
    val cs = MaterialTheme.colorScheme
    // 方向语义不只靠图形+颜色:给读屏显式描述
    val cd = stringResource(
        when (trend) {
            "up" -> R.string.trends_trend_up_cd
            "down" -> R.string.trends_trend_down_cd
            else -> R.string.trends_trend_flat_cd
        }
    )
    val (mark, tint) = when (trend) {
        "up" -> "↑" to cs.primary
        "down" -> "↓" to cs.tertiary
        else -> "—" to cs.onSurfaceVariant
    }
    // 文字方向符(↑↓—):数据语义符号,与排名数字同语言;绑定无障碍描述
    Text(
        text = mark,
        style = AppText.body,
        color = tint,
        modifier = Modifier.semantics { contentDescription = cd }
    )
}

/**
 * 排名变化小字(排名徽章下方,较昨日最后一期榜单):新上榜=primary「新」
 * (与上升同色——都是偏正面的信号,error 红只留给错误与下降语义)/
 * 上升=primary +N / 下降=tertiary -N / 持平=弱色。rankChange 为 null 且非
 * 新上榜时是流水线无历史基准(首期),不显示。
 */
@Composable
private fun RankChangeLabel(keyword: TrendKeyword) {
    val cs = MaterialTheme.colorScheme
    val rc = keyword.rankChange
    if (keyword.isNewEntry) {
        RankChangeText(stringResource(R.string.trends_rank_new), cs.primary)
    } else if (rc != null) {
        when {
            rc > 0 -> RankChangeText(stringResource(R.string.trends_rank_up, rc), cs.primary)
            rc < 0 -> RankChangeText(stringResource(R.string.trends_rank_down, -rc), cs.tertiary)
            else -> RankChangeText(stringResource(R.string.trends_rank_flat), cs.onSurfaceVariant)
        }
    }
}

/** 排名变化小字本体:caption 单行,由外层 24dp Column 负责居中。 */
@Composable
private fun RankChangeText(text: String, color: Color) {
    Text(
        text = text,
        style = AppText.caption,
        color = color,
        maxLines = 1
    )
}

/**
 * 14 日热度 sparkline —— Canvas 手绘折线(不引图表库):
 * 归一化到组件高度,末点圆点收束;全零/单点退化为水平线。
 */
@Composable
private fun Sparkline(
    values: List<Int>,
    color: Color,
    modifier: Modifier = Modifier
) {
    androidx.compose.foundation.Canvas(modifier = modifier) {
        if (values.isEmpty()) return@Canvas
        val maxV = (values.maxOrNull() ?: 0).coerceAtLeast(1)
        val stepX = if (values.size > 1) size.width / (values.size - 1) else 0f
        // 纵向留 15% 呼吸,避免折线贴边
        val usableH = size.height * 0.7f
        val topPad = size.height * 0.15f
        fun pointAt(i: Int): Offset {
            val x = if (values.size > 1) stepX * i else size.width / 2f
            val y = topPad + usableH * (1f - values[i].toFloat() / maxV)
            return Offset(x, y)
        }
        val path = androidx.compose.ui.graphics.Path()
        values.indices.forEach { i ->
            val p = pointAt(i)
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        drawPath(path, color = color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
        // 末点圆点(最新一日)
        val last = pointAt(values.lastIndex)
        drawCircle(color = color, radius = 2.5.dp.toPx(), center = last)
    }
}

/**
 * 展开的代表条目带:surfaceContainerLow 浅底通栏,标题点击进内置 WebView。
 * 尾部动作行(仅热词页传入回调时渲染):「查看全部命中 ›」带词进本地搜索
 * (代表条目只截 ≤3 条,全量命中在索引里)。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeywordItems(
    keyword: TrendKeyword,
    onOpenUrl: (url: String, title: String, source: String) -> Unit,
    onSearchTerm: ((String) -> Unit)?
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val onQuickAction = LocalFeedQuickAction.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
            .clip(MaterialTheme.shapes.small)
            .background(cs.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        keyword.items.forEachIndexed { i, item ->
            val sourceLabel = SummaryRepository.titleOf(context, item.source)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = { onOpenUrl(item.url, item.title, sourceLabel) },
                        onLongClick = if (onQuickAction != null && item.url.isNotBlank()) {
                            { onQuickAction(item.url, item.title, sourceLabel) }
                        } else null
                    )
                    .padding(vertical = 8.dp)
            ) {
                Text(
                    text = item.title,
                    style = AppText.bodySmall,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${SummaryRepository.titleOf(context, item.source)} · ${formatDay(context, item.date)}",
                    style = AppText.caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (i < keyword.items.lastIndex) {
                HairlineDivider(endIndent = 0.dp)
            }
        }

        // 尾部动作行:「查看全部命中 ›」带词进本地搜索
        val display = keyword.display.trim()
        if (onSearchTerm != null) {
            Spacer(Modifier.height(4.dp))
            val searchLabel = stringResource(R.string.trends_search_all)
            Row(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClickLabel = searchLabel) { onSearchTerm(display) }
                    .padding(horizontal = 2.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = searchLabel,
                    style = AppText.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.primary
                )
                Text(
                    text = "›",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.primary
                )
            }
        }
    }
}

/** 窗口日期(yyyy-MM-dd)格式化为「M月d日」;解析失败原样返回。趋势 Tab 与词云页共用。 */
internal fun formatDay(context: Context, day: String): String =
    runCatching {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).parse(day)
        if (parsed != null) {
            SimpleDateFormat(context.getString(R.string.date_fmt_month_day), Locale.getDefault()).format(parsed)
        } else day
    }.getOrDefault(day)

/** 生成时刻格式化为「HH:mm」。趋势 Tab 与词云页共用。 */
internal fun formatClock(ms: Long): String =
    runCatching { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms)) }.getOrDefault("")
