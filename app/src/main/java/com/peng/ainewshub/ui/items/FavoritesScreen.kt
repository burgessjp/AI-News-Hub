package com.peng.ainewshub.ui.items

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peng.ainewshub.R
import com.peng.ainewshub.data.db.FavoriteGroupWithCount
import com.peng.ainewshub.data.db.FavoriteTagCount
import com.peng.ainewshub.data.repo.ArticleSnapshotRepository
import com.peng.ainewshub.data.repo.FavoriteGroupFilter
import com.peng.ainewshub.data.repo.FavoritesRepository
import com.peng.ainewshub.ui.EmptyState
import com.peng.ainewshub.ui.FavoriteItemUi
import com.peng.ainewshub.ui.FavoritesViewModel
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.AppDialog
import com.peng.ainewshub.ui.components.AppDropdownMenu
import com.peng.ainewshub.ui.components.AppDropdownMenuItem
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.SnapshotSavedBadge
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.TopBarIconButton
import com.peng.ainewshub.ui.components.functionalCardColor
import com.peng.ainewshub.ui.components.functionalPageColor
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MAX_VISIBLE_ROW_TAGS = 3

/**
 * 收藏屏 —— 永久留存的高价值文章，支持单层分组与扁平标签轻量归类。
 *
 * 交互：
 *  - 顶栏右上：展开/收起页内搜索（全库匹配标题 / 域名 / 来源 / 标签）；清空全部收藏（保留自定义分组）
 *  - 分组 Chip 条：有自定义分组时按需显隐；长按自定义分组可重命名或删除
 *  - 标签筛选条：当前分组存在标签时按需显隐，单选与分组做交集筛选
 *  - 列表项：点击打开原文；长按拉起 [FavoriteOrganizeSheet] 归类；左滑删除并支持撤销
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    repo: FavoritesRepository,
    snapshotRepo: ArticleSnapshotRepository? = null,
    onBack: () -> Unit,
    onOpenUrl: (String, String, String?) -> Unit,
    // 滚动状态由 MainActivity 按 Page 持有：进 WebView 返回后保持位置
    listState: LazyListState,
    vm: FavoritesViewModel = viewModel(
        key = "favorites",
        factory = FavoritesViewModel.Factory(repo, snapshotRepo)
    )
) {
    val listSnapshot by vm.listSnapshot.collectAsStateWithLifecycle()
    val favorites = listSnapshot.items
    val hasMore = listSnapshot.hasMore
    val totalCount by vm.totalCount.collectAsStateWithLifecycle()
    val ungroupedCount by vm.ungroupedCount.collectAsStateWithLifecycle()
    val groups by vm.groups.collectAsStateWithLifecycle()
    val availableTags by vm.availableTags.collectAsStateWithLifecycle()
    val selectedGroup by vm.selectedGroup.collectAsStateWithLifecycle()
    val selectedTag by vm.selectedTag.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()

    var showClearDialog by rememberSaveable { mutableStateOf(false) }
    var showCreateGroupDialog by rememberSaveable { mutableStateOf(false) }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var renamingGroup by remember { mutableStateOf<FavoriteGroupWithCount?>(null) }
    var deletingGroup by remember { mutableStateOf<FavoriteGroupWithCount?>(null) }
    var deletingItem by remember { mutableStateOf<FavoriteItemUi?>(null) }
    var organizingItem by remember { mutableStateOf<Pair<String, String>?>(null) }
    val showSearchBar = searchExpanded || searchQuery.isNotEmpty()
    val closeSearch = {
        searchExpanded = false
        if (searchQuery.isNotEmpty()) vm.setSearchQuery("")
    }
    BackHandler(enabled = showSearchBar, onBack = closeSearch)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()

    if (showClearDialog) {
        AppDialog(
            onDismissRequest = { showClearDialog = false },
            title = stringResource(R.string.favorites_clear_dialog_title),
            confirmText = stringResource(R.string.items_clear),
            onConfirm = {
                vm.clearAll()
                searchExpanded = false
                showClearDialog = false
            },
            dismissText = stringResource(R.string.common_cancel),
            onDismiss = { showClearDialog = false },
            destructive = true
        ) {
            Text(
                text = pluralStringResource(R.plurals.favorites_clear_dialog_message, totalCount, totalCount),
                style = AppText.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showCreateGroupDialog) {
        FavoriteGroupNameDialog(
            title = stringResource(R.string.favorites_group_create_title),
            initialName = "",
            confirmText = stringResource(R.string.favorites_group_create_confirm),
            onDismiss = { showCreateGroupDialog = false },
            onConfirm = { name ->
                scope.launch {
                    if (vm.createGroup(name)) {
                        showCreateGroupDialog = false
                    } else {
                        UiToasts.show(context.getString(R.string.favorites_group_duplicate))
                    }
                }
            }
        )
    }

    renamingGroup?.let { group ->
        FavoriteGroupNameDialog(
            title = stringResource(R.string.favorites_group_rename_title),
            initialName = group.name,
            confirmText = stringResource(R.string.common_save),
            onDismiss = { renamingGroup = null },
            onConfirm = { newName ->
                scope.launch {
                    if (vm.renameGroup(group.id, newName)) {
                        renamingGroup = null
                    } else {
                        UiToasts.show(context.getString(R.string.favorites_group_duplicate))
                    }
                }
            }
        )
    }

    deletingGroup?.let { group ->
        AppDialog(
            onDismissRequest = { deletingGroup = null },
            title = stringResource(R.string.favorites_group_delete_title, group.name),
            confirmText = stringResource(R.string.history_delete),
            onConfirm = {
                vm.deleteGroup(group.id)
                deletingGroup = null
                UiToasts.show(context.getString(R.string.favorites_group_deleted, group.name))
            },
            dismissText = stringResource(R.string.common_cancel),
            onDismiss = { deletingGroup = null },
            destructive = true
        ) {
            Text(
                text = stringResource(R.string.favorites_group_delete_message),
                style = AppText.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    deletingItem?.let { item ->
        AppDialog(
            onDismissRequest = { deletingItem = null },
            title = stringResource(R.string.favorites_delete_dialog_title),
            confirmText = stringResource(R.string.history_delete),
            onConfirm = {
                haptics.confirm()
                deletingItem = null
                vm.deleteWithUndo(item) { undo ->
                    UiToasts.show(
                        context.getString(R.string.history_deleted),
                        context.getString(R.string.history_undo),
                        onAction = undo
                    )
                }
            },
            dismissText = stringResource(R.string.common_cancel),
            onDismiss = { deletingItem = null },
            destructive = true
        ) {
            Text(
                text = stringResource(R.string.favorites_delete_dialog_message, item.entity.title),
                style = AppText.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    organizingItem?.let { (url, title) ->
        FavoriteOrganizeSheet(
            url = url,
            fallbackTitle = title,
            repo = repo,
            onDismiss = { organizingItem = null }
        )
    }

    Scaffold(
        containerColor = functionalPageColor(),
        topBar = {
            Box {
                // 统一 0..1 物理进度驱动整组顶栏微动效：底层 TopAppBar 槽位尺寸零变化，绝不重排抖动
                val searchProgress by animateFloatAsState(
                    targetValue = if (showSearchBar) 1f else 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Motion.SPRING_STIFFNESS
                    ),
                    label = "favoritesTopBarSearchProgress"
                )
                val titleAlpha = (1f - searchProgress * 1.6f).coerceIn(0f, 1f)
                val actionsAlpha = (1f - searchProgress * 2.2f).coerceIn(0f, 1f)
                val navBackAlpha = (1f - searchProgress).coerceIn(0f, 1f)

                AppTopBar(
                    title = stringResource(R.string.favorites_title),
                    titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                    navigationIcon = {
                        TopBarBackButton(
                            onClick = onBack,
                            modifier = Modifier.graphicsLayer {
                                alpha = navBackAlpha
                                rotationZ = -45f * searchProgress
                            }
                        )
                    },
                    titleContent = {
                        Text(
                            text = stringResource(R.string.favorites_title),
                            style = AppText.titleSection,
                            fontSize = AppTopBarDefaults.secondaryTitleFontSize,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer {
                                alpha = titleAlpha
                                translationX = -16.dp.toPx() * searchProgress
                            }
                        )
                    },
                    actions = {
                        if (totalCount > 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.graphicsLayer {
                                    alpha = actionsAlpha
                                    val s = 1f - 0.12f * searchProgress
                                    scaleX = s
                                    scaleY = s
                                }
                            ) {
                                TopBarIconButton(
                                    onClick = { searchExpanded = true },
                                    icon = Icons.Outlined.Search,
                                    contentDescription = stringResource(R.string.common_search)
                                )
                                TopBarIconButton(
                                    onClick = { showClearDialog = true },
                                    icon = Icons.Outlined.DeleteOutline,
                                    contentDescription = stringResource(R.string.items_clear)
                                )
                            }
                        }
                    }
                )

                // 顶栏搜索叠加层：胶囊从右侧 34dp 圆钮平滑向左展开铺满，左上角 ← 原地旋变为 ✕；
                // 内部输入框用 requiredWidth 锁死最终宽度，卷轴式展开零折行、零抖动。
                if (showSearchBar || searchProgress > 0.01f) {
                    Row(
                        modifier = Modifier
                            .matchParentSize()
                            .windowInsetsPadding(TopAppBarDefaults.windowInsets)
                            .height(64.dp)
                            .then(
                                if (showSearchBar) {
                                    Modifier.clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {}
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .padding(start = 4.dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TopBarIconButton(
                            onClick = closeSearch,
                            icon = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.common_cancel),
                            modifier = Modifier.graphicsLayer {
                                alpha = searchProgress
                                rotationZ = 45f * (1f - searchProgress)
                            }
                        )
                        Spacer(Modifier.width(4.dp))
                        FavoritesTopBarSearchField(
                            query = searchQuery,
                            autoFocus = searchExpanded && searchQuery.isEmpty(),
                            expandProgress = searchProgress,
                            onQueryChange = vm::setSearchQuery,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (totalCount == 0) {
                EmptyState(
                    title = stringResource(R.string.favorites_empty_title),
                    subtitle = stringResource(R.string.favorites_empty_subtitle),
                )
            } else {
                // 分组筛选条：仅在存在自定义分组时显示，0 分组时零占用
                if (groups.isNotEmpty()) {
                    FavoritesGroupStrip(
                        totalCount = totalCount,
                        ungroupedCount = ungroupedCount,
                        groups = groups,
                        selectedGroup = selectedGroup,
                        topPadding = 4.dp,
                        onSelectGroup = vm::selectGroup,
                        onCreateGroupClick = { showCreateGroupDialog = true },
                        onRenameGroup = { renamingGroup = it },
                        onDeleteGroup = { deletingGroup = it }
                    )
                }

                // 标签筛选条：仅在当前分组视图存在标签时显示，平滑展开/收起避免列表跳动
                AnimatedVisibility(
                    visible = availableTags.isNotEmpty(),
                    enter = expandVertically(tween(Motion.SHORT)) + fadeIn(tween(Motion.SHORT)),
                    exit = shrinkVertically(tween(Motion.SHORT)) + fadeOut(tween(Motion.SHORT))
                ) {
                    FavoritesTagStrip(
                        tags = availableTags,
                        selectedTag = selectedTag,
                        topPadding = if (groups.isEmpty()) 4.dp else 0.dp,
                        onToggleTag = vm::toggleTag
                    )
                }

                val activeFilterKey = listSnapshot.group to listSnapshot.tag
                var lastRenderedFilterKey by remember { mutableStateOf(activeFilterKey) }
                LaunchedEffect(activeFilterKey) {
                    if (lastRenderedFilterKey != activeFilterKey) {
                        lastRenderedFilterKey = activeFilterKey
                        listState.scrollToItem(0)
                    }
                }

                if (favorites.isEmpty()) {
                    EmptyState(
                        title = stringResource(R.string.search_no_result_title),
                        subtitle = stringResource(R.string.favorites_filter_empty_subtitle)
                    )
                } else {
                    FavoritesList(
                        filterKey = activeFilterKey,
                        items = favorites,
                        showGroupBadge = listSnapshot.group == FavoriteGroupFilter.All,
                        hasMore = hasMore,
                        listState = listState,
                        onClick = { item ->
                            onOpenUrl(item.entity.url, item.entity.title, item.entity.source)
                        },
                        onLongClick = { item ->
                            haptics.tick()
                            organizingItem = item.entity.url to item.entity.title
                        },
                        onRequestDelete = { item ->
                            deletingItem = item
                        },
                        onLoadMore = vm::loadMore
                    )
                }
            }
        }
    }
}

/** 顶栏内联搜索胶囊 —— 34dp 视觉高度与 [TopBarBackButton] 齐平，从右侧平滑展开铺满。 */
@Composable
private fun FavoritesTopBarSearchField(
    query: String,
    autoFocus: Boolean,
    expandProgress: Float,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            // 等展开动画过半再唤起键盘，避免 IME 弹出与胶囊展开抢帧
            delay(Motion.SHORT.toLong())
            focusRequester.requestFocus()
        }
    }
    val pillAlpha = (expandProgress * 4f).coerceIn(0f, 1f)
    val contentAlpha = ((expandProgress - 0.35f) / 0.65f).coerceIn(0f, 1f)

    BoxWithConstraints(
        modifier = modifier.height(34.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        val fullWidth = maxWidth
        val currentWidth = lerp(34.dp, fullWidth, expandProgress).coerceAtMost(fullWidth)
        Box(
            modifier = Modifier
                .width(currentWidth)
                .height(34.dp)
                .graphicsLayer { alpha = pillAlpha }
                .clip(CircleShape)
                .background(cs.surfaceContainerLow)
                .border(0.8.dp, cs.outlineVariant, CircleShape),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                modifier = Modifier
                    .requiredWidth(fullWidth)
                    .fillMaxHeight()
                    .graphicsLayer { alpha = contentAlpha }
                    .padding(start = 12.dp, end = if (query.isNotEmpty()) 2.dp else 12.dp),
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
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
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
    }
}

/** 横向分组筛选条：全部 / 未分组 / 自定义分组（长按管理） / + 分组。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoritesGroupStrip(
    totalCount: Int,
    ungroupedCount: Int,
    groups: List<FavoriteGroupWithCount>,
    selectedGroup: FavoriteGroupFilter,
    topPadding: Dp = 0.dp,
    onSelectGroup: (FavoriteGroupFilter) -> Unit,
    onCreateGroupClick: () -> Unit,
    onRenameGroup: (FavoriteGroupWithCount) -> Unit,
    onDeleteGroup: (FavoriteGroupWithCount) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val stripState = rememberLazyListState()

    // 切换选中分组时平滑滚入视野，避免边缘分组 Chip 被裁切半截
    LaunchedEffect(selectedGroup, groups, ungroupedCount) {
        val hasUngrouped = ungroupedCount > 0
        val targetIndex = when (selectedGroup) {
            FavoriteGroupFilter.All -> 0
            FavoriteGroupFilter.Ungrouped -> if (hasUngrouped) 1 else 0
            is FavoriteGroupFilter.Group -> {
                val idx = groups.indexOfFirst { it.id == selectedGroup.groupId }
                if (idx >= 0) (if (hasUngrouped) 2 else 1) + idx else -1
            }
        }
        if (targetIndex < 0) return@LaunchedEffect
        val visible = stripState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIndex }
        val viewportStart = stripState.layoutInfo.viewportStartOffset
        val viewportEnd = stripState.layoutInfo.viewportEndOffset
        val fullyVisible = visible != null &&
            visible.offset >= viewportStart &&
            visible.offset + visible.size <= viewportEnd
        if (!fullyVisible) {
            stripState.animateScrollToItem(targetIndex)
        }
    }

    LazyRow(
        state = stripState,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topPadding)
            .height(38.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item(key = "all") {
            GroupFilterChip(
                label = stringResource(R.string.favorites_group_all),
                count = totalCount,
                selected = selectedGroup == FavoriteGroupFilter.All,
                onClick = {
                    if (selectedGroup != FavoriteGroupFilter.All) {
                        haptics.tick()
                        onSelectGroup(FavoriteGroupFilter.All)
                    }
                }
            )
        }
        if (ungroupedCount > 0) {
            item(key = "ungrouped") {
                GroupFilterChip(
                    label = stringResource(R.string.favorites_group_ungrouped),
                    count = ungroupedCount,
                    selected = selectedGroup == FavoriteGroupFilter.Ungrouped,
                    onClick = {
                        if (selectedGroup != FavoriteGroupFilter.Ungrouped) {
                            haptics.tick()
                            onSelectGroup(FavoriteGroupFilter.Ungrouped)
                        }
                    }
                )
            }
        }
        items(items = groups, key = { it.id }) { group ->
            var menuExpanded by remember { mutableStateOf(false) }
            val targetFilter = FavoriteGroupFilter.Group(group.id)
            Box {
                GroupFilterChip(
                    label = group.name,
                    count = group.count,
                    selected = selectedGroup == targetFilter,
                    onClick = {
                        if (selectedGroup != targetFilter) {
                            haptics.tick()
                            onSelectGroup(targetFilter)
                        }
                    },
                    onLongClick = {
                        haptics.tick()
                        menuExpanded = true
                    }
                )
                AppDropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    AppDropdownMenuItem(
                        text = stringResource(R.string.favorites_group_rename_action),
                        icon = Icons.Outlined.Edit,
                        onClick = {
                            menuExpanded = false
                            onRenameGroup(group)
                        }
                    )
                    AppDropdownMenuItem(
                        text = stringResource(R.string.favorites_group_delete_action),
                        icon = Icons.Outlined.DeleteOutline,
                        destructive = true,
                        onClick = {
                            menuExpanded = false
                            onDeleteGroup(group)
                        }
                    )
                }
            }
        }
        item(key = "add_group") {
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .clip(CircleShape)
                    .border(1.dp, cs.outlineVariant, CircleShape)
                    .clickable(onClick = onCreateGroupClick)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = stringResource(R.string.favorites_group_add_chip),
                    style = AppText.caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupFilterChip(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) cs.onSurface else functionalCardColor(),
        animationSpec = tween(Motion.SHORT),
        label = "groupChipBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) cs.surface else cs.onSurfaceVariant,
        animationSpec = tween(Motion.SHORT),
        label = "groupChipFg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) cs.onSurface else cs.outlineVariant,
        animationSpec = tween(Motion.SHORT),
        label = "groupChipBorder"
    )

    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, borderColor, CircleShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = label,
            style = AppText.bodySmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = count.toString(),
            style = AppText.caption,
            color = fg.copy(alpha = AppAlpha.primaryEmphasis)
        )
    }
}

/** 横向标签筛选条：紧凑 `#tag` 胶囊，单选与当前分组做交集筛选。 */
@Composable
private fun FavoritesTagStrip(
    tags: List<FavoriteTagCount>,
    selectedTag: String?,
    topPadding: Dp = 0.dp,
    onToggleTag: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val tagShape = MaterialTheme.shapes.extraSmall
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topPadding)
            .height(30.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(items = tags, key = { it.tag }) { item ->
            val selected = selectedTag == item.tag
            Box(
                modifier = Modifier
                    .height(24.dp)
                    .clip(tagShape)
                    .background(
                        if (selected) cs.primary.copy(alpha = AppAlpha.badgeOverlay) else cs.surfaceContainer
                    )
                    .then(
                        if (selected) {
                            Modifier.border(1.dp, cs.primary.copy(alpha = AppAlpha.badgeOutline), tagShape)
                        } else {
                            Modifier
                        }
                    )
                    .clickable { onToggleTag(item.tag) }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "#${item.tag}",
                    style = AppText.caption,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) cs.primary else cs.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

/** 列表底部状态：还有更多时转圈加载，已到末页显示"没有更多了"。 */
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
    filterKey: Any,
    items: List<FavoriteItemUi>,
    showGroupBadge: Boolean,
    hasMore: Boolean,
    listState: LazyListState,
    onClick: (FavoriteItemUi) -> Unit,
    onLongClick: (FavoriteItemUi) -> Unit,
    onRequestDelete: (FavoriteItemUi) -> Unit,
    onLoadMore: () -> Unit
) {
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

    // 按分组/标签视图重建 LazyColumn 子树：切换分组时零旧卡片乱飞与淡出重叠，
    // 同分组内删除单条时 filterKey 不变，保留 animateItem 平滑收起动画。
    key(filterKey) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp)
        ) {
            items(items = items, key = { item -> item.entity.url }) { item ->
                FavoriteRow(
                    item = item,
                    showGroupBadge = showGroupBadge,
                    onClick = { onClick(item) },
                    onLongClick = { onLongClick(item) },
                    onRequestDelete = { onRequestDelete(item) },
                    modifier = Modifier.animateItem(
                        fadeInSpec = null,
                        fadeOutSpec = tween(Motion.MEDIUM, easing = Motion.EmphasizedAccel),
                        placementSpec = spring(stiffness = Motion.SPRING_STIFFNESS)
                    )
                )
            }

            if (items.isNotEmpty()) {
                item(key = "footer") {
                    LoadMoreFooter(hasMore = hasMore)
                }
            }
        }
    }
}

/**
 * 单条收藏行 —— 点击打开原文，长按归类，左滑弹出删除确认。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun FavoriteRow(
    item: FavoriteItemUi,
    showGroupBadge: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val entity = item.entity
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val currentOnRequestDelete by rememberUpdatedState(onRequestDelete)
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = {
            if (it == SwipeToDismissBoxValue.EndToStart) {
                haptics.tick()
                currentOnRequestDelete()
                false
            } else false
        },
        positionalThreshold = { distance -> distance * 0.4f }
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
                    onLongClick = onLongClick
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                    if (item.hasSnapshot) {
                        SnapshotSavedBadge()
                    }
                }

                val badgeGroupName = if (showGroupBadge) item.groupName else null
                if (badgeGroupName != null || item.tags.isNotEmpty()) {
                    Spacer(Modifier.height(7.dp))
                    val visibleTags = item.tags.take(MAX_VISIBLE_ROW_TAGS)
                    val extraCount = item.tags.size - visibleTags.size
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (badgeGroupName != null) {
                            Box(
                                modifier = Modifier
                                    .clip(MaterialTheme.shapes.extraSmall)
                                    .background(cs.secondary.copy(alpha = AppAlpha.badgeOverlay))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = badgeGroupName,
                                    style = AppText.caption,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        visibleTags.forEach { tag ->
                            Box(
                                modifier = Modifier
                                    .clip(MaterialTheme.shapes.extraSmall)
                                    .border(0.8.dp, cs.outlineVariant, MaterialTheme.shapes.extraSmall)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "#$tag",
                                    style = AppText.caption,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (extraCount > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(MaterialTheme.shapes.extraSmall)
                                    .border(0.8.dp, cs.outlineVariant, MaterialTheme.shapes.extraSmall)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "+$extraCount",
                                    style = AppText.caption,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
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

private fun hostAccent(
    host: String,
    cs: androidx.compose.material3.ColorScheme
): Pair<Color, Color> {
    val bucket = (host.hashCode() and 0x7fffffff) % 3
    return when (bucket) {
        0 -> cs.primary to cs.primary
        1 -> cs.secondary to cs.secondary
        else -> cs.tertiary to cs.tertiary
    }
}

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
