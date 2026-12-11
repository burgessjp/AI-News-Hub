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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.peng.ainewshub.data.repo.PartialArticleSummary
import com.peng.ainewshub.ui.components.AppBottomSheet
import com.peng.ainewshub.ui.components.ShimmerBox
import com.peng.ainewshub.ui.components.ShimmerHost
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import kotlinx.coroutines.delay
import java.util.Locale

/** 网页 AI 总结弹层的 UI 状态。 */
internal sealed interface AiSummaryUiState {
    data class Loading(
        val model: String = "",
        val thinkingEnabled: Boolean = false,
        val reasoningEffort: String? = null,
        val startedAtMs: Long = System.currentTimeMillis(),
        val thinkingDurationMs: Long? = null,
        val streamingReasoning: String = "",
        val partial: PartialArticleSummary = PartialArticleSummary()
    ) : AiSummaryUiState

    data class Success(val summary: ArticleSummary) : AiSummaryUiState
    data class Error(val message: String, val canRetry: Boolean = true) : AiSummaryUiState
}

/**
 * 网页 AI 总结底部弹层 —— 纸墨日报编辑排版:
 * - 头部:「✦ AI 总结」标识 + 「取消」/「重新生成」/「复制」/「分享」操作 + 模型/思考/缓存胶囊标签(流式与完成态结构一致,分割线不跳变);
 * - 容器稳定性:跳过半屏态并在流式会话期间锁定固定高度(78% 屏高),所有增长落在内部滚动视口,消除 BottomSheet 锚点重算抖动;
 * - 流式态:思考过程默认折叠仅显实时耗时(可按需展开,正文开始时自动收起),正文经增量解析直接复用正式版式渲染 TL;DR / 要点 / 洞察;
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val cs = MaterialTheme.colorScheme

    // 一旦本次弹层经历过流式生成,从 Loading 到 Success 始终锁定同一高度,避免完成瞬间二次跳变;
    // 从缓存/历史记录直接打开 Success 时保持自适应高度。
    var lockSheetHeight by remember { mutableStateOf(state is AiSummaryUiState.Loading) }
    if (state is AiSummaryUiState.Loading) {
        lockSheetHeight = true
    }

    val scrollState = rememberScrollState()
    var autoFollow by remember { mutableStateOf(true) }
    val reasoningSaveKey = if (state is AiSummaryUiState.Success && state.summary.fromCache) {
        state.summary.generatedAtMs
    } else {
        0L
    }
    var reasoningExpanded by rememberSaveable(reasoningSaveKey) { mutableStateOf(false) }

    // 每次发起新一轮流式生成时重置展开态与自动跟随
    val loadingStartMs = (state as? AiSummaryUiState.Loading)?.startedAtMs
    LaunchedEffect(loadingStartMs) {
        if (loadingStartMs != null) {
            reasoningExpanded = false
            autoFollow = true
            scrollState.scrollTo(0)
        }
    }

    // 思考转入正式正文输出瞬间自动收起思考卡片,把焦点让给 TL;DR
    val hasStreamingContent = (state as? AiSummaryUiState.Loading)?.partial?.hasVisibleContent == true
    LaunchedEffect(loadingStartMs, hasStreamingContent) {
        if (loadingStartMs != null && hasStreamingContent) {
            reasoningExpanded = false
        }
    }

    // 用户手动向上拖动时立即停止自动跟随;滑回底部附近时恢复
    LaunchedEffect(scrollState.isScrollInProgress, scrollState.value, scrollState.maxValue) {
        if (scrollState.isScrollInProgress) {
            autoFollow = scrollState.maxValue - scrollState.value <= 48
        }
    }
    LaunchedEffect(hasStreamingContent, scrollState.maxValue) {
        if (hasStreamingContent && autoFollow && scrollState.maxValue > scrollState.value) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (lockSheetHeight) Modifier.fillMaxHeight(0.78f) else Modifier)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            // 顶部标题与操作行(加载态与成功态同高,防止分割线下移)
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
                when (state) {
                    is AiSummaryUiState.Loading -> {
                        Text(
                            text = stringResource(R.string.common_cancel),
                            style = AppText.bodySmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable(onClick = onCancelLoading)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                    is AiSummaryUiState.Success -> {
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
                    is AiSummaryUiState.Error -> Unit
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

            // AI 身份与运行模式徽章行(加载态与成功态同步展示,保持头部分割线稳固)
            val metaModel = when (state) {
                is AiSummaryUiState.Loading -> state.model
                is AiSummaryUiState.Success -> state.summary.model
                is AiSummaryUiState.Error -> ""
            }
            val metaThinking = when (state) {
                is AiSummaryUiState.Loading -> state.thinkingEnabled
                is AiSummaryUiState.Success -> state.summary.thinkingEnabled
                is AiSummaryUiState.Error -> false
            }
            val metaEffort = when (state) {
                is AiSummaryUiState.Loading -> state.reasoningEffort
                is AiSummaryUiState.Success -> state.summary.reasoningEffort
                is AiSummaryUiState.Error -> null
            }
            val metaCached = (state as? AiSummaryUiState.Success)?.summary?.fromCache == true

            val chips = buildList<Pair<String, Boolean>> {
                if (metaModel.isNotBlank()) add(metaModel to false)
                if (metaThinking) {
                    val label = if (!metaEffort.isNullOrBlank()) {
                        stringResource(R.string.webview_summary_meta_thinking_effort, metaEffort)
                    } else {
                        stringResource(R.string.webview_summary_meta_thinking)
                    }
                    add(label to true)
                }
                if (metaCached) {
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

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = cs.outlineVariant, thickness = 0.5.dp)
            Spacer(Modifier.height(16.dp))

            val bodyModifier = if (lockSheetHeight) {
                Modifier.fillMaxWidth().weight(1f)
            } else {
                Modifier.fillMaxWidth()
            }

            when (state) {
                is AiSummaryUiState.Error -> {
                    SummaryErrorBody(
                        message = state.message,
                        canRetry = state.canRetry && onRegenerate != null,
                        onRetry = { onRegenerate?.invoke() },
                        modifier = bodyModifier
                    )
                }
                is AiSummaryUiState.Loading, is AiSummaryUiState.Success -> {
                    // Loading 与 Success 共用同一滚动容器,流式结束时滚动位置与视觉层次零跳变
                    Column(
                        modifier = bodyModifier.verticalScroll(scrollState),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        when (state) {
                            is AiSummaryUiState.Loading -> {
                                SummaryStreamingBody(
                                    state = state,
                                    reasoningExpanded = reasoningExpanded,
                                    onToggleReasoning = { reasoningExpanded = !reasoningExpanded }
                                )
                            }
                            is AiSummaryUiState.Success -> {
                                SummarySuccessBody(
                                    summary = state.summary,
                                    reasoningExpanded = reasoningExpanded,
                                    onToggleReasoning = { reasoningExpanded = !reasoningExpanded }
                                )
                            }
                            is AiSummaryUiState.Error -> Unit
                        }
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
private fun SummaryStreamingBody(
    state: AiSummaryUiState.Loading,
    reasoningExpanded: Boolean,
    onToggleReasoning: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val hasVisibleContent = state.partial.hasVisibleContent

    // 仅在尚未吐出正文时驱动耗时计时器,进入正文输出后立即冻结
    var nowMs by remember(state.startedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.startedAtMs, hasVisibleContent) {
        if (!hasVisibleContent) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(200L)
            }
        }
    }
    val elapsedMs = state.thinkingDurationMs ?: (nowMs - state.startedAtMs).coerceAtLeast(0L)
    val elapsedLabel = formatThinkingDuration(elapsedMs)

    // 思考过程卡片:默认折叠仅显状态与耗时,展开时限高内滚避免把正文挤出视口
    if (state.streamingReasoning.isNotBlank()) {
        val headerLabel = if (hasVisibleContent) {
            stringResource(R.string.webview_summary_thinking_done, elapsedLabel)
        } else {
            stringResource(R.string.webview_summary_thinking_live, elapsedLabel)
        }
        SummaryReasoningCard(
            headerLabel = headerLabel,
            reasoning = state.streamingReasoning,
            expanded = reasoningExpanded,
            isLiveThinking = !hasVisibleContent,
            boundedHeight = true,
            onToggle = onToggleReasoning
        )
    }

    if (!hasVisibleContent) {
        // 尚无正文且无思考流时(首包等待 / 非思考模式),展示紧凑状态提示
        if (state.streamingReasoning.isBlank()) {
            val statusText = if (state.thinkingEnabled) {
                stringResource(R.string.webview_summary_thinking_live, elapsedLabel)
            } else {
                stringResource(R.string.webview_summary_loading)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(15.dp),
                    strokeWidth = 2.dp,
                    color = cs.primary
                )
                Text(
                    text = statusText,
                    style = AppText.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        }
        SummaryStreamingSkeleton()
    } else {
        val partial = state.partial
        if (partial.tldr.isNotBlank() || partial.keyPoints.isNotEmpty() || partial.contextNotes.isNotEmpty()) {
            if (partial.tldr.isNotBlank()) {
                SummaryTldrSection(tldr = partial.tldr)
            }
            if (partial.keyPoints.isNotEmpty()) {
                SummaryKeyPointsSection(
                    keyPoints = partial.keyPoints,
                    streamingLastItem = partial.activeField == PartialArticleSummary.ActiveField.KEY_POINTS
                )
            }
            if (partial.contextNotes.isNotEmpty()) {
                SummaryContextNotesSection(
                    contextNotes = partial.contextNotes,
                    streamingLastItem = partial.activeField == PartialArticleSummary.ActiveField.CONTEXT_NOTES
                )
            }
        } else if (partial.fallbackText.isNotBlank()) {
            Text(
                text = partial.fallbackText,
                style = AppText.body,
                color = cs.onSurface
            )
        }

        // 底部轻量生成指示器,提示后续要点仍在流式补全
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 1.8.dp,
                color = cs.primary
            )
            Text(
                text = stringResource(R.string.webview_summary_streaming_writing),
                style = AppText.caption,
                color = cs.onSurfaceVariant
            )
        }
    }
}

/** 复用公共 ShimmerHost / ShimmerBox,以纸墨版式骨架安稳承接首字前的等待。 */
@Composable
private fun SummaryStreamingSkeleton() {
    val cs = MaterialTheme.colorScheme
    ShimmerHost {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 模拟「核心结论」引用块
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShimmerBox(modifier = Modifier.size(56.dp, 12.dp), cornerRadius = 4.dp)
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
                            .background(cs.primary.copy(alpha = AppAlpha.badgeOutline))
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.95f).height(14.dp), cornerRadius = 4.dp)
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.72f).height(14.dp), cornerRadius = 4.dp)
                    }
                }
            }

            // 模拟 3 条核心要点
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ShimmerBox(modifier = Modifier.size(56.dp, 12.dp), cornerRadius = 4.dp)
                val secondLineWidths = listOf(0.84f, 0.76f, 0.62f)
                secondLineWidths.forEach { secondWidth ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        ShimmerBox(
                            modifier = Modifier
                                .padding(top = 5.dp)
                                .size(5.dp),
                            cornerRadius = 3.dp
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ShimmerBox(modifier = Modifier.fillMaxWidth(0.96f).height(14.dp), cornerRadius = 4.dp)
                            ShimmerBox(modifier = Modifier.fillMaxWidth(secondWidth).height(14.dp), cornerRadius = 4.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryErrorBody(
    message: String,
    canRetry: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier.padding(vertical = 24.dp),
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
private fun SummarySuccessBody(
    summary: ArticleSummary,
    reasoningExpanded: Boolean,
    onToggleReasoning: () -> Unit
) {
    val cs = MaterialTheme.colorScheme

    // 思考过程(开启思考模式且模型返回 reasoning_content 时可折叠查看)
    if (summary.reasoningContent.isNotBlank()) {
        val headerLabel = stringResource(
            if (reasoningExpanded) R.string.webview_summary_thinking_hide
            else R.string.webview_summary_thinking_show
        )
        SummaryReasoningCard(
            headerLabel = headerLabel,
            reasoning = summary.reasoningContent,
            expanded = reasoningExpanded,
            isLiveThinking = false,
            boundedHeight = false,
            onToggle = onToggleReasoning
        )
    }

    if (summary.isStructured) {
        if (summary.tldr.isNotBlank()) {
            SummaryTldrSection(tldr = summary.tldr)
        }
        if (summary.keyPoints.isNotEmpty()) {
            SummaryKeyPointsSection(
                keyPoints = summary.keyPoints,
                streamingLastItem = false
            )
        }
        if (summary.contextNotes.isNotEmpty()) {
            SummaryContextNotesSection(
                contextNotes = summary.contextNotes,
                streamingLastItem = false
            )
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

@Composable
private fun SummaryReasoningCard(
    headerLabel: String,
    reasoning: String,
    expanded: Boolean,
    isLiveThinking: Boolean,
    boundedHeight: Boolean,
    onToggle: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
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
                .clickable(onClick = onToggle)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isLiveThinking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 1.8.dp,
                    color = cs.primary
                )
            }
            Text(
                text = headerLabel,
                style = AppText.bodySmall,
                fontWeight = FontWeight.Medium,
                color = cs.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(
                    if (expanded) R.string.webview_summary_thinking_collapse
                    else R.string.webview_summary_thinking_expand
                ),
                style = AppText.caption,
                color = cs.onSurfaceVariant
            )
        }
        AnimatedVisibility(visible = expanded) {
            val innerScroll = rememberScrollState()
            LaunchedEffect(isLiveThinking, innerScroll.maxValue) {
                if (isLiveThinking && boundedHeight && innerScroll.maxValue > innerScroll.value) {
                    innerScroll.scrollTo(innerScroll.maxValue)
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
            ) {
                HorizontalDivider(color = cs.outlineVariant, thickness = 0.5.dp)
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = if (boundedHeight) {
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .verticalScroll(innerScroll)
                    } else {
                        Modifier.fillMaxWidth()
                    }
                ) {
                    Text(
                        text = reasoning,
                        style = AppText.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryTldrSection(tldr: String) {
    val cs = MaterialTheme.colorScheme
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
                text = tldr,
                style = AppText.body,
                fontWeight = FontWeight.Medium,
                color = cs.onSurface,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun SummaryKeyPointsSection(
    keyPoints: List<String>,
    streamingLastItem: Boolean
) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(
            text = stringResource(R.string.webview_summary_section_points),
            style = AppText.caption,
            fontWeight = FontWeight.SemiBold,
            color = cs.onSurfaceVariant
        )
        keyPoints.forEachIndexed { idx, point ->
            val isStreamingTail = streamingLastItem && idx == keyPoints.lastIndex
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
                    text = if (isStreamingTail) renderStreamingInlineBold(point) else renderInlineBold(point),
                    style = AppText.body,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SummaryContextNotesSection(
    contextNotes: List<String>,
    streamingLastItem: Boolean
) {
    val cs = MaterialTheme.colorScheme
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
        contextNotes.forEachIndexed { idx, note ->
            val isStreamingTail = streamingLastItem && idx == contextNotes.lastIndex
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
                    text = if (isStreamingTail) renderStreamingInlineBold(note) else renderInlineBold(note),
                    style = AppText.bodySmall,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private fun formatThinkingDuration(ms: Long): String {
    val seconds = (ms.coerceAtLeast(100L)) / 1000.0
    return String.format(Locale.US, "%.1fs", seconds)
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

/**
 * 流式尾项行内加粗解析:已闭合段同 [renderInlineBold];
 * 遇到末尾尚未闭合的 `**小标题` 时提前以 SemiBold 渲染并吞掉孤立尾星号 `*`,
 * 避免吐字过程中出现原始 `**` 闪烁再回跳。
 */
internal fun renderStreamingInlineBold(text: String): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    while (cursor < text.length) {
        val start = text.indexOf("**", cursor)
        if (start < 0) {
            append(text.substring(cursor))
            break
        }
        if (start > cursor) {
            append(text.substring(cursor, start))
        }
        val end = text.indexOf("**", start + 2)
        if (end < 0) {
            val tail = text.substring(start + 2).removeSuffix("*")
            if (tail.isNotEmpty()) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                    append(tail)
                }
            }
            break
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
