package com.peng.ainewshub.ui.items

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import com.peng.ainewshub.ui.components.AppDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.content.Context
import com.peng.ainewshub.R
import com.peng.ainewshub.data.db.FavoriteEntity
import com.peng.ainewshub.data.repo.FavoritesRepository
import com.peng.ainewshub.ui.EmptyState
import com.peng.ainewshub.ui.FavoritesViewModel
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.TopBarIconButton
import com.peng.ainewshub.ui.components.functionalCardColor
import com.peng.ainewshub.ui.components.functionalPageColor
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 收藏(稍后读)屏 —— 用户在 WebView 顶栏点星收藏的文章。
 *
 * 数据来自 [FavoritesRepository](Room),按收藏时间倒序分页展示。
 *
 * 交互:
 *  - 顶栏右上:清空全部(确认弹窗)
 *  - 列表项:字母占位块 + 标题 + host·来源·相对时间,点击重新打开
 *  - 左滑单条删除,行淡出、下方行平滑上移;撤销走全局轻提示胶囊(顶部)
 *  - 空态:复用 [EmptyState]
 *
 * @param repo 由 MainActivity 注入的进程级仓库单例
 * @param onBack 返回
 * @param onOpenUrl (url, title, source) —— 重打开时 source 透传实体上的旧值
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    repo: FavoritesRepository,
    onBack: () -> Unit,
    onOpenUrl: (String, String, String?) -> Unit,
    // 滚动状态由 MainActivity 按 Page 持有:进 WebView 返回后保持位置
    listState: LazyListState,
    vm: FavoritesViewModel = viewModel(
        key = "favorites",
        factory = FavoritesViewModel.Factory(repo)
    )
) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val count by vm.count.collectAsStateWithLifecycle()
    val hasMore by vm.hasMore.collectAsStateWithLifecycle()

    var showClearDialog by rememberSaveable { mutableStateOf(false) }
    var filterQuery by rememberSaveable { mutableStateOf("") }
    val filteredFavorites = remember(favorites, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) favorites
        else favorites.filter { e ->
            e.title.lowercase().contains(q) ||
                e.host.lowercase().contains(q) ||
                (e.source?.lowercase()?.contains(q) == true)
        }
    }
    val context = LocalContext.current

    if (showClearDialog) {
        AppDialog(
            onDismissRequest = { showClearDialog = false },
            title = stringResource(R.string.favorites_clear_dialog_title),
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
                text = pluralStringResource(R.plurals.favorites_clear_dialog_message, count, count),
                style = AppText.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    Scaffold(
        containerColor = functionalPageColor(),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.favorites_title),
                titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                navigationIcon = { TopBarBackButton(onClick = onBack) },
                actions = {
                    // 清空(有数据时才显示):中性圆形垃圾桶图标,与左侧返回键镜像对称
                    if (favorites.isNotEmpty()) {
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
        Column(modifier = Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (favorites.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.favorites_empty_title),
                    subtitle = stringResource(R.string.favorites_empty_subtitle),
                )
            } else {
                // 页内轻量关键词筛选条
                FavoritesFilterBar(
                    query = filterQuery,
                    onQueryChange = { filterQuery = it }
                )
                if (filteredFavorites.isEmpty()) {
                    EmptyState(
                        title = stringResource(R.string.search_no_result_title),
                        subtitle = stringResource(R.string.items_try_other_keyword)
                    )
                } else {
                    FavoritesList(
                        items = filteredFavorites,
                        hasMore = hasMore && filterQuery.isBlank(),
                        listState = listState,
                        onClick = { e -> onOpenUrl(e.url, e.title, e.source) },
                        onSwipeDelete = { e ->
                            vm.delete(e.url)
                            UiToasts.show(
                                context.getString(R.string.history_deleted),
                                context.getString(R.string.history_undo)
                            ) {
                                vm.restore(e)
                            }
                        },
                        onLoadMore = vm::loadMore
                    )
                }
            }
        }
    }
}

/** 收藏页内轻量关键词筛选条 —— 与本地搜索页胶囊输入框对齐。 */
@Composable
private fun FavoritesFilterBar(
    query: String,
    onQueryChange: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)
            .height(40.dp)
            .clip(CircleShape)
            .background(functionalCardColor())
            .border(0.8.dp, cs.outlineVariant, CircleShape)
            .padding(start = 14.dp, end = if (query.isNotEmpty()) 2.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TextStyle(
                color = cs.onSurface,
                fontSize = AppText.bodySmall.fontSize,
                lineHeight = AppText.bodySmall.lineHeight
            ),
            cursorBrush = SolidColor(cs.primary),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.favorites_filter_hint),
                            style = AppText.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                    inner()
                }
            },
            modifier = Modifier.weight(1f)
        )
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(1f)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = androidx.compose.material3.ripple(),
                        onClick = { onQueryChange("") }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "×",
                    style = AppText.body,
                    color = cs.onSurfaceVariant
                )
            }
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
private fun FavoritesList(
    items: List<FavoriteEntity>,
    hasMore: Boolean,
    listState: LazyListState,
    onClick: (FavoriteEntity) -> Unit,
    onSwipeDelete: (FavoriteEntity) -> Unit,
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

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        items(items = items, key = { e -> e.url }) { e ->
            FavoriteRow(
                entity = e,
                onClick = { onClick(e) },
                onSwipeDelete = { onSwipeDelete(e) },
                // 删除淡出 + 下方行 spring 上移;分页追加的行不播入场(与
                // ItemsScreen 的 animateItem 决策同因:批量追加动画拖慢测量)
                modifier = Modifier.animateItem(
                    fadeInSpec = null,
                    fadeOutSpec = tween(Motion.MEDIUM, easing = Motion.EmphasizedAccel),
                    placementSpec = spring(stiffness = Motion.SPRING_STIFFNESS)
                )
            )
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
 * 单条收藏行 —— 可左滑删除。
 *
 * 视觉与浏览历史行一致:
 *  - 左:40dp 圆角块,底色按 host 哈希取三档强调色之一(12% alpha),中央 host 首字母大写
 *  - 标题(titleSmall/SemiBold,2 行省略)
 *  - 副行:host · 来源 · 相对时间,弱色
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FavoriteRow(
    entity: FavoriteEntity,
    onClick: () -> Unit,
    onSwipeDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val haptics = rememberHaptics()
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
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick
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
                    if (entity.host.isNotBlank()) {
                        MetaText(entity.host, modifier = Modifier.weight(1f, fill = false))
                        MetaDot()
                    }
                    if (!entity.source.isNullOrBlank()) {
                        MetaText(entity.source)
                        MetaDot()
                    }
                    MetaText(formatRelativeAgo(context, entity.savedAt))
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

/**
 * 按 host 字符串哈希选三档强调色之一(与浏览历史行配色档一致)。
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
 * 相对时间格式化(与浏览历史行同源,语义一致)。
 * <1 分「刚刚」;<60 分「N 分钟前」;<24h「N 小时前」;<7d「N 天前」;更早显示日期。
 */
private fun formatRelativeAgo(context: Context, savedAtMillis: Long): String {
    val res = context.resources
    val diff = System.currentTimeMillis() - savedAtMillis
    val minutes = diff / 60_000L
    return when {
        minutes < 1 -> context.getString(R.string.time_just_now)
        minutes < 60 -> minutes.toInt().let { res.getQuantityString(R.plurals.time_minutes_ago, it, it) }
        minutes < 60 * 24 -> (minutes / 60).toInt().let { res.getQuantityString(R.plurals.time_hours_ago, it, it) }
        minutes < 60 * 24 * 7 -> (minutes / (60 * 24)).toInt().let { res.getQuantityString(R.plurals.time_days_ago, it, it) }
        else -> SimpleDateFormat(context.getString(R.string.date_fmt_month_day_time_dash), Locale.getDefault()).format(Date(savedAtMillis))
    }
}
