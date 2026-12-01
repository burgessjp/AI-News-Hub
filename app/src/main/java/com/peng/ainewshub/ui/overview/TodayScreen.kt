package com.peng.ainewshub.ui.overview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.SourceSummary
import com.peng.ainewshub.data.repo.SummaryContent
import com.peng.ainewshub.data.repo.SummaryRepository
import com.peng.ainewshub.ui.SectionNotice
import com.peng.ainewshub.ui.SummaryViewModel
import com.peng.ainewshub.ui.UiState
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.DoubleRule
import com.peng.ainewshub.ui.components.FloatingBlock
import com.peng.ainewshub.ui.components.FloatingBlockCell
import com.peng.ainewshub.ui.components.BrandWordmark
import com.peng.ainewshub.ui.components.RankRowSkeletonList
import com.peng.ainewshub.ui.components.SectionHeader
import com.peng.ainewshub.ui.components.ShimmerBox
import com.peng.ainewshub.ui.components.ShimmerHost
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.components.rememberReadUrls
import com.peng.ainewshub.ui.summary.hasUnseenDigest
import com.peng.ainewshub.ui.summary.sourceAccentOf
import com.peng.ainewshub.ui.weekly.WeeklyViewModel
import com.peng.ainewshub.ui.theme.AppText
import kotlinx.coroutines.launch

/**
 * 「今天」根页(唯一根页)—— 一份垂直日报(v1.4.0 合并原 总览 + 摘要 两个根 tab)。
 *
 * 单条滚动叙事:综述 Hero → 「今日重点」Top10 → 分源摘要区块 ×8(按用户
 * `source_order` 顺序,每源最多平铺 [SOURCE_SECTION_MAX_ITEMS] 条,余量经
 * 区块头「查看全部 N 条 ›」弹 [SourceListSheet] 呈现全量)→ 终章符(整份日报读完的完稿记号)。
 * 读完重点顺着往下扫完分源,不再横向切页 —— 「今天」页是日报导览,不是全量流。
 *
 * 渐进渲染:[OverviewViewModel](综述+Top10)与 [SummaryViewModel](8 源摘要)
 * 并存、互不阻塞 —— overview 先到先画 Hero+Top10,各源独立到位独立渲染(单源
 * 失败只影响自己的区块,总览失败不拖累分源、反之亦然)。下拉刷新刷全部。
 *
 * 分源区块头的「新内容未查看」语义(承自原摘要 chips 圆点):区块头进入视口即写入该源
 * 当前指纹(圆点熄灭,下一批重新亮起);「查看全部 ›」在摘要就绪且有条目时弹
 * [SourceListSheet](Loading/Error/摘要缺失仍进源完整列表二级页兜底)。
 * 条目行渲染复用 [com.peng.ainewshub.ui.summary.SummaryRender] 的富文本实现
 * (renderItemLine / 源强调色)。
 *
 * 报头(2026-11-29 去底栏):左耳「周刊」、右耳「更多」,左右各一个入口、字标恒居中;
 * 搜索在右下角浮动块(滚过约一屏后左侧长出「↑」回顶),热词并入搜索页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    onOpenUrl: (url: String, title: String, source: String) -> Unit,
    // 右下角浮动块「搜索」→ 本地搜索独立页(查设备内索引,覆盖本 App 浏览过的 8 源数据)
    onOpenSearch: () -> Unit = {},
    // 报头左耳「周刊」→ 周刊二级页(杂志式周度读物,期次条切换往期)
    onOpenWeekly: () -> Unit = {},
    // 报头右耳「更多」→ 更多二级页
    onOpenMore: () -> Unit = {},
    // 进源完整列表二级页(Loading/Error/摘要缺失时的兜底出口;更多页 → 信息源 hub 同往)
    onOpenSource: (String) -> Unit,
    // 列表状态由 AiNewsHubApp 上提持有:进二级页返回后保持滚动位置;浮动块「↑」也滚它
    listState: LazyListState,
    overviewVm: OverviewViewModel = viewModel(),
    summaryVm: SummaryViewModel = viewModel(),
    weeklyVm: WeeklyViewModel = viewModel()
) {
    val overviewState by overviewVm.state.collectAsStateWithLifecycle()
    val overviewRefreshing by overviewVm.isRefreshing.collectAsStateWithLifecycle()
    // 综述折叠态上提 VM:push 二级页(阅读原文)返回后保持展开/收起不回弹
    val digestExpanded by overviewVm.digestExpanded.collectAsStateWithLifecycle()
    val sourceStates by summaryVm.states.collectAsStateWithLifecycle()
    val summaryRefreshing by summaryVm.isRefreshing.collectAsStateWithLifecycle()
    val sourceKeys by summaryVm.sourceKeys.collectAsStateWithLifecycle()
    val seen by summaryVm.seen.collectAsStateWithLifecycle()
    // 周刊最新期(与周刊页共用单实例 VM):仅 Success 渲染入口行,首屏不为它等待
    val weeklyState by weeklyVm.latest.collectAsStateWithLifecycle()
    val weeklyDigest = (weeklyState as? UiState.Success)?.data
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val searchLabel = stringResource(R.string.common_search)
    // 浮动块「↑」格的出现时机:综述、节头与前三条滚出视口(首个可见项下标 ≥ 6,约一屏)
    val showBackToTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex >= SHOW_BACK_TO_TOP_FROM_INDEX }
    }
    // 分源「查看全部」弹层的源 key(null = 关闭;区块头点开)
    var sheetSource by rememberSaveable { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme

    Scaffold(
        containerColor = cs.surface,
        // 底缘贴屏(edge-to-edge,与 WebView 页同口径):底栏退场后列表一直铺到屏幕底边,
        // 手势条压在内容上;状态栏 inset 由报头自带的 statusBarsPadding 负责
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            // 纸墨日报报头:居中字标 + 左右动作位,报头下双细线
            // (线收敛后全 App 唯一的结构线)。日期/刊名/数据截至移入综述区标签行,
            // 报头不再承担日期副标题,与更多页报头同构,首屏少占一行。
            // 布局:三槽 Row(左动作 1f / 字标 intrinsic / 右动作 1f)—— 左右等权,
            // 字标恒居中;动作文案超长时在各自槽内截断,不会压到字标
            //(旧 Box 叠放三子节点各测各的,英文环境字标与右侧入口会重叠)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cs.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 左动作位:AI 周刊入口(与右侧动作同款文字按钮)。
                    // 周刊是每周一更的边车内容,最新一期未就绪(Loading/缺刊/错误)
                    // 时内容不渲染,但槽位恒占位 —— 字标居中不随入口显隐漂移
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (weeklyDigest != null) {
                            Text(
                                text = stringResource(R.string.weekly_entry_title),
                                style = AppText.caption,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clickable(onClick = onOpenWeekly)
                                    .padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)
                            )
                        }
                    }
                    BrandWordmark()
                    // 右动作位:「更多」(去底栏后报头只剩左右各一个入口;原此处的「热词」
                    // 并入搜索页、「搜索」移到右下角浮动块)。文字按钮(去图标):纯排版语言
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Text(
                            text = stringResource(R.string.tab_more),
                            style = AppText.caption,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier
                                .clickable(onClick = onOpenMore)
                                .padding(start = 12.dp, end = 18.dp, top = 12.dp, bottom = 12.dp)
                        )
                    }
                }
                DoubleRule()
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            PullToRefreshBox(
                // 任一 VM 在刷即亮指示器(overview + 8 源一起刷)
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
                    listState = listState,
                    onOpenUrl = onOpenUrl,
                    onRetryOverview = { overviewVm.load() },
                    onRetrySource = { summaryVm.retry(it) },
                    onSeen = { source, fingerprint -> summaryVm.markSeen(source, fingerprint) },
                    onOpenSource = onOpenSource,
                    onOpenSourceSheet = { sheetSource = it }
                )
            }

            // 右下角浮动块(去底栏后根页唯一的常驻操作件):搜索格常驻;回顶格滚过约一屏
            // 才长出,横向展开 / 收起。整块浮在导航栏 inset 之上,不压手势条
            FloatingBlock(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 18.dp, bottom = 24.dp)
            ) {
                AnimatedVisibility(
                    visible = showBackToTop,
                    // 从右缘展开:格与分隔线原地不动,遮罩向左生长(块整体右缘固定)
                    enter = expandHorizontally(
                        expandFrom = Alignment.End,
                        animationSpec = spring(stiffness = Motion.SPRING_STIFFNESS)
                    ) + fadeIn(tween(Motion.SHORT, easing = Motion.EmphasizedDecel)),
                    exit = shrinkHorizontally(
                        shrinkTowards = Alignment.End,
                        animationSpec = spring(stiffness = Motion.SPRING_STIFFNESS)
                    ) + fadeOut(tween(Motion.SHORT, easing = Motion.EmphasizedAccel))
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FloatingBlockCell(onClick = { scope.launch { listState.animateScrollToItem(0) } }) {
                            val backToTopLabel = stringResource(R.string.common_back_to_top)
                            Text(
                                text = "↑",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.semantics { contentDescription = backToTopLabel }
                            )
                        }
                        VerticalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.height(50.dp)
                        )
                    }
                }
                // 搜索格:用户选定的图标(根页唯一一枚图标);读屏文案经 contentDescription
                FloatingBlockCell(onClick = onOpenSearch) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = searchLabel,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // 分源「查看全部」弹层:区块头点开(仅 Success 且有条目才会置位,分流见
    // 区块头 onOpen;Loading/Error/摘要缺失仍走源完整列表二级页)
    sheetSource?.let { key ->
        val content = (sourceStates[key] as? UiState.Success)?.data?.content
        if (content != null) {
            SourceListSheet(
                source = key,
                content = content,
                readUrls = rememberReadUrls(),
                onDismiss = { sheetSource = null },
                onOpenUrl = onOpenUrl
            )
        }
    }
}

/**
 * 日报主体:单 LazyColumn 自上而下 = 总览段(Hero / 骨架 / 内嵌提示 + Top10)
 * → 分源摘要区块 ×8 → 终章符。各段状态独立分支,互不阻塞。
 *
 * 「今日重点」大节头与 8 个分源区块头走 stickyHeader 吸顶(报头正下方),
 * 交接为标准替换:下一个节头滚到时把当前吸顶头顶上去;吸顶头保持可点
 * (「查看全部」可直接弹层)。吸顶头传实底 surface 遮住底下滚过的内容。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TodayContent(
    overviewState: OverviewState,
    // 综述折叠态(宿主 VM 上提,跨二级页往返保持)
    digestExpanded: Boolean,
    onToggleDigest: (Boolean) -> Unit,
    sourceKeys: List<String>,
    sourceStates: Map<String, UiState<SourceSummary>>,
    seen: Map<String, Long>,
    listState: LazyListState,
    onOpenUrl: (String, String, String) -> Unit,
    onRetryOverview: () -> Unit,
    onRetrySource: (String) -> Unit,
    onSeen: (String, Long) -> Unit,
    onOpenSource: (String) -> Unit,
    // 分源区块头「查看全部」→ 全量弹层(弹层由 TodayScreen 层托管)
    onOpenSourceSheet: (String) -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    // 已读判定:打开过的条目(url 命中浏览历史)整行弱化
    val readUrls = rememberReadUrls()
    // Top10 稳定 key:url 优先(breaking 前移等排序变化时走 move 复用),
    // 重复/空 url 以出现序号消歧保证唯一(重复 key 会直接崩溃)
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
    // 新上榜即时确认:以上一轮见过的 key 集为基准,本轮新出现的 Top10 行闪一次
    // 报纸红淡底再褪去(首批数据不闪;同批次刷新 key 未变也不闪,与「已是最新
    // 批次」提示口径一致)。集合在 remember 计算内推进,重组不重放。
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
        // 末项可滚出手势条(今天页贴底渲染):常规留白 + 导航栏 inset
        contentPadding = PaddingValues(
            bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        )
    ) {
        // ===== 总览段:综述 Hero + 今日重点 Top10 =====
        when (overviewState) {
            is OverviewState.Loading -> {
                // Hero 骨架:与内容态同构(栏目名 + 正文行,无结构线),纸面 shimmer
                item(key = "hero_skeleton", contentType = "skeleton") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ShimmerHost {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    // 对齐真实 Hero 的 10/6:加载完成顶部不跳 4dp
                                    .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 6.dp)
                            ) {
                                ShimmerBox(modifier = Modifier.size(64.dp, 10.dp), cornerRadius = 4.dp)
                                Spacer(Modifier.height(10.dp))
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.95f).height(12.dp))
                                Spacer(Modifier.height(6.dp))
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.88f).height(12.dp))
                                Spacer(Modifier.height(6.dp))
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.6f).height(12.dp))
                                Spacer(Modifier.height(10.dp))
                                ShimmerBox(modifier = Modifier.size(110.dp, 9.dp), cornerRadius = 4.dp)
                            }
                        }
                    }
                }
                // 大节头用真实 SectionHeader 占位:标题文字已知,数据到位后不跳现
                stickyHeader(key = "focus_head", contentType = "focus-head") {
                    // 吸顶节头:实底 surface 遮住底下滚过的内容(SectionHeader 本身透明底)
                    SectionHeader(
                        title = stringResource(R.string.today_focus_section),
                        large = true,
                        modifier = Modifier.background(cs.surface)
                    )
                }
                // 行距 10dp 对齐 TopEntryRow(共享骨架默认 14dp 是 Hub 屏节奏)
                item(key = "rows_skeleton", contentType = "skeleton") {
                    RankRowSkeletonList(count = 5, rowVertical = 10.dp)
                }
                item(key = "loading_hint", contentType = "skeleton") { OverviewLoadingHint() }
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
                if (digest.dataFetchedAt > 0 || digest.digest.isNotBlank()) {
                    item(key = "lead", contentType = "lead") {
                        OverviewLead(
                            digest = digest,
                            expanded = digestExpanded,
                            onToggleExpanded = onToggleDigest
                        )
                    }
                }
                if (digest.items.isNotEmpty()) {
                    stickyHeader(key = "focus_head", contentType = "focus-head") {
                        // 报纸大节头:红角标 + 衬线 sectionHead(线收敛后的层级锚点);
                        // 吸顶实底 surface 遮住底下滚过的内容(SectionHeader 本身透明底)
                        SectionHeader(
                            title = stringResource(R.string.today_focus_section),
                            large = true,
                            modifier = Modifier.background(cs.surface)
                        )
                    }
                    val items = digest.items
                    itemsIndexed(
                        items,
                        key = { i, _ -> topKeys[i] },
                        contentType = { _, e -> if (e.breaking) "top10-breaking" else "top10" }
                    ) { index, entry ->
                        // animateItem:骨架→内容、行序变化(breaking 前移等)淡入就位
                        TopEntryRow(
                            rank = index + 1,
                            entry = entry,
                            isRead = entry.url in readUrls,
                            isFresh = topKeys[index] in freshTopKeys,
                            onClick = {
                                onOpenUrl(entry.url, entry.title, SummaryRepository.titleOf(context, entry.source))
                            },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }

        // ===== 分源摘要段:按用户 source_order 逐源一节 =====
        sourceKeys.forEach { key ->
            val state = sourceStates[key] ?: UiState.Loading
            stickyHeader(key = "src-$key-head", contentType = "src-head") {
                // 报纸分源区块:无线起头(线收敛:靠区块头排版与留白分层);
                // 吸顶实底 surface 遮住底下滚过的内容
                SourceSectionHeader(
                    source = key,
                    state = state,
                    hasUnseen = hasUnseenDigest(state, seen[key]),
                    // 实底后再垫 6dp:吸顶时标题与滚过内容只隔区块头自带 4dp 底距
                    // 会贴死;background 在 padding 外层,实底覆盖到垫高层
                    modifier = Modifier
                        .background(cs.surface)
                        .padding(bottom = 6.dp),
                    onOpen = {
                        // 摘要就绪且有条目 → 弹层呈现全量(数据已在手);
                        // Loading/Error/空摘要 → 源完整列表二级页兜底(页面自带加载/错误态)
                        val content = (state as? UiState.Success)?.data?.content
                        val openInSheet = when (content) {
                            is SummaryContent.Structured -> content.items.isNotEmpty()
                            is SummaryContent.Plain -> content.text.lines().any { it.isNotBlank() }
                            else -> false
                        }
                        if (openInSheet) onOpenSourceSheet(key) else onOpenSource(key)
                    }
                )
                // 区块进入视口 = 已查看该源:写入当前指纹(圆点熄灭);同指纹去重
                val fingerprint = (state as? UiState.Success)?.data?.fetchedAtMs
                if (fingerprint != null && seen[key] != fingerprint) {
                    LaunchedEffect(key, fingerprint) { onSeen(key, fingerprint) }
                }
            }
            when (state) {
                is UiState.Loading -> item(key = "src-$key-skeleton", contentType = "skeleton") {
                    SourceSectionSkeleton()
                }
                is UiState.Error -> item(key = "src-$key-error", contentType = "notice") {
                    SectionNotice(
                        title = stringResource(R.string.summary_error_title),
                        message = state.message,
                        actionLabel = stringResource(R.string.common_retry),
                        onAction = { onRetrySource(key) }
                    )
                }
                is UiState.Success -> when (val content = state.data.content) {
                    is SummaryContent.Structured -> {
                        // 每源最多平铺 3 条:「今天」页是日报不是全量流,长尾交给
                        //「查看全部」进源列表页(区块头文字链承载计数与出口)
                        val items = content.items.take(SOURCE_SECTION_MAX_ITEMS)
                        // 源内条目稳定 key:url 优先,重复/空以出现序号消歧。
                        // (LazyListScope 非组合上下文不能 remember;小列表逐次重算可忽略)
                        val itemKeys = run {
                            val seenUrls = mutableMapOf<String, Int>()
                            items.map { item ->
                                val base = item.url.ifBlank { "item" }
                                val dup = seenUrls.getOrPut(base) { 0 }
                                seenUrls[base] = dup + 1
                                base + if (dup == 0) "" else "#$dup"
                            }
                        }
                        itemsIndexed(
                            items,
                            key = { i, _ -> "src-$key-item-${itemKeys[i]}" },
                            contentType = { _, _ -> "src-item" }
                        ) { index, item ->
                            SourceSummaryItemRow(
                                index = index,
                                item = item,
                                accent = sourceAccentOf(key),
                                isRead = item.url.isNotBlank() && item.url in readUrls,
                                onClick = {
                                    onOpenUrl(item.url, item.title, SummaryRepository.titleOf(context, key))
                                },
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                    is SummaryContent.Plain -> {
                        // v1 纯文本:按行切分渲染(历史快照兼容;同上不做 remember、同样截 3 条)
                        val lines = content.text.lines().filter { it.isNotBlank() }.take(SOURCE_SECTION_MAX_ITEMS)
                        itemsIndexed(
                            lines,
                            key = { i, _ -> "src-$key-line-$i" },
                            contentType = { _, _ -> "src-item" }
                        ) { index, line ->
                            SourcePlainLineRow(
                                index = index,
                                line = line,
                                accent = sourceAccentOf(key)
                            )
                        }
                    }
                    is SummaryContent.Unavailable -> item(key = "src-$key-unavailable", contentType = "notice") {
                        SectionNotice(
                            title = stringResource(R.string.summary_unavailable_title),
                            message = stringResource(R.string.summary_unavailable_subtitle),
                            actionLabel = stringResource(R.string.summary_view_full_list),
                            onAction = { onOpenSource(key) }
                        )
                    }
                }
            }
        }

        // ===== 终章符:刊物完稿记号(整份日报——重点/分源摘要——读完的版面收尾) =====
        item(key = "end_mark", contentType = "end-mark") {
            Text(
                text = "■",
                style = AppText.titleCompact,
                color = cs.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * 浮动块「↑」回顶格的出现阈值:列表首个可见项下标达到此值即显示
 * (下标 0 = 综述、1 =「今日重点」节头、2 起 = Top10 条目;6 ≈ 综述、节头与前三条滚出视口)。
 */
private const val SHOW_BACK_TO_TOP_FROM_INDEX = 6

/** 加载提示行:「AI 正在生成」文案(AI 长输出,避免用户误以为卡死)。 */
@Composable
private fun OverviewLoadingHint() {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            color = cs.primary,
            strokeWidth = 2.dp,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.overview_loading),
            style = AppText.bodySmall,
            color = cs.onSurfaceVariant
        )
    }
}
