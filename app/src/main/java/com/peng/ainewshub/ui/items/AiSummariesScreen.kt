package com.peng.ainewshub.ui.items

import android.content.ClipData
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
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
import com.peng.ainewshub.data.repo.ArticleSummaryRepository
import com.peng.ainewshub.data.repo.formatSummaryForCopy
import com.peng.ainewshub.data.repo.toArticleSummary
import com.peng.ainewshub.ui.AiSummariesViewModel
import com.peng.ainewshub.ui.EmptyState
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.AppDialog
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.TopBarIconButton
import com.peng.ainewshub.ui.components.functionalCardColor
import com.peng.ainewshub.ui.components.functionalPageColor
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.webview.AiSummarySheet
import com.peng.ainewshub.ui.webview.AiSummaryUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * AI 总结历史屏 —— 集中展示用户用 AI 总结过的文章。
 *
 * 点击列表项直接弹出 [AiSummarySheet] 复看或复制总结，支持在弹层内一键「打开原文」，
 * 无需先加载网页再点总结。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSummariesScreen(
    repo: ArticleSummaryRepository,
    onBack: () -> Unit,
    onOpenUrl: (String, String, String?) -> Unit,
    listState: LazyListState,
    vm: AiSummariesViewModel = viewModel(
        key = "ai_summaries",
        factory = AiSummariesViewModel.Factory(repo)
    )
) {
    val summaries by vm.summaries.collectAsStateWithLifecycle()
    val count by vm.count.collectAsStateWithLifecycle()
    val hasMore by vm.hasMore.collectAsStateWithLifecycle()

    var showClearDialog by rememberSaveable { mutableStateOf(false) }
    var filterQuery by rememberSaveable { mutableStateOf("") }
    var activeEntity by remember { mutableStateOf<ArticleSummaryEntity?>(null) }
    val filtered = remember(summaries, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) summaries
        else summaries.filter { e ->
            e.title.lowercase().contains(q) ||
                e.tldr.lowercase().contains(q) ||
                e.host.lowercase().contains(q) ||
                (e.source?.lowercase()?.contains(q) == true)
        }
    }
    val context = LocalContext.current

    if (showClearDialog) {
        AppDialog(
            onDismissRequest = { showClearDialog = false },
            title = stringResource(R.string.ai_summaries_clear_dialog_title),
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
                text = pluralStringResource(R.plurals.ai_summaries_clear_dialog_message, count, count),
                style = AppText.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    activeEntity?.let { entity ->
        val summary = remember(entity) { entity.toArticleSummary(fromCache = true) }
        AiSummarySheet(
            title = entity.title,
            host = entity.host,
            state = AiSummaryUiState.Success(summary),
            onDismiss = { activeEntity = null },
            onCopy = { s ->
                val text = formatSummaryForCopy(
                    title = entity.title,
                    url = entity.url,
                    summary = s,
                    isEnglish = entity.lang.startsWith("en")
                )
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("ai_summary", text))
                UiToasts.show(context.getString(R.string.common_copied))
            },
            onOpenOriginal = {
                activeEntity = null
                onOpenUrl(entity.url, entity.title, entity.source)
            }
        )
    }

    Scaffold(
        containerColor = functionalPageColor(),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.ai_summaries_title),
                titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                navigationIcon = { TopBarBackButton(onClick = onBack) },
                actions = {
                    if (summaries.isNotEmpty()) {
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            if (summaries.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.ai_summaries_empty_title),
                    subtitle = stringResource(R.string.ai_summaries_empty_subtitle)
                )
            } else {
                SummariesFilterBar(
                    query = filterQuery,
                    onQueryChange = { filterQuery = it }
                )
                if (filtered.isEmpty()) {
                    EmptyState(
                        title = stringResource(R.string.search_no_result_title),
                        subtitle = stringResource(R.string.items_try_other_keyword)
                    )
                } else {
                    AiSummariesList(
                        items = filtered,
                        hasMore = hasMore && filterQuery.isBlank(),
                        listState = listState,
                        onClick = { activeEntity = it },
                        onSwipeDelete = { e ->
                            vm.delete(e.cleanUrl, e.lang)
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

@Composable
private fun SummariesFilterBar(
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
                            text = stringResource(R.string.ai_summaries_filter_hint),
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

@Composable
private fun AiSummariesList(
    items: List<ArticleSummaryEntity>,
    hasMore: Boolean,
    listState: LazyListState,
    onClick: (ArticleSummaryEntity) -> Unit,
    onSwipeDelete: (ArticleSummaryEntity) -> Unit,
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

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        items(items = items, key = { e -> "${e.cleanUrl}|${e.lang}" }) { e ->
            AiSummaryRow(
                entity = e,
                onClick = { onClick(e) },
                onSwipeDelete = { onSwipeDelete(e) },
                modifier = Modifier.animateItem(
                    fadeInSpec = null,
                    fadeOutSpec = tween(Motion.MEDIUM, easing = Motion.EmphasizedAccel),
                    placementSpec = spring(stiffness = Motion.SPRING_STIFFNESS)
                )
            )
        }
        if (items.isNotEmpty()) {
            item(key = "footer") {
                SummariesLoadMoreFooter(hasMore = hasMore)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiSummaryRow(
    entity: ArticleSummaryEntity,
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
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(18.dp)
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
                val preview = entity.tldr.ifBlank { entity.fallbackText }
                if (preview.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = preview,
                        style = AppText.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (entity.host.isNotBlank()) {
                        SummaryMetaText(entity.host, modifier = Modifier.weight(1f, fill = false))
                        SummaryMetaDot()
                    }
                    if (!entity.source.isNullOrBlank()) {
                        SummaryMetaText(entity.source)
                        SummaryMetaDot()
                    }
                    SummaryMetaText(formatSummaryTime(context, entity.generatedAt))
                }
            }
        }
    }
}

@Composable
private fun SummariesLoadMoreFooter(hasMore: Boolean) {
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
private fun SummaryMetaText(text: String, modifier: Modifier = Modifier) {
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
private fun SummaryMetaDot() {
    Text(
        text = "·",
        style = AppText.caption,
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

private fun formatSummaryTime(context: Context, generatedAtMillis: Long): String {
    val res = context.resources
    val diff = System.currentTimeMillis() - generatedAtMillis
    val minutes = diff / 60_000L
    return when {
        minutes < 1 -> context.getString(R.string.time_just_now)
        minutes < 60 -> minutes.toInt().let { res.getQuantityString(R.plurals.time_minutes_ago, it, it) }
        minutes < 60 * 24 -> (minutes / 60).toInt().let { res.getQuantityString(R.plurals.time_hours_ago, it, it) }
        minutes < 60 * 24 * 7 -> (minutes / (60 * 24)).toInt().let { res.getQuantityString(R.plurals.time_days_ago, it, it) }
        else -> SimpleDateFormat(context.getString(R.string.date_fmt_month_day_time_dash), Locale.getDefault()).format(Date(generatedAtMillis))
    }
}
