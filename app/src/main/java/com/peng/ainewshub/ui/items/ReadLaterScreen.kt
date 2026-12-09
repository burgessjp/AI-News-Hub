package com.peng.ainewshub.ui.items

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.peng.ainewshub.R
import com.peng.ainewshub.data.db.ArticleSummaryEntity
import com.peng.ainewshub.data.db.ReadLaterEntity
import com.peng.ainewshub.data.repo.ArticleSnapshotRepository
import com.peng.ainewshub.data.repo.ArticleSummaryRepository
import com.peng.ainewshub.data.repo.BrowseHistoryRepository
import com.peng.ainewshub.data.repo.FavoritesRepository
import com.peng.ainewshub.data.repo.ReadLaterRepository
import com.peng.ainewshub.data.repo.formatSummaryForCopy
import com.peng.ainewshub.data.repo.hostOf
import com.peng.ainewshub.data.repo.toArticleSummary
import com.peng.ainewshub.ui.EmptyState
import com.peng.ainewshub.ui.ReadLaterTimeBucket
import com.peng.ainewshub.ui.ReadLaterViewModel
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.AppDialog
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.SectionHeader
import com.peng.ainewshub.ui.components.SnapshotSavedBadge
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.TopBarIconButton
import com.peng.ainewshub.ui.components.copyToClipboard
import com.peng.ainewshub.ui.components.functionalCardColor
import com.peng.ainewshub.ui.components.functionalPageColor
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.groupReadLaterByTime
import com.peng.ainewshub.ui.lookupReadLaterProgress
import com.peng.ainewshub.ui.nav.extractSharedLink
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.webview.AiSummarySheet
import com.peng.ainewshub.ui.webview.AiSummaryUiState
import com.peng.ainewshub.ui.webview.READING_COMPLETE_THRESHOLD
import com.peng.ainewshub.ui.webview.cleanShareUrl
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 稍后读（待读队列）屏 —— 承接外部分享链接与暂时没空阅读的文章。
 *
 * 与收藏的区分：
 *  - 展示阅读状态（未读小圆点 / 已读进度百分比）；
 *  - 行尾一键「转入收藏」或「标为已读并移出」（左滑同效，均支持撤销）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadLaterScreen(
    readLaterRepo: ReadLaterRepository,
    favoritesRepo: FavoritesRepository,
    browseHistoryRepo: BrowseHistoryRepository,
    articleSummaryRepo: ArticleSummaryRepository? = null,
    snapshotRepo: ArticleSnapshotRepository? = null,
    onBack: () -> Unit,
    onOpenUrl: (String, String, String?) -> Unit,
    listState: LazyListState,
    vm: ReadLaterViewModel = viewModel(
        key = "read_later",
        factory = ReadLaterViewModel.Factory(
            readLaterRepo,
            favoritesRepo,
            browseHistoryRepo,
            articleSummaryRepo,
            snapshotRepo
        )
    )
) {
    val items by vm.items.collectAsStateWithLifecycle()
    val count by vm.count.collectAsStateWithLifecycle()
    val hasMore by vm.hasMore.collectAsStateWithLifecycle()
    val readProgress by vm.readProgress.collectAsStateWithLifecycle()
    val readProgressByCleanUrl by vm.readProgressByCleanUrl.collectAsStateWithLifecycle()
    val summariesByCleanUrl by vm.summariesByCleanUrl.collectAsStateWithLifecycle()
    val savedSnapshotCleanUrls by vm.savedSnapshotCleanUrls.collectAsStateWithLifecycle()

    var showClearDialog by rememberSaveable { mutableStateOf(false) }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var activeSummary by remember { mutableStateOf<ArticleSummaryEntity?>(null) }
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val externalSourceLabel = stringResource(R.string.read_later_source_external)

    activeSummary?.let { entity ->
        val summary = remember(entity) { entity.toArticleSummary(fromCache = true) }
        AiSummarySheet(
            title = entity.title,
            host = entity.host,
            state = AiSummaryUiState.Success(summary),
            onDismiss = { activeSummary = null },
            onCopy = { s ->
                val text = formatSummaryForCopy(
                    title = entity.title,
                    url = entity.url,
                    summary = s,
                    isEnglish = entity.lang.startsWith("en", ignoreCase = true)
                )
                copyToClipboard(context, text)
                UiToasts.show(context.getString(R.string.common_copied))
            },
            onOpenOriginal = {
                activeSummary = null
                onOpenUrl(entity.url, entity.title, entity.source)
            }
        )
    }

    if (showAddDialog) {
        AddReadLaterDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { url, title ->
                showAddDialog = false
                vm.add(url, title, externalSourceLabel) { added ->
                    UiToasts.show(
                        context.getString(
                            if (added) R.string.share_link_saved
                            else R.string.share_link_already_saved
                        )
                    )
                }
            }
        )
    }

    if (showClearDialog) {
        AppDialog(
            onDismissRequest = { showClearDialog = false },
            title = stringResource(R.string.read_later_clear_dialog_title),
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
                text = pluralStringResource(R.plurals.read_later_clear_dialog_message, count, count),
                style = AppText.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    Scaffold(
        containerColor = functionalPageColor(),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.read_later_title),
                titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                navigationIcon = { TopBarBackButton(onClick = onBack) },
                actions = {
                    TopBarIconButton(
                        onClick = { showAddDialog = true },
                        icon = Icons.Outlined.Add,
                        contentDescription = stringResource(R.string.read_later_add_title)
                    )
                    if (items.isNotEmpty()) {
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (items.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.read_later_empty_title),
                    subtitle = stringResource(R.string.read_later_empty_subtitle)
                )
            } else {
                ReadLaterList(
                    items = items,
                    readProgress = readProgress,
                    readProgressByCleanUrl = readProgressByCleanUrl,
                    summariesByCleanUrl = summariesByCleanUrl,
                    savedSnapshotCleanUrls = savedSnapshotCleanUrls,
                    hasMore = hasMore,
                    listState = listState,
                    onClick = { e -> onOpenUrl(e.url, e.title, e.source) },
                    onOpenSummary = { entity -> activeSummary = entity },
                    onMarkDone = { e ->
                        haptics.confirm()
                        vm.removeWithUndo(e) { undo ->
                            UiToasts.show(
                                context.getString(R.string.read_later_removed),
                                context.getString(R.string.history_undo),
                                onAction = undo
                            )
                        }
                    },
                    onMoveToFavorites = { e ->
                        haptics.confirm()
                        vm.moveToFavoritesWithUndo(e) { undo ->
                            UiToasts.show(
                                context.getString(R.string.read_later_moved_to_favorites),
                                context.getString(R.string.history_undo),
                                onAction = undo
                            )
                        }
                    },
                    onLoadMore = vm::loadMore
                )
            }
        }
    }
}

@Composable
private fun ReadLaterList(
    items: List<ReadLaterEntity>,
    readProgress: Map<String, Int>,
    readProgressByCleanUrl: Map<String, Int>,
    summariesByCleanUrl: Map<String, ArticleSummaryEntity>,
    savedSnapshotCleanUrls: Set<String>,
    hasMore: Boolean,
    listState: LazyListState,
    onClick: (ReadLaterEntity) -> Unit,
    onOpenSummary: (ArticleSummaryEntity) -> Unit,
    onMarkDone: (ReadLaterEntity) -> Unit,
    onMoveToFavorites: (ReadLaterEntity) -> Unit,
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

    val grouped = remember(items) { groupReadLaterByTime(items) }
    val showGroupHeaders = grouped.size > 1

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        grouped.forEach { (bucket, groupItems) ->
            if (showGroupHeaders) {
                item(key = "header_${bucket.name}") {
                    SectionHeader(title = readLaterBucketLabel(bucket))
                }
            }
            items(items = groupItems, key = { e -> e.url }) { e ->
                val (visited, progress) = lookupReadLaterProgress(e.url, readProgress, readProgressByCleanUrl)
                val cleanUrl = cleanShareUrl(e.url)
                val summaryEntity = summariesByCleanUrl[cleanUrl]
                val hasSnapshot = cleanUrl in savedSnapshotCleanUrls
                ReadLaterRow(
                    entity = e,
                    visited = visited,
                    progress = progress,
                    hasSummary = summaryEntity != null,
                    hasSnapshot = hasSnapshot,
                    onClick = { onClick(e) },
                    onOpenSummary = summaryEntity?.let { s -> { onOpenSummary(s) } },
                    onMarkDone = { onMarkDone(e) },
                    onMoveToFavorites = { onMoveToFavorites(e) },
                    modifier = Modifier.animateItem(
                        fadeInSpec = null,
                        fadeOutSpec = tween(Motion.MEDIUM, easing = Motion.EmphasizedAccel),
                        placementSpec = spring(stiffness = Motion.SPRING_STIFFNESS)
                    )
                )
            }
        }
        if (items.isNotEmpty()) {
            item(key = "footer") {
                ReadLaterLoadMoreFooter(hasMore = hasMore)
            }
        }
    }
}

@Composable
private fun readLaterBucketLabel(bucket: ReadLaterTimeBucket): String = when (bucket) {
    ReadLaterTimeBucket.TODAY -> stringResource(R.string.read_later_bucket_today)
    ReadLaterTimeBucket.YESTERDAY -> stringResource(R.string.read_later_bucket_yesterday)
    ReadLaterTimeBucket.LAST_7_DAYS -> stringResource(R.string.read_later_bucket_last_7_days)
    ReadLaterTimeBucket.EARLIER -> stringResource(R.string.read_later_bucket_earlier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadLaterRow(
    entity: ReadLaterEntity,
    visited: Boolean,
    progress: Int,
    hasSummary: Boolean,
    hasSnapshot: Boolean,
    onClick: () -> Unit,
    onOpenSummary: (() -> Unit)?,
    onMarkDone: () -> Unit,
    onMoveToFavorites: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val externalSourceLabel = stringResource(R.string.read_later_source_external)
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = {
            if (it == SwipeToDismissBoxValue.EndToStart) {
                onMarkDone()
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
                    .background(cs.primaryContainer)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Text(
                    text = stringResource(R.string.read_later_action_done),
                    style = AppText.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onPrimaryContainer
                )
            }
        },
        enableDismissFromStartToEnd = false
    ) {
        val sourceLabel = remember(entity.host, entity.source, externalSourceLabel) {
            resolveReadLaterSourceLabel(entity.host, entity.source, externalSourceLabel)
        }
        val progressDisplay = resolveReadLaterProgress(visited, progress)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(functionalCardColor())
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick
                )
                .padding(start = 14.dp, end = 12.dp, top = 11.dp, bottom = 8.dp)
        ) {
            // 第一层（眉标）：未读圆点 + 唯一来源标识 + 时间（左），阅读进度（右，仅阅读中/已读完显示）
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!visited) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(cs.primary)
                        )
                    }
                    if (sourceLabel.isNotEmpty()) {
                        ReadLaterMetaText(sourceLabel, modifier = Modifier.weight(1f, fill = false))
                        ReadLaterMetaDot()
                    }
                    ReadLaterMetaText(formatReadLaterTime(context, entity.addedAt))
                }
                when (progressDisplay) {
                    is ReadLaterProgressDisplay.InProgress -> {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.read_later_progress, progressDisplay.percent),
                            style = AppText.caption,
                            fontWeight = FontWeight.Medium,
                            color = cs.primary,
                            maxLines = 1
                        )
                    }
                    ReadLaterProgressDisplay.Finished -> {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.read_later_progress_finished),
                            style = AppText.caption,
                            fontWeight = FontWeight.Medium,
                            color = cs.primary,
                            maxLines = 1
                        )
                    }
                    ReadLaterProgressDisplay.Unread,
                    ReadLaterProgressDisplay.Zero -> Unit
                }
            }

            Spacer(Modifier.height(6.dp))

            // 第二层（主体）：通栏标题，避免被右侧按钮或元信息挤压
            Text(
                text = entity.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (visited) cs.onSurface.copy(alpha = AppAlpha.readDim) else cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(6.dp))

            // 第三层（底栏）：左放离线快照 / AI 总结状态徽章，右放转入收藏与标为已读快捷操作
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (hasSnapshot) {
                        SnapshotSavedBadge()
                    }
                    if (hasSummary && onOpenSummary != null) {
                        val badgeShape = MaterialTheme.shapes.extraSmall
                        Box(
                            modifier = Modifier
                                .clip(badgeShape)
                                .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay))
                                .border(0.5.dp, cs.primary.copy(alpha = AppAlpha.badgeOutline), badgeShape)
                                .clickable(onClick = onOpenSummary)
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.webview_action_summary),
                                style = AppText.caption,
                                fontWeight = FontWeight.Medium,
                                color = cs.primary,
                                maxLines = 1
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onMoveToFavorites),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.StarOutline,
                            contentDescription = stringResource(R.string.read_later_action_move_favorite),
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onMarkDone),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircleOutline,
                            contentDescription = stringResource(R.string.read_later_action_done),
                            tint = cs.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadLaterLoadMoreFooter(hasMore: Boolean) {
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
private fun ReadLaterMetaText(text: String, modifier: Modifier = Modifier) {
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
private fun ReadLaterMetaDot() {
    Text(
        text = "·",
        style = AppText.caption,
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

/**
 * 解析稍后读卡片的唯一来源标识，避免同时堆叠域名与「外部链接」造成信息冗余：
 *  - App 内聚合源（如 HackerNews / GitHub Trending）优先展示源名；
 *  - 外部分享/手动添加链接（「外部链接」/ Shared link 或无源名）优先展示域名。
 */
internal fun resolveReadLaterSourceLabel(
    host: String,
    source: String?,
    externalSourceLabel: String
): String {
    val cleanSource = source?.trim().orEmpty()
    val cleanHost = host.trim()
    val isExternalPlaceholder = cleanSource.equals(externalSourceLabel, ignoreCase = true) ||
        cleanSource.equals("外部链接", ignoreCase = true) ||
        cleanSource.equals("Shared link", ignoreCase = true)
    return when {
        cleanSource.isNotEmpty() && !isExternalPlaceholder -> cleanSource
        cleanHost.isNotEmpty() -> cleanHost
        else -> cleanSource
    }
}

/** 稍后读条目进度展示态：未读不标 / 已打开未滑动标 0% / 阅读中标百分比 / 到达底端标「已读完」。 */
internal sealed interface ReadLaterProgressDisplay {
    data object Unread : ReadLaterProgressDisplay
    data object Zero : ReadLaterProgressDisplay
    data class InProgress(val percent: Int) : ReadLaterProgressDisplay
    data object Finished : ReadLaterProgressDisplay
}

internal fun resolveReadLaterProgress(visited: Boolean, progress: Int): ReadLaterProgressDisplay {
    if (!visited) return ReadLaterProgressDisplay.Unread
    val clamped = progress.coerceIn(0, 100)
    return when {
        clamped <= 0 -> ReadLaterProgressDisplay.Zero
        clamped >= READING_COMPLETE_THRESHOLD -> ReadLaterProgressDisplay.Finished
        else -> ReadLaterProgressDisplay.InProgress(clamped)
    }
}

private fun formatReadLaterTime(context: Context, addedAtMillis: Long): String {
    val res = context.resources
    val diff = System.currentTimeMillis() - addedAtMillis
    val minutes = diff / 60_000L
    return when {
        minutes < 1 -> context.getString(R.string.time_just_now)
        minutes < 60 -> minutes.toInt().let { res.getQuantityString(R.plurals.time_minutes_ago, it, it) }
        minutes < 60 * 24 -> (minutes / 60).toInt().let { res.getQuantityString(R.plurals.time_hours_ago, it, it) }
        minutes < 60 * 24 * 7 -> (minutes / (60 * 24)).toInt().let { res.getQuantityString(R.plurals.time_days_ago, it, it) }
        else -> SimpleDateFormat(context.getString(R.string.date_fmt_month_day_time_dash), Locale.getDefault()).format(Date(addedAtMillis))
    }
}

/**
 * 手动添加稍后读弹窗 —— 仅在用户主动点击「粘贴」时读取剪贴板，
 * 并复用 [extractSharedLink] 从整段分享文案中自动提取合法 http(s) 链接与标题。
 */
@Composable
private fun AddReadLaterDialog(
    onDismiss: () -> Unit,
    onAdd: (url: String, title: String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    val parsed = remember(input) { extractSharedLink(input) }

    AppDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.read_later_add_title),
        confirmText = stringResource(R.string.read_later_add_confirm),
        onConfirm = {
            val link = parsed
            if (link != null) {
                onAdd(link.url, link.title)
            } else {
                UiToasts.show(context.getString(R.string.read_later_add_invalid))
            }
        },
        dismissText = stringResource(R.string.common_cancel),
        onDismiss = onDismiss
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 76.dp, max = 140.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(cs.surfaceContainerLow)
                    .border(BorderStroke(0.8.dp, cs.outlineVariant), MaterialTheme.shapes.medium)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    textStyle = TextStyle(
                        color = cs.onSurface,
                        fontSize = AppText.bodySmall.fontSize,
                        lineHeight = AppText.bodySmall.lineHeight
                    ),
                    cursorBrush = SolidColor(cs.primary),
                    decorationBox = { inner ->
                        if (input.isEmpty()) {
                            Text(
                                text = stringResource(R.string.read_later_add_hint),
                                style = AppText.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                        inner()
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    when {
                        parsed != null -> {
                            Text(
                                text = hostOf(parsed.url),
                                style = AppText.caption,
                                fontWeight = FontWeight.Medium,
                                color = cs.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        input.isNotBlank() -> {
                            Text(
                                text = stringResource(R.string.read_later_add_invalid),
                                style = AppText.caption,
                                color = cs.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay))
                        .clickable {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                            if (text.isNullOrEmpty()) {
                                UiToasts.show(context.getString(R.string.read_later_clipboard_empty))
                            } else {
                                input = text
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentPaste,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = stringResource(R.string.read_later_action_paste),
                        style = AppText.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.primary
                    )
                }
            }
        }
    }
}
