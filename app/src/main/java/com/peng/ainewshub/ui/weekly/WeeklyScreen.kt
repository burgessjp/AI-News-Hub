package com.peng.ainewshub.ui.weekly

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.SummaryRepository
import com.peng.ainewshub.data.repo.WeeklyDigest
import com.peng.ainewshub.ui.EmptyState
import com.peng.ainewshub.ui.ErrorKind
import com.peng.ainewshub.ui.ErrorState
import com.peng.ainewshub.ui.UiState
import com.peng.ainewshub.ui.anim.contentRevealTransition
import com.peng.ainewshub.ui.components.AppBottomSheet
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.components.LocalFeedQuickAction
import com.peng.ainewshub.ui.components.NewsCardSkeletonList
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.TopBarIconButton
import com.peng.ainewshub.ui.components.rememberReadUrls
import com.peng.ainewshub.ui.summary.sourceAccentOf
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.theme.TrackingWide
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale

/**
 * 「AI 周刊」二级页 —— 杂志式周度读物,默认呈现最新一期(承
 * [com.peng.ainewshub.ui.more.HistoryHubScreen] 的「同页换刊 + 日期弹层」范式)。
 *
 * 结构:刊头(期号 + 周区间 + 覆盖注记 + 双细线)→「本周综述」总综述 →
 * 主题板块 ×N(SectionHeader + AI 短评 + 精选条目行,条目点击经 openUrl 进
 * 内置 WebView)→ 终章符(与今天页同款)。顶栏右上角「往期」动作弹期次
 * 选择层,选即整页换刊(默认选最新一期,弹层首行即「回到最新」)。
 *
 * 数据/状态:
 *  - 单实例 [WeeklyViewModel](与今天页报头动作共用,进页秒回缓存);
 *  - 期次全集 = `weekly_history.json` 索引键;选中期经索引按周归档寻址
 *    (路径不可变缓存,来回切换零重复下载);
 *  - [listState] 由 AiNewsHubApp 按 Page 值上提持有,换期滚回顶部。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeeklyScreen(
    onBack: () -> Unit,
    onOpenUrl: (url: String, title: String, source: String) -> Unit,
    listState: LazyListState,
    vm: WeeklyViewModel = viewModel()
) {
    // 期次索引(页面级,一次拉取)
    val datesState by vm.dates.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadDates() }
    val dates = (datesState as? UiState.Success)?.data.orEmpty()

    // 选中期次:dates 首次到位落最新一期;rememberSaveable 跨进程恢复。
    // 换刊走 HorizontalPager(左右滑动换期),页码 settle 后驱动选中与加载;
    // 「往期」弹层选期 = scrollToPage 直达
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { dates.size })
    var selectedWeek by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(dates) {
        if (dates.isEmpty()) return@LaunchedEffect
        val existingIdx = selectedWeek?.let { dates.indexOf(it) } ?: -1
        if (existingIdx >= 0) {
            // 配置重建后先将 pager 对齐到已保存的期次,避免 settledPage=0 覆盖 selectedWeek
            if (pagerState.currentPage != existingIdx) pagerState.scrollToPage(existingIdx)
        } else {
            selectedWeek = dates.first()
        }
    }
    LaunchedEffect(pagerState, dates) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            dates.getOrNull(page)?.let { if (it != selectedWeek) selectedWeek = it }
        }
    }
    val week = selectedWeek

    // 当前期的正文:仅真实换期时回顶并重载,从文章页返回同一期保留滚动位置
    val digestState by vm.digest.collectAsStateWithLifecycle()
    var lastLoadedWeek by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(week) {
        if (week == null) return@LaunchedEffect
        val sameWeek = lastLoadedWeek == week
        lastLoadedWeek = week
        if (!sameWeek) {
            listState.scrollToItem(0)
            vm.retryIssue(week)
        } else if (digestState !is UiState.Success) {
            vm.retryIssue(week)
        }
    }

    // 往期选择弹层(顶栏右上角「往期」点开)
    var showHistory by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            // 顶栏保持静态页名,避免换期/加载时标题与副标题切换造成跳动;
            // 期号与周区间下沉到每期正文刊头,随翻页自然切换
            AppTopBar(
                title = stringResource(R.string.weekly_page_title),
                titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                navigationIcon = { TopBarBackButton(onClick = onBack) },
                actions = {
                    // 往期入口图标按钮(与左侧返回键镜像对称):索引就绪且有多期才显示
                    if (dates.size > 1) {
                        TopBarIconButton(
                            onClick = { showHistory = true },
                            icon = Icons.Outlined.History,
                            contentDescription = stringResource(R.string.weekly_history_action)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 状态分支带淡入淡出(contentKey 取状态类):骨架→内容、换期不硬切;
            // 同类状态内的数据更新不重放动画
            AnimatedContent(
                targetState = datesState,
                contentKey = { it::class },
                transitionSpec = { contentRevealTransition() },
                label = "weekly-state"
            ) { s ->
                when (s) {
                    is UiState.Loading -> NewsCardSkeletonList(count = 6)
                    is UiState.Error -> if (s.kind == ErrorKind.NoData) {
                        EmptyState(
                            title = stringResource(R.string.weekly_no_data_title),
                            subtitle = stringResource(R.string.weekly_no_data_subtitle)
                        )
                    } else {
                        ErrorState(
                            message = s.message,
                            title = stringResource(R.string.weekly_error_title),
                            onRetry = { vm.loadDates() }
                        )
                    }
                    is UiState.Success -> {
                        if (dates.isEmpty()) {
                            EmptyState(
                                title = stringResource(R.string.weekly_no_data_title),
                                subtitle = stringResource(R.string.weekly_no_data_subtitle)
                            )
                        } else {
                            // 期次翻页器:左右滑动换期;当前选中页渲染该期内容,
                            // 相邻页骨架(settle 后加载,与「往期」弹层同一条加载路径)
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize()
                            ) { page ->
                                val pageWeek = dates.getOrNull(page)
                                if (pageWeek != null && pageWeek == week) {
                                    WeeklyIssueContent(
                                        digestState = digestState,
                                        isLatest = page == 0,
                                        listState = listState,
                                        onRetry = { vm.retryIssue(week) },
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
    }

    // 往期选择弹层:按年份分组的 2 列期刊卡片网格(期号 + 无周几周区间 + 选中/最新标记)
    if (showHistory) {
        WeeklyHistorySheet(
            dates = dates,
            selectedWeek = week,
            onSelect = { selected ->
                val targetIndex = dates.indexOf(selected)
                if (targetIndex >= 0) {
                    scope.launch { pagerState.scrollToPage(targetIndex) }
                }
                showHistory = false
            },
            onDismiss = { showHistory = false }
        )
    }
}

/**
 * 往期周刊选择弹层 —— 按年份分组的 2 列期刊卡片网格。
 *
 * 每张卡片展示「期号 + 起止日期区间(不带周几)」,当前选中期用 primary 柔底与描边高亮,
 * 最新一期带轻角标;当浏览往期时头部右侧提供「回到最新」一键直达。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeeklyHistorySheet(
    dates: List<String>,
    selectedWeek: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val latestWeek = dates.firstOrNull()
    val isOnLatest = selectedWeek == null || selectedWeek == latestWeek
    val grouped = remember(dates) { groupWeeksByYear(dates) }

    AppBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 弹层头部:左主标题 + 期数,右「回到最新」快捷胶囊(仅浏览往期时显示)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.weekly_history_sheet_title),
                        style = AppText.titleSection,
                        color = cs.onSurface
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = pluralStringResource(R.plurals.weekly_history_count, dates.size, dates.size),
                        style = AppText.caption,
                        color = cs.onSurfaceVariant
                    )
                }
                if (!isOnLatest && latestWeek != null) {
                    Text(
                        text = stringResource(R.string.weekly_jump_latest),
                        style = AppText.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.primary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay))
                            .border(
                                width = 0.8.dp,
                                color = cs.primary.copy(alpha = AppAlpha.badgeOutline),
                                shape = CircleShape
                            )
                            .clickable { onSelect(latestWeek) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            HairlineDivider(startIndent = 0.dp, endIndent = 0.dp)

            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
            ) {
                grouped.forEach { (year, weeks) ->
                    if (year != null) {
                        item(key = "year-$year") {
                            Text(
                                text = year.toString(),
                                style = AppText.caption,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onSurfaceVariant,
                                letterSpacing = TrackingWide,
                                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp)
                            )
                        }
                    }
                    val rows = weeks.chunked(2)
                    items(
                        items = rows,
                        key = { row -> "row-${row.first()}" }
                    ) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            row.forEach { weekStart ->
                                WeeklyIssueCard(
                                    weekStart = weekStart,
                                    rangeLabel = formatWeeklyRange(context, weekStart),
                                    issueNo = weeklyIssueNo(weekStart),
                                    isSelected = weekStart == selectedWeek,
                                    isLatest = weekStart == latestWeek,
                                    onClick = { onSelect(weekStart) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (row.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 往期弹层内的单期期刊卡片 —— 2 列网格单元格。
 * 顶行:期号 + 选中勾选 / 最新角标;底行:起止日期区间(无周几)。
 */
@Composable
private fun WeeklyIssueCard(
    weekStart: String,
    rangeLabel: String,
    issueNo: Int?,
    isSelected: Boolean,
    isLatest: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val containerColor = if (isSelected) {
        cs.primary.copy(alpha = AppAlpha.badgeOverlay)
    } else {
        cs.surfaceContainerLow
    }
    val borderColor = if (isSelected) cs.primary else cs.outlineVariant
    val borderWidth = if (isSelected) 1.2.dp else 0.8.dp

    Column(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .border(borderWidth, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = issueNo?.let { stringResource(R.string.weekly_issue_label, it) } ?: weekStart,
                style = AppText.titleCompact,
                fontWeight = FontWeight.SemiBold,
                color = if (isSelected) cs.primary else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (isLatest) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.weekly_latest_badge),
                    style = AppText.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.primary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay))
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
            if (isSelected) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = rangeLabel,
            style = AppText.bodySmall,
            color = if (isSelected) cs.onSurface else cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 单期周刊主体 —— 单 LazyColumn 自上而下:刊头 → 本周综述 → 主题板块 ×N
 * (短评 + 精选条目行)→ 终章符。二级页无下拉刷新;错误态带重试。
 *
 * 「本周综述」大节头与各主题板块节头走 stickyHeader 吸顶(顶栏正下方,与
 * 今天页同款):交接为标准替换,吸顶头实底 surface 遮住底下滚过的内容;
 * 小节头实底内再垫 6dp 呼吸(短评行无自带上边距,不垫会贴死)。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WeeklyIssueContent(
    digestState: UiState<WeeklyDigest>,
    isLatest: Boolean,
    listState: LazyListState,
    onRetry: () -> Unit,
    onOpenUrl: (url: String, title: String, source: String) -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val readUrls = rememberReadUrls()
    val scope = rememberCoroutineScope()

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        // 二级页无悬浮底栏,只留呼吸空间
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        when (val s = digestState) {
            is UiState.Loading -> item(key = "weekly-skeleton", contentType = "skeleton") {
                NewsCardSkeletonList(count = 6)
            }
            is UiState.Error -> if (s.kind == ErrorKind.NoData) {
                item(key = "weekly-empty", contentType = "notice") {
                    EmptyState(
                        title = stringResource(R.string.weekly_no_data_title),
                        subtitle = stringResource(R.string.weekly_no_data_subtitle)
                    )
                }
            } else {
                item(key = "weekly-error", contentType = "notice") {
                    ErrorState(
                        message = s.message,
                        title = stringResource(R.string.weekly_error_title),
                        onRetry = onRetry
                    )
                }
            }
            is UiState.Success -> {
                val digest = s.data
                val hasDigest = digest.digest.isNotBlank()
                val showToc = digest.sections.size >= 2

                // 预先计算每个章节头在 LazyColumn 中的精确索引,供顶部目录点击平滑跳转
                val sectionStartIndices = buildList {
                    var cursor = 1 // weekly-head
                    if (hasDigest) cursor += 1 // weekly-digest-card
                    if (showToc) cursor += 1 // weekly-toc
                    digest.sections.forEach { sec ->
                        add(cursor)
                        cursor += 1 + sec.items.size
                    }
                }

                // ===== 杂志扉页刊头(大号衬线期号 + 朱红最新印章 + 细双线周区间栏) =====
                item(key = "weekly-head", contentType = "lead") {
                    val rangeText = formatWeeklyRange(context, digest.weekStart, digest.weekEnd)
                    val metaText = buildList {
                        if (digest.coverageDays in 1..6) {
                            add(stringResource(R.string.weekly_coverage_partial, digest.coverageDays))
                        }
                        if (digest.generatedAt > 0) {
                            add(stringResource(R.string.weekly_generated_at, formatIssueClock(digest.generatedAt)))
                        }
                    }.joinToString(" · ")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 14.dp)
                    ) {
                        if (digest.issueNo > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.weekly_issue_label, digest.issueNo),
                                    style = AppText.titleHero,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onSurface
                                )
                                if (isLatest) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.weekly_latest_badge),
                                        style = AppText.caption,
                                        fontWeight = FontWeight.Bold,
                                        color = cs.onPrimary,
                                        modifier = Modifier
                                            .clip(MaterialTheme.shapes.extraSmall)
                                            .background(cs.primary)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        // 细双线夹住周区间与生成时刻,建立期刊扉页仪式感
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.5.dp)
                                .background(cs.onSurface)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = rangeText,
                                style = AppText.caption,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (metaText.isNotBlank()) {
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = metaText,
                                    style = AppText.caption,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        HairlineDivider(startIndent = 0.dp, endIndent = 0.dp)
                    }
                }

                // ===== 卷首语(本周综述):暖纸轻底无硬描边块 =====
                if (hasDigest) {
                    item(key = "weekly-digest-card", contentType = "digest-body") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp)
                                .clip(MaterialTheme.shapes.small)
                                .background(cs.surfaceContainerLow)
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.weekly_digest_heading),
                                style = AppText.caption,
                                fontWeight = FontWeight.Bold,
                                color = cs.primary,
                                letterSpacing = TrackingWide
                            )
                            Spacer(Modifier.height(7.dp))
                            Text(
                                text = digest.digest,
                                style = AppText.body,
                                color = cs.onSurface
                            )
                        }
                    }
                }

                // ===== 本期目录快速跳转条(TOC):横向轻胶囊,点击平滑滚至对应章节 =====
                if (showToc) {
                    item(key = "weekly-toc", contentType = "toc") {
                        LazyRow(
                            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            itemsIndexed(
                                items = digest.sections,
                                key = { idx, sec -> "toc-$idx-${sec.title}" }
                            ) { idx, sec ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .border(1.dp, cs.outlineVariant, CircleShape)
                                        .clickable {
                                            val target = sectionStartIndices.getOrNull(idx) ?: return@clickable
                                            scope.launch { listState.animateScrollToItem(target) }
                                        }
                                        .padding(horizontal = 11.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "%02d".format(idx + 1),
                                        style = AppText.caption,
                                        fontWeight = FontWeight.Bold,
                                        color = cs.tertiary
                                    )
                                    Text(
                                        text = sec.title,
                                        style = AppText.bodySmall,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // ===== 主题板块 ×N:纸金斜体大章节号 + 编者按引文块 + 无框纸面条目流 =====
                digest.sections.forEachIndexed { si, section ->
                    item(key = "weekly-sec-$si-head", contentType = "sec-head") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = 18.dp,
                                    end = 18.dp,
                                    top = if (si == 0) 20.dp else 28.dp,
                                    bottom = 4.dp
                                )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "%02d".format(si + 1),
                                    style = AppText.titleHero,
                                    fontWeight = FontWeight.Normal,
                                    fontStyle = FontStyle.Italic,
                                    color = cs.tertiary
                                )
                                Text(
                                    text = section.title,
                                    style = AppText.sectionHead,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onSurface,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(bottom = 2.dp)
                                )
                                if (section.items.isNotEmpty()) {
                                    Text(
                                        text = pluralStringResource(
                                            R.plurals.weekly_section_count,
                                            section.items.size,
                                            section.items.size
                                        ),
                                        style = AppText.caption,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.padding(bottom = 3.dp)
                                    )
                                }
                            }
                            if (section.summary.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min)
                                        .clip(MaterialTheme.shapes.extraSmall)
                                        .background(cs.surfaceContainerLow)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(2.dp)
                                            .fillMaxHeight()
                                            .background(cs.tertiary)
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 13.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.weekly_editor_note),
                                            style = AppText.caption,
                                            fontWeight = FontWeight.Bold,
                                            color = cs.tertiary,
                                            letterSpacing = TrackingWide
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = section.summary,
                                            style = AppText.bodySmall,
                                            color = cs.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(
                        items = section.items,
                        key = { idx, item -> "weekly-sec-$si-item-$idx-${item.url}" },
                        contentType = { _, _ -> "weekly-item" }
                    ) { idx, item ->
                        val onQuickAction = LocalFeedQuickAction.current
                        val itemSource = SummaryRepository.titleOf(context, item.source)
                        Column(modifier = Modifier.fillMaxWidth()) {
                            WeeklyItemRow(
                                item = item,
                                isRead = item.url.isNotBlank() && item.url in readUrls,
                                onClick = {
                                    onOpenUrl(item.url, item.title, itemSource)
                                },
                                onLongClick = if (onQuickAction != null && item.url.isNotBlank()) {
                                    { onQuickAction(item.url, item.title, itemSource) }
                                } else null
                            )
                            if (idx < section.items.lastIndex) {
                                HairlineDivider(startIndent = 18.dp, endIndent = 18.dp)
                            }
                        }
                    }
                }

                // ===== 终章符:一期读完的完稿记号 =====
                item(key = "weekly-end-mark", contentType = "end-mark") {
                    Text(
                        text = "■",
                        style = AppText.titleCompact,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }
    }
}

/**
 * 精选条目行 —— 对齐首页 [com.peng.ainewshub.ui.overview.TopEntryRow] 的无框纸面编排:
 * 眉行(可选朱红「头条」标 + 6dp 源色点 + 源名 · 日期 + 右置纯文本指标)+
 * 全宽 16sp 衬线标题 + 2 行纸墨宋体短评。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WeeklyItemRow(
    item: com.peng.ainewshub.data.repo.WeeklyIssueItem,
    isRead: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val sourceAccent = sourceAccentOf(item.source)
    val sourceTitle = SummaryRepository.titleOf(LocalContext.current, item.source)
    val sourceAndDate = buildList {
        add(sourceTitle)
        if (item.date.length >= 5) add(item.date.takeLast(5))
    }.joinToString(" · ")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        // 第 1 行:眉行(突发标 + 源色点 + 源名 · 日期 | 右置指标)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (item.breaking) {
                Text(
                    text = stringResource(R.string.overview_breaking_tag),
                    style = AppText.caption,
                    fontWeight = FontWeight.Bold,
                    color = cs.onPrimary,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(cs.primary)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(sourceAccent)
            )
            Text(
                text = sourceAndDate,
                style = AppText.caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (item.metrics.isNotBlank()) {
                Text(
                    text = item.metrics,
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
            text = item.title,
            style = AppText.titleItem,
            fontWeight = FontWeight.SemiBold,
            color = if (isRead) cs.onSurface.copy(alpha = AppAlpha.readDim) else cs.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        // 第 3 行:2 行纸墨宋体短评
        if (item.comment.isNotBlank()) {
            Spacer(Modifier.height(5.dp))
            Text(
                text = item.comment,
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

/** 生成时刻格式化为「MM-dd HH:mm」(周刊跨天阅读,带日期比纯 HH:mm 明确)。 */
private fun formatIssueClock(ms: Long): String =
    runCatching { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ms)) }.getOrDefault("")

/** 与流水线 `scripts/weekly_digest.py` 的 WEEKLY_EPOCH 对齐:用于往期列表在未拉正文前确定性推算期号。 */
private val WEEKLY_EPOCH: LocalDate = LocalDate.of(2026, 9, 21)

/** 周一日期(YYYY-MM-DD) → 期号(纪元周 = 第 1 期;早于纪元或非法日期返回 null)。 */
internal fun weeklyIssueNo(weekStart: String): Int? = runCatching {
    val d = LocalDate.parse(weekStart)
    val days = ChronoUnit.DAYS.between(WEEKLY_EPOCH, d)
    if (days < 0) null else (days / 7L).toInt() + 1
}.getOrNull()

/** 周一日期(YYYY-MM-DD) → 对应周日日期(YYYY-MM-DD);解析失败返回 null。 */
internal fun weeklyEndDate(weekStart: String): String? = runCatching {
    LocalDate.parse(weekStart).plusDays(6).toString()
}.getOrNull()

/** 周刊日期格式化(不带周几):「M月d日」/ "MMM d",解析失败原样返回。 */
private fun formatWeeklyDate(context: Context, date: String): String = runCatching {
    LocalDate.parse(date).format(
        DateTimeFormatter.ofPattern(
            context.getString(R.string.date_fmt_month_day),
            Locale.getDefault()
        )
    )
}.getOrDefault(date)

/** 周区间格式化(不带周几):「4月6日 – 4月12日」/ "Apr 6 – Apr 12"。 */
private fun formatWeeklyRange(context: Context, weekStart: String, weekEnd: String? = null): String {
    val startLabel = formatWeeklyDate(context, weekStart)
    val resolvedEnd = weekEnd?.takeIf { it.isNotBlank() } ?: weeklyEndDate(weekStart)
    return if (resolvedEnd != null) {
        context.getString(R.string.weekly_entry_range, startLabel, formatWeeklyDate(context, resolvedEnd))
    } else {
        startLabel
    }
}

/** 将倒序的周一日期列表按年份分组(保持原顺序;解析失败的日期归入 null 组)。 */
internal fun groupWeeksByYear(dates: List<String>): List<Pair<Int?, List<String>>> {
    if (dates.isEmpty()) return emptyList()
    val grouped = LinkedHashMap<Int?, MutableList<String>>()
    dates.forEach { date ->
        val year = runCatching { LocalDate.parse(date).year }.getOrNull()
        grouped.getOrPut(year) { mutableListOf() }.add(date)
    }
    return grouped.entries.map { (year, list) -> year to list.toList() }
}
