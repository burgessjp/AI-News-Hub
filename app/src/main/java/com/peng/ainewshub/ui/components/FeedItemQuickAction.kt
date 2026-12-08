package com.peng.ainewshub.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.theme.AppText

/**
 * 信息流条目长按触发的快捷动作负载（全 App 共用：今天 / 过刊 / 周刊 / 本地搜索 / 热词 / 8 源二级页）。
 */
data class FeedQuickActionItem(
    val url: String,
    val title: String,
    val source: String
)

/**
 * 全局信息流长按快捷动作入口 —— 由 `AiNewsHubApp` 在顶层提供并托管唯一 [FeedItemQuickActionSheet]，
 * 各列表页无需层层透传 `readLaterRepo` / 回调，长按条目直接调用即可获得统一的触感与底栏动作。
 */
val LocalFeedQuickAction = compositionLocalOf<((url: String, title: String, source: String) -> Unit)?> {
    null
}

/**
 * 信息流条目长按轻量动作弹层：仅提供「加入稍后读」与「复制链接」两个高频动作。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedItemQuickActionSheet(
    title: String,
    onDismiss: () -> Unit,
    onAddReadLater: (() -> Unit)?,
    onCopyLink: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    AppBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            if (title.isNotBlank()) {
                Text(
                    text = title,
                    style = AppText.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                )
                Spacer(Modifier.height(4.dp))
            }
            if (onAddReadLater != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onAddReadLater)
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.feed_menu_add_read_later),
                        style = AppText.body,
                        color = cs.onSurface
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onCopyLink)
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.feed_menu_copy_link),
                    style = AppText.body,
                    color = cs.onSurface
                )
            }
        }
    }
}
