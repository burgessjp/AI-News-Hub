package com.peng.ainewshub.ui.nav

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.hostOf
import com.peng.ainewshub.ui.components.AppDialog
import com.peng.ainewshub.ui.theme.AppText

/**
 * 外部链接分享确认弹窗 —— 收到系统 `ACTION_SEND` (`text/plain`) 后展示:
 * 呈现解析出的标题(若有)、高亮域名与完整 URL,让用户先确认再决定:
 *  - 打开网页(进入内置 WebView,走全局 `openUrl`)
 *  - 收藏稍后读(幂等写入本地收藏,不跳转)
 *  - 取消(停留在当前页)
 */
@Composable
internal fun SharedLinkConfirmDialog(
    link: SharedLink,
    onOpen: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    AppDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.share_link_dialog_title),
        dismissText = stringResource(R.string.share_link_action_save),
        onDismiss = onSave,
        confirmText = stringResource(R.string.share_link_action_open),
        onConfirm = onOpen,
        tertiaryText = stringResource(R.string.common_cancel),
        onTertiary = onDismiss
    ) {
        if (link.title.isNotEmpty()) {
            Text(
                text = link.title,
                style = AppText.body,
                fontWeight = FontWeight.Medium,
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = cs.surfaceContainerLow,
            border = BorderStroke(0.8.dp, cs.outlineVariant),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = hostOf(link.url),
                    style = AppText.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = link.url,
                    style = AppText.caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
