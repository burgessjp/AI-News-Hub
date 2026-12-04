package com.peng.ainewshub.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.TranslationState
import com.peng.ainewshub.ui.UiToasts

/**
 * 监听翻译状态 Map,任一条变成 CONFIG_MISSING 错误时经全局顶部胶囊提示引导去配置 AI 服务。
 *
 * @param states 翻译状态 Map(任一 value 为 [TranslationState.Error] 且 message 为
 *               [TranslationState.CONFIG_MISSING] 时触发)
 * @param onOpenSettings 用户点提示的「去设置」动作时的回调
 */
@Composable
fun TranslateConfigMissingEffect(
    states: Map<*, TranslationState>,
    onOpenSettings: () -> Unit
) {
    val message = stringResource(R.string.common_translate_config_missing)
    val actionLabel = stringResource(R.string.common_go_settings)
    LaunchedEffect(states) {
        states.values.firstOrNull { it is TranslationState.Error && it.message == TranslationState.CONFIG_MISSING }
            ?.let {
                UiToasts.show(
                    text = message,
                    actionLabel = actionLabel,
                    onAction = onOpenSettings
                )
            }
    }
}
