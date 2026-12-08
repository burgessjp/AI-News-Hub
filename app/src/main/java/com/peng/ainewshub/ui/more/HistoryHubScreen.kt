package com.peng.ainewshub.ui.more

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import com.peng.ainewshub.ui.components.AppBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.OverviewDigest
import com.peng.ainewshub.data.repo.SourceSummary
import com.peng.ainewshub.data.repo.SummaryContent
import com.peng.ainewshub.data.repo.SummaryRepository
import com.peng.ainewshub.ui.EmptyState
import com.peng.ainewshub.ui.ErrorState
import com.peng.ainewshub.ui.SummaryArchiveViewModel
import com.peng.ainewshub.ui.UiState
import com.peng.ainewshub.ui.components.AppCard
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.LocalFeedQuickAction
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.NewsCardSkeletonList
import com.peng.ainewshub.ui.components.SectionHeader
import com.peng.ainewshub.ui.components.archiveDateLabel
import com.peng.ainewshub.ui.components.rememberReadUrls
import com.peng.ainewshub.ui.overview.BreakingHeroCard
import com.peng.ainewshub.ui.overview.OverviewArchiveViewModel
import com.peng.ainewshub.ui.overview.OverviewFooter
import com.peng.ainewshub.ui.overview.OverviewLead
import com.peng.ainewshub.ui.overview.SourceListSheet
import com.peng.ainewshub.ui.overview.SourcePreviewCard
import com.peng.ainewshub.ui.overview.TopEntryRow
import com.peng.ainewshub.ui.theme.AppText
import kotlinx.coroutines.launch

/**
 * 「过刊」页 —— 报纸合订本式的历史回看:顶部刊期条选一天,下方同页渲染
 * 「那天的日报」(综述 Hero + 当日重点 Top10 + 分源摘要区块),与「今天」页
 * 同构渲染(共享 OverviewLead / TopEntryRow / 分源区块组件)。
 *
 * 原三段式 hub(总览/摘要/热词分段 + 空壳日期索引页)已废弃:那是流水线产物
 * 视角,回看者的心智是「翻某一天的报纸」,不是按产物类型分三次进。
 *
 * 数据/状态:
 *  - 日期全集 = `overview_history` 索引键(90 天,流水线逐日恒写,最全);
 *  - 分源摘要受 `history` 索引窗口限制(仅保留 31 天):选中日不在窗口内时
 *    分源区块整段不渲染,以一行注记说明(总览不受影响);
 *  - VM 均为单实例宿主(非按日期隔离):换日期经 [OverviewArchiveViewModel.retryDigest]
 *    强制重载 + [SummaryArchiveViewModel.clearDate] 清守卫后重拉;
 *  - [listState] 由 AiNewsHubApp 按 Page 值上提持有,换日期滚回顶部。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryHubScreen(
    onBack: () -> Unit,
    onOpenUrl: (url: String, title: String, source: String) -> Unit,
    listState: LazyListState
) {
    val context = LocalContext.current
    // 日期索引(页面级,一次拉取)
    val listVm: OverviewArchiveViewModel = viewModel()
    val datesState by listVm.dates.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { listVm.loadDates() }
    val dates = (datesState as? UiState.Success)?.data.orEmpty()

    // 分源摘要窗口(31 天键集,页面级一次拉取;失败/未到位视为窗口未知)
    val summaryListVm: SummaryArchiveViewModel = viewModel()
    val summaryDatesState by summaryListVm.dates.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { summaryListVm.loadDates() }
    val summaryWindow = (summaryDatesState as? UiState.Success)?.data?.map { it.first }?.toSet()

    // 选中日期:dates 首次到位落最新一天;rememberSaveable 跨进程恢复。
    // 日期翻页走 HorizontalPager(左右滑动换刊),页码 settle 后驱动选中与加载;
    // 刊期条点选 = animateScrollToPage,「更多日期」弹层 = scrollToPage 直达
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { dates.size })
    var selectedDate by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(dates) {
        if (dates.isEmpty()) return@LaunchedEffect
        val existingIdx = selectedDate?.let { dates.indexOf(it) } ?: -1
        if (existingIdx >= 0) {
            // 返回恢复/配置重建后先将 pager 对齐到已保存日期,避免 settledPage=0 覆盖 selectedDate
            if (pagerState.currentPage != existingIdx) pagerState.scrollToPage(existingIdx)
        } else {
            selectedDate = dates.first()
        }
    }
    LaunchedEffect(pagerState, dates) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            dates.getOrNull(page)?.let { if (it != selectedDate) selectedDate = it }
        }
    }
    val date = selectedDate

    // 当日两路:单实例 VM;仅真实切换日期时回顶并重载,从文章页返回同一日期保留滚动位置
    val overviewVm: OverviewArchiveViewModel = viewModel()
    val summaryVm: SummaryArchiveViewModel = viewModel()
    val digestState by overviewVm.digest.collectAsStateWithLifecycle()
    val summaryStates by summaryVm.dateStates.collectAsStateWithLifecycle()
    var lastLoadedDate by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(date) {
        if (date == null) return@LaunchedEffect
        val sameDate = lastLoadedDate == date
        lastLoadedDate = date
        if (!sameDate) {
            listState.scrollToItem(0)
            overviewVm.retryDigest(date)
            summaryVm.clearDate()
            summaryVm.loadDate(date)
        } else {
            if (digestState !is UiState.Success) overviewVm.retryDigest(date)
            if (summaryStates.isEmpty()) summaryVm.loadDate(date)
        }
    }

    // 更多日期弹层(90 天全集;刊期条只直选近期)
    var showAllDates by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.history_hub_title),
                subtitle = date?.let { archiveDateLabel(context, it) },
                titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                navigationIcon = { TopBarBackButton(onClick = onBack) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (val s = datesState) {
                is UiState.Loading -> NewsCardSkeletonList(count = 6)
                is UiState.Error -> ErrorState(
                    message = s.message,
                    title = stringResource(R.string.overview_archive_load_failed),
                    onRetry = { listVm.loadDates() }
                )
                is UiState.Success -> {
                    if (dates.isEmpty()) {
                        EmptyState(
                            title = stringResource(R.string.overview_archive_empty_title),
                            subtitle = stringResource(R.string.overview_archive_empty_subtitle)
                        )
                    } else {
                        // 刊期条:近期日期直选 + 尾部「更多」进全量日期弹层
                        IssueStrip(
                            dates = dates,
                            selected = date,
                            onSelect = { d ->
                                scope.launch { pagerState.animateScrollToPage(dates.indexOf(d)) }
                            },
                            onMore = { showAllDates = true }
                        )
                        // 日期翻页器:禁用外层横向手势(userScrollEnabled = false),避免与内层
                        // 「分源速览」横向 LazyRow 抢手势冲突;统一由刊期条与更多日期弹层切刊
                        HorizontalPager(
                            state = pagerState,
                            userScrollEnabled = false,
                            modifier = Modifier.fillMaxSize()
                        ) { page ->
                            val pageDate = dates.getOrNull(page)
                            if (pageDate != null && pageDate == date) {
                                IssueDayContent(
                                    digestState = digestState,
                                    summaryStates = summaryStates,
                                    // 窗口已知且不含选中日 → 分源段不渲染,给注记
                                    summaryAvailable = summaryWindow?.contains(date) == true,
                                    summaryWindowKnown = summaryWindow != null,
                                    listState = listState,
                                    onRetryDigest = { overviewVm.retryDigest(date) },
                                    onRetrySource = { summaryVm.retrySource(date, it) },
                                    onOpenUrl = onOpenUrl
                                )
                            } else {
                                NewsCardSkeletonList(count = 6)
                            }
                        }
                    }
                }
            }
        }
    }

    // 全量日期弹层:行 = 相对日期 + 周几(同刊期条词条),选中日高亮
    if (showAllDates) {
        AppBottomSheet(onDismissRequest = { showAllDates = false }) {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item(key = "title") {
                    Text(
                        text = stringResource(R.string.history_hub_pick_date),
                        style = AppText.titleSection,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                }
                itemsIndexed(dates, key = { _, d -> d }) { _, d ->
                    val selected = d == date
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable {
                                scope.launch { pagerState.scrollToPage(dates.indexOf(d)) }
                                showAllDates = false
                            }
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = archiveDateLabel(context, d),
                            style = AppText.body,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (selected) {
                            Text(
                                text = "✓",
                                style = AppText.body,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 刊期条直选的近期日期数,余量经「更多」弹层触达(90 天全集)。 */
private const val STRIP_DATES = 14

/**
 * 刊期条 —— 水平日期 chips(相对日期词条,选中 primary 实底,同关注词 chip 语言)
 * + 尾部「更多日期」入口。选即切,下方日报原地换刊。
 */
@Composable
private fun IssueStrip(
    dates: List<String>,
    selected: String?,
    onSelect: (String) -> Unit,
    onMore: () -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        itemsIndexed(dates.take(STRIP_DATES), key = { _, d -> d }) { _, d ->
            val isSelected = d == selected
            Text(
                text = archiveDateLabel(context, d),
                style = AppText.bodySmall,
                fontWeight = if (isSelected) FontWeight.SemiBold else null,
                color = if (isSelected) cs.onPrimary else cs.onSurfaceVariant,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (isSelected) cs.primary else cs.surfaceContainerHigh)
                    .clickable { onSelect(d) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
        item(key = "more") {
            Text(
                text = stringResource(R.string.history_hub_more_dates) + " ›",
                style = AppText.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = cs.primary,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(cs.surfaceContainerHigh)
                    .clickable(onClick = onMore)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}

/**
 * 当日日报主体 —— 单 LazyColumn 自上而下:综述 Hero → 「当日重点」Top10 →
 * 总览页脚 → 分源摘要区块 ×8(窗口外整段不渲染)。
 * 与「今天」页同构(共享渲染件),差异:无下拉刷新、无关注行、区块头「新内容」
 * 圆点恒灭(回看无未读语义)、条目点击 source 标签取归档源名。
 */
@Composable
private fun IssueDayContent(
    digestState: UiState<OverviewDigest>,
    summaryStates: Map<String, UiState<SourceSummary>>,
    summaryAvailable: Boolean,
    summaryWindowKnown: Boolean,
    listState: LazyListState,
    onRetryDigest: () -> Unit,
    onRetrySource: (String) -> Unit,
    onOpenUrl: (url: String, title: String, source: String) -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val readUrls = rememberReadUrls()
    val onQuickAction = LocalFeedQuickAction.current
    // 当日某源全量摘要弹层(null = 关闭)
    var sheetSource by rememberSaveable { mutableStateOf<String?>(null) }

    // Top10 稳定 key:url 优先,重复/空 url 以出现序号消歧保证唯一
    val topItems = (digestState as? UiState.Success)?.data?.items.orEmpty()
    val topKeys = remember(topItems) {
        val seen = mutableMapOf<String, Int>()
        topItems.map { e ->
            val base = e.url.ifBlank { "top" }
            val dup = seen.getOrPut(base) { 0 }
            seen[base] = dup + 1
            "top-" + base + if (dup == 0) "" else "#$dup"
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)
    ) {
        // ===== 总览段:综述卡片 + Breaking 头条卡 + 当日重点分组卡 =====
        when (val s = digestState) {
            is UiState.Loading -> item(key = "digest-skeleton", contentType = "skeleton") {
                NewsCardSkeletonList(count = 6)
            }
            is UiState.Error -> item(key = "digest-error", contentType = "notice") {
                ErrorState(
                    message = s.message,
                    title = stringResource(R.string.overview_archive_load_failed),
                    onRetry = onRetryDigest
                )
            }
            is UiState.Success -> {
                val digest = s.data
                if (digest.dataFetchedAt > 0 || digest.digest.isNotBlank()) {
                    item(key = "lead", contentType = "lead") { OverviewLead(digest = digest) }
                }
                val indexedItems = digest.items.mapIndexed { idx, entry -> idx to entry }
                val breakingEntries = indexedItems.filter { it.second.breaking }
                val regularEntries = indexedItems.filterNot { it.second.breaking }

                if (breakingEntries.isNotEmpty()) {
                    item(key = "breaking_head", contentType = "section-head") {
                        SectionHeader(
                            title = stringResource(R.string.today_breaking_section),
                            large = true
                        )
                    }
                    items(
                        items = breakingEntries,
                        key = { (idx, _) -> "breaking-${topKeys[idx]}" },
                        contentType = { "breaking-card" }
                    ) { (_, entry) ->
                        BreakingHeroCard(
                            entry = entry,
                            isRead = entry.url in readUrls,
                            onClick = {
                                onOpenUrl(entry.url, entry.title, SummaryRepository.titleOf(context, entry.source))
                            },
                            onLongClick = onQuickAction?.let { act ->
                                { act(entry.url, entry.title, SummaryRepository.titleOf(context, entry.source)) }
                            }
                        )
                    }
                }

                if (regularEntries.isNotEmpty()) {
                    item(key = "focus_head", contentType = "focus-head") {
                        Spacer(Modifier.height(6.dp))
                        SectionHeader(title = stringResource(R.string.history_hub_focus_section), large = true)
                    }
                    itemsIndexed(
                        items = regularEntries,
                        key = { _, (origIdx, _) -> "hist-focus-${topKeys[origIdx]}" },
                        contentType = { _, _ -> "focus-card" }
                    ) { pos, (_, entry) ->
                        AppCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 5.dp)
                        ) {
                            TopEntryRow(
                                rank = pos + 1,
                                entry = entry,
                                isRead = entry.url in readUrls,
                                horizontalPadding = 14.dp,
                                onClick = {
                                    onOpenUrl(
                                        entry.url,
                                        entry.title,
                                        SummaryRepository.titleOf(context, entry.source)
                                    )
                                },
                                onLongClick = onQuickAction?.let { act ->
                                    {
                                        act(
                                            entry.url,
                                            entry.title,
                                            SummaryRepository.titleOf(context, entry.source)
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        // ===== 分源速览段(横向轮播,对齐今天页):仅当该日在 31 天摘要归档窗口内 =====
        if (summaryAvailable) {
            item(key = "sources_head", contentType = "section-head") {
                Spacer(Modifier.height(10.dp))
                SectionHeader(
                    title = stringResource(R.string.today_sources_section),
                    large = true
                )
            }
            item(key = "sources_deck", contentType = "sources-deck") {
                val deckState = rememberLazyListState()
                LazyRow(
                    state = deckState,
                    flingBehavior = rememberSnapFlingBehavior(lazyListState = deckState),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(
                        items = SummaryRepository.SOURCE_KEYS,
                        key = { "hist-deck-$it" },
                        contentType = { "source-card" }
                    ) { key ->
                        val state = summaryStates[key] ?: UiState.Loading
                        SourcePreviewCard(
                            source = key,
                            state = state,
                            hasUnseen = false,
                            readUrls = readUrls,
                            showFullListAction = false,
                            onOpen = {
                                val content = (state as? UiState.Success)?.data?.content
                                val hasItems = when (content) {
                                    is SummaryContent.Structured -> content.items.isNotEmpty()
                                    is SummaryContent.Plain -> content.text.lines().any { it.isNotBlank() }
                                    else -> false
                                }
                                if (hasItems) sheetSource = key
                            },
                            onRetry = { onRetrySource(key) },
                            onOpenUrl = onOpenUrl
                        )
                    }
                }
            }
        } else if (summaryWindowKnown) {
            // 窗口已知、该日不在 31 天摘要归档内:总览照常,分源段以一行注记说明
            item(key = "summary-window-note", contentType = "notice") {
                Text(
                    text = stringResource(R.string.history_hub_summary_window),
                    style = AppText.caption,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                )
            }
        }

        // ===== 页脚:该日生成时刻 / 基于源数 / 缺源标注 =====
        val digest = (digestState as? UiState.Success)?.data
        if (digest != null) {
            item(key = "footer", contentType = "footer") {
                Spacer(Modifier.height(10.dp))
                OverviewFooter(digest = digest)
            }
        }
    }

    // 当日分源全量弹层
    sheetSource?.let { key ->
        val content = (summaryStates[key] as? UiState.Success)?.data?.content
        if (content != null) {
            SourceListSheet(
                source = key,
                content = content,
                readUrls = readUrls,
                onDismiss = { sheetSource = null },
                onOpenUrl = onOpenUrl,
                onLongClickItem = onQuickAction
            )
        }
    }
}
