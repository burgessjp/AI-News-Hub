package com.peng.ainewshub.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 排名数字 —— 全 App 统一的「左 24dp 序号槽」,纸墨日报的裸数字。
 *
 * 报纸语言:去底衬去描边,大号数字(字体随全局纸墨宋体);1-2 名报纸红(primary)
 * 强调,其余纸灰(onSurfaceVariant)。今日重点 Top10 / 热词榜 / 各源列表共用。
 * 数字特性 `tnum lnum`:等高(lining,修正衬线默认 oldstyle 的高低参差)+
 * 等宽(tabular,个位对齐个位,排名列成列)。
 */
@Composable
fun RankBadge(rank: Int, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val color = if (rank in 1..2) cs.primary else cs.onSurfaceVariant
    Box(
        modifier = modifier.size(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            // 单行不折行:系统字体放大时两位数宁可横向微溢出,也不竖排/换行破相
            text = rank.toString(),
            style = TextStyle(
                fontSize = 18.sp,
                lineHeight = 22.sp,
                fontFeatureSettings = "tnum lnum"
            ),
            color = color,
            maxLines = 1,
            softWrap = false
        )
    }
}
