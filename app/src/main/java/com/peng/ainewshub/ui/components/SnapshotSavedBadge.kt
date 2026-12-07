package com.peng.ainewshub.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText

/**
 * 收藏与稍后读列表行的「已存档」微型印章 —— 标识该文章阅读模式正文已持久化至本地数据库，
 * 原网页失效或离线时仍可打开阅读。
 */
@Composable
fun SnapshotSavedBadge(modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraSmall
    Box(
        modifier = modifier
            .clip(shape)
            .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay))
            .border(0.5.dp, cs.primary.copy(alpha = AppAlpha.badgeOutline), shape)
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = stringResource(R.string.items_snapshot_saved),
            style = AppText.caption,
            fontWeight = FontWeight.Medium,
            color = cs.primary,
            maxLines = 1
        )
    }
}
