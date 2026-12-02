package com.peng.ainewshub.ui.weekly

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.SummaryRepository
import com.peng.ainewshub.data.repo.WeeklyDigest
import com.peng.ainewshub.ui.EmptyState
import com.peng.ainewshub.ui.ErrorState
import com.peng.ainewshub.ui.ErrorKind
import com.peng.ainewshub.ui.UiState
import com.peng.ainewshub.ui.components.AppCard
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.components.NewsCardSkeletonList
import com.peng.ainewshub.ui.components.SectionHeader
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.archiveDateLabel
import com.peng.ainewshub.ui.components.rememberReadUrls
import com.peng.ainewshub.ui.summary.sourceAccentOf
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.theme.TrackingWide
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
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

    // 当前期的正文:换期强制重载(归档按路径缓存,重拉近零成本)+ 滚回顶部
    val digestState by vm.digest.collectAsStateWithLifecycle()
    LaunchedEffect(week) {
        if (week == null) return@LaunchedEffect
        listState.scrollToItem(0)
        vm.retryIssue(week)
    }

    // 往期选择弹层(顶栏右上角「往期」点开)
    var showHistory by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            val context = LocalContext.current
            // 顶栏即刊期身份:主标题 = 期号,副标题 = 周区间(换刊即时反馈读了哪期);
            // 正文未就绪(Loading/Error)回落静态页名
            val issue = (digestState as? UiState.Success)?.data
            AppTopBar(
                title = issue?.let { stringResource(R.string.weekly_issue_label, it.issueNo) }
                    ?: stringResource(R.string.weekly_page_title),
                subtitle = issue?.let {
                    stringResource(
                        R.string.weekly_entry_range,
                        archiveDateLabel(context, it.weekStart),
                        archiveDateLabel(context, it.weekEnd)
                    )
                },
                titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack,
                             contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    // 往期入口柔底胶囊按钮:索引就绪且有多期才显示
                    if (dates.size > 1) {
                        val cs = MaterialTheme.colorScheme
                        Text(
                            text = stringResource(R.string.weekly_history_action),
                            style = AppText.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.primary,
                            modifier = Modifier
                                .padding(end = 14.dp)
                                .clip(CircleShape)
                                .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay))
                                .clickable { showHistory = true }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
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
                transitionSpec = {
                    ContentTransform(
                        targetContentEnter = fadeIn(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecel)),
                        initialContentExit = fadeOut(tween(Motion.SHORT, easing = Motion.EmphasizedAccel)),
                        // 尺寸过渡不裁剪:骨架↔内容高度变化期间不切掉内容边缘
                        sizeTransform = SizeTransform(clip = false)
                    )
                },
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

    // 往期选择弹层:行 = 周一日期(倒序,最新在前,首行即「回到最新」),
    // 选中 ✓ 高亮(同过刊页「更多日期」弹层行式样)
    if (showHistory) {
        ModalBottomSheet(onDismissRequest = { showHistory = false }) {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item(key = "history-title") {
                    Text(
                        text = stringResource(R.string.weekly_history_sheet_title),
                        style = AppText.titleSection,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                }
                itemsIndexed(dates, key = { _, w -> w }) { _, w ->
                    val isSelected = w == week
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable {
                                scope.launch { pagerState.scrollToPage(dates.indexOf(w)) }
                                showHistory = false
                            }
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = archiveDateLabel(LocalContext.current, w),
                            style = AppText.body,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (isSelected) {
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
    listState: LazyListState,
    onRetry: () -> Unit,
    onOpenUrl: (url: String, title: String, source: String) -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val readUrls = rememberReadUrls()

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

                // ===== 刊头元数据注记(覆盖天数 / 生成时刻) =====
                item(key = "weekly-head", contentType = "lead") {
                    val metaText = buildList {
                        if (digest.coverageDays in 1..6) {
                            add(stringResource(R.string.weekly_coverage_partial, digest.coverageDays))
                        }
                        if (digest.generatedAt > 0) {
                            add(stringResource(R.string.weekly_generated_at, formatIssueClock(digest.generatedAt)))
                        }
                    }.joinToString(" · ")
                    if (metaText.isNotBlank()) {
                        Text(
                            text = metaText,
                            style = AppText.caption,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 2.dp)
                        )
                    }
                }

                // ===== 本周综述轻卡片(对齐首页综述卡风格) =====
                if (digest.digest.isNotBlank()) {
                    item(key = "weekly-digest-card", contentType = "digest-body") {
                        AppCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 3.dp, height = 12.dp)
                                            .clip(MaterialTheme.shapes.small)
                                            .background(cs.primary)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.weekly_digest_heading),
                                        style = AppText.caption,
                                        fontWeight = FontWeight.SemiBold,
                                        color = cs.primary,
                                        letterSpacing = TrackingWide
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = digest.digest,
                                    style = AppText.body,
                                    color = cs.onSurface
                                )
                            }
                        }
                    }
                }

                // ===== 主题板块 ×N:章节头 + 卡片分组(短评 + 精选条目) =====
                digest.sections.forEachIndexed { si, section ->
                    item(key = "weekly-sec-$si-head", contentType = "sec-head") {
                        Spacer(Modifier.height(6.dp))
                        SectionHeader(title = section.title, large = true)
                    }
                    item(key = "weekly-sec-$si-card", contentType = "sec-card") {
                        AppCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            if (section.summary.isNotBlank()) {
                                Text(
                                    text = section.summary,
                                    style = AppText.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(cs.surfaceContainer)
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                                if (section.items.isNotEmpty()) {
                                    HairlineDivider(startIndent = 0.dp, endIndent = 0.dp)
                                }
                            }
                            section.items.forEachIndexed { idx, item ->
                                WeeklyItemRow(
                                    item = item,
                                    isRead = item.url.isNotBlank() && item.url in readUrls,
                                    onClick = {
                                        onOpenUrl(
                                            item.url,
                                            item.title,
                                            SummaryRepository.titleOf(context, item.source)
                                        )
                                    }
                                )
                                if (idx < section.items.lastIndex) {
                                    HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
                                }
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
 * 精选条目行 —— 承 [com.peng.ainewshub.ui.overview.TopEntryRow] 的报纸条目
 * 语言(无排名徽章:板块内条目按重要性排序但非名次):标题(突发沿用「头条 · 」
 * 红字前缀)+ AI 一句话点评 + 文末署名行「—— 源名 · 日期 · 指标」。
 */
@Composable
private fun WeeklyItemRow(
    item: com.peng.ainewshub.data.repo.WeeklyIssueItem,
    isRead: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    // 「头条」前缀与今天页 Top10 共用词条(同一突发语义,不另造同义文案)
    val tagText = stringResource(R.string.overview_breaking_tag)
    val title = remember(item.title, item.breaking, tagText, cs.primary) {
        buildAnnotatedString {
            if (item.breaking) {
                withStyle(SpanStyle(color = cs.primary, fontWeight = FontWeight.Bold)) {
                    append("$tagText · ")
                }
            }
            append(item.title)
        }
    }
    val sourceAccent = sourceAccentOf(item.source)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = title,
            style = AppText.titleCompact,
            fontWeight = FontWeight.SemiBold,
            color = if (isRead) cs.onSurface.copy(alpha = AppAlpha.readDim) else cs.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (item.comment.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = item.comment,
                style = AppText.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(6.dp))
        val sourceTitle = SummaryRepository.titleOf(LocalContext.current, item.source)
        val meta = buildList {
            add(sourceTitle)
            if (item.date.length >= 5) add(item.date.takeLast(5))
            if (item.metrics.isNotBlank()) add(item.metrics)
        }.joinToString(" · ")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(sourceAccent)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = meta,
                style = AppText.caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 生成时刻格式化为「MM-dd HH:mm」(周刊跨天阅读,带日期比纯 HH:mm 明确)。 */
private fun formatIssueClock(ms: Long): String =
    runCatching { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ms)) }.getOrDefault("")
