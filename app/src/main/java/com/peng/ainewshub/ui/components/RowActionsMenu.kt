package com.peng.ainewshub.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.UiToasts

/**
 * 列表条目长按动作菜单 —— 主要阅读面(今日重点 / 分源摘要 / 动态列表行)共用的
 * 溢出菜单:分享 / 复制链接 / 浏览器打开。
 *
 * 动作全部复用既有出口([shareText] / [copyToClipboard] / ACTION_VIEW),零新增
 * 数据依赖;菜单本体挂在各行的 Box 宿主里(调用方持有 expanded 状态并配
 * combinedClickable 的 onLongClick 打开)。
 *
 * @param expanded 菜单展开状态(调用方 remember 持有)
 * @param onDismiss 关闭回调(点动作 / 点外部)
 * @param title 分享时用的标题(读屏与分享面板的 subject)
 * @param url 动作目标链接;调用方保证非空才启用长按
 */
@Composable
fun RowOverflowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    title: String,
    url: String
) {
    val context = LocalContext.current
    val noBrowserHint = stringResource(R.string.webview_toast_no_browser)
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.common_share)) },
            onClick = {
                onDismiss()
                shareText(context, title, url)
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.webview_menu_copy_link)) },
            onClick = {
                onDismiss()
                copyToClipboard(context, url)
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.webview_menu_open_browser)) },
            onClick = {
                onDismiss()
                // 与 WebView 页 openInBrowser 同款:无浏览器接收时提示而非崩溃
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            .addCategory(Intent.CATEGORY_BROWSABLE)
                    )
                }.onFailure { UiToasts.show(noBrowserHint) }
            }
        )
    }
}
