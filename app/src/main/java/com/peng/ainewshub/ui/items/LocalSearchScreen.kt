package com.peng.ainewshub.ui.items

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.SearchOff
import com.peng.ainewshub.ui.components.AppDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.anim.sharedSearchBounds
import com.peng.ainewshub.data.repo.SearchIndexRepository
import com.peng.ainewshub.data.db.SearchItemEntity
import com.peng.ainewshub.ui.EmptyState
import com.peng.ainewshub.ui.components.AppCard
import com.peng.ainewshub.ui.components.LocalFeedQuickAction
import com.peng.ainewshub.ui.components.SectionHeader
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.functionalCardColor
import com.peng.ainewshub.ui.components.functionalPageColor
import com.peng.ainewshub.ui.components.rememberReadUrls
import com.peng.ainewshub.ui.more.sourceMeta
import com.peng.ainewshub.ui.summary.sourceAccentOf
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.trends.TrendsState
import com.peng.ainewshub.ui.trends.TrendsViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import com.peng.ainewshub.data.prefs.SettingsStore
import com.peng.ainewshub.data.source.DEFAULT_SOURCE_ORDER

/**
 * 本地搜索页(独立二级页,今天页右下角浮动块进入)—— 查设备内 Room 索引,只覆盖本 App
 * 自己的数据:联网浏览 8 源时各 Repository 自动回填的批次条目(见
 * [SearchIndexRepository]),与「全部动态」页的联网搜索(aihot 第三方 API)完全独立,
 * 互不影响、互不共用页面。
 *
 * 行为:
 *  - 输入 ≥2 字 150ms 防抖后查索引(LIKE,FTS 分词不支持中文;索引万级以内即时返回)
 *  - 结果行:标题/摘要/来源,已读(打开 URL 命中浏览历史)标题弱化,点击直达内置 WebView
 *  - 查询为空时展示发现区:「热词」(2026-11-29 去底栏后自报头并入 —— 热词榜前 8 个
 *    展示名做 chip,点词即搜;行尾「完整榜单 ›」进热词页,榜单 / 词云 / 历史热词仍只在
 *    热词页)在上,「搜索历史」(与联网搜索页共用同一份 —— 都是用户的搜索行为)在下
 *  - 带初始词进入(热词词条「查看全部」/词云词条点击,见 Page.LocalSearch):
 *    初始词首帧自动查询、**不落搜索历史**(历史只记用户主动搜索行为)
 *
 * @param initialQuery 初始查询词(带词入口传入;默认空 = 今天页浮动块手动进入)
 * @param onBack 返回回调
 * @param onOpenUrl 结果点击直达内置 WebView(source 标签传条目自身来源)
 * @param onOpenTrends 热词栏行尾「完整榜单 ›」→ 热词页(Page.Hotwords)
 * @param listState 滚动状态由 MainActivity 按 Page 持有:进 WebView 返回后保持位置
 */
@OptIn(FlowPreview::class, ExperimentalLayoutApi::class)
@Composable
fun LocalSearchScreen(
    initialQuery: String = "",
    onBack: () -> Unit,
    onOpenUrl: (String, String, String) -> Unit,
    onOpenTrends: () -> Unit,
    listState: LazyListState
) {
    var text by rememberSaveable { mutableStateOf(initialQuery) }

    // 查询输入:150ms 防抖(索引小查询快,无需 300ms;仍避免每键一查);
    // 用已恢复的 text 初始化 query —— 返回本页或带词进入时首帧即出结果,无 150ms 闪烁
    var query by remember { mutableStateOf(text.trim()) }
    LaunchedEffect(Unit) {
        snapshotFlow { text }
            .debounce(150)
            .collect { query = it.trim() }
    }
    val results by remember(query) { SearchIndexRepository.search(query) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    // 结果页来源筛选(null = 全部),查询词变化时自动复位,返回本页保留当前筛选
    var selectedSource by rememberSaveable(query) { mutableStateOf<String?>(null) }
    val sourceCounts = remember(results) {
        results.groupingBy { it.source }.eachCount()
            .entries.sortedByDescending { it.value }
    }
    val filteredResults = remember(results, selectedSource) {
        val src = selectedSource
        if (src == null) results else results.filter { it.source == src }
    }

    // 已读判定:与各列表共用同一来源(浏览历史 URL 集合)
    val readUrls = rememberReadUrls()

    // 热词栏:与热词页共用同一个 TrendsViewModel(进本页即首次读取 trends.json),
    // 取榜单前 N 个展示名;未就绪 / 失败 / 无词时为空 → 整栏不渲染,历史照常显示
    val trendsVm: TrendsViewModel = viewModel()
    val trendsState by trendsVm.state.collectAsStateWithLifecycle()
    val hotTerms = (trendsState as? TrendsState.Success)
        ?.digest?.keywords.orEmpty()
        .take(HOT_TERMS_IN_SEARCH)
        .map { it.display }

    // 搜索历史(display_prefs 持久化,最近 10 条;与联网搜索页共用)
    val context = LocalContext.current
    val settingsStore = remember { SettingsStore(context) }
    val searchHistory by settingsStore.searchHistoryFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    // 清空搜索历史确认弹窗:破坏性操作与收藏/历史清空同范式,不直接清
    var showClearHistoryDialog by rememberSaveable { mutableStateOf(false) }

    // 仅「用户明确提交搜索」时记录(键盘搜索键 / 点历史 chip),防抖自动查询不入库
    fun submitSearch(term: String) {
        val t = term.trim()
        if (t.length < 2) return
        text = t
        scope.launch { settingsStore.addSearchHistory(t) }
    }

    // 清空搜索历史二次确认(此前注释自认「不做二次确认」,是全 App 唯一无确认的清空操作)
    if (showClearHistoryDialog) {
        AppDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = stringResource(R.string.search_clear_history_title),
            confirmText = stringResource(R.string.items_clear),
            onConfirm = {
                scope.launch { settingsStore.clearSearchHistory() }
                showClearHistoryDialog = false
            },
            dismissText = stringResource(R.string.common_cancel),
            onDismiss = { showClearHistoryDialog = false },
            destructive = true
        ) {
            Text(
                text = stringResource(R.string.search_clear_history_message),
                style = AppText.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    val cardColor = functionalCardColor()
    Scaffold(
        containerColor = functionalPageColor(),
        topBar = {
            LocalSearchTopBar(
                text = text,
                onTextChange = { text = it },
                onSearch = { submitSearch(text) },
                onClear = { text = "" },
                onBack = onBack
            )
        }
    ) { padding ->
        // imePadding:输入法弹出时结果/历史区收在键盘之上
        Column(modifier = Modifier.fillMaxSize().padding(padding).imePadding()) {
            val queryActive = text.trim().length >= 2
            when {
                // 查询为空:发现区 =「热词」(榜单前 8,点词即搜)+「搜索历史」;
                // 两者都没有时才给本页说明的引导空态
                !queryActive -> {
                    if (searchHistory.isEmpty() && hotTerms.isEmpty()) {
                        EmptyState(
                            title = stringResource(R.string.local_search_intro_title),
                            subtitle = stringResource(R.string.local_search_intro_subtitle),
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(top = 6.dp, bottom = 24.dp)
                        ) {
                            // 热词发现卡:榜单前 8,前三带红色排名标记
                            if (hotTerms.isNotEmpty()) {
                                SectionHeader(
                                    title = stringResource(R.string.tab_hotwords),
                                    trailing = {
                                        val fullListLabel = stringResource(R.string.search_trends_full_list)
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(MaterialTheme.shapes.small)
                                                .clickable(onClickLabel = fullListLabel, onClick = onOpenTrends)
                                                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                                        ) {
                                            Text(
                                                text = fullListLabel,
                                                style = AppText.caption,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = "›",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                )
                                AppCard(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                    containerColor = cardColor
                                ) {
                                    FlowRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        hotTerms.forEachIndexed { idx, term ->
                                            WordChip(
                                                text = term,
                                                rank = if (idx < 3) idx + 1 else null,
                                                onClick = { submitSearch(term) }
                                            )
                                        }
                                    }
                                }
                            }
                            if (searchHistory.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                SectionHeader(
                                    title = stringResource(R.string.search_history_title),
                                    trailing = {
                                        Text(
                                            text = stringResource(R.string.items_clear),
                                            style = AppText.caption,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .clip(MaterialTheme.shapes.small)
                                                .clickable { showClearHistoryDialog = true }
                                                .padding(horizontal = 6.dp, vertical = 6.dp)
                                        )
                                    }
                                )
                                AppCard(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                    containerColor = cardColor
                                ) {
                                    FlowRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        searchHistory.forEach { term ->
                                            WordChip(text = term, onClick = { submitSearch(term) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                // 无结果:SearchOff 图标 + 换关键词引导
                results.isEmpty() -> EmptyState(
                    title = stringResource(R.string.search_local_empty_title),
                    subtitle = stringResource(R.string.search_local_empty_subtitle),
                )
                // 结果列表:计数 + 来源筛选胶囊 + 卡片化结果(带关键词高亮)
                else -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(key = "result-meta") {
                        Text(
                            text = pluralStringResource(
                                R.plurals.local_search_result_count,
                                filteredResults.size,
                                filteredResults.size
                            ),
                            style = AppText.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                        )
                    }
                    if (sourceCounts.size > 1) {
                        item(key = "source-filter") {
                            val cs = MaterialTheme.colorScheme
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item(key = "filter-all") {
                                    val selected = selectedSource == null
                                    Text(
                                        text = "${stringResource(R.string.items_category_all)} (${results.size})",
                                        style = AppText.caption,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) cs.onPrimary else cs.onSurfaceVariant,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (selected) cs.primary else cs.surfaceContainerHigh)
                                            .clickable { selectedSource = null }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                                items(sourceCounts, key = { it.key }) { (src, cnt) ->
                                    val selected = selectedSource == src
                                    Text(
                                        text = "${localSourceLabel(src)} ($cnt)",
                                        style = AppText.caption,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) cs.onPrimary else cs.onSurfaceVariant,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (selected) cs.primary else cs.surfaceContainerHigh)
                                            .clickable { selectedSource = if (selected) null else src }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                    items(
                        items = filteredResults,
                        key = { it.url }
                    ) { e ->
                        val label = localSourceLabel(e.source)
                        val onQuickAction = LocalFeedQuickAction.current
                        AppCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            LocalSearchRow(
                                entity = e,
                                query = query,
                                sourceLabel = label,
                                isRead = e.url in readUrls,
                                onClick = { onOpenUrl(e.url, e.title, label) },
                                onLongClick = onQuickAction?.let { act ->
                                    { act(e.url, e.title, label) }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 源 key → 本地化标题;非 8 源 key(aihot 条目的媒体名等)原样返回。 */
@Composable
private fun localSourceLabel(source: String): String =
    if (source in DEFAULT_SOURCE_ORDER) sourceMeta(source).title else source

/**
 * 本地搜索结果行 —— 支持命中关键词 [query] 的 primary 强调高亮与来源色点。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocalSearchRow(
    entity: SearchItemEntity,
    query: String,
    sourceLabel: String,
    isRead: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val highlightColor = cs.primary
    val titleText = remember(entity.title, query, highlightColor) {
        highlightKeyword(entity.title, query, highlightColor)
    }
    val summaryText = remember(entity.summary, query, highlightColor) {
        highlightKeyword(entity.summary, query, highlightColor)
    }
    val accent = if (entity.source in DEFAULT_SOURCE_ORDER) {
        sourceAccentOf(entity.source)
    } else cs.onSurfaceVariant

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = androidx.compose.material3.ripple(),
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = titleText,
            style = AppText.titleCompact,
            fontWeight = FontWeight.SemiBold,
            color = if (isRead) cs.onSurface.copy(alpha = AppAlpha.readDim) else cs.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (entity.summary.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = summaryText,
                style = AppText.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = sourceLabel,
                style = AppText.caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 将文本中不区分大小写命中的 [query] 段标为 [highlightColor] + SemiBold。 */
private fun highlightKeyword(
    text: String,
    query: String,
    highlightColor: androidx.compose.ui.graphics.Color
): AnnotatedString {
    val q = query.trim()
    if (q.isEmpty() || text.isEmpty()) return AnnotatedString(text)
    val lower = text.lowercase()
    val lowerQ = q.lowercase()
    return buildAnnotatedString {
        var start = 0
        while (start < text.length) {
            val idx = lower.indexOf(lowerQ, start)
            if (idx < 0) {
                append(text.substring(start))
                break
            }
            if (idx > start) append(text.substring(start, idx))
            withStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.SemiBold)) {
                append(text.substring(idx, idx + q.length))
            }
            start = idx + q.length
        }
    }
}

/**
 * 词条 chip —— surfaceContainerHigh 底胶囊,前三热词带红色序号标记,点击填入并立即搜索。
 */
@Composable
private fun WordChip(
    text: String,
    rank: Int? = null,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val isHot = rank != null
    val bg = if (isHot) cs.primary.copy(alpha = AppAlpha.badgeOverlay) else cs.surfaceContainerLow
    val borderColor = if (isHot) cs.primary.copy(alpha = AppAlpha.badgeOutline) else cs.outlineVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .widthIn(max = 320.dp)
            .clip(CircleShape)
            .background(bg)
            .border(0.8.dp, borderColor, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        if (rank != null) {
            Text(
                text = "%02d".format(rank),
                style = AppText.caption,
                fontWeight = FontWeight.Bold,
                color = cs.primary
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = text,
            style = AppText.bodySmall,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 自定义搜索顶栏 —— 与联网搜索页(SearchScreen)同款结构(绕开 TopAppBar 的
 * title 槽位压缩,搜索框与列表行共用 18dp padding 左右对齐)。两页刻意各自持有
 * 私有实现:本地搜索页独立演进,不与联网搜索页耦合。
 */
@Composable
private fun LocalSearchTopBar(
    text: String,
    onTextChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)   // 与 TopAppBar 默认高度一致
                .padding(start = 6.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TopBarBackButton(onClick = onBack)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .height(40.dp)
                    .sharedSearchBounds()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = text,
                    onValueChange = onTextChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = MaterialTheme.typography.bodyMedium.fontSize,
                        lineHeight = MaterialTheme.typography.bodyMedium.lineHeight
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        imeAction = ImeAction.Search
                    ),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (text.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.local_search_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                if (text.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    // 清空触控目标:铺满 40dp 胶囊高度的方形命中区(此前仅图标本身 16dp 可点且无涟漪)
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .aspectRatio(1f)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = androidx.compose.material3.ripple(),
                                onClick = onClear
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "×",
                            style = AppText.body,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        androidx.compose.material3.HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = AppAlpha.hairlineOverlay)
        )
    }
}

/** 搜索页热词栏展示的词条数(榜单前 N 名)。 */
private const val HOT_TERMS_IN_SEARCH = 8
