package com.peng.ainewshub.ui.more

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.components.AppDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.peng.ainewshub.R
import com.peng.ainewshub.data.net.AiChatClient
import com.peng.ainewshub.data.prefs.AiConfig
import com.peng.ainewshub.data.prefs.AiConfigStore
import com.peng.ainewshub.data.prefs.AiModel
import com.peng.ainewshub.data.prefs.AiProvider
import com.peng.ainewshub.data.prefs.AiReasoningEffort
import com.peng.ainewshub.data.prefs.AiUsageStore
import com.peng.ainewshub.ui.components.AppCard
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.components.SectionHeader
import com.peng.ainewshub.ui.components.SettingsRow
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.functionalCardColor
import com.peng.ainewshub.ui.components.functionalPageColor
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.toUiError
import kotlinx.coroutines.launch

/** 「测试连接」探针请求的 prompt:只为验证链路可用,输出内容不展示。 */
private const val TEST_PROBE_SYSTEM = "You are a connectivity probe."

private const val TEST_PROBE_USER = "ping"

/**
 * AI 服务独立二级页 —— DeepSeek 服务配置 + 翻译/网页总结场景配置 + token 用量统计。
 *
 * 当前仅支持 DeepSeek (`deepseek-flash`),翻译与网页总结共用同一 API Key,
 * 场景开关与思考参数(思考模式/effort)独立配置。
 */
@Composable
fun AiServiceScreen(
    configStore: AiConfigStore,
    usageStore: AiUsageStore,
    onBack: () -> Unit
) {
    val config by configStore.configFlow.collectAsStateWithLifecycle(initialValue = AiConfig())

    Scaffold(
        containerColor = functionalPageColor(),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.aiservice_title),
                titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                navigationIcon = { TopBarBackButton(onClick = onBack) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp)
        ) {
            // 服务商与连接(翻译与网页总结共用 DeepSeek + API Key)
            item { SectionHeader(stringResource(R.string.aiservice_provider)) }
            item {
                AiServiceSection(
                    config = config,
                    configStore = configStore
                )
            }

            // 翻译(轻快场景,固定关闭思考)
            item { SectionHeader(stringResource(R.string.aiservice_section_translate)) }
            item {
                AiTranslateSection(config = config, configStore = configStore)
            }

            // 网页总结(独立开关 + 思考模式与 effort)
            item { SectionHeader(stringResource(R.string.aiservice_section_summary)) }
            item {
                AiSummaryConfigSection(config = config, configStore = configStore)
            }

            // 用量与费用(按峰谷分时估算)
            item { SectionHeader(stringResource(R.string.aiservice_usage_section)) }
            item {
                AiUsageSection(usageStore = usageStore)
            }
        }
    }
}

/**
 * DeepSeek 连接区块:服务商(只读) / 模型与峰谷单价(只读) / API Key / 测试连接。
 */
@Composable
private fun AiServiceSection(
    config: AiConfig,
    configStore: AiConfigStore
) {
    val scope = rememberCoroutineScope()
    var editingKey by rememberSaveable { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    val chatClient = remember { AiChatClient() }
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme

    val savedMsg = stringResource(R.string.aiservice_saved)
    val clearedMsg = stringResource(R.string.aiservice_cleared)
    val notSetLabel = stringResource(R.string.aiservice_not_set)
    val setLabel = stringResource(R.string.aiservice_set)
    val apiKeyTitle = stringResource(R.string.aiservice_api_key)
    val testTitle = stringResource(R.string.aiservice_test_connection)
    val testSubtitle = stringResource(R.string.aiservice_test_subtitle)
    val requireConfigMsg = stringResource(R.string.aiservice_test_require_config)
    val testSuccessMsg = stringResource(R.string.aiservice_test_success)
    val testFailedFmt = stringResource(R.string.aiservice_test_failed)
    val pricingPattern = stringResource(R.string.aiservice_model_pricing)
    val tieredPricingPattern = stringResource(R.string.aiservice_model_pricing_tiered)

    val modelSpec = AiProvider.DEEPSEEK.models.first()
    val modelPricingText = formatModelPricing(modelSpec, pricingPattern, tieredPricingPattern)

    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        containerColor = functionalCardColor()
    ) {
        SettingsRow(
            title = stringResource(AiProvider.DEEPSEEK.labelRes),
            subtitle = AiProvider.DEEPSEEK.baseUrl,
            showChevron = false
        )
        HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
        SettingsRow(
            title = modelSpec.id,
            subtitle = modelPricingText,
            showChevron = false
        )
        HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
        SettingsRow(
            title = apiKeyTitle,
            subtitle = if (config.apiKey.isBlank()) notSetLabel else setLabel,
            onClick = { editingKey = true }
        )
        HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
        SettingsRow(
            title = testTitle,
            subtitle = if (config.isReady) testSubtitle else requireConfigMsg,
            trailing = if (testing) {
                {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = cs.secondary
                    )
                }
            } else null,
            showChevron = config.isReady,
            onClick = {
                when {
                    testing -> Unit
                    !config.isReady -> UiToasts.show(requireConfigMsg)
                    else -> scope.launch {
                        testing = true
                        val result = chatClient.chat(config, TEST_PROBE_SYSTEM, TEST_PROBE_USER, temperature = 0.0)
                        testing = false
                        result
                            .onSuccess { UiToasts.show(testSuccessMsg) }
                            .onFailure { e ->
                                UiToasts.show(
                                    testFailedFmt.format(e.toUiError(context).message)
                                )
                            }
                    }
                }
            }
        )
    }

    if (editingKey) {
        ApiKeyDialog(
            title = apiKeyTitle,
            initial = config.apiKey,
            onDismiss = { editingKey = false },
            onConfirm = { v ->
                editingKey = false
                scope.launch {
                    configStore.update(config.copy(apiKey = v))
                    UiToasts.show(if (v.isBlank()) clearedMsg else savedMsg)
                }
            }
        )
    }
}

/** 翻译场景配置区块:启用开关(固定关闭思考模式以保证秒级响应)。 */
@Composable
private fun AiTranslateSection(
    config: AiConfig,
    configStore: AiConfigStore
) {
    val scope = rememberCoroutineScope()
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        containerColor = functionalCardColor()
    ) {
        SettingsRow(
            title = stringResource(R.string.aiservice_translate_enabled),
            subtitle = stringResource(R.string.aiservice_translate_subtitle),
            trailing = {
                Switch(
                    checked = config.translateEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch { configStore.update(config.copy(translateEnabled = enabled)) }
                    }
                )
            },
            showChevron = false,
            onClick = {
                scope.launch { configStore.update(config.copy(translateEnabled = !config.translateEnabled)) }
            }
        )
    }
}

/** 网页总结场景配置区块:启用开关 + 思考模式开关 + 思考深度(effort)。 */
@Composable
private fun AiSummaryConfigSection(
    config: AiConfig,
    configStore: AiConfigStore
) {
    val scope = rememberCoroutineScope()
    var showEffortDialog by rememberSaveable { mutableStateOf(false) }

    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        containerColor = functionalCardColor()
    ) {
        SettingsRow(
            title = stringResource(R.string.aiservice_summary_enabled),
            subtitle = stringResource(R.string.aiservice_summary_subtitle),
            trailing = {
                Switch(
                    checked = config.summaryEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch { configStore.update(config.copy(summaryEnabled = enabled)) }
                    }
                )
            },
            showChevron = false,
            onClick = {
                scope.launch { configStore.update(config.copy(summaryEnabled = !config.summaryEnabled)) }
            }
        )

        if (config.summaryEnabled) {
            HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
            SettingsRow(
                title = stringResource(R.string.aiservice_summary_thinking),
                subtitle = stringResource(R.string.aiservice_summary_thinking_subtitle),
                trailing = {
                    Switch(
                        checked = config.summaryThinkingEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch { configStore.update(config.copy(summaryThinkingEnabled = enabled)) }
                        }
                    )
                },
                showChevron = false,
                onClick = {
                    scope.launch {
                        configStore.update(config.copy(summaryThinkingEnabled = !config.summaryThinkingEnabled))
                    }
                }
            )
            if (config.summaryThinkingEnabled) {
                HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
                SettingsRow(
                    title = stringResource(R.string.aiservice_summary_effort),
                    subtitle = stringResource(config.summaryReasoningEffort.labelRes),
                    onClick = { showEffortDialog = true }
                )
            }
        }
    }

    if (showEffortDialog) {
        EffortDialog(
            selected = config.summaryReasoningEffort,
            onSelect = { effort ->
                scope.launch { configStore.update(config.copy(summaryReasoningEffort = effort)) }
                showEffortDialog = false
            },
            onDismiss = { showEffortDialog = false }
        )
    }
}

/** 思考深度(reasoning_effort)单选对话框。 */
@Composable
private fun EffortDialog(
    selected: AiReasoningEffort,
    onSelect: (AiReasoningEffort) -> Unit,
    onDismiss: () -> Unit
) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.aiservice_summary_effort),
        confirmText = stringResource(R.string.aiservice_close),
        onConfirm = onDismiss,
        dismissText = null,
        onDismiss = null
    ) {
        AiReasoningEffort.entries.forEach { effort ->
            DialogRadioRow(
                selected = effort == selected,
                title = stringResource(effort.labelRes),
                subtitle = null,
                onClick = { onSelect(effort) }
            )
        }
    }
}

/**
 * 用量与费用区块:本月/累计合计 + 按模型明细 + 清空统计。
 */
@Composable
private fun AiUsageSection(usageStore: AiUsageStore) {
    val entries by usageStore.statsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val costUnpricedLabel = stringResource(R.string.aiservice_cost_unpriced)

    if (entries.isEmpty()) {
        AppCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            containerColor = functionalCardColor()
        ) {
            Text(
                text = stringResource(R.string.aiservice_usage_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)
            )
        }
        return
    }

    val monthEntries = entries.filter { it.month == AiUsageStore.monthNow() }
    val sortedByModel = entries.groupBy { it.model }.entries
        .sortedByDescending { (_, list) -> list.sumOf { it.promptTokens + it.completionTokens } }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        UsageMetricCard(
            title = stringResource(R.string.aiservice_this_month),
            entries = monthEntries,
            modifier = Modifier.weight(1f)
        )
        UsageMetricCard(
            title = stringResource(R.string.aiservice_total),
            entries = entries,
            modifier = Modifier.weight(1f)
        )
    }
    Spacer(Modifier.height(6.dp))
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        containerColor = functionalCardColor()
    ) {
        sortedByModel.forEachIndexed { idx, (model, list) ->
            if (idx > 0) HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
            val prompt = list.sumOf { it.promptTokens }
            val completion = list.sumOf { it.completionTokens }
            val offPeakPrompt = list.sumOf { it.offPeakPromptTokens }
            val offPeakCompletion = list.sumOf { it.offPeakCompletionTokens }
            val calls = list.sumOf { it.calls }
            val estimatedCost = estimateModelCost(
                model = model,
                promptTokens = prompt,
                completionTokens = completion,
                offPeakPromptTokens = offPeakPrompt,
                offPeakCompletionTokens = offPeakCompletion
            )
            val costText = estimatedCost?.let {
                context.getString(R.string.aiservice_cost_estimated, formatCost(context, it))
            } ?: costUnpricedLabel
            SettingsRow(
                title = model,
                subtitle = context.getString(
                    R.string.aiservice_usage_stats,
                    formatTokens(prompt), formatTokens(completion), calls, costText
                ),
                showChevron = false
            )
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.aiservice_cost_disclaimer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = { confirmClear = true }) {
            Text(stringResource(R.string.aiservice_clear_stats), color = MaterialTheme.colorScheme.error)
        }
    }

    if (confirmClear) {
        AppDialog(
            onDismissRequest = { confirmClear = false },
            title = stringResource(R.string.aiservice_clear_stats),
            confirmText = stringResource(R.string.aiservice_clear),
            onConfirm = {
                scope.launch { usageStore.clear() }
                confirmClear = false
            },
            dismissText = stringResource(R.string.common_cancel),
            onDismiss = { confirmClear = false },
            destructive = true
        ) {
            Text(
                text = stringResource(R.string.aiservice_clear_confirm),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 本月/累计并排指标小卡:费用主数字 + token 与调用次数摘要。 */
@Composable
private fun UsageMetricCard(
    title: String,
    entries: List<AiUsageStore.Entry>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    AppCard(
        modifier = modifier,
        containerColor = functionalCardColor()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            Text(
                text = title,
                style = AppText.caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            if (entries.isEmpty()) {
                Text(
                    text = "—",
                    style = AppText.titleSection,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.aiservice_no_records),
                    style = AppText.caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                val prompt = entries.sumOf { it.promptTokens }
                val completion = entries.sumOf { it.completionTokens }
                val calls = entries.sumOf { it.calls }
                var cost = 0.0
                var hasUnpriced = false
                entries.forEach { e ->
                    val entryCost = estimateModelCost(
                        model = e.model,
                        promptTokens = e.promptTokens,
                        completionTokens = e.completionTokens,
                        offPeakPromptTokens = e.offPeakPromptTokens,
                        offPeakCompletionTokens = e.offPeakCompletionTokens
                    )
                    if (entryCost == null) hasUnpriced = true
                    else cost += entryCost
                }
                val costText = (if (hasUnpriced) "≥" else "") + formatCost(context, cost)
                Text(
                    text = costText,
                    style = AppText.titleSection,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.aiservice_usage_stats,
                        formatTokens(prompt), formatTokens(completion), calls, costText
                    ),
                    style = AppText.caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 按内置模型或历史内置模型表估算费用(元);未定价返回 null。 */
private fun estimateModelCost(
    model: String,
    promptTokens: Long,
    completionTokens: Long,
    offPeakPromptTokens: Long,
    offPeakCompletionTokens: Long
): Double? {
    AiConfig.builtinModelOf(model)?.let { builtin ->
        return builtin.estimateCost(
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            offPeakPromptTokens = offPeakPromptTokens,
            offPeakCompletionTokens = offPeakCompletionTokens
        )
    }
    val pricing = AiConfig.builtinPricingOf(model) ?: return null
    return promptTokens / 1e6 * pricing.first + completionTokens / 1e6 * pricing.second
}

private fun formatModelPricing(
    model: AiModel,
    regularPattern: String,
    tieredPattern: String
): String {
    val offIn = model.offPeakInputPricePerMillion
    val offOut = model.offPeakOutputPricePerMillion
    return if (offIn != null && offOut != null) {
        tieredPattern.format(
            formatPrice(offIn),
            formatPrice(offOut),
            formatPrice(model.inputPricePerMillion),
            formatPrice(model.outputPricePerMillion)
        )
    } else {
        regularPattern.format(
            formatPrice(model.inputPricePerMillion),
            formatPrice(model.outputPricePerMillion)
        )
    }
}

private fun formatTokens(n: Long): String = "%,d".format(n)

private fun formatCost(context: Context, cost: Double): String =
    if (cost in 0.0..0.01) context.getString(R.string.aiservice_cost_fmt_precise, cost)
    else context.getString(R.string.aiservice_cost_fmt, cost)

private fun formatPrice(d: Double): String =
    if (d == d.toLong().toDouble()) d.toLong().toString() else d.toString()

/** 对话框内的单选行:RadioButton + 标题/副标题,整行可点。 */
@Composable
private fun DialogRadioRow(
    selected: Boolean,
    title: String,
    subtitle: String?,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** API Key 输入对话框:默认密码态输入,带显隐切换与清空确认。 */
@Composable
private fun ApiKeyDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var dirty by rememberSaveable { mutableStateOf(false) }
    var visible by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(initial) {
        text = initial
        dirty = false
    }

    val hideLabel = stringResource(R.string.aiservice_hide)
    val showLabel = stringResource(R.string.aiservice_show)
    val saveLabel = stringResource(R.string.aiservice_save)
    val clearLabel = stringResource(R.string.aiservice_clear)
    val errorEmpty = stringResource(R.string.aiservice_error_empty)

    val trimmed = text.trim()
    val blankNoop = trimmed.isEmpty() && initial.isBlank()
    val willClear = trimmed.isEmpty() && initial.isNotBlank()
    val showEmptyError = dirty && blankNoop

    AppDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmText = if (willClear) clearLabel else saveLabel,
        onConfirm = { onConfirm(trimmed) },
        dismissText = stringResource(R.string.common_cancel),
        onDismiss = onDismiss,
        confirmEnabled = !blankNoop,
        destructive = willClear
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                dirty = true
            },
            singleLine = true,
            isError = showEmptyError,
            supportingText = if (showEmptyError) {
                { Text(errorEmpty, style = MaterialTheme.typography.bodySmall) }
            } else null,
            visualTransformation = if (!visible) PasswordVisualTransformation()
            else VisualTransformation.None,
            trailingIcon = {
                TextButton(onClick = { visible = !visible }) {
                    Text(if (visible) hideLabel else showLabel)
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
