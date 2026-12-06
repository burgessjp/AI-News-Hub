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
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.contentDescription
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
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.anim.sharedSearchBounds
import com.peng.ainewshub.ui.components.AppBottomSheet
import com.peng.ainewshub.ui.components.AppCard
import com.peng.ainewshub.ui.components.AppClickableCard
import com.peng.ainewshub.ui.components.BrandWordmark
import com.peng.ainewshub.ui.components.FloatingBlock
import com.peng.ainewshub.ui.components.FloatingBlockCell
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.components.SectionHeader
import com.peng.ainewshub.ui.components.ShimmerBox
import com.peng.ainewshub.ui.components.ShimmerHost
import com.peng.ainewshub.ui.components.copyToClipboard
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.components.rememberReadUrls
import com.peng.ainewshub.ui.summary.hasUnseenDigest
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.webview.cleanShareUrl
import com.peng.ainewshub.ui.weekly.WeeklyViewModel
import kotlinx.coroutines.launch

/**
 * 「今天」根页(唯一根页)—— 现代编辑杂志风。
 *
 * 结构自上而下:
 *  1. 精简报头:左置品牌字标 + 刊期副标,右置「搜索」「更多」图标按钮;
 *  2. AI 今日综述轻卡片(折叠 3 行,可展开);
 *  3. 「今日头条」Breaking 专属焦卡片(单条通栏,≥2 条吸附横滑轮播);
 *  4. 「今日重点」按条独立轻卡片(含阅读进度 + 仅看未读轻筛选);
 *  5. 「分源速览」吸附式横向轮播卡片 ×8(每卡 3 条双行预览,点开弹 [SourceListSheet],区块头可直达全部源);
 *  6. 本周 AI 周刊杂志卡片(最新一期就绪时渲染)。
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
    onAddReadLater: ((url: String, title: String, source: String) -> Unit)? = null,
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
    var longPressedItem by remember { mutableStateOf<Triple<String, String, String>?>(null) }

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
                        haptics.confirm()
                        longPressedItem = Triple(url, title, source)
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
            // 阴影余量(12dp)留在 AnimatedVisibility 内部,避免 fadeIn/fadeOut 离屏合成时把 4dp 圆形投影裁成矩形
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
                    haptics.confirm()
                    longPressedItem = Triple(url, title, source)
                },
                onOpenFullList = { onOpenSource(key) }
            )
        }
    }

    // 信息流长按轻量动作弹层（加入稍后读 / 复制链接）
    longPressedItem?.let { (url, title, source) ->
        FeedItemQuickActionSheet(
            title = title,
            onDismiss = { longPressedItem = null },
            onAddReadLater = onAddReadLater?.let { add ->
                {
                    longPressedItem = null
                    add(url, title, source)
                }
            },
            onCopyLink = {
                longPressedItem = null
                copyToClipboard(context, cleanShareUrl(url))
                UiToasts.show(context.getString(R.string.feed_toast_link_copied))
            }
        )
    }
}

/**
 * 信息流条目长按轻量动作弹层：仅提供「加入稍后读」与「复制链接」两个高频动作。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedItemQuickActionSheet(
    title: String,
    onDismiss: () -> Unit,
    onAddReadLater: (() -> Unit)?,
    onCopyLink: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    AppBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            if (title.isNotBlank()) {
                Text(
                    text = title,
                    style = AppText.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                )
                Spacer(Modifier.height(4.dp))
            }
            if (onAddReadLater != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onAddReadLater)
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.feed_menu_add_read_later),
                        style = AppText.body,
                        color = cs.onSurface
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onCopyLink)
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.feed_menu_copy_link),
                    style = AppText.body,
                    color = cs.onSurface
                )
            }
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
 * 首页杂志主体:综述卡片 → Breaking 头条焦卡片 → 今日重点分组卡 → 分源横向轮播 → 周刊卡 → 落款。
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
    val breakingRowState = rememberLazyListState()
    val deckState = rememberLazyListState()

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
            top = 4.dp,
            // 底部预留回顶浮块高度,滚到底部时周刊卡片完整露出不遮挡
            bottom = 84.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        )
    ) {
        // ===== 总览段:AI 综述卡 + Breaking 头条卡 + 今日重点分组卡 =====
        when (overviewState) {
            is OverviewState.Loading -> {
                item(key = "hero_skeleton", contentType = "skeleton") {
                    AppCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        ShimmerHost {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                ShimmerBox(modifier = Modifier.size(84.dp, 10.dp), cornerRadius = 4.dp)
                                Spacer(Modifier.height(12.dp))
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.95f).height(12.dp))
                                Spacer(Modifier.height(6.dp))
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.88f).height(12.dp))
                                Spacer(Modifier.height(6.dp))
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.62f).height(12.dp))
                            }
                        }
                    }
                }
                item(key = "focus_head_skeleton", contentType = "focus-head") {
                    Spacer(Modifier.height(6.dp))
                    SectionHeader(
                        title = stringResource(R.string.today_focus_section),
                        large = true
                    )
                }
                items(count = 4, key = { "focus_skeleton_$it" }, contentType = { "skeleton" }) {
                    FocusCardSkeleton()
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

                // Breaking 头条区块:单条通栏焦卡片;2 条及以上改为吸附式横向轮播,避免挤压首屏
                if (breakingEntries.isNotEmpty()) {
                    item(key = "breaking_head", contentType = "section-head") {
                        SectionHeader(
                            title = stringResource(R.string.today_breaking_section),
                            large = true
                        )
                    }
                    if (breakingEntries.size == 1) {
                        val (idx, entry) = breakingEntries.first()
                        item(
                            key = "breaking-${topKeys[idx]}",
                            contentType = "breaking-card"
                        ) {
                            BreakingHeroCard(
                                entry = entry,
                                isRead = entry.url in readUrls,
                                isFresh = topKeys[idx] in freshTopKeys,
                                onClick = {
                                    onOpenUrl(entry.url, entry.title, SummaryRepository.titleOf(context, entry.source))
                                },
                                onLongClick = {
                                    onLongClickItem(
                                        entry.url,
                                        entry.title,
                                        SummaryRepository.titleOf(context, entry.source)
                                    )
                                },
                                modifier = Modifier.animateItem()
                            )
                        }
                    } else {
                        item(key = "breaking_carousel", contentType = "breaking-carousel") {
                            LazyRow(
                                state = breakingRowState,
                                flingBehavior = rememberSnapFlingBehavior(lazyListState = breakingRowState),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                itemsIndexed(
                                    items = breakingEntries,
                                    key = { _, (idx, _) -> "breaking-${topKeys[idx]}" },
                                    contentType = { _, _ -> "breaking-card" }
                                ) { pos, (idx, entry) ->
                                    BreakingHeroCard(
                                        entry = entry,
                                        isRead = entry.url in readUrls,
                                        isFresh = topKeys[idx] in freshTopKeys,
                                        positionLabel = "${pos + 1}/${breakingEntries.size}",
                                        cardPadding = PaddingValues(0.dp),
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
                                        },
                                        modifier = Modifier.width(312.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 今日重点:按条独立轻卡片懒加载 + 阅读进度 + 仅看未读轻筛选
                if (regularEntries.isNotEmpty()) {
                    val readCount = regularEntries.count { (_, e) ->
                        e.url.isNotBlank() && e.url in readUrls
                    }
                    // 保留在今日重点内的连续编号(1..N),避免 Breaking 拆出导致首条从 3 起跳
                    val regularWithRank = regularEntries.mapIndexed { pos, pair -> Triple(pos + 1, pair.first, pair.second) }
                    val displayedEntries = if (unreadOnly) {
                        regularWithRank.filterNot { (_, _, e) -> e.url.isNotBlank() && e.url in readUrls }
                    } else {
                        regularWithRank
                    }
                    item(key = "focus_head", contentType = "section-head") {
                        Spacer(Modifier.height(6.dp))
                        SectionHeader(
                            title = stringResource(R.string.today_focus_section),
                            large = true,
                            trailing = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                                    Text(
                                        text = stringResource(R.string.today_focus_unread_only),
                                        style = AppText.bodySmall,
                                        fontWeight = if (unreadOnly) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (unreadOnly) cs.onPrimary else cs.onSurfaceVariant,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (unreadOnly) cs.primary else cs.surfaceContainerHigh)
                                            .clickable { unreadOnly = !unreadOnly }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        )
                    }
                    if (displayedEntries.isEmpty()) {
                        item(key = "focus_all_read", contentType = "focus-empty") {
                            AppCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.today_focus_all_read_title),
                                        style = AppText.bodySmall,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = stringResource(R.string.today_focus_show_all),
                                        style = AppText.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = cs.primary,
                                        modifier = Modifier
                                            .clip(MaterialTheme.shapes.small)
                                            .clickable { unreadOnly = false }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        items(
                            items = displayedEntries,
                            key = { (_, origIdx, _) -> topKeys[origIdx] },
                            contentType = { "focus-row" }
                        ) { (displayRank, origIdx, entry) ->
                            AppCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .animateItem()
                            ) {
                                TopEntryRow(
                                    rank = displayRank,
                                    entry = entry,
                                    isRead = entry.url in readUrls,
                                    isFresh = topKeys[origIdx] in freshTopKeys,
                                    horizontalPadding = 14.dp,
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
                            }
                        }
                    }
                }
            }
        }

        // ===== 分源速览段与 AI 周刊:总览首屏骨架态不提前露出,避免数据到位后把底部顶飞抖动 =====
        if (overviewState !is OverviewState.Loading) {
            item(key = "sources_head", contentType = "section-head") {
                Spacer(Modifier.height(10.dp))
                SectionHeader(
                    title = stringResource(R.string.today_sources_section),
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
                                .clip(MaterialTheme.shapes.small)
                                .clickable(onClick = onOpenSources)
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                )
            }
            item(key = "sources_deck", contentType = "sources-deck") {
                LazyRow(
                    state = deckState,
                    flingBehavior = rememberSnapFlingBehavior(lazyListState = deckState),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(
                        items = sourceKeys,
                        key = { "deck-$it" },
                        contentType = { "source-card" }
                    ) { key ->
                        val state = sourceStates[key] ?: UiState.Loading
                        // 卡片进入视口即写入该源当前指纹(未读圆点熄灭)
                        val fingerprint = (state as? UiState.Success)?.data?.fetchedAtMs
                        if (fingerprint != null && seen[key] != fingerprint) {
                            LaunchedEffect(key, fingerprint) { onSeen(key, fingerprint) }
                        }
                        SourcePreviewCard(
                            source = key,
                            state = state,
                            hasUnseen = hasUnseenDigest(state, seen[key]),
                            readUrls = readUrls,
                            onOpen = {
                                val content = (state as? UiState.Success)?.data?.content
                                val openInSheet = when (content) {
                                    is SummaryContent.Structured -> content.items.isNotEmpty()
                                    is SummaryContent.Plain -> content.text.lines().any { it.isNotBlank() }
                                    else -> false
                                }
                                if (openInSheet) onOpenSourceSheet(key) else onOpenSource(key)
                            },
                            onRetry = { onRetrySource(key) },
                            onOpenUrl = onOpenUrl
                        )
                    }
                }
            }

            // ===== 本周 AI 周刊杂志横幅卡(最新一期就绪时展示) =====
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
 * 本周 AI 周刊杂志卡片 —— 替代旧版报头角落小字,展示期号/周期与综述预览,点击进入周刊页。
 */
@Composable
private fun WeeklyBannerCard(
    weekly: WeeklyDigest,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val preview = weekly.digest.ifBlank {
        weekly.sections.firstOrNull()?.title.orEmpty()
    }
    AppClickableCard(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.weekly_page_title),
                        style = AppText.caption,
                        fontWeight = FontWeight.Bold,
                        color = cs.primary,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.extraSmall)
                            .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    Text(
                        text = stringResource(R.string.weekly_issue_label, weekly.issueNo) +
                            " · " +
                            stringResource(R.string.weekly_entry_range, weekly.weekStart, weekly.weekEnd),
                        style = AppText.caption,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (preview.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = preview,
                        style = AppText.bodySmall,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "›",
                style = MaterialTheme.typography.titleLarge,
                color = cs.primary
            )
        }
    }
}

/** 回顶按钮出现阈值:滚过综述与头条区域后显示。 */
private const val SHOW_BACK_TO_TOP_FROM_INDEX = 3

/** 与「今日重点」真实卡片同构的骨架卡:序号槽 + 2 行标题 + 2 行短评 + 底行源与指标占位。 */
@Composable
private fun FocusCardSkeleton() {
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        ShimmerHost {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                ShimmerBox(modifier = Modifier.size(20.dp, 18.dp), cornerRadius = 4.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.92f).height(14.dp))
                    Spacer(Modifier.height(6.dp))
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.68f).height(14.dp))
                    Spacer(Modifier.height(10.dp))
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.96f).height(11.dp))
                    Spacer(Modifier.height(5.dp))
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.78f).height(11.dp))
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        ShimmerBox(modifier = Modifier.size(86.dp, 10.dp), cornerRadius = 4.dp)
                        ShimmerBox(modifier = Modifier.size(72.dp, 14.dp), cornerRadius = 4.dp)
                    }
                }
            }
        }
    }
}
