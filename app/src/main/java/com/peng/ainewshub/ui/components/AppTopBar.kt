package com.peng.ainewshub.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText

/**
 * 统一顶栏 —— 全 App 标题字号/字重/分隔线一致。
 *
 * 精修点:
 *  - 标题统一 titleLarge(默认 24sp SemiBold),详情/Web 页通过 titleFontSize 调小
 *  - 半透明玻璃质感:容器 72% surface 透明 + 底部发丝线,传达"浮在内容上"的现代感
 *    (Compose 无原生 backdrop-blur,半透明 + 发丝线是零依赖近似方案)
 *  - 底部 hairline 分隔线(outlineVariant 50% 透明),比实色更柔和
 *
 * @param applyTopInset 是否消费状态栏 inset。嵌入到已有顶部 Tab/顶栏的容器
 *        (如 HomeScreen 的 TabRow)时传 false,避免状态栏空白堆叠。
 * @param subtitle 可选副标题(标题下方一行小字,如 Web 页的当前域名),null 不显示。
 * @param titleFontSize 标题字号,默认沿用 titleLarge(24sp)。详情/Web 页传 20sp 更克制。
 * @param horizontalPadding 顶栏内容(标题/导航图标/操作)的左右边距。
 *        默认 4dp 沿用 MD3 TopAppBar 内置留白;需要与列表内容对齐时(如精选 tab
 *        下方卡片用 18dp 边距)传入对应值,使 Logo / 日期与卡片左右边对齐。
 *        注:无 navigationIcon 时 MD3 标题槽自带 16dp 左侧 inset,本组件已扣除,
 *        标题实际起点就是 horizontalPadding(≤16dp 时保持 MD3 默认 16dp)。
 * @param titleContent 非空时替换默认文字标题(如总览页的 wordmark 图片);
 *        [title] 仍作为无障碍语义保留,调用方应在内容里体现。
 */
/**
 * 顶栏标题字号标准值 —— 全 App 顶栏字号统一在此调整。
 *
 * - [titleFontSize]: 一级 tab 顶栏(精选 AIHot / 全部动态 / 更多 / 日报),对齐 [AppText.titleHero](24sp)
 * - [secondaryTitleFontSize]: 二级页面顶栏(详情 / 设置 / 关于 / HackerNews 等),对齐 [AppText.titleSection](20sp)
 *
 * 设计意图:二级页标题不应与一级 tab 抢视觉权重。新增二级页时传
 * `titleFontSize = AppTopBarDefaults.secondaryTitleFontSize`,无需手填魔法数字;
 * 字号单一定义在 [AppText],改一处全局生效。
 */
object AppTopBarDefaults {
    val titleFontSize: TextUnit
        @Composable get() = AppText.titleHero.fontSize
    val secondaryTitleFontSize: TextUnit
        @Composable get() = AppText.titleSection.fontSize
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable (() -> Unit)? = null,
    applyTopInset: Boolean = true,
    subtitle: String? = null,
    titleFontSize: TextUnit = AppTopBarDefaults.titleFontSize,
    horizontalPadding: Dp = 4.dp,
    titleContent: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    // MD3 TopAppBar 自带 4dp 水平留白(navigationIcon 起点 / actions 终点距屏幕边 4dp)。
    // 这里在此基础上补足到 horizontalPadding:内容最终距屏幕边 = horizontalPadding。
    // 默认 4dp 时 extra=0,完全保持原行为,不影响其它页面。
    val extra = (horizontalPadding - 4.dp).coerceAtLeast(0.dp)
    // 无 navigationIcon 时 MD3 标题槽自带 16dp 左侧 inset(TopAppBarTitleInset 12dp +
    // 标题槽 4dp 水平 padding),需扣掉它标题才真正落在 horizontalPadding;
    // horizontalPadding ≤ 16dp 时为 0,保持 MD3 默认 16dp 不变。
    val titleExtra = (horizontalPadding - 16.dp).coerceAtLeast(0.dp)
    Column {
        TopAppBar(
            title = {
                Column {
                    if (titleContent != null) {
                        Box(modifier = Modifier.padding(start = if (navigationIcon == null) titleExtra else 0.dp)) {
                            titleContent()
                        }
                    } else {
                        // 二级页传 secondaryTitleFontSize 时切到 titleSection(20/26sp),
                        // 避免沿用 titleLarge 的 30sp 行高导致带 subtitle/大字号时在 64dp 顶栏内挤压
                        val baseStyle = if (titleFontSize == AppTopBarDefaults.secondaryTitleFontSize) {
                            AppText.titleSection
                        } else {
                            AppText.titleHero
                        }
                        Text(
                            text = title,
                            style = baseStyle,
                            fontSize = titleFontSize,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = if (navigationIcon == null) titleExtra else 0.dp)
                        )
                    }
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = AppText.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = if (navigationIcon == null) titleExtra else 0.dp)
                        )
                    }
                }
            },
            navigationIcon = {
                if (navigationIcon != null) {
                    Box(modifier = Modifier.padding(start = extra)) {
                        navigationIcon()
                    }
                }
            },
            actions = {
                // 用 Row 包一层以提供 RowScope 并统一施加 end 边距,使操作区
                // (如日期文字)与下方内容右边对齐。
                // verticalAlignment = CenterVertically:当 actions 内同时含 IconButton
                // (48dp)与 Text(单行)时,让二者竖直居中对齐,避免 Text 贴顶错位。
                Row(
                    modifier = Modifier.padding(end = extra),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    actions()
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                // 半透明玻璃质感:72% surface 透明度,内容滚动时透出底层,传达"浮起"感。
                // Compose 无原生 backdrop-blur,半透明 + 下方发丝线是零依赖近似方案。
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = AppAlpha.barOverlay)
            ),
            windowInsets = if (applyTopInset) TopAppBarDefaults.windowInsets else WindowInsets(0),
            modifier = modifier
        )
        HorizontalDivider(
            thickness = 1.dp,
            // 发丝线 50% 透明,比实色更柔和,符合设计系统"低对比分层"
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = AppAlpha.hairlineOverlay)
        )
    }
}

private const val TOPBAR_BTN_PRESSED_SCALE = 0.92f

/**
 * 统一顶栏微图标按钮 —— 34dp 圆润柔底容器 + 0.8dp 发丝描边 + 18dp 图标 + 弹性按压,
 * 外层保留 48dp 触控区,与首页合体胶囊、WebView 溢出钮保持同一视觉语言。
 */
@Composable
fun TopBarIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    val cs = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) TOPBAR_BTN_PRESSED_SCALE else 1f,
        animationSpec = spring(
            dampingRatio = Motion.SPRING_POP_DAMPING,
            stiffness = Motion.SPRING_STIFFNESS
        ),
        label = "topbar_btn_scale"
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(cs.surfaceContainerLow)
                .border(0.8.dp, cs.outlineVariant, CircleShape)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** 二级页统一返回按钮 —— [TopBarIconButton] 的返回快捷封装。 */
@Composable
fun TopBarBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TopBarIconButton(
        onClick = onClick,
        icon = Icons.AutoMirrored.Rounded.ArrowBack,
        contentDescription = stringResource(R.string.common_back),
        modifier = modifier
    )
}

/** 顶栏文字胶囊语义样式 —— 统一全 App 顶栏右侧操作钮的配色与描边。 */
enum class TopBarActionStyle {
    Neutral,
    Primary,
    PrimaryFilled,
    Destructive
}

/**
 * 统一顶栏右侧胶囊文字按钮 —— 34dp 视觉高度（与 [TopBarBackButton] 齐平）、
 * 0.8dp 发丝描边 + 弹性按压微缩放，外层保留 48dp 垂直触控区。
 */
@Composable
fun TopBarActionPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: TopBarActionStyle = TopBarActionStyle.Neutral
) {
    val cs = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) TOPBAR_BTN_PRESSED_SCALE else 1f,
        animationSpec = spring(
            dampingRatio = Motion.SPRING_POP_DAMPING,
            stiffness = Motion.SPRING_STIFFNESS
        ),
        label = "topbar_pill_scale"
    )
    val bgColor = when (style) {
        TopBarActionStyle.Neutral -> cs.surfaceContainerLow
        TopBarActionStyle.Primary -> cs.primary.copy(alpha = AppAlpha.badgeOverlay)
        TopBarActionStyle.PrimaryFilled -> cs.primary
        TopBarActionStyle.Destructive -> cs.error.copy(alpha = AppAlpha.badgeOverlay)
    }
    val fgColor = when (style) {
        TopBarActionStyle.Neutral -> cs.onSurfaceVariant
        TopBarActionStyle.Primary -> cs.primary
        TopBarActionStyle.PrimaryFilled -> cs.onPrimary
        TopBarActionStyle.Destructive -> cs.error
    }
    val borderColor = when (style) {
        TopBarActionStyle.Neutral -> cs.outlineVariant
        TopBarActionStyle.Primary -> cs.primary.copy(alpha = AppAlpha.badgeOutline)
        TopBarActionStyle.PrimaryFilled -> Color.Transparent
        TopBarActionStyle.Destructive -> cs.error.copy(alpha = AppAlpha.badgeOutline)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .height(34.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(bgColor)
                .then(
                    if (borderColor != Color.Transparent) {
                        Modifier.border(0.8.dp, borderColor, CircleShape)
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = text,
                style = AppText.caption,
                fontWeight = FontWeight.SemiBold,
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
