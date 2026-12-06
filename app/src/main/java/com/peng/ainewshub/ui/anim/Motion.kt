package com.peng.ainewshub.ui.anim

import androidx.activity.BackEventCompat
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier

/**
 * 集中定义动画规范,避免 magic number 散落。
 * 参考 material-3-skill motion 章节:MD3 emphasized 缓动。
 *
 * 缓动体系分两层:
 *  - 页面级转场:只用 [tween] + MD3 emphasized(位移 + 淡入淡出,表达导航纵深);
 *    唯一例外是预测返回手势([predictivePopTransition])——为与手指 1:1 跟手
 *    必须用 [LinearEasing],并引入 scaleOut(对齐官方 Navigation3 默认规格)。
 *  - 组件级微动效(展开收起/淡入淡出/选中滑块/行进出场):走 [androidx.compose.animation.core.spring]
 *    物理规格(MD3 Expressive 的组件动效即 spring),参数取本对象的
 *    [SPRING_STIFFNESS] / [SPRING_POP_DAMPING],不在调用点散落数值。
 */
object Motion {
    // ===== Duration(毫秒)=====
    const val SHORT = 150
    const val MEDIUM = 300

    /** 页面级转场(全屏推入/退出位移)时长。 */
    const val LONG = 350

    // ===== Spring(组件级微动效;类型参数在使用处实例化)=====
    /** 组件 spring 刚度:中低(400)——展开收起/淡入淡出/行位移的利落不过冲手感。 */
    const val SPRING_STIFFNESS = 400f

    /** 轻过冲 spring 阻尼(0.8):选中态落位等需要一点弹性确认的时刻。 */
    const val SPRING_POP_DAMPING = 0.8f

    // ===== Easing(MD3 emphasized cubic-bezier 近似)=====
    // Decel 用于"进入"(快起慢收);Accel 用于"退出"(慢起快收)。
    val EmphasizedDecel = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccel = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
}

// ===== 页面转场内淡化时长(仅转场工厂使用)=====
// 入场淡化快、退场/显露淡化慢:新页面先显形,下层页面留余韵,叠加出纵深。
private const val FADE_FAST_MS = 200
private const val FADE_SLOW_MS = 250

/**
 * 页面转场风格。每个页面在 Page 上声明一种风格,
 * [pageTransition] / [predictivePopTransition] 据此统一产出进/出 [ContentTransform]。
 *
 * 添加新页面时默认即 [PUSH](横向推入),绝大多数二级页无需单独声明。
 *
 * @property PUSH 普通二级页(Search / Settings / Detail / Web 等):横向位移 + 淡化。
 *  Web 页曾因 WebView 位移撕裂单独 override 为 FADE,实测无此问题后已统一 PUSH。
 * @property NONE 根容器(今天页):与二级页之间的进出仍走横向推入。
 */
enum class PageNavStyle { PUSH, NONE }

/**
 * 统一的页面转场工厂(常规导航:push / 返回键 / 顶栏返回)。
 * 预测返回手势不走这里,见 [predictivePopTransition]。
 *
 * 调用方告知 [enter]/[exit] 两个页面的 [PageNavStyle] 与是否为返回([back]),
 * 由此函数集中产出进/出动画对,实现"一处配置,处处生效"。两个样式参数保留给
 * 调用方对称传参(2026-11-29 去底栏后已无 tab 间的 crossfade 场景)。
 *
 * 横向推入 + 淡化,方向由 [back] 决定:
 * 前进:新页从右滑入并快速淡入,旧页左移 1/3 视差并慢淡出(下层余韵);
 * 返回:当前页(退出)在最上层整体滑出右缘并快速淡出,上一级页面从左侧
 * 1/4 处慢淡入被"显露"(targetContentZIndex = -1f 保证退出页在上层)。
 * 淡化提供纵深线索,避免两个同色 surface 纯位移时"一块平板挪动"的观感。
 *
 * @param back 是否为返回(pop)。只影响位移方向与层级。
 */
fun pageTransition(
    enter: PageNavStyle,
    exit: PageNavStyle,
    back: Boolean = false
): ContentTransform =
    if (back) {
        ContentTransform(
            targetContentEnter = slideInHorizontally(
                initialOffsetX = { -it / 4 },
                animationSpec = tween(Motion.LONG, easing = Motion.EmphasizedDecel)
            ) + fadeIn(tween(FADE_SLOW_MS, easing = Motion.EmphasizedDecel)),
            initialContentExit = slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = tween(Motion.LONG, easing = Motion.EmphasizedDecel)
            ) + fadeOut(tween(FADE_FAST_MS, easing = Motion.EmphasizedAccel)),
            targetContentZIndex = -1f
        )
    } else {
        slideInHorizontally(
            initialOffsetX = { it },
            animationSpec = tween(Motion.LONG, easing = Motion.EmphasizedDecel)
        ) + fadeIn(tween(FADE_FAST_MS, easing = Motion.EmphasizedDecel)) togetherWith
            slideOutHorizontally(
                targetOffsetX = { -it / 3 },
                animationSpec = tween(Motion.LONG, easing = Motion.EmphasizedDecel)
            ) + fadeOut(tween(FADE_SLOW_MS, easing = Motion.EmphasizedDecel))
    }

/**
 * 预测返回手势专用转场工厂(对齐官方 Navigation3 默认预测返回规格)。
 *
 * 与 [pageTransition] 的关键差异:
 *
 * - **全程 [LinearEasing]**:`SeekableTransitionState.seekTo(fraction)` 把 fraction
 *   映射为动画播放时间,播放值再过缓动曲线——若用 emphasized,手指拖 10% 页面
 *   已跑约 30%(橡皮筋感)。线性缓动保证动画进度与手指严格 1:1。
 * - **方向感知**:按 [swipeEdge] 把退出页滑向手势起始一侧边缘(左缘手势向右滑出,
 *   右缘手势向左滑出),避免"手指向左、页面却向右"的违和。
 * - **scaleOut**:退出页滑出的同时缩至 0.9 并淡出,下级页面淡入——"剥走当前页"
 *   的观感。比 Nav3 默认的 0.7 收敛(0.7 更像退回桌面,页面级导航偏夸张)。
 * - 松手完成:`animateTo(to)` 沿同一段 transition 播完剩余(行程短,线性可接受);
 *   中途取消:`animateTo(from)` 原路倒放(天然回弹,无需另写回弹动画)。
 *
 * @param swipeEdge [BackEventCompat.EDGE_LEFT] / [BackEventCompat.EDGE_RIGHT]。
 */
fun predictivePopTransition(
    enter: PageNavStyle,
    exit: PageNavStyle,
    swipeEdge: Int
): ContentTransform {
    // ===== 退出页滑向手势一侧边缘,缩小+淡出;下级页面从对侧 1/4 处淡入 =====
    // direction = 1:左缘手势,退出页向右滑出;-1:右缘手势,退出页向左滑出。
    val direction = if (swipeEdge == BackEventCompat.EDGE_RIGHT) -1 else 1
    return ContentTransform(
        targetContentEnter = slideInHorizontally(
            initialOffsetX = { -direction * it / 4 },
            animationSpec = tween(Motion.MEDIUM, easing = LinearEasing)
        ) + fadeIn(tween(Motion.MEDIUM, easing = LinearEasing)),
        initialContentExit = slideOutHorizontally(
            targetOffsetX = { direction * it },
            animationSpec = tween(Motion.MEDIUM, easing = LinearEasing)
        ) + scaleOut(
            targetScale = 0.9f,
            animationSpec = tween(Motion.MEDIUM, easing = LinearEasing)
        ) + fadeOut(tween(Motion.MEDIUM, easing = LinearEasing)),
        targetContentZIndex = -1f
    )
}

/**
 * 骨架屏 → 内容状态切换转场:淡入叠加极克制的上浮(上限 24px ≈ 8dp),
 * 避免纯平面淡入的"贴图替换"感;尺寸过渡不裁剪,防止高度变化期间切掉内容边缘。
 */
fun contentRevealTransition(): ContentTransform = ContentTransform(
    targetContentEnter = fadeIn(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecel)) +
        slideInVertically(
            initialOffsetY = { (it * 0.02f).toInt().coerceIn(0, 24) },
            animationSpec = tween(Motion.MEDIUM, easing = Motion.EmphasizedDecel)
        ),
    initialContentExit = fadeOut(tween(Motion.SHORT, easing = Motion.EmphasizedAccel)),
    sizeTransform = SizeTransform(clip = false)
)

// ===== 共享容器转场(SharedTransition)=====

/** 顶层 [SharedTransitionScope],由 `AiNewsHubApp` 注入;预览或单测缺省为 null 时自动退化为无共享过渡。 */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/** 当前导航帧的 [AnimatedVisibilityScope],由顶层 `AnimatedContent` 注入。 */
val LocalAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

private const val SHARED_KEY_SEARCH_BAR = "search_bar_container"

/**
 * 首页搜索入口 ↔ 本地搜索页搜索框 的共享容器展开修饰符。
 * 未处于共享容器宿主内时原样返回,不影响独立预览与测试。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedSearchBounds(): Modifier {
    val sharedScope = LocalSharedTransitionScope.current ?: return this
    val visibilityScope = LocalAnimatedVisibilityScope.current ?: return this
    return with(sharedScope) {
        this@sharedSearchBounds.sharedBounds(
            sharedContentState = rememberSharedContentState(key = SHARED_KEY_SEARCH_BAR),
            animatedVisibilityScope = visibilityScope,
            boundsTransform = { _, _ ->
                tween(durationMillis = Motion.LONG, easing = Motion.EmphasizedDecel)
            },
            clipInOverlayDuringTransition = OverlayClip(CircleShape)
        )
    }
}
