package com.peng.ainewshub.ui.more

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.data.backup.BackupRepository
import com.peng.ainewshub.data.db.AppDatabase
import com.peng.ainewshub.data.diagnostics.DiagnosticsLog
import com.peng.ainewshub.data.repo.BrowseHistoryRepository
import com.peng.ainewshub.data.CacheManager
import com.peng.ainewshub.data.prefs.AppLanguage
import com.peng.ainewshub.data.prefs.FontScale
import com.peng.ainewshub.data.prefs.ThemeMode
import kotlinx.coroutines.launch
import com.peng.ainewshub.ui.components.AppActionButton
import com.peng.ainewshub.ui.components.AppActionButtonStyle
import com.peng.ainewshub.ui.components.AppBottomSheet
import com.peng.ainewshub.ui.components.AppCard
import com.peng.ainewshub.ui.components.AppDialog
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.components.copyToClipboard
import com.peng.ainewshub.ui.components.SegmentedOptionRow
import com.peng.ainewshub.ui.components.SectionHeader
import com.peng.ainewshub.ui.components.SettingsRow
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.functionalCardColor
import com.peng.ainewshub.ui.components.functionalPageColor
import com.peng.ainewshub.ui.components.shareText
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.data.prefs.SettingsStore

/**
 * 主题模式 —— 枚举纯值在 [com.peng.ainewshub.data.prefs.ThemeMode](data 层,持久化词汇),
 * 此处仅挂展示映射;由 com.peng.ainewshub.ui.nav.AiNewsHubApp 持有,设置页通过回调修改。
 */
@get:StringRes
val ThemeMode.labelRes: Int
    get() = when (this) {
        ThemeMode.System -> R.string.settings_theme_system
        ThemeMode.Light -> R.string.settings_theme_light
        ThemeMode.Dark -> R.string.settings_theme_dark
    }

/**
 * 字号档位 —— 枚举纯值(含 scale)在 [com.peng.ainewshub.data.prefs.FontScale],
 * 字号档位 —— 枚举纯值(含 scale)在 [com.peng.ainewshub.data.prefs.FontScale],
 * 此处挂文案映射;整体缩放语义字号层 AppTextStyles(见 ui/theme/AppText.kt)。
 */
@get:StringRes
val FontScale.labelRes: Int
    get() = when (this) {
        FontScale.Compact -> R.string.settings_font_scale_compact
        FontScale.Standard -> R.string.settings_font_scale_standard
        FontScale.Large -> R.string.settings_font_scale_large
    }

/**
 * 设置页。
 *
 * 视觉与主列表页同构:章节条 + 扁平行([SettingsRow] 报纸目录行,无图标);
 * 选择器为轨道式 [SegmentedOptionRow]。
 *  - 外观:主题模式三选一(系统/亮/暗;皮肤与动态取色已随 v1.4.0 单一风格移除)
 *  - 字体:字号三档(紧凑/标准/大号;字体族选择已删,全 App 恒纸墨宋体)
 *  - 语言:跟随系统 / 简体中文 / English,切换后 Activity 重建生效(见 ui/i18n/AppLocale)
 *  - 缓存:一键清理网页缓存/Cookie/图片缓存/搜索历史等可恢复数据;
 *    翻译缓存与浏览历史为保护性勾选项,默认保留
 *  - 诊断:本地诊断报告(最近一次崩溃 + 最近 20 条错误 + 环境信息),
 *    仅本机生成,复制/分享给开发者排查,不自动上传任何数据
 *
 * AI 服务配置与用量统计已拆到独立二级页 [AiServiceScreen](「更多」→「AI 服务」入口)。
 * 主题/字体同存于 display_prefs([com.peng.ainewshub.data.prefs.SettingsStore])。
 */
@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onSelectTheme: (ThemeMode) -> Unit,
    fontScale: FontScale,
    onSelectFontScale: (FontScale) -> Unit,
    language: AppLanguage,
    onSelectLanguage: (AppLanguage) -> Unit,
    settingsStore: SettingsStore,
    browseHistoryRepo: BrowseHistoryRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 缓存占用:首次进入设置页才递归统计 cacheDir(全目录 walk 是重活,不随冷启动白做);
    // 每次进入重算保证清理后/隔天进入看到的都是真实占用
    var cacheSizeBytes by remember { mutableStateOf(0L) }
    var isClearingCache by remember { mutableStateOf(false) }
    val clearedDoneMsg = stringResource(R.string.settings_clear_done)
    LaunchedEffect(Unit) { cacheSizeBytes = CacheManager.sizeBytes(context) }
    val onClearCache: (Boolean, Boolean) -> Unit = { includeTranslations, includeBrowseHistory ->
        if (!isClearingCache) {
            isClearingCache = true
            scope.launch {
                try {
                    CacheManager.clear(
                        context,
                        browseHistoryRepo,
                        settingsStore,
                        includeTranslations,
                        includeBrowseHistory
                    )
                    com.peng.ainewshub.ui.UiToasts.show(clearedDoneMsg)
                    cacheSizeBytes = CacheManager.sizeBytes(context)
                } finally {
                    isClearingCache = false
                }
            }
        }
    }

    val fontScaleOptions = FontScale.entries.map { stringResource(it.labelRes) }
    val cardColor = functionalCardColor()
    val clipboardLinkDetect by settingsStore.clipboardLinkDetectFlow
        .collectAsStateWithLifecycle(initialValue = false)
    val backupRepo = remember(context) { BackupRepository(AppDatabase.get(context)) }

    Scaffold(
        containerColor = functionalPageColor(),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.settings_title),
                titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                navigationIcon = { TopBarBackButton(onClick = onBack) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp)
        ) {
            // 外观与显示分组卡:实时预览 / 主题 / 字号 / 语言
            item(key = "sec_appearance") {
                SectionHeader(stringResource(R.string.settings_section_appearance))
            }
            item(key = "card_live_preview") {
                AppearanceLivePreview(
                    fontScale = fontScale,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            item(key = "card_display") {
                val languageOptions = AppLanguage.entries.map {
                    when (it) {
                        AppLanguage.SYSTEM -> stringResource(R.string.language_follow_system)
                        AppLanguage.ZH_CN -> stringResource(R.string.language_zh)
                        AppLanguage.EN -> stringResource(R.string.language_en)
                    }
                }
                AppCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    containerColor = cardColor
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        GroupLabel(stringResource(R.string.settings_theme))
                        Spacer(Modifier.height(8.dp))
                        ThemeModePreviewRow(
                            selected = themeMode,
                            onSelect = onSelectTheme
                        )
                    }
                    HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        GroupLabel(stringResource(R.string.settings_font_scale))
                        Spacer(Modifier.height(6.dp))
                        SegmentedOptionRow(
                            options = fontScaleOptions,
                            selectedIndex = fontScale.ordinal,
                            onSelect = { idx -> onSelectFontScale(FontScale.entries[idx]) }
                        )
                    }
                    HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        GroupLabel(stringResource(R.string.settings_language))
                        Spacer(Modifier.height(6.dp))
                        SegmentedOptionRow(
                            options = languageOptions,
                            selectedIndex = language.ordinal,
                            onSelect = { idx -> onSelectLanguage(AppLanguage.entries[idx]) }
                        )
                    }
                }
            }

            // 通用功能分组卡（剪贴板链接检测等）
            item(key = "sec_general") {
                Spacer(Modifier.height(6.dp))
                SectionHeader(stringResource(R.string.settings_section_general))
            }
            item(key = "card_general") {
                AppCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    containerColor = cardColor
                ) {
                    SettingsRow(
                        title = stringResource(R.string.settings_clipboard_detect_title),
                        subtitle = stringResource(R.string.settings_clipboard_detect_subtitle),
                        showChevron = false,
                        trailing = {
                            Switch(
                                checked = clipboardLinkDetect,
                                onCheckedChange = { enabled ->
                                    scope.launch { settingsStore.setClipboardLinkDetect(enabled) }
                                }
                            )
                        },
                        onClick = {
                            scope.launch { settingsStore.setClipboardLinkDetect(!clipboardLinkDetect) }
                        }
                    )
                }
            }

            // 数据备份与导出分组卡（稍后读 / 收藏 / AI 总结）
            item(key = "sec_backup") {
                Spacer(Modifier.height(6.dp))
                SectionHeader(stringResource(R.string.settings_section_backup))
            }
            item(key = "card_backup") {
                AppCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    containerColor = cardColor
                ) {
                    BackupSection(backupRepo = backupRepo)
                }
            }

            // 数据清理与诊断分组卡
            item(key = "sec_data") {
                Spacer(Modifier.height(6.dp))
                SectionHeader(stringResource(R.string.settings_section_data_cleanup))
            }
            item(key = "card_data") {
                AppCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    containerColor = cardColor
                ) {
                    CacheSection(cacheSizeBytes = cacheSizeBytes, onClearCache = onClearCache)
                    HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
                    DiagnosticsSection()
                }
            }
        }
    }
}

/** 小节标签(如「字号」「语言」),引导下方选择器。 */
@Composable
private fun GroupLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/**
 * 缓存清理区块。
 *
 * 副标题显示当前 cacheDir 占用([CacheManager.formatSize]);点击弹 AlertDialog 二次确认,
 * 确认后回调 [onClearCache](由调用方执行 [CacheManager.clear] 并刷新占用)。
 * 弹窗内两个保护性勾选项(默认不勾):翻译缓存(重译要花 token)与浏览历史;
 * 回调参数为 (includeTranslations, includeBrowseHistory)。
 * 确认钮沿用「清空统计」的 error 红色范式。
 */
@Composable
private fun CacheSection(cacheSizeBytes: Long, onClearCache: (Boolean, Boolean) -> Unit) {
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    SettingsRow(
        title = stringResource(R.string.settings_clear_data_title),
        subtitle = stringResource(R.string.settings_clear_data_subtitle, CacheManager.formatSize(cacheSizeBytes)),
        showChevron = false,
        onClick = { confirmClear = true }
    )
    if (confirmClear) {
        // 翻译缓存 / 浏览历史有用户价值,默认保留(保护性默认),用户显式勾选才一并清;
        // 每次打开弹窗勾选态重置,防误触残留
        var includeTranslations by rememberSaveable { mutableStateOf(false) }
        var includeHistory by rememberSaveable { mutableStateOf(false) }
        AppDialog(
            onDismissRequest = { confirmClear = false },
            title = stringResource(R.string.settings_clear_data_title),
            confirmText = stringResource(R.string.settings_clear_action),
            onConfirm = {
                onClearCache(includeTranslations, includeHistory)
                confirmClear = false
            },
            dismissText = stringResource(R.string.common_cancel),
            onDismiss = { confirmClear = false },
            destructive = true
        ) {
            Text(
                text = stringResource(R.string.settings_clear_data_message),
                style = AppText.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            ClearOptionRow(
                checked = includeTranslations,
                onCheckedChange = { includeTranslations = it },
                title = stringResource(R.string.settings_clear_data_include_translations),
                caption = stringResource(R.string.settings_clear_data_include_translations_caption)
            )
            ClearOptionRow(
                checked = includeHistory,
                onCheckedChange = { includeHistory = it },
                title = stringResource(R.string.settings_clear_data_include_history),
                caption = null
            )
        }
    }
}

/** 清理确认弹窗里的可勾选项(整行 toggleable,读屏声明 Checkbox 角色与勾选状态)。 */
@Composable
private fun ClearOptionRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    caption: String?
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(vertical = 8.dp)
    ) {
        // 勾选状态由整行 toggleable 声明,Checkbox 不再自处理点击(避免双重语义)
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (caption != null) {
                Text(
                    caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 诊断区块:入口行 + 报告弹层。
 *
 * 报告由 [DiagnosticsLog.buildReport] 组装(内容恒中文,受众是开发者,见其 KDoc),
 * 弹层提供 复制 / 分享 / 清除 三个动作;报告文本等宽字体、可选中、可滚动,
 * 顶部附隐私说明(仅本机生成、不含密钥、不上传)。
 */
@Composable
private fun DiagnosticsSection() {
    var showSheet by rememberSaveable { mutableStateOf(false) }
    SettingsRow(
        title = stringResource(R.string.settings_diagnostics_title),
        subtitle = stringResource(R.string.settings_diagnostics_subtitle),
        onClick = { showSheet = true }
    )
    if (showSheet) DiagnosticsSheet(onDismiss = { showSheet = false })
}

/** 诊断报告弹层:半屏(对齐关于页更新弹层样式),报告就绪前显示进度指示。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiagnosticsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { report = DiagnosticsLog.buildReport(context) }
    AppBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_diagnostics_title),
                style = AppText.titleSection,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.diagnostics_privacy_note),
                style = AppText.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(Modifier.height(12.dp))
            val text = report
            if (text == null) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(vertical = 32.dp)
                )
            } else {
                SelectionContainer {
                    Text(
                        text = text,
                        style = AppText.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .heightIn(max = 400.dp)
                            .verticalScroll(rememberScrollState())
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppActionButton(
                    text = stringResource(R.string.common_copy),
                    enabled = report != null,
                    onClick = { copyToClipboard(context, report.orEmpty()) },
                    style = AppActionButtonStyle.Primary,
                    modifier = Modifier.weight(1f)
                )
                AppActionButton(
                    text = stringResource(R.string.common_share),
                    enabled = report != null,
                    onClick = {
                        shareText(
                            context,
                            context.getString(R.string.settings_diagnostics_title),
                            report.orEmpty()
                        )
                    },
                    style = AppActionButtonStyle.Secondary,
                    modifier = Modifier.weight(1f)
                )
                AppActionButton(
                    text = stringResource(R.string.diagnostics_btn_clear),
                    onClick = {
                        scope.launch {
                            DiagnosticsLog.clear()
                            report = DiagnosticsLog.buildReport(context)
                        }
                    },
                    style = AppActionButtonStyle.Destructive
                )
            }
        }
    }
}

