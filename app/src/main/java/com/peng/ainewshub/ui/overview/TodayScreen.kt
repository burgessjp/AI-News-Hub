package com.peng.ainewshub.ui.overview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.SourceSummary
import com.peng.ainewshub.data.repo.SummaryContent
import com.peng.ainewshub.data.repo.SummaryRepository
import com.peng.ainewshub.data.repo.WeeklyDigest
import com.peng.ainewshub.ui.SectionNotice
import com.peng.ainewshub.ui.SummaryViewModel
import com.peng.ainewshub.ui.UiState
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.anim.sharedSearchBounds
import com.peng.ainewshub.ui.components.BrandWordmark
import com.peng.ainewshub.ui.components.FloatingBlock
import com.peng.ainewshub.ui.components.FloatingBlockCell
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.components.LocalFeedQuickAction
import com.peng.ainewshub.ui.components.SectionHeader
import com.peng.ainewshub.ui.components.ShimmerBox
import com.peng.ainewshub.ui.components.ShimmerHost
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.components.rememberReadUrls
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.theme.TrackingWide
import com.peng.ainewshub.ui.weekly.WeeklyViewModel
import kotlinx.coroutines.launch

/**
 * 「今天」根页(唯一根页)—— 现代报刊社论流(方案 A)。
 *
 * 结构自上而下:
 *  1. 精简报头:左置品牌字标 + 刊期副标,右置「搜索」「稍后读」「更多」胶囊按钮;
 *  2. AI 今日综述社论引文带(去卡片化左红竖线,折叠 3 行可展开);
 *  3. 头版 Breaking 焦区(顶部 2dp 墨黑刊线 + 20sp 大标题 + 次条紧凑副头条);
 *  4. 「今日重点」无框纸面编排流(发丝线分隔 + 阅读进度 + 仅看未读轻筛选);
 *  5. 「分源速览」顶部 2dp 墨黑刊线 + 源目录芯片切换条 + 原地 3 条预览面板;
 *  6. 本周 AI 周刊封底反色墨卡(最新一期就绪时渲染)。
 *
 * 右下角仅在滚过一屏后浮现回顶按钮,常态零遮挡。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    onOpenUrl: (url: String, title: String, source: String) -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenReadLater: () -> Unit = {},
    readLaterCount: Int = 0,
    onOpenWeekly: () -> Unit = {},
    onOpenMore: () -> Unit = {},
    onOpenSources: () -> Unit = {},
    onOpenSource: (String) -> Unit,
    listState: LazyListState,
    overviewVm: OverviewViewModel = viewModel(),
    summaryVm: SummaryViewModel = viewModel(),
    weeklyVm: WeeklyViewModel = viewModel()
) {
    val overviewState by overviewVm.state.collectAsStateWithLifecycle()
    val overviewRefreshing by overviewVm.isRefreshing.collectAsStateWithLifecycle()
    val digestExpanded by overviewVm.digestExpanded.collectAsStateWithLifecycle()
    val sourceStates by summaryVm.states.collectAsStateWithLifecycle()
    val summaryRefreshing by summaryVm.isRefreshing.collectAsStateWithLifecycle()
    val sourceKeys by summaryVm.sourceKeys.collectAsStateWithLifecycle()
    val seen by summaryVm.seen.collectAsStateWithLifecycle()
    val weeklyState by weeklyVm.latest.collectAsStateWithLifecycle()
    val weeklyDigest = (weeklyState as? UiState.Success)?.data
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme

    // 刊期副标:数据就绪时展示在报头字标下方
    val editionSubtitle = remember(overviewState, context) {
        val digest = (overviewState as? OverviewState.Success)?.digest
        if (digest != null && (digest.generatedAt > 0 || digest.dataFetchedAt > 0)) {
            digestHeadline(context, digest)
        } else null
    }

    // 滚过约一屏后浮现回顶按钮
    val showBackToTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex >= SHOW_BACK_TO_TOP_FROM_INDEX }
    }
    var sheetSource by rememberSaveable { mutableStateOf<String?>(null) }
    val onQuickAction = LocalFeedQuickAction.current

    Scaffold(
        containerColor = cs.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TodayMasthead(
                editionSubtitle = editionSubtitle,
                readLaterCount = readLaterCount,
                onOpenSearch = onOpenSearch,
                onOpenReadLater = onOpenReadLater,
                onOpenMore = onOpenMore
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            PullToRefreshBox(
                isRefreshing = overviewRefreshing || summaryRefreshing,
                onRefresh = {
                    haptics.tick()
                    overviewVm.refresh()
                    summaryVm.refresh()
                    weeklyVm.loadLatest(true)
                }
            ) {
                TodayContent(
                    overviewState = overviewState,
                    digestExpanded = digestExpanded,
                    onToggleDigest = { overviewVm.setDigestExpanded(it) },
                    sourceKeys = sourceKeys,
                    sourceStates = sourceStates,
                    seen = seen,
                    weeklyDigest = weeklyDigest,
                    listState = listState,
                    onOpenUrl = onOpenUrl,
                    onLongClickItem = { url, title, source ->
                        onQuickAction?.invoke(url, title, source)
                    },
                    onRetryOverview = { overviewVm.load() },
                    onRetrySource = { summaryVm.retry(it) },
                    onSeen = { source, fingerprint -> summaryVm.markSeen(source, fingerprint) },
                    onOpenSources = onOpenSources,
                    onOpenSource = onOpenSource,
                    onOpenSourceSheet = { sheetSource = it },
                    onOpenWeekly = onOpenWeekly
                )
            }

            // 回顶浮块:仅滚过首屏后轻巧浮现,常态不遮挡内容
            AnimatedVisibility(
                visible = showBackToTop,
                enter = fadeIn(tween(Motion.SHORT, easing = Motion.EmphasizedDecel)) +
                    scaleIn(initialScale = 0.85f, animationSpec = tween(Motion.SHORT)),
                exit = fadeOut(tween(Motion.SHORT, easing = Motion.EmphasizedAccel)) +
                    scaleOut(targetScale = 0.85f, animationSpec = tween(Motion.SHORT)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 6.dp, bottom = 8.dp)
            ) {
                FloatingBlock(modifier = Modifier.padding(12.dp)) {
                    FloatingBlockCell(onClick = { scope.launch { listState.animateScrollToItem(0) } }) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowUp,
                            contentDescription = stringResource(R.string.common_back_to_top),
                            tint = cs.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }

    // 分源「查看全部」全量弹层
    sheetSource?.let { key ->
        val content = (sourceStates[key] as? UiState.Success)?.data?.content
        if (content != null) {
            SourceListSheet(
                source = key,
                content = content,
                readUrls = rememberReadUrls(),
                onDismiss = { sheetSource = null },
                onOpenUrl = onOpenUrl,
                onLongClickItem = { url, title, source ->
                    onQuickAction?.invoke(url, title, source)
                },
                onOpenFullList = { onOpenSource(key) }
            )
        }
    }
}

/**
 * 现代杂志风报头:左置品牌字标 + 刊期副标,右置「搜索」「稍后读」「更多」图标按钮,底缘极细发丝线。
 */
@Composable
private fun TodayMasthead(
    editionSubtitle: String?,
    readLaterCount: Int,
    onOpenSearch: () -> Unit,
    onOpenReadLater: () -> Unit,
    onOpenMore: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(cs.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                BrandWordmark()
                if (!editionSubtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = editionSubtitle,
                        style = AppText.caption,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(cs.surfaceContainerLow)
                    .border(0.8.dp, cs.outlineVariant, CircleShape),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .sharedSearchBounds()
                        .width(38.dp)
                        .height(36.dp)
                        .clickable(onClick = onOpenSearch)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = stringResource(R.string.common_search),
                        tint = cs.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .width(0.8.dp)
                        .height(16.dp)
                        .background(cs.outlineVariant)
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(38.dp)
                        .height(36.dp)
                        .clickable(onClick = onOpenReadLater)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = stringResource(R.string.read_later_title),
                        tint = cs.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                    if (readLaterCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 7.dp, end = 7.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(cs.primary)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .width(0.8.dp)
                        .height(16.dp)
                        .background(cs.outlineVariant)
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(38.dp)
                        .height(36.dp)
                        .clickable(onClick = onOpenMore)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.GridView,
                        contentDescription = stringResource(R.string.tab_more),
                        tint = cs.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        HairlineDivider(startIndent = 0.dp, endIndent = 0.dp)
    }
}

/**
 * 首页主体:综述引文带 → 头版 Breaking 焦区 → 今日重点无框纸面流 → 分源芯片切换器 → 周刊反色封底卡。
 */
@Composable
private fun TodayContent(
    overviewState: OverviewState,
    digestExpanded: Boolean,
    onToggleDigest: (Boolean) -> Unit,
    sourceKeys: List<String>,
    sourceStates: Map<String, UiState<SourceSummary>>,
    seen: Map<String, Long>,
    weeklyDigest: WeeklyDigest?,
    listState: LazyListState,
    onOpenUrl: (String, String, String) -> Unit,
    onLongClickItem: (String, String, String) -> Unit,
    onRetryOverview: () -> Unit,
    onRetrySource: (String) -> Unit,
    onSeen: (String, Long) -> Unit,
    onOpenSources: () -> Unit,
    onOpenSource: (String) -> Unit,
    onOpenSourceSheet: (String) -> Unit,
    onOpenWeekly: () -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val readUrls = rememberReadUrls()
    var unreadOnly by rememberSaveable { mutableStateOf(false) }

    // Top10 稳定 key:url 优先,重复/空以出现序号消歧
    val topKeys = remember(overviewState) {
        val items = (overviewState as? OverviewState.Success)?.digest?.items.orEmpty()
        val seenUrls = mutableMapOf<String, Int>()
        items.map { e ->
            val base = e.url.ifBlank { "top" }
            val dup = seenUrls.getOrPut(base) { 0 }
            seenUrls[base] = dup + 1
            "top-" + base + if (dup == 0) "" else "#$dup"
        }
    }
    var seenTopKeys by remember { mutableStateOf(setOf<String>()) }
    val freshTopKeys = remember(topKeys) {
        val known = seenTopKeys
        val fresh = if (known.isEmpty()) emptySet() else topKeys.toSet() - known
        seenTopKeys = topKeys.toSet()
        fresh
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = 2.dp,
            // 底部预留回顶浮块高度,滚到底部时周刊封底卡完整露出不遮挡
            bottom = 84.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        )
    ) {
        // ===== 总览段:AI 综述引文带 + 头版 Breaking 焦区 + 今日重点无框纸面流 =====
        when (overviewState) {
            is OverviewState.Loading -> {
                item(key = "hero_skeleton", contentType = "skeleton") {
                    EditorialLeadSkeleton()
                }
                item(key = "focus_head_skeleton", contentType = "focus-head") {
                    Spacer(Modifier.height(6.dp))
                    SectionHeader(
                        title = stringResource(R.string.today_focus_section),
                        showAccent = false,
                        large = true
                    )
                }
                items(count = 4, key = { "focus_skeleton_$it" }, contentType = { "skeleton" }) { idx ->
                    FocusRowSkeleton(showTopDivider = idx > 0)
                }
            }
            is OverviewState.NoData -> item(key = "overview_empty", contentType = "notice") {
                SectionNotice(
                    title = stringResource(R.string.overview_no_data_title),
                    message = stringResource(R.string.overview_no_data_subtitle),
                    actionLabel = stringResource(R.string.common_retry),
                    onAction = onRetryOverview
                )
            }
            is OverviewState.Error -> item(key = "overview_error", contentType = "notice") {
                SectionNotice(
                    title = stringResource(R.string.overview_load_failed),
                    message = overviewState.message,
                    actionLabel = stringResource(R.string.common_retry),
                    onAction = onRetryOverview
                )
            }
            is OverviewState.Success -> {
                val digest = overviewState.digest
                if (digest.digest.isNotBlank()) {
                    item(key = "lead", contentType = "lead") {
                        OverviewLead(
                            digest = digest,
                            expanded = digestExpanded,
                            onToggleExpanded = onToggleDigest,
                            showEditionHeader = false
                        )
                    }
                }
                val indexedItems = digest.items.mapIndexed { idx, entry -> idx to entry }
                val breakingEntries = indexedItems.filter { it.second.breaking }
                val regularEntries = indexedItems.filterNot { it.second.breaking }

                // 头版 Breaking 焦区:2dp 墨黑刊线 + 首条大标题 + 次条紧凑副头条
                if (breakingEntries.isNotEmpty()) {
                    item(key = "breaking_editorial", contentType = "breaking-editorial") {
                        BreakingEditorialSection(
                            entries = breakingEntries.map { it.second },
                            readUrls = readUrls,
                            freshFlags = breakingEntries.map { (idx, _) -> topKeys[idx] in freshTopKeys },
                            onClickEntry = { entry ->
                                onOpenUrl(
                                    entry.url,
                                    entry.title,
                                    SummaryRepository.titleOf(context, entry.source)
                                )
                            },
                            onLongClickEntry = { entry ->
                                onLongClickItem(
                                    entry.url,
                                    entry.title,
                                    SummaryRepository.titleOf(context, entry.source)
                                )
                            }
                        )
                    }
                }

                // 今日重点:无框纸面编排流 + 发丝线分隔 + 阅读进度 + 仅看未读轻筛选
                if (regularEntries.isNotEmpty()) {
                    val readCount = regularEntries.count { (_, e) ->
                        e.url.isNotBlank() && e.url in readUrls
                    }
                    val regularWithRank = regularEntries.mapIndexed { pos, pair ->
                        Triple(pos + 1, pair.first, pair.second)
                    }
                    val displayedEntries = if (unreadOnly) {
                        regularWithRank.filterNot { (_, _, e) -> e.url.isNotBlank() && e.url in readUrls }
                    } else {
                        regularWithRank
                    }
                    item(key = "focus_head", contentType = "section-head") {
                        Spacer(Modifier.height(6.dp))
                        SectionHeader(
                            title = stringResource(R.string.today_focus_section),
                            showAccent = false,
                            large = true,
                            trailing = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.today_focus_progress,
                                            readCount,
                                            regularEntries.size
                                        ),
                                        style = AppText.caption,
                                        color = cs.onSurfaceVariant
                                    )
                                    val filterShape = MaterialTheme.shapes.extraSmall
                                    Text(
                                        text = stringResource(R.string.today_focus_unread_only),
                                        style = AppText.caption,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (unreadOnly) cs.surface else cs.onSurfaceVariant,
                                        modifier = Modifier
                                            .clip(filterShape)
                                            .background(if (unreadOnly) cs.onSurface else cs.surface)
                                            .then(
                                                if (unreadOnly) Modifier
                                                else Modifier.border(1.dp, cs.outlineVariant, filterShape)
                                            )
                                            .clickable { unreadOnly = !unreadOnly }
                                            .padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        )
                    }
                    if (displayedEntries.isEmpty()) {
                        item(key = "focus_all_read", contentType = "focus-empty") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 6.dp)
                                    .clip(MaterialTheme.shapes.small)
                                    .background(cs.surfaceContainerLow)
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.today_focus_all_read_title),
                                    style = AppText.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = stringResource(R.string.today_focus_show_all),
                                    style = AppText.caption,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary,
                                    modifier = Modifier
                                        .clip(MaterialTheme.shapes.extraSmall)
                                        .clickable { unreadOnly = false }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = displayedEntries,
                            key = { _, (_, origIdx, _) -> topKeys[origIdx] },
                            contentType = { _, _ -> "focus-row" }
                        ) { pos, (displayRank, origIdx, entry) ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                TopEntryRow(
                                    rank = displayRank,
                                    entry = entry,
                                    isRead = entry.url in readUrls,
                                    isFresh = topKeys[origIdx] in freshTopKeys,
                                    onClick = {
                                        onOpenUrl(
                                            entry.url,
                                            entry.title,
                                            SummaryRepository.titleOf(context, entry.source)
                                        )
                                    },
                                    onLongClick = {
                                        onLongClickItem(
                                            entry.url,
                                            entry.title,
                                            SummaryRepository.titleOf(context, entry.source)
                                        )
                                    }
                                )
                                if (pos < displayedEntries.lastIndex) {
                                    HairlineDivider(startIndent = 18.dp, endIndent = 18.dp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // ===== 分源速览段与 AI 周刊:总览首屏骨架态不提前露出,避免数据到位后把底部顶飞抖动 =====
        if (overviewState !is OverviewState.Loading) {
            item(key = "sources_head", contentType = "section-head") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .height(2.dp)
                            .background(cs.onSurface)
                    )
                    SectionHeader(
                        title = stringResource(R.string.today_sources_section),
                        showAccent = false,
                        large = true,
                        trailing = {
                            Text(
                                text = pluralStringResource(
                                    R.plurals.today_sources_all,
                                    sourceKeys.size,
                                    sourceKeys.size
                                ) + " ›",
                                style = AppText.caption,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.primary,
                                modifier = Modifier
                                    .clip(MaterialTheme.shapes.extraSmall)
                                    .clickable(onClick = onOpenSources)
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                    )
                }
            }
            item(key = "sources_switcher", contentType = "sources-switcher") {
                SourceDeckSwitcher(
                    sourceKeys = sourceKeys,
                    sourceStates = sourceStates,
                    readUrls = readUrls,
                    seen = seen,
                    onSeen = onSeen,
                    onOpenSheetOrSource = { key ->
                        val content = (sourceStates[key] as? UiState.Success)?.data?.content
                        val openInSheet = when (content) {
                            is SummaryContent.Structured -> content.items.isNotEmpty()
                            is SummaryContent.Plain -> content.text.lines().any { it.isNotBlank() }
                            else -> false
                        }
                        if (openInSheet) onOpenSourceSheet(key) else onOpenSource(key)
                    },
                    onRetry = onRetrySource,
                    onOpenUrl = onOpenUrl
                )
            }

            // ===== 本周 AI 周刊封底反色墨卡(最新一期就绪时展示) =====
            if (weeklyDigest != null) {
                item(key = "weekly_banner", contentType = "weekly-banner") {
                    WeeklyBannerCard(
                        weekly = weeklyDigest,
                        onClick = onOpenWeekly
                    )
                }
            }
        }
    }
}

/**
 * 本周 AI 周刊封底反色墨卡 —— 采用 inverseSurface / inverseOnSurface 在暖纸白底部压住重心,
 * 营造杂志周末特刊的封底仪式感,点击进入周刊页。
 */
@Composable
private fun WeeklyBannerCard(
    weekly: WeeklyDigest,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val preview = weekly.digest.ifBlank {
        weekly.sections.firstOrNull()?.title.orEmpty()
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 6.dp)
            .clip(MaterialTheme.shapes.small)
            .background(cs.inverseSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.weekly_page_title) +
                    " · " +
                    stringResource(R.string.weekly_issue_label, weekly.issueNo),
                style = AppText.caption,
                fontWeight = FontWeight.Bold,
                color = cs.inversePrimary,
                letterSpacing = TrackingWide,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.weekly_entry_range, weekly.weekStart, weekly.weekEnd) + " ›",
                style = AppText.caption,
                color = cs.inverseOnSurface.copy(alpha = AppAlpha.barOverlay),
                maxLines = 1
            )
        }
        if (preview.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = preview,
                style = AppText.titleCompact,
                fontWeight = FontWeight.SemiBold,
                color = cs.inverseOnSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 回顶按钮出现阈值:滚过综述与头版区域后显示。 */
private const val SHOW_BACK_TO_TOP_FROM_INDEX = 3

/** 与新版左红线社论引文带同构的综述骨架。 */
@Composable
private fun EditorialLeadSkeleton() {
    val cs = MaterialTheme.colorScheme
    ShimmerHost {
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
                    .background(cs.outlineVariant)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                ShimmerBox(modifier = Modifier.size(84.dp, 10.dp), cornerRadius = 4.dp)
                Spacer(Modifier.height(10.dp))
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.96f).height(13.dp))
                Spacer(Modifier.height(7.dp))
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.88f).height(13.dp))
                Spacer(Modifier.height(7.dp))
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.62f).height(13.dp))
            }
        }
    }
}

/** 与无框纸面流 [TopEntryRow] 同构的骨架行:眉行占位 + 2 行标题 + 2 行短评。 */
@Composable
private fun FocusRowSkeleton(showTopDivider: Boolean) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (showTopDivider) {
            HairlineDivider(startIndent = 18.dp, endIndent = 18.dp)
        }
        ShimmerHost {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    ShimmerBox(modifier = Modifier.size(116.dp, 10.dp), cornerRadius = 4.dp)
                    ShimmerBox(modifier = Modifier.size(72.dp, 10.dp), cornerRadius = 4.dp)
                }
                Spacer(Modifier.height(8.dp))
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.94f).height(15.dp))
                Spacer(Modifier.height(6.dp))
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.68f).height(15.dp))
                Spacer(Modifier.height(8.dp))
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.92f).height(11.dp))
                Spacer(Modifier.height(5.dp))
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.74f).height(11.dp))
            }
        }
    }
}
