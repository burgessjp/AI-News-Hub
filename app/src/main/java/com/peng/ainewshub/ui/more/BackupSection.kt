package com.peng.ainewshub.ui.more

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.peng.ainewshub.R
import com.peng.ainewshub.data.backup.BackupAssetCounts
import com.peng.ainewshub.data.backup.BackupDocument
import com.peng.ainewshub.data.backup.BackupException
import com.peng.ainewshub.data.backup.BackupFileHelper
import com.peng.ainewshub.data.backup.BackupFormat
import com.peng.ainewshub.data.backup.BackupRepository
import com.peng.ainewshub.data.backup.BackupSelection
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.components.AppActionButton
import com.peng.ainewshub.ui.components.AppActionButtonStyle
import com.peng.ainewshub.ui.components.AppBottomSheet
import com.peng.ainewshub.ui.components.AppDialog
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.components.SegmentedOptionRow
import com.peng.ainewshub.ui.components.SettingsRow
import com.peng.ainewshub.ui.theme.AppText
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 设置页「数据备份」区块：
 *  - 导出数据：拉起半屏弹层，按模块勾选（稍后读 / 收藏 / AI 总结）+ 格式切换（JSON 备份 / Markdown）+ 本地保存或系统分享；
 *  - 导入恢复：调起系统 SAF 选择 JSON 备份，解析预览后单事务增量合并，不覆盖现有记录。
 */
@Composable
internal fun BackupSection(backupRepo: BackupRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val counts by backupRepo.observeAssetCounts()
        .collectAsStateWithLifecycle(initialValue = BackupAssetCounts())

    var showExportSheet by rememberSaveable { mutableStateOf(false) }
    var pendingImportDoc by remember { mutableStateOf<BackupDocument?>(null) }
    var importing by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val parsed = runCatching {
                val stream = context.contentResolver.openInputStream(uri)
                    ?: error("Cannot open input stream")
                stream.use { backupRepo.parseBackupStream(it) }
            }
            parsed.onSuccess { doc ->
                if (doc.totalItems == 0 && doc.favoriteGroups.isEmpty()) {
                    UiToasts.show(context.getString(R.string.backup_import_empty_file))
                } else {
                    pendingImportDoc = doc
                }
            }.onFailure { err ->
                val msg = when (err) {
                    is BackupException.FileTooLarge ->
                        context.getString(R.string.backup_import_error_too_large)
                    is BackupException.UnsupportedSchemaVersion ->
                        context.getString(R.string.backup_import_error_version, err.version)
                    is BackupException.InvalidFormat ->
                        context.getString(R.string.backup_import_error_invalid)
                    else ->
                        context.getString(R.string.backup_import_error_failed)
                }
                UiToasts.show(msg)
            }
        }
    }

    val exportSubtitle = if (counts.total > 0) {
        stringResource(
            R.string.settings_backup_export_subtitle,
            counts.readLater,
            counts.favorites,
            counts.aiSummaries
        )
    } else {
        stringResource(R.string.settings_backup_export_empty)
    }

    SettingsRow(
        title = stringResource(R.string.settings_backup_export_title),
        subtitle = exportSubtitle,
        onClick = { showExportSheet = true }
    )
    HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
    SettingsRow(
        title = stringResource(R.string.settings_backup_import_title),
        subtitle = stringResource(R.string.settings_backup_import_subtitle),
        onClick = {
            // 国产 ROM 文件管理器常把微信保存的 .json 标为 octet-stream，传 */* 避免文件灰掉不可选，由解码器校验格式
            importLauncher.launch(arrayOf("*/*"))
        }
    )

    if (showExportSheet) {
        BackupExportSheet(
            counts = counts,
            backupRepo = backupRepo,
            onDismiss = { showExportSheet = false }
        )
    }

    pendingImportDoc?.let { doc ->
        BackupImportPreviewDialog(
            doc = doc,
            importing = importing,
            onConfirm = {
                if (importing) return@BackupImportPreviewDialog
                importing = true
                scope.launch {
                    val result = runCatching { backupRepo.importDocument(doc) }
                    importing = false
                    pendingImportDoc = null
                    result.onSuccess { summary ->
                        UiToasts.show(
                            context.getString(
                                R.string.backup_import_done,
                                summary.totalAdded,
                                summary.totalUpdated,
                                summary.totalSkipped
                            )
                        )
                    }.onFailure {
                        UiToasts.show(context.getString(R.string.backup_import_error_failed))
                    }
                }
            },
            onDismiss = { if (!importing) pendingImportDoc = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackupExportSheet(
    counts: BackupAssetCounts,
    backupRepo: BackupRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var includeReadLater by rememberSaveable { mutableStateOf(true) }
    var includeFavorites by rememberSaveable { mutableStateOf(true) }
    var includeAiSummaries by rememberSaveable { mutableStateOf(true) }
    var formatOrdinal by rememberSaveable { mutableStateOf(BackupFormat.JSON.ordinal) }
    var busy by remember { mutableStateOf(false) }

    val format = BackupFormat.entries[formatOrdinal]
    val selection = BackupSelection(
        includeReadLater = includeReadLater,
        includeFavorites = includeFavorites,
        includeAiSummaries = includeAiSummaries
    )
    val selectedItemCount =
        (if (includeReadLater) counts.readLater else 0) +
            (if (includeFavorites) counts.favorites else 0) +
            (if (includeAiSummaries) counts.aiSummaries else 0)

    val appVersion = remember(context) { appVersionName(context) }
    val isEnglish = remember { Locale.getDefault().language.startsWith("en", ignoreCase = true) }

    fun handleSaveUri(uri: Uri?, targetFormat: BackupFormat) {
        if (uri == null) return
        busy = true
        scope.launch {
            val result = runCatching {
                val content = buildExportContent(backupRepo, selection, targetFormat, appVersion, isEnglish)
                BackupFileHelper.writeTextToUri(context, uri, content).getOrThrow()
            }
            busy = false
            result.onSuccess {
                UiToasts.show(context.getString(R.string.backup_toast_saved))
                onDismiss()
            }.onFailure {
                UiToasts.show(context.getString(R.string.backup_toast_export_failed))
            }
        }
    }

    val saveJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(BackupFileHelper.mimeTypeOf(BackupFormat.JSON))
    ) { uri -> handleSaveUri(uri, BackupFormat.JSON) }

    val saveMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(BackupFileHelper.mimeTypeOf(BackupFormat.MARKDOWN))
    ) { uri -> handleSaveUri(uri, BackupFormat.MARKDOWN) }

    val formatOptions = listOf(
        stringResource(R.string.backup_format_json),
        stringResource(R.string.backup_format_markdown)
    )

    AppBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.backup_export_sheet_title),
                style = AppText.titleSection,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.backup_export_sheet_note),
                style = AppText.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(Modifier.height(14.dp))

            Text(
                text = stringResource(R.string.backup_export_content_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            BackupModuleOptionRow(
                checked = includeReadLater,
                onCheckedChange = { includeReadLater = it },
                title = stringResource(R.string.backup_module_read_later, counts.readLater)
            )
            BackupModuleOptionRow(
                checked = includeFavorites,
                onCheckedChange = { includeFavorites = it },
                title = stringResource(R.string.backup_module_favorites, counts.favorites)
            )
            BackupModuleOptionRow(
                checked = includeAiSummaries,
                onCheckedChange = { includeAiSummaries = it },
                title = stringResource(R.string.backup_module_ai_summaries, counts.aiSummaries)
            )

            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.backup_export_format_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            SegmentedOptionRow(
                options = formatOptions,
                selectedIndex = formatOrdinal,
                onSelect = { formatOrdinal = it }
            )
            Text(
                text = stringResource(
                    if (format == BackupFormat.JSON) {
                        R.string.backup_format_json_hint
                    } else {
                        R.string.backup_format_markdown_hint
                    }
                ),
                style = AppText.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )

            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppActionButton(
                    text = stringResource(R.string.backup_btn_save_local),
                    enabled = !busy && selection.hasAny && selectedItemCount > 0,
                    onClick = {
                        if (selectedItemCount <= 0) {
                            UiToasts.show(context.getString(R.string.backup_toast_nothing_selected))
                            return@AppActionButton
                        }
                        val fileName = BackupFileHelper.defaultFileName(format)
                        if (format == BackupFormat.JSON) {
                            saveJsonLauncher.launch(fileName)
                        } else {
                            saveMarkdownLauncher.launch(fileName)
                        }
                    },
                    style = AppActionButtonStyle.Primary,
                    modifier = Modifier.weight(1f)
                )
                AppActionButton(
                    text = stringResource(R.string.backup_btn_share_file),
                    enabled = !busy && selection.hasAny && selectedItemCount > 0,
                    onClick = {
                        if (selectedItemCount <= 0) {
                            UiToasts.show(context.getString(R.string.backup_toast_nothing_selected))
                            return@AppActionButton
                        }
                        busy = true
                        scope.launch {
                            val result = runCatching {
                                val content = buildExportContent(
                                    backupRepo,
                                    selection,
                                    format,
                                    appVersion,
                                    isEnglish
                                )
                                BackupFileHelper.shareTextFile(
                                    context = context,
                                    fileName = BackupFileHelper.defaultFileName(format),
                                    mimeType = BackupFileHelper.mimeTypeOf(format),
                                    content = content,
                                    chooserTitle = context.getString(R.string.backup_export_sheet_title)
                                ).getOrThrow()
                            }
                            busy = false
                            result.onSuccess {
                                onDismiss()
                            }.onFailure {
                                UiToasts.show(context.getString(R.string.backup_toast_export_failed))
                            }
                        }
                    },
                    style = AppActionButtonStyle.Secondary,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun BackupModuleOptionRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(vertical = 6.dp)
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun BackupImportPreviewDialog(
    doc: BackupDocument,
    importing: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val exportedAtText = remember(doc.exportedAt) {
        if (doc.exportedAt > 0L) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(doc.exportedAt))
        } else {
            "-"
        }
    }
    AppDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.backup_import_preview_title),
        confirmText = stringResource(R.string.backup_import_confirm),
        onConfirm = onConfirm,
        confirmEnabled = !importing,
        dismissText = stringResource(R.string.common_cancel),
        onDismiss = onDismiss
    ) {
        Text(
            text = stringResource(R.string.backup_import_preview_time, exportedAtText),
            style = AppText.body,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(
                R.string.backup_import_preview_counts,
                doc.readLater.size,
                doc.favorites.size,
                doc.favoriteGroups.size,
                doc.aiSummaries.size
            ),
            style = AppText.body,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.backup_import_preview_note),
            style = AppText.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private suspend fun buildExportContent(
    backupRepo: BackupRepository,
    selection: BackupSelection,
    format: BackupFormat,
    appVersion: String,
    isEnglish: Boolean
): String = when (format) {
    BackupFormat.JSON -> backupRepo.exportJson(selection = selection, appVersion = appVersion)
    BackupFormat.MARKDOWN -> backupRepo.exportMarkdown(
        selection = selection,
        appVersion = appVersion,
        isEnglish = isEnglish
    )
}

private fun appVersionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}.getOrDefault("")
