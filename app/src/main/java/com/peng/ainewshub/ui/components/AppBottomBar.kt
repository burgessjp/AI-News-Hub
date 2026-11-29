package com.peng.ainewshub.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.theme.AppText

/**
 * 根 tab 集合(今天 / 更多,entries 顺序即底栏顺序)。
 *
 * 「今天」是默认首页:一份垂直日报 —— 综述 Hero + Top10 +
 * 分源摘要区块(TodayScreen,合并原 总览/摘要 两个 tab)。
 * 「更多」维持信息源/历史/收藏/设置等 hub 不变。
 * 旧 tab 深链名在 MainActivity 永久映射:overview/summary/follows → 今天、
 * hotwords/trends → 热词二级页;存量 Bundle 里已移除的 tab 名(含 Follows)
 * 由 AppNavState Saver 兜底回「今天」。
 *
 * @param labelRes 显示文案的 string resource
 */
enum class AppTab(
    val labelRes: Int
) {
    Today(R.string.tab_today),
    More(R.string.tab_more)
}

/**
 * 页脚条占位高度 —— 列表/滚动容器底部 contentPadding 应预留此值(+ 呼吸空间),
 * 避免末项被底栏遮挡。
 *
 * 组成:发丝线 0.5dp + 项触控行 61.5dp(铅字块自身约 32dp,居中)。
 * 底栏为不透明页脚条,列表预留本值 + 16dp 即可(旧悬浮药丸时代的
 * BottomBarReservedHeight 总预留已随本轮清理移除)。
 */
val BottomBarPillHeight = 62.dp

/**
 * 根 tab 底栏 —— 纸墨日报「报纸页脚条」:全宽实底 + 顶部发丝线,不用悬浮药丸。
 *
 * 选中态 = 铅字块(inverseSurface 直角实底 + inverseOnSurface 反白字),
 * 像一枚铅字/印章盖在页脚,存在感靠墨块不靠线也不靠彩色(报纸红留给内容层;
 * 发丝线只承担悬浮 overlay 的滚动分界职能,不做装饰);未选中 = onSurfaceVariant
 * 裸文字。挂载于根容器(RootShell)内:调用方以 overlay
 * 对齐 BottomCenter 悬浮(内容可滚入其下,各列表 contentPadding 预留
 * [BottomBarPillHeight] + 呼吸空间),自身补 navigationBarsPadding。
 */
@Composable
fun AppBottomBar(
    current: AppTab,
    onSelect: (AppTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    // 报纸页脚条:全宽实底 + 顶部发丝线(悬浮 overlay 的滚动分界,非装饰)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(cs.surface)
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(61.5.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppTab.entries.forEach { tab ->
                NavFooterItem(
                    tab = tab,
                    selected = tab == current,
                    onClick = { onSelect(tab) }
                )
            }
        }
    }
}

/**
 * 页脚条单项 —— 铅字块式:纯文字,无图标。
 *
 *  - 选中:inverseSurface 直角实底块 + inverseOnSurface 反白 SemiBold 字
 *  - 未选中:onSurfaceVariant 裸文字,无任何修饰
 *  - 选中块与文字色都走 spring 过渡(墨块像盖章一样显形,不再硬切)
 *  - 触控高 48dp 保底(外层 Box 撑足命中区,铅字块自身约 32dp 居中);
 *    切 tab 与重击当前 tab 都给一次轻触感
 */
@Composable
private fun NavFooterItem(
    tab: AppTab,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = rememberHaptics()
    // 铅字块显隐进度与文字色:双 spring 同步,落定利落不过冲
    val blockAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = spring(stiffness = Motion.SPRING_STIFFNESS),
        label = "tabBlock"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) cs.inverseOnSurface else cs.onSurfaceVariant,
        animationSpec = tween(Motion.SHORT, easing = Motion.EmphasizedDecel),
        label = "tabText"
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            // selectable(非 clickable):向读屏声明 Tab 角色与选中状态
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = {
                    // 切 tab(落位确认)与重击当前 tab(回根/刷新)都给轻触感
                    haptics.tick()
                    onClick()
                }
            )
            // 触控高保底 48dp(铅字块约 32dp,靠本值撑足命中区)
            .heightIn(min = 48.dp)
    ) {
        Text(
            text = stringResource(tab.labelRes),
            style = AppText.caption,
            color = textColor,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                // 铅字块:background 在 padding 前 = padding 计入块内(块内边距);
                // alpha 随 blockAlpha 过渡,完全退出后不再绘制(省一层 overdraw)
                .then(
                    if (blockAlpha > 0.01f) {
                        Modifier.background(cs.inverseSurface.copy(alpha = blockAlpha))
                    } else Modifier
                )
                .padding(horizontal = 20.dp, vertical = 8.dp)
        )
    }
}
