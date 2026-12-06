package com.peng.ainewshub.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import com.peng.ainewshub.ui.theme.LocalAppDarkTheme

/**
 * 更多/设置/关于等「次级列表页」的统一基础组件。
 *
 * 全 App 列表页(Featured/All/Daily)已统一为「扁平行 + hairline 分隔线」,
 * 次级页此前还在用浮动 [AppCard] 逐行描边,视觉割裂。本文件提供与主列表页
 * 同构的扁平行组件,消除这一不一致。
 *
 * 规格与主列表页完全一致:
 *  - 内容横向 padding:18dp
 *  - 发丝分隔线:0.5dp outlineVariant,左侧缩进对齐文字列(避开图标列)
 *
 * 章节条已收口到 [SectionHeader](透明底 + 小竖条强调),本文件不再私有实现。
 */

/**
 * 扁平行 —— 带可选副标题、尾部内容与「›」文字箭头(全 App 去图标改版:
 * 无图标、无行间线,靠留白分层,与「更多」页 [MenuRow] 同语言)。
 *
 * @param title 标题(titleMedium/SemiBold)。
 * @param subtitle 副标题(bodySmall/onSurfaceVariant),可选。
 * @param trailing 行尾自定义内容(如 RadioButton、版本号),与默认箭头二选一。
 * @param showChevron 是否显示默认「›」(可点击暗示)。有 trailing 时应传 false。
 * @param onClick 行点击回调。
 */
@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
    showChevron: Boolean = trailing == null,
    horizontalPadding: Dp = 14.dp,
    onClick: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .let { base -> if (onClick != null) base.clickable(onClick = onClick) else base }
                .padding(horizontal = horizontalPadding, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = AppText.titleCompact,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = AppText.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                trailing()
            } else if (showChevron && onClick != null) {
                Spacer(Modifier.width(8.dp))
                // 「›」文字箭头:菜单可点击暗示(去图标;onSurfaceVariant ——
                // outlineVariant 在纸白/墨底上都近乎不可见)
                Text(
                    text = "›",
                    style = AppText.titleItem,
                    color = cs.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 现代胶囊分段选择器(Track + Floating Pill)。
 *
 * 替代原 MD3 粗框带对勾的 SegmentedButton:
 *  - 外轨道:柔和圆角浅底 + 0.5dp 发丝描边
 *  - 选中项:浮起的纸白/提亮卡片块 + 轻描边 + primary 加粗文字
 *  - 切换态通过 spring 颜色过渡,视觉与新版主题预览卡片统一
 *
 * @param options 候选文字(通常 2-3 个)。
 * @param selectedIndex 当前选中索引。
 * @param onSelect 点击某项的回调,参数为该项索引。
 */
@Composable
fun SegmentedOptionRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    require(options.isNotEmpty()) { "options 不能为空" }
    val cs = MaterialTheme.colorScheme
    val isDark = LocalAppDarkTheme.current
    val haptics = rememberHaptics()
    val trackColor = if (isDark) cs.surfaceContainerLowest else cs.surfaceContainerLow
    val pillColor = if (isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
    val outerShape = MaterialTheme.shapes.small
    val pillShape = MaterialTheme.shapes.extraSmall
    val gap = 3.dp
    val safeSelected = selectedIndex.coerceIn(0, options.lastIndex)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(trackColor)
            .border(0.5.dp, cs.outlineVariant, outerShape)
            .padding(gap)
    ) {
        val count = options.size
        val slotWidth = ((maxWidth - gap * (count - 1)) / count).coerceAtLeast(0.dp)
        val indicatorOffset by animateDpAsState(
            targetValue = (slotWidth + gap) * safeSelected,
            animationSpec = spring(
                dampingRatio = Motion.SPRING_POP_DAMPING,
                stiffness = Motion.SPRING_STIFFNESS
            ),
            label = "segment_indicator_offset"
        )

        // 实体胶囊滑块:随选中索引沿轨道弹簧位移(lambda offset 仅触发布局/绘制,不触发重组)
        Surface(
            color = pillColor,
            shape = pillShape,
            border = BorderStroke(0.8.dp, cs.primary.copy(alpha = AppAlpha.badgeOutline)),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .offset { IntOffset(indicatorOffset.roundToPx(), 0) }
                .width(slotWidth)
                .height(36.dp)
        ) {}

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEachIndexed { index, label ->
                val isSelected = index == safeSelected
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) cs.primary else cs.onSurfaceVariant,
                    animationSpec = spring(stiffness = Motion.SPRING_STIFFNESS),
                    label = "segment_text_$index"
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .semantics { selected = isSelected }
                        .clip(pillShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                            onClick = {
                                if (index != safeSelected) {
                                    haptics.tick()
                                    onSelect(index)
                                }
                            }
                        )
                ) {
                    Text(
                        text = label,
                        style = AppText.bodySmall,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
            }
        }
    }
}
