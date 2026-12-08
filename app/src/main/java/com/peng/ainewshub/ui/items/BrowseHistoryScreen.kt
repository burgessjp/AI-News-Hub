package com.peng.ainewshub.ui.items

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import com.peng.ainewshub.ui.components.AppDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.content.Context
import com.peng.ainewshub.R
import com.peng.ainewshub.data.db.BrowseHistoryEntity
import com.peng.ainewshub.data.repo.BrowseHistoryRepository
import com.peng.ainewshub.ui.BrowseHistoryViewModel
import com.peng.ainewshub.ui.EmptyState
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.LocalFeedQuickAction
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.TopBarIconButton
import com.peng.ainewshub.ui.components.functionalCardColor
import com.peng.ainewshub.ui.components.functionalPageColor
import com.peng.ainewshub.ui.components.SectionHeader
import com.peng.ainewshub.ui.components.archiveDateLabel
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 浏览历史屏 —— 记录所有经 openUrl 打开过的网页。
 *
 * 数据来自 [BrowseHistoryRepository](Room),ViewModel 用搜索词 + 分组开关合并流。
 *
 * 交互:
 *  - 顶栏右上:按域名/按时间分组切换 / 清空全部
 *  - 列表项:字母占位块 + 标题 + host·来源·相对时间,点击重新打开(自动计数+1)
 *  - 左滑单条删除,行淡出、下方行平滑上移;撤销走全局轻提示胶囊(顶部)
 *  - 按域名分组时,同 host 聚合,加 section header
 *  - 空态:复用 [EmptyState]
 *
 * @param repo 由 MainActivity 注入的进程级仓库单例
 * @param onBack 返回
 * @param onOpenUrl (url, title, source) —— 重打开时 source 透传实体上的旧值
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseHistoryScreen(
    repo: BrowseHistoryRepository,
    onBack: () -> Unit,
    onOpenUrl: (String, String, String?) -> Unit,
    // 滚动状态由 MainActivity 按 Page 持有:进 WebView 返回后保持位置
    listState: LazyListState,
    vm: BrowseHistoryViewModel = viewModel(
        key = "browse_history",
        factory = BrowseHistoryViewModel.Factory(repo)
    )
) {
    val history by vm.history.collectAsStateWithLifecycle()
    val groupByHost by vm.groupByHost.collectAsStateWithLifecycle()
    val count by vm.count.collectAsStateWithLifecycle()
    val hasMore by vm.hasMore.collectAsStateWithLifecycle()

    var showClearDialog by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    if (showClearDialog) {
        AppDialog(
            onDismissRequest = { showClearDialog = false },
            title = stringResource(R.string.history_clear_dialog_title),
            confirmText = stringResource(R.string.items_clear),
            onConfirm = {
                vm.clearAll()
                showClearDialog = false
            },
            dismissText = stringResource(R.string.common_cancel),
            onDismiss = { showClearDialog = false },
            destructive = true
        ) {
            Text(
                text = pluralStringResource(R.plurals.history_clear_dialog_message, count, count),
                style = AppText.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    Scaffold(
        containerColor = functionalPageColor(),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.history_title),
                titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                navigationIcon = { TopBarBackButton(onClick = onBack) },
                actions = {
                    // 清空(有数据时才显示):中性圆形垃圾桶图标,与左侧返回键镜像对称
                    if (history.isNotEmpty()) {
                        TopBarIconButton(
                            onClick = { showClearDialog = true },
                            icon = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.items_clear)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (history.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.history_empty_title),
                    subtitle = stringResource(R.string.history_empty_subtitle),
                )
            } else {
                // 分组切换器下沉到内容区顶部:轨道 + 浮动胶囊(与设置页分段控件同源)
                HistoryGroupSegmentBar(
                    groupByHost = groupByHost,
                    onSelectGroupByHost = { target ->
                        if (target != groupByHost) vm.toggleGroupByHost()
                    }
                )
                HistoryList(
                    items = history,
                    groupByHost = groupByHost,
                    hasMore = hasMore,
                    listState = listState,
                    onClick = { e -> onOpenUrl(e.url, e.title, e.source) },
                    onSwipeDelete = { e ->
                        vm.delete(e.url)
                        // 撤销走全局顶部胶囊(与全 App 轻提示同宿主;此前为页底 Snackbar)
                        UiToasts.show(
                            context.getString(R.string.history_deleted),
                            context.getString(R.string.history_undo)
                        ) {
                            // 撤销 = 原样恢复实体(保留原 visitCount/visitedAt,不新增访问)
                            vm.restore(e)
                        }
                    },
                    onLoadMore = vm::loadMore
                )
            }
        }
    }
}

/** 浏览历史顶部「时间 / 域名」分段胶囊切换条 —— 与收藏页筛选条同构、与设置页分段器同源。 */
@Composable
private fun HistoryGroupSegmentBar(
    groupByHost: Boolean,
    onSelectGroupByHost: (Boolean) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val cardColor = functionalCardColor()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp)
            .clip(CircleShape)
            .background(cs.surfaceContainerHigh)
            .border(0.8.dp, cs.outlineVariant, CircleShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        HistorySegmentOption(
            label = stringResource(R.string.history_group_by_time),
            selected = !groupByHost,
            cardColor = cardColor,
            onClick = { onSelectGroupByHost(false) },
            modifier = Modifier.weight(1f)
        )
        HistorySegmentOption(
            label = stringResource(R.string.history_group_by_host),
            selected = groupByHost,
            cardColor = cardColor,
            onClick = { onSelectGroupByHost(true) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun HistorySegmentOption(
    label: String,
    selected: Boolean,
    cardColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) cardColor else Color.Transparent,
        animationSpec = tween(Motion.SHORT, easing = Motion.EmphasizedDecel),
        label = "history_seg_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) cs.primary else cs.onSurfaceVariant,
        animationSpec = tween(Motion.SHORT, easing = Motion.EmphasizedDecel),
        label = "history_seg_fg"
    )
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = bg,
        contentColor = fg,
        tonalElevation = 0.dp,
        shadowElevation = if (selected) 1.dp else 0.dp,
        modifier = modifier.height(34.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = AppText.caption,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 列表底部状态:还有更多时转圈加载,已到末页显示"没有更多了"。 */
@Composable
private fun LoadMoreFooter(hasMore: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        if (hasMore) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Text(
                text = stringResource(R.string.items_no_more),
                style = AppText.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HistoryList(
    items: List<BrowseHistoryEntity>,
    groupByHost: Boolean,
    hasMore: Boolean,
    listState: LazyListState,
    onClick: (BrowseHistoryEntity) -> Unit,
    onSwipeDelete: (BrowseHistoryEntity) -> Unit,
    onLoadMore: () -> Unit
) {
    // 滚动接近底部时加载下一页:最后一个可见项索引 >= 总数 - 阈值,且还有更多
    val reachedBottom by remember {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = listState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 3
        }
    }
    LaunchedEffect(reachedBottom, hasMore) {
        if (reachedBottom && hasMore) onLoadMore()
    }

    // 按 host 或按日期分组(均保留组内时间倒序)
    val context = LocalContext.current
    val groupedByHost = remember(items, groupByHost) {
        if (groupByHost) items.groupBy { it.host } else emptyMap()
    }
    val groupedByDay = remember(items, groupByHost) {
        if (!groupByHost) {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            items.groupBy { fmt.format(Date(it.visitedAt)) }
        } else emptyMap()
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        if (groupByHost) {
            groupedByHost.forEach { (host, group) ->
                item(key = "header_$host") {
                    SectionHeader(title = host)
                }
                items(items = group, key = { e -> "g:${e.url}" }) { e ->
                    HistoryRow(
                        entity = e,
                        showHost = false, // 分组头已显示 host,行内不再重复
                        onClick = { onClick(e) },
                        onSwipeDelete = { onSwipeDelete(e) },
                        modifier = Modifier.animateItem(
                            fadeInSpec = null,
                            fadeOutSpec = tween(Motion.MEDIUM, easing = Motion.EmphasizedAccel),
                            placementSpec = spring(stiffness = Motion.SPRING_STIFFNESS)
                        )
                    )
                }
            }
        } else {
            groupedByDay.forEach { (dayKey, group) ->
                item(key = "day_$dayKey") {
                    SectionHeader(title = archiveDateLabel(context, dayKey))
                }
                items(items = group, key = { e -> "t:${e.url}" }) { e ->
                    HistoryRow(
                        entity = e,
                        showHost = true,
                        onClick = { onClick(e) },
                        onSwipeDelete = { onSwipeDelete(e) },
                        modifier = Modifier.animateItem(
                            fadeInSpec = null,
                            fadeOutSpec = tween(Motion.MEDIUM, easing = Motion.EmphasizedAccel),
                            placementSpec = spring(stiffness = Motion.SPRING_STIFFNESS)
                        )
                    )
                }
            }
        }

        // 底部加载指示:还有更多时显示转圈,已到末页显示"没有更多了"
        if (items.isNotEmpty()) {
            item(key = "footer") {
                LoadMoreFooter(hasMore = hasMore)
            }
        }
    }
}

/**
 * 单条历史行 —— 可左滑删除。
 *
 * 视觉:
 *  - 左:48dp 圆角块,底色按 host 哈希取三档强调色之一(12% alpha),中央 host 首字母大写
 *  - 标题(titleMedium/SemiBold,2 行省略)
 *  - 副行:host(可选) · 来源 · 相对时间;末尾 visitCount>1 时 ×N 徽章
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun HistoryRow(
    entity: BrowseHistoryEntity,
    showHost: Boolean,
    onClick: () -> Unit,
    onSwipeDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val onQuickAction = LocalFeedQuickAction.current
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = {
            if (it == SwipeToDismissBoxValue.EndToStart) {
                // 删除真正提交的那一刻给确认触感(半程回弹不震)
                haptics.confirm()
                onSwipeDelete()
                true
            } else false
        },
        positionalThreshold = { distance -> distance * 0.5f }
    )

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(MaterialTheme.shapes.medium)
            .border(BorderStroke(1.dp, cs.outlineVariant), MaterialTheme.shapes.medium),
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(cs.errorContainer)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Text(
                    text = stringResource(R.string.history_delete),
                    style = AppText.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onErrorContainer
                )
            }
        },
        enableDismissFromStartToEnd = false
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(functionalCardColor())
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick,
                    onLongClick = onQuickAction?.let { act ->
                        { act(entity.url, entity.title, entity.source.orEmpty()) }
                    }
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 字母占位块:host 首字母大写 + 按 host 哈希选色
            val (tileBg, tileFg) = hostAccent(host = entity.host, cs = cs)
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(tileBg.copy(alpha = AppAlpha.badgeOverlay)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = entity.host.firstOrNull()?.uppercase() ?: "?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = tileFg
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entity.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                // 副行:host · 来源 · 相对时间,弱色
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (showHost && entity.host.isNotBlank()) {
                        MetaText(entity.host, modifier = Modifier.weight(1f, fill = false))
                        MetaDot()
                    }
                    if (!entity.source.isNullOrBlank()) {
                        MetaText(entity.source)
                        MetaDot()
                    }
                    MetaText(formatRelativeAgo(context, entity.visitedAt))
                    if (entity.visitCount > 1) {
                        Spacer(Modifier.width(2.dp))
                        VisitBadge(count = entity.visitCount)
                    }
                    // 阅读进度徽章:深浅适中才显示(太浅/读完不标),提示可「继续上次阅读」
                    if (entity.progress in 8..92) {
                        Spacer(Modifier.width(2.dp))
                        ProgressBadge(percent = entity.progress)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = AppText.caption,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun MetaDot() {
    Text(
        text = "·",
        style = AppText.caption,
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

/** 访问次数徽章:×N,强调色小字。 */
@Composable
private fun VisitBadge(count: Int) {
    Box(
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = AppAlpha.badgeOverlay))
            .padding(horizontal = 4.dp, vertical = 1.dp)
    ) {
        Text(
            text = "×$count",
            style = AppText.caption,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

/** 阅读进度徽章:N%,tertiary 强调(与 ×N 访问徽章区分),语义 = 可继续上次阅读。 */
@Composable
private fun ProgressBadge(percent: Int) {
    Box(
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(MaterialTheme.colorScheme.tertiary.copy(alpha = AppAlpha.badgeOverlay))
            .padding(horizontal = 4.dp, vertical = 1.dp)
    ) {
        Text(
            text = stringResource(R.string.webview_progress_badge, percent),
            style = AppText.caption,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.tertiary
        )
    }
}

/**
 * 按 host 字符串哈希选三档强调色之一。
 * 同一站点始终同色,视觉上形成隐式分组。
 */
private fun hostAccent(
    host: String,
    cs: androidx.compose.material3.ColorScheme
): Pair<Color, Color> {
    val bucket = (host.hashCode().toInt() and 0x7fffffff) % 3
    return when (bucket) {
        0 -> cs.primary to cs.primary
        1 -> cs.secondary to cs.secondary
        else -> cs.tertiary to cs.tertiary
    }
}

/**
 * 相对时间格式化(与 GitHubTrendingScreen.formatRefreshAgo 同源,语义一致)。
 * <1 分「刚刚」;<60 分「N 分钟前」;<24h「N 小时前」;<7d「N 天前」;更早显示日期。
 */
private fun formatRelativeAgo(context: Context, visitedAtMillis: Long): String {
    val res = context.resources
    val diff = System.currentTimeMillis() - visitedAtMillis
    val minutes = diff / 60_000L
    return when {
        minutes < 1 -> context.getString(R.string.time_just_now)
        minutes < 60 -> minutes.toInt().let { res.getQuantityString(R.plurals.time_minutes_ago, it, it) }
        minutes < 60 * 24 -> (minutes / 60).toInt().let { res.getQuantityString(R.plurals.time_hours_ago, it, it) }
        minutes < 60 * 24 * 7 -> (minutes / (60 * 24)).toInt().let { res.getQuantityString(R.plurals.time_days_ago, it, it) }
        else -> SimpleDateFormat(context.getString(R.string.date_fmt_month_day_time_dash), Locale.getDefault()).format(Date(visitedAtMillis))
    }
}
