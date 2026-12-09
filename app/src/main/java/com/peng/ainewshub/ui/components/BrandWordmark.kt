package com.peng.ainewshub.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 品牌字标([AI] HubReader)—— 今天页报头与关于页刊头共用(分享卡片在 Canvas 层同构复刻)。
 *
 * 方案 1(朱印方章 + 粗细对比衬线):
 *  - 左侧报纸红实心圆角小方章「AI」(primary / onPrimary),呼应桌面「折页朱印」图标
 *  - 右侧「Hub」(粗衬线) + 「Reader」(常规斜体衬线)拉开词界,全走 colorScheme 自动适配明暗
 *  - 固定版面字号,不随正文 fontScale 缩放;保留组件名与签名,调用方零改动。
 */
@Composable
fun BrandWordmark(modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "AI HubReader"
        }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(MaterialTheme.shapes.extraSmall)
                .background(cs.primary)
                .padding(horizontal = 5.5.dp, vertical = 2.dp)
        ) {
            Text(
                text = "AI",
                color = cs.onPrimary,
                fontFamily = FontFamily.SansSerif,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.8.sp
            )
        }
        Spacer(Modifier.width(7.dp))
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append("Hub")
                }
                withStyle(
                    SpanStyle(
                        fontWeight = FontWeight.Normal,
                        fontStyle = FontStyle.Italic
                    )
                ) {
                    append("Reader")
                }
            },
            color = cs.onSurface,
            fontFamily = FontFamily.Serif,
            fontSize = 21.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.2.sp
        )
    }
}
