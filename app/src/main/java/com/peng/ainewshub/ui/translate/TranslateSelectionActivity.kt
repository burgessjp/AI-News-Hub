package com.peng.ainewshub.ui.translate

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import com.peng.ainewshub.ui.components.AppBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.ShortContentException
import com.peng.ainewshub.data.prefs.AiConfigStore
import com.peng.ainewshub.data.prefs.SettingsStore
import com.peng.ainewshub.data.prefs.ThemeMode
import com.peng.ainewshub.data.repo.TranslationRepository
import com.peng.ainewshub.ui.i18n.AppLocale
import com.peng.ainewshub.ui.toUiError
import com.peng.ainewshub.ui.theme.AiNewsHubTheme
import com.peng.ainewshub.ui.theme.AppText
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 系统选中菜单「译」的落地 Activity。
 *
 * 原理:在 manifest 声明 [Intent.ACTION_PROCESS_TEXT] 的 intent-filter,
 * 系统长按选中文字弹出的 ActionMode 会自动把本 Activity 的 label("译")作为菜单项。
 * 点击后系统通过 [Intent.EXTRA_PROCESS_TEXT] 把选中文本传进来。
 *
 * 职责单一:收文本 → 复用 [TranslationRepository] 翻译 → 底部 Sheet 展示 → 关闭。
 * 不持有任何业务状态,配置缺失用 Toast 提示,零侵入主流程导航。
 */
class TranslateSelectionActivity : ComponentActivity() {

    /** 应用内语言(设置页「语言」)对本 Activity 生效。 */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 防御:无 EXTRA_PROCESS_TEXT 直接关(理论上不会被无参拉起)
        val text = intent.getStringExtra(Intent.EXTRA_PROCESS_TEXT)
        if (text.isNullOrBlank()) { finish(); return }

        val configStore = AiConfigStore(applicationContext)

        // 开关关闭时根本不构建 UI:系统菜单项无法运行时动态隐藏,
        // 这里在 setContent 前拦截——Toast 提示后直接关闭,连 Sheet 都不渲染。
        // 显示偏好(主题模式)同样在协程内一次性挂起读取(本 Activity 弹出
        // 即用即走,无需订阅 Flow),避免主线程同步磁盘 I/O;ThemeMode 解析
        // 与主入口同规则(System 回系统深浅)。
        lifecycleScope.launch {
            val enabled = configStore.configFlow.first().translateEnabled
            if (!enabled) {
                Toast.makeText(
                    this@TranslateSelectionActivity,
                    getString(R.string.translate_not_enabled),
                    Toast.LENGTH_SHORT
                ).show()
                finish()
                return@launch
            }
            val prefs = SettingsStore(applicationContext).prefsFlow.first()
            setContent {
                AiNewsHubTheme(
                    darkTheme = when (prefs.themeMode) {
                        ThemeMode.System -> isSystemInDarkTheme()
                        ThemeMode.Light -> false
                        ThemeMode.Dark -> true
                    },
                    fontScale = prefs.fontScale.scale
                ) {
                    TranslateSheet(
                        text = text,
                        onDismiss = { finish() }
                    )
                }
            }
        }
    }
}

/** UI 状态机:加载中 / 成功 / 错误(细分三类,语义对齐 HackerNewsViewModel.TranslationState)。 */
private sealed interface TranslateState {
    data object Loading : TranslateState
    data class Success(val translated: String) : TranslateState
    data class Error(val kind: ErrorKind, val message: String? = null) : TranslateState
}

private enum class ErrorKind {
    CONFIG_MISSING,   // 未配置翻译服务
    TOO_SHORT,        // 选中文本过短/无字母
    GENERIC           // 网络/HTTP/解析失败
}

/**
 * 翻译结果底部 Sheet。
 *
 * - [TranslationRepository] 与 [AiConfigStore] 进程内 new,
 *   与 [com.peng.ainewshub.ui.HackerNewsViewModel] 同范式,直接复用缓存与并发锁。
 * - [LaunchedEffect] 以 text 为 key:同一段文本只翻译一次。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TranslateSheet(
    text: String,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // repository 进程级缓存依赖 cacheDir,remember 复用同一实例(缓存/锁才有效)。
    val repo = remember { TranslationRepository.get(context) }
    val configStore = remember { AiConfigStore(context.applicationContext) }

    var state by remember { mutableStateOf<TranslateState>(TranslateState.Loading) }
    var attempt by remember { mutableStateOf(0) }

    LaunchedEffect(text, attempt) {
        state = TranslateState.Loading
        val config = configStore.configFlow.first()
        if (!config.isReady) {
            state = TranslateState.Error(ErrorKind.CONFIG_MISSING)
            return@LaunchedEffect
        }
            runCatching { repo.translate(text, config).getOrThrow() }
                .onSuccess { state = TranslateState.Success(it) }
                .onFailure { t ->
                    state = TranslateState.Error(
                        if (t is ShortContentException) ErrorKind.TOO_SHORT else ErrorKind.GENERIC,
                        if (t is ShortContentException) null else t.toUiError(context).message
                    )
                }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState())
        ) {
            when (val s = state) {
                is TranslateState.Loading -> LoadingContent()
                is TranslateState.Success -> SuccessContent(original = text, translated = s.translated)
                is TranslateState.Error -> ErrorContent(
                    state = s,
                    onRetry = { attempt++ },
                    onGoSettings = {
                        // 直达主 App AI 服务页(MainActivity 读 EXTRA_OPEN_AI_SERVICE 后 push Page.AiService)
                        val intent = Intent(context, com.peng.ainewshub.MainActivity::class.java)
                            .putExtra(com.peng.ainewshub.MainActivity.EXTRA_OPEN_AI_SERVICE, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        context.startActivity(intent)
                        onDismiss()
                    }
                )
            }
        }
    }
}

@Composable
private fun LoadingContent() {
    Row(
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
    ) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(
            text = stringResource(R.string.translate_in_progress),
            style = AppText.body,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SuccessContent(original: String, translated: String) {
    val context = LocalContext.current
    val copiedToast = stringResource(R.string.webview_toast_copied)
    SelectionContainer {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.translate_original_label),
                style = AppText.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = original,
                style = AppText.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
            )
            Text(
                text = stringResource(R.string.translate_result_label),
                style = AppText.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = translated,
                style = AppText.titleItem,
                fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
    OutlinedButton(
        onClick = {
            val cm = context.getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("translation", translated))
            Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
        },
        modifier = Modifier.padding(top = 14.dp)
    ) {
        Text(stringResource(R.string.common_copy), style = AppText.bodySmall)
    }
}

@Composable
private fun ErrorContent(
    state: TranslateState.Error,
    onRetry: () -> Unit,
    onGoSettings: () -> Unit
) {
    val (msg, primary) = when (state.kind) {
        ErrorKind.CONFIG_MISSING ->
            stringResource(R.string.translate_service_not_configured) to stringResource(R.string.common_go_settings)
        ErrorKind.TOO_SHORT -> stringResource(R.string.translate_too_short) to null
        ErrorKind.GENERIC -> (
            state.message?.let { stringResource(R.string.translate_failed_with_reason, it) }
                ?: stringResource(R.string.translate_failed)
            ) to stringResource(R.string.common_retry)
    }
    Text(
        text = msg,
        style = AppText.body,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(vertical = 8.dp)
    )
    if (primary != null) {
        OutlinedButton(
            onClick = if (state.kind == ErrorKind.GENERIC) onRetry else onGoSettings,
            modifier = Modifier.padding(top = 4.dp)
        ) { Text(primary) }
    }
}
