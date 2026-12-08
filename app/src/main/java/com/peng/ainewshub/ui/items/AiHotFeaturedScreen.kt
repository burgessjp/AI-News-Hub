package com.peng.ainewshub.ui.items

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peng.ainewshub.R
import com.peng.ainewshub.data.model.AiHotFeaturedItem
import com.peng.ainewshub.ui.AiHotFeaturedViewModel
import com.peng.ainewshub.ui.UiState
import com.peng.ainewshub.ui.components.LocalFeedQuickAction
import com.peng.ainewshub.ui.components.RankBadge
import com.peng.ainewshub.ui.components.RowDividerIfNeeded
import com.peng.ainewshub.ui.components.SourceListScaffold
import com.peng.ainewshub.ui.components.rememberReadUrls
import com.peng.ainewshub.ui.components.updateTimeHeader
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText

/**
 * AIHot 精选归档列表二级页 —— 视觉与架构完全对齐 [OpenAiAnthropicNewsScreen]。
 *
 * 数据恒走数据脚本抓取的 gitcode 归档快照(TOP20),点击直达内置 WebView,
 * 不再单独请求实时分页 API 或跳转独立详情页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiHotFeaturedScreen(
    onBack: () -> Unit,
    onOpenUrl: (String, String) -> Unit,
    listState: LazyListState,
    vm: AiHotFeaturedViewModel = viewModel(key = "aihot_featured")
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val lastRefreshAt by vm.lastRefreshAt.collectAsStateWithLifecycle()
    val isRefreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val readUrls = rememberReadUrls()
    val onQuickAction = LocalFeedQuickAction.current
    val sourceTitle = stringResource(R.string.source_title_aihot_featured)

    SourceListScaffold(
        title = sourceTitle,
        onBack = onBack,
        state = state,
        isRefreshing = isRefreshing,
        onForceRefresh = { vm.forceRefresh() },
        listState = listState
    ) {
        val items = (state as UiState.Success).data
        updateTimeHeader(lastRefreshAt)
        itemsIndexed(items = items, key = { _, item -> item.id }) { index, item ->
            AiHotFeaturedRow(
                item = item,
                isRead = item.url in readUrls,
                onClick = { onOpenUrl(item.url, item.title) },
                onLongClick = onQuickAction?.let { act -> { act(item.url, item.title, sourceTitle) } }
            )
            RowDividerIfNeeded(index, items.size)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AiHotFeaturedRow(
    item: AiHotFeaturedItem,
    isRead: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val titleColor = if (isRead) cs.onSurface.copy(alpha = AppAlpha.readDim) else cs.onSurface

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            RankBadge(rank = item.rank, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = AppText.titleItem,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.summary.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = item.summary,
                        style = AppText.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val datePart = item.publishedAt.take(10)
                val metaParts = buildList {
                    if (item.source.isNotBlank()) add(item.source)
                    if (item.category.isNotBlank()) add(item.category)
                    if (datePart.isNotBlank()) add(datePart)
                }
                if (metaParts.isNotEmpty() || item.score > 0) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (item.score > 0) {
                            Text(
                                text = "${item.score}",
                                style = AppText.caption,
                                fontWeight = FontWeight.Bold,
                                color = cs.primary,
                                modifier = Modifier
                                    .clip(MaterialTheme.shapes.extraSmall)
                                    .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (metaParts.isNotEmpty()) {
                            Text(
                                text = metaParts.joinToString(" · "),
                                style = AppText.caption,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
