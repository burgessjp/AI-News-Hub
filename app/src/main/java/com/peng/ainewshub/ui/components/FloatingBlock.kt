package com.peng.ainewshub.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * 浮动操作块 —— 纸面直角块 + 发丝描边的轻量悬浮件(替代 MD3 彩色 FAB 的刊物语言)。
 *
 * 原是 ItemsScreen 的私有「↑ 回顶」块;今天页去底栏后,右下角的「搜索 / 回顶」
 * 与它同款,故收口为共享件:容器只负责底色、描边、直角与裁切,内容由调用方的
 * [FloatingBlockCell] 横向排布。
 */
@Composable
fun FloatingBlock(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.extraSmall)
            .heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/**
 * 浮动块里的一格:固定 50dp 高,左右 13dp 留白。触控区约 42dp 宽 × 50dp 高（沿用
 * 原回顶块几何，宽低于 48dp 触控指南）。
 */
@Composable
fun FloatingBlockCell(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .widthIn(min = 48.dp)
            .height(50.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp)
    ) {
        content()
    }
}
