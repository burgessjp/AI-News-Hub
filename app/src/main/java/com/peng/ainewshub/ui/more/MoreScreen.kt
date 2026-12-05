package com.peng.ainewshub.ui.more

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.data.source.DEFAULT_SOURCE_ORDER
import com.peng.ainewshub.ui.components.AppCard
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.components.SectionHeader
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.functionalCardColor
import com.peng.ainewshub.ui.components.functionalPageColor
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText

/**
 * 「更多」页 —— 聚合次要入口的二级页(`Page.More`),从今天页报头进入。
 *
 * 现代杂志分组卡结构:
 *  - 内容探索卡(primary 柔底图标):信息源 / 热词趋势 / AI 周刊 / 历史日报
 *  - 我的阅读组卡(tertiary 柔底图标):稍后读 / 收藏 / AI 总结 / 浏览历史
 *  - 偏好组卡(secondary 柔底图标):AI 服务 / 设置 / 关于
 */
@Composable
fun MoreScreen(
    onBack: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenHotwords: () -> Unit,
    onOpenWeekly: () -> Unit,
    onOpenHistoryHub: () -> Unit,
    onOpenReadLater: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenAiSummaries: () -> Unit,
    onOpenBrowseHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAiService: () -> Unit,
    onOpenAbout: () -> Unit,
    readLaterCount: Int = 0,
    listState: LazyListState
) {
    val cs = MaterialTheme.colorScheme
    val cardColor = functionalCardColor()
    Scaffold(
        containerColor = functionalPageColor(),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.tab_more),
                titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                navigationIcon = { TopBarBackButton(onClick = onBack) }
            )
        }
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding),
            contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp)
        ) {
            // 探索入口卡:信息源 / 热词趋势 / AI 周刊
            item(key = "sources_card") {
                AppCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    containerColor = cardColor
                ) {
                    MenuRow(
                        title = stringResource(R.string.sources_title),
                        subtitle = pluralStringResource(
                            R.plurals.more_sources_subtitle,
                            DEFAULT_SOURCE_ORDER.size,
                            DEFAULT_SOURCE_ORDER.size
                        ),
                        leading = { MenuIconBadge(Icons.Outlined.Explore, cs.primary) },
                        horizontalPadding = 14.dp,
                        onClick = onOpenSources
                    )
                    HairlineDivider(startIndent = 60.dp, endIndent = 14.dp)
                    MenuRow(
                        title = stringResource(R.string.tab_hotwords),
                        subtitle = stringResource(R.string.more_hotwords_subtitle),
                        leading = { MenuIconBadge(Icons.AutoMirrored.Outlined.TrendingUp, cs.primary) },
                        horizontalPadding = 14.dp,
                        onClick = onOpenHotwords
                    )
                    HairlineDivider(startIndent = 60.dp, endIndent = 14.dp)
                    MenuRow(
                        title = stringResource(R.string.weekly_page_title),
                        subtitle = stringResource(R.string.more_weekly_subtitle),
                        leading = { MenuIconBadge(Icons.Outlined.Newspaper, cs.primary) },
                        horizontalPadding = 14.dp,
                        onClick = onOpenWeekly
                    )
                    HairlineDivider(startIndent = 60.dp, endIndent = 14.dp)
                    MenuRow(
                        title = stringResource(R.string.history_hub_title),
                        subtitle = stringResource(R.string.more_history_hub_subtitle),
                        leading = { MenuIconBadge(Icons.AutoMirrored.Outlined.LibraryBooks, cs.primary) },
                        horizontalPadding = 14.dp,
                        onClick = onOpenHistoryHub
                    )
                }
            }

            // 我的阅读组（稍后读 / 收藏 / AI 总结 / 浏览历史）
            item(key = "history_head") {
                Spacer(Modifier.height(6.dp))
                SectionHeader(stringResource(R.string.more_section_my), accent = cs.tertiary)
            }
            item(key = "history_card") {
                AppCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    containerColor = cardColor
                ) {
                    MenuRow(
                        title = stringResource(R.string.more_read_later_title),
                        subtitle = stringResource(R.string.more_read_later_subtitle),
                        leading = { MenuIconBadge(Icons.Outlined.Schedule, cs.tertiary) },
                        trailing = if (readLaterCount > 0) {
                            {
                                Text(
                                    text = if (readLaterCount > 99) "99+" else readLaterCount.toString(),
                                    style = AppText.caption,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(cs.primary.copy(alpha = AppAlpha.badgeOverlay))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        } else null,
                        horizontalPadding = 14.dp,
                        onClick = onOpenReadLater
                    )
                    HairlineDivider(startIndent = 60.dp, endIndent = 14.dp)
                    MenuRow(
                        title = stringResource(R.string.more_favorites_title),
                        subtitle = stringResource(R.string.more_favorites_subtitle),
                        leading = { MenuIconBadge(Icons.Outlined.BookmarkBorder, cs.tertiary) },
                        horizontalPadding = 14.dp,
                        onClick = onOpenFavorites
                    )
                    HairlineDivider(startIndent = 60.dp, endIndent = 14.dp)
                    MenuRow(
                        title = stringResource(R.string.more_ai_summaries_title),
                        subtitle = stringResource(R.string.more_ai_summaries_subtitle),
                        leading = { MenuIconBadge(Icons.Outlined.AutoAwesome, cs.tertiary) },
                        horizontalPadding = 14.dp,
                        onClick = onOpenAiSummaries
                    )
                    HairlineDivider(startIndent = 60.dp, endIndent = 14.dp)
                    MenuRow(
                        title = stringResource(R.string.more_browse_history_title),
                        subtitle = stringResource(R.string.more_browse_history_subtitle),
                        leading = { MenuIconBadge(Icons.Outlined.History, cs.tertiary) },
                        horizontalPadding = 14.dp,
                        onClick = onOpenBrowseHistory
                    )
                }
            }

            // 偏好设置组
            item(key = "prefs_head") {
                Spacer(Modifier.height(6.dp))
                SectionHeader(stringResource(R.string.more_section_preferences), accent = cs.secondary)
            }
            item(key = "prefs_card") {
                AppCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    containerColor = cardColor
                ) {
                    MenuRow(
                        title = stringResource(R.string.more_ai_service_title),
                        subtitle = stringResource(R.string.more_ai_service_subtitle),
                        leading = { MenuIconBadge(Icons.Outlined.AutoAwesome, cs.primary) },
                        horizontalPadding = 14.dp,
                        onClick = onOpenAiService
                    )
                    HairlineDivider(startIndent = 60.dp, endIndent = 14.dp)
                    MenuRow(
                        title = stringResource(R.string.settings_title),
                        subtitle = stringResource(R.string.more_settings_subtitle),
                        leading = { MenuIconBadge(Icons.Outlined.Settings, cs.secondary) },
                        horizontalPadding = 14.dp,
                        onClick = onOpenSettings
                    )
                    HairlineDivider(startIndent = 60.dp, endIndent = 14.dp)
                    MenuRow(
                        title = stringResource(R.string.about_title),
                        subtitle = stringResource(R.string.more_about_subtitle),
                        leading = { MenuIconBadge(Icons.Outlined.Info, cs.secondary) },
                        horizontalPadding = 14.dp,
                        onClick = onOpenAbout
                    )
                }
            }
        }
    }
}

/** 轻量圆角图标徽章:34dp 柔底 + 18dp 线性图标,建立分组扫描锚点而不喧宾夺主。 */
@Composable
private fun MenuIconBadge(icon: ImageVector, tint: Color) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(34.dp)
            .clip(MaterialTheme.shapes.small)
            .background(tint.copy(alpha = AppAlpha.badgeOverlay))
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * 目录菜单行 —— 支持可选 [leading](图标/品牌色块)与 [trailing](徽标/拖拽手柄)。
 */
@Composable
internal fun MenuRow(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    horizontalPadding: Dp = 18.dp,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppText.titleCompact,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = AppText.bodySmall,
                color = cs.onSurfaceVariant
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = "›",
            style = MaterialTheme.typography.titleMedium,
            color = cs.onSurfaceVariant
        )
    }
}
