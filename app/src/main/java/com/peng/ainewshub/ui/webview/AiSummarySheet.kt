package com.peng.ainewshub.ui.webview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import com.peng.ainewshub.ui.components.AppBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.ArticleSummary
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText

/** 网页 AI 总结弹层的 UI 状态。 */
internal sealed interface AiSummaryUiState {
    data class Loading(
        val thinkingEnabled: Boolean,
        val streamingReasoning: String = "",
        val streamingContentChars: Int = 0
    ) : AiSummaryUiState
    data class Success(val summary: ArticleSummary) : AiSummaryUiState
    data class Error(val message: String, val canRetry: Boolean = true) : AiSummaryUiState
}

/**
 * 网页 AI 总结底部弹层 —— 纸墨日报编辑排版:
 * - 头部:「✦ AI 总结」标识 + 「重新生成」/「复制」操作 + 模型/思考/缓存胶囊标签;
 * - 加载态:进度指示 + 区分思考模式的提示文案 + 「取消」;
 * - 成功态:可选折叠思考过程 + 一句话核心结论引用块 + 带加粗小标题的核心要点 + 「✦ AI 洞察」卡片;
 * - 失败态:错误提示 + 「重试」。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AiSummarySheet(
    title: String,
    host: String,
    state: AiSummaryUiState,
    onDismiss: () -> Unit,
    onRegenerate: (() -> Unit)? = null,
    onCopy: (ArticleSummary) -> Unit,
    onShareCard: ((ArticleSummary) -> Unit)? = null,
    onOpenOriginal: (() -> Unit)? = null,
    onCancelLoading: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val cs = MaterialTheme.colorScheme

    AppBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            // 顶部标题与操作行
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "✦",
                        style = AppText.titleItem,
                        color = cs.primary
                    )
                    Text(
                        text = stringResource(R.string.webview_summary_sheet_title),
                        style = AppText.titleItem,
                        color = cs.onSurface
                    )
                }
                if (state is AiSummaryUiState.Success) {
                    if (onRegenerate != null) {
                        Text(
                            text = stringResource(R.string.webview_summary_action_regenerate),
                            style = AppText.bodySmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable(onClick = onRegenerate)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.webview_summary_action_copy),
                        style = AppText.bodySmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onCopy(state.summary) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                    if (onShareCard != null) {
                        Text(
                            text = stringResource(R.string.webview_summary_action_share),
                            style = AppText.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.primary,
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onShareCard(state.summary) }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                    if (onOpenOriginal != null) {
                        Text(
                            text = stringResource(R.string.ai_summaries_open_original),
                            style = AppText.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.primary,
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable(onClick = onOpenOriginal)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (title.isNotBlank() || host.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = title.ifBlank { host },
                    style = AppText.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // AI 身份与运行模式徽章行(显性展示模型、思考强度与缓存来源)
            if (state is AiSummaryUiState.Success) {
                val summary = state.summary
                val chips = buildList<Pair<String, Boolean>> {
                    if (summary.model.isNotBlank()) add(summary.model to false)
                    if (summary.thinkingEnabled) {
                        val effort = summary.reasoningEffort
                        val label = if (!effort.isNullOrBlank()) {
                            stringResource(R.string.webview_summary_meta_thinking_effort, effort)
                        } else {
                            stringResource(R.string.webview_summary_meta_thinking)
                        }
                        add(label to true)
                    }
                    if (summary.fromCache) {
                        add(stringResource(R.string.webview_summary_meta_cached) to false)
                    }
                }
                if (chips.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        chips.forEach { (label, accent) ->
                            SummaryMetaChip(label = label, accent = accent)
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = cs.outlineVariant, thickness = 0.5.dp)
            Spacer(Modifier.height(16.dp))

            when (state) {
                is AiSummaryUiState.Loading -> {
                    SummaryLoadingBody(
                        thinkingEnabled = state.thinkingEnabled,
                        streamingReasoning = state.streamingReasoning,
                        streamingContentChars = state.streamingContentChars,
                        onCancel = onCancelLoading
                    )
                }
                is AiSummaryUiState.Error -> {
                    SummaryErrorBody(
                        message = state.message,
                        canRetry = state.canRetry && onRegenerate != null,
                        onRetry = { onRegenerate?.invoke() }
                    )
                }
                is AiSummaryUiState.Success -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        SummarySuccessBody(summary = state.summary)
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryMetaChip(
    label: String,
    accent: Boolean
) {
    val cs = MaterialTheme.colorScheme
    val bg = if (accent) {
        cs.primary.copy(alpha = AppAlpha.badgeOverlay)
    } else {
        cs.surfaceContainerLow
    }
    val fg = if (accent) cs.primary else cs.onSurfaceVariant
    val borderColor = if (accent) {
        cs.primary.copy(alpha = AppAlpha.badgeOutline)
    } else {
        cs.outlineVariant
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(24.dp)
            .clip(CircleShape)
            .background(bg)
            .border(0.5.dp, borderColor, CircleShape)
            .padding(horizontal = 9.dp)
    ) {
        Text(
            text = label,
            style = AppText.caption,
            color = fg,
            fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun SummaryLoadingBody(
    thinkingEnabled: Boolean,
    streamingReasoning: String,
    streamingContentChars: Int,
    onCancel: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var reasoningExpanded by rememberSaveable { mutableStateOf(true) }
    val statusText = when {
        streamingContentChars > 0 -> stringResource(R.string.webview_summary_streaming_writing)
        streamingReasoning.isNotBlank() || thinkingEnabled -> stringResource(R.string.webview_summary_loading_thinking)
        else -> stringResource(R.string.webview_summary_loading)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = cs.primary
            )
            Text(
                text = statusText,
                style = AppText.body,
                color = cs.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.common_cancel))
            }
        }
        if (streamingReasoning.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .background(cs.surfaceContainerLow)
                    .border(0.5.dp, cs.outlineVariant, MaterialTheme.shapes.small)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { reasoningExpanded = !reasoningExpanded }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            if (reasoningExpanded) R.string.webview_summary_thinking_hide
                            else R.string.webview_summary_thinking_show
                        ),
                        style = AppText.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (reasoningExpanded) "▲" else "▼",
                        style = AppText.caption,
                        color = cs.onSurfaceVariant
                    )
                }
                AnimatedVisibility(visible = reasoningExpanded) {
                    Text(
                        text = streamingReasoning,
                        style = AppText.bodySmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryErrorBody(
    message: String,
    canRetry: Boolean,
    onRetry: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = message,
            style = AppText.body,
            color = cs.onSurfaceVariant
        )
        if (canRetry) {
            TextButton(onClick = onRetry) {
                Text(stringResource(R.string.common_retry))
            }
        }
    }
}

@Composable
private fun SummarySuccessBody(summary: ArticleSummary) {
    val cs = MaterialTheme.colorScheme
    var reasoningExpanded by rememberSaveable(summary.generatedAtMs) { mutableStateOf(false) }

    // 思考过程(开启思考模式且模型返回 reasoning_content 时可折叠查看)
    if (summary.reasoningContent.isNotBlank()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .background(cs.surfaceContainerLow)
                .border(0.5.dp, cs.outlineVariant, MaterialTheme.shapes.small)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { reasoningExpanded = !reasoningExpanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(
                        if (reasoningExpanded) R.string.webview_summary_thinking_hide
                        else R.string.webview_summary_thinking_show
                    ),
                    style = AppText.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = cs.onSurfaceVariant
                )
            }
            AnimatedVisibility(visible = reasoningExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                ) {
                    HorizontalDivider(color = cs.outlineVariant, thickness = 0.5.dp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = summary.reasoningContent,
                        style = AppText.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (summary.isStructured) {
        // 一句话核心结论引用块
        if (summary.tldr.isNotBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.webview_summary_section_tldr),
                    style = AppText.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.primary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .clip(MaterialTheme.shapes.small)
                        .background(cs.surfaceContainerLow)
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(cs.primary)
                    )
                    Text(
                        text = summary.tldr,
                        style = AppText.body,
                        fontWeight = FontWeight.Medium,
                        color = cs.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }

        // 核心要点列表(支持 **小标题** 行内加粗,提升扫读效率)
        if (summary.keyPoints.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(
                    text = stringResource(R.string.webview_summary_section_points),
                    style = AppText.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurfaceVariant
                )
                summary.keyPoints.forEach { point ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "•",
                            style = AppText.body,
                            fontWeight = FontWeight.Bold,
                            color = cs.primary
                        )
                        Text(
                            text = renderInlineBold(point),
                            style = AppText.body,
                            color = cs.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // AI 洞察卡片(淡朱砂底 + 细描边,与客观要点分层)
        if (summary.contextNotes.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay))
                    .border(0.5.dp, cs.primary.copy(alpha = AppAlpha.badgeOutline), MaterialTheme.shapes.small)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(R.string.webview_summary_section_context),
                    style = AppText.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.primary
                )
                summary.contextNotes.forEach { note ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "–",
                            style = AppText.bodySmall,
                            color = cs.primary
                        )
                        Text(
                            text = renderInlineBold(note),
                            style = AppText.bodySmall,
                            color = cs.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    } else if (summary.fallbackText.isNotBlank()) {
        Text(
            text = summary.fallbackText,
            style = AppText.body,
            color = cs.onSurface
        )
    }

    if (summary.truncated) {
        HorizontalDivider(color = cs.outlineVariant, thickness = 0.5.dp)
        Text(
            text = stringResource(R.string.webview_summary_truncated_note),
            style = AppText.caption,
            color = cs.onSurfaceVariant
        )
    }
}

/**
 * 轻量行内加粗解析:把 `**关键词**` 渲染为 SemiBold,未闭合时原样输出,零外部依赖。
 */
internal fun renderInlineBold(text: String): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    while (cursor < text.length) {
        val start = text.indexOf("**", cursor)
        if (start < 0) {
            append(text.substring(cursor))
            break
        }
        val end = text.indexOf("**", start + 2)
        if (end < 0) {
            append(text.substring(cursor))
            break
        }
        if (start > cursor) {
            append(text.substring(cursor, start))
        }
        val boldSegment = text.substring(start + 2, end)
        if (boldSegment.isNotEmpty()) {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                append(boldSegment)
            }
        }
        cursor = end + 2
    }
}
