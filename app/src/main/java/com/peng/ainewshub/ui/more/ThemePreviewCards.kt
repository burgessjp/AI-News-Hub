package com.peng.ainewshub.ui.more

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.data.prefs.FontScale
import com.peng.ainewshub.data.prefs.ThemeMode
import com.peng.ainewshub.ui.components.AppCard
import com.peng.ainewshub.ui.components.AppClickableCard
import com.peng.ainewshub.ui.components.functionalCardColor
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.theme.DarkColors
import com.peng.ainewshub.ui.theme.LightColors

/**
 * 实时排版预览卡 —— 展示当前主题配色与字号档位下的纸墨日报效果。
 */
@Composable
internal fun AppearanceLivePreview(
    fontScale: FontScale,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    AppCard(
        modifier = modifier,
        containerColor = functionalCardColor()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(cs.primary)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.settings_preview_meta),
                    style = AppText.caption,
                    color = cs.primary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = stringResource(fontScale.labelRes),
                    style = AppText.caption,
                    color = cs.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_preview_title),
                style = AppText.titleCompact,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.settings_preview_body),
                style = AppText.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 主题模式三选一迷你屏幕预览选择器(自动对半 / 亮色 / 暗色)。
 */
@Composable
internal fun ThemeModePreviewRow(
    selected: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ThemeMode.entries.forEach { mode ->
            ThemeModePreviewTile(
                mode = mode,
                selected = mode == selected,
                onClick = { onSelect(mode) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ThemeModePreviewTile(
    mode: ThemeMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val border = if (selected) {
        BorderStroke(2.dp, cs.primary)
    } else {
        BorderStroke(1.dp, cs.outlineVariant)
    }
    val container = if (selected) {
        cs.primary.copy(alpha = AppAlpha.badgeOverlay)
    } else {
        cs.surfaceContainerLow
    }

    AppClickableCard(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        containerColor = container,
        border = border
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            MiniThemeThumb(
                mode = mode,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(mode.labelRes),
                style = AppText.caption,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) cs.primary else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 迷你纸墨日报缩略图:亮/暗直接渲染对应色板,跟随系统则左右对半拼接。
 */
@Composable
private fun MiniThemeThumb(
    mode: ThemeMode,
    modifier: Modifier = Modifier
) {
    val shape = MaterialTheme.shapes.extraSmall
    Box(
        modifier = modifier
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    ) {
        when (mode) {
            ThemeMode.Light -> MiniPaperCanvas(colors = LightColors, modifier = Modifier.fillMaxSize())
            ThemeMode.Dark -> MiniPaperCanvas(colors = DarkColors, modifier = Modifier.fillMaxSize())
            ThemeMode.System -> {
                Row(modifier = Modifier.fillMaxSize()) {
                    MiniPaperCanvas(
                        colors = LightColors,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    MiniPaperCanvas(
                        colors = DarkColors,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPaperCanvas(
    colors: ColorScheme,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(colors.background)
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // 报头红点 + 标题条
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(colors.primary)
            )
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.onSurface.copy(alpha = AppAlpha.primaryEmphasis))
            )
        }
        // 分隔发丝线
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.outlineVariant)
        )
        // 迷你内容卡
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(MaterialTheme.shapes.extraSmall)
                .background(colors.surfaceContainerLow)
                .padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.85f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.onSurface.copy(alpha = AppAlpha.chipOverlay))
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.6f)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(colors.onSurfaceVariant.copy(alpha = AppAlpha.readDim))
            )
        }
    }
}
