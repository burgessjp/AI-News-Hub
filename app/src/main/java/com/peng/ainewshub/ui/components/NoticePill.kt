package com.peng.ainewshub.ui.components

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import kotlinx.coroutines.delay

/**
 * 单条轻提示的内容规格([NoticePillState.show] 入参/读取单元)。
 *
 * @property message 展示文案(调用方拼装好的最终字符串)
 * @property durationMs 展示时长,到点自动淡出;重复 show 会以新的一条重置计时
 * @property tag 可选标识(如离线提示 "offline"),供 [NoticePillState.clearIfTag] 条件撤下
 * @property actionLabel 可选动作文案(如「撤销」);非空时胶囊尾部渲染动作钮
 * @property onAction 动作点击回调,调用后胶囊即刻撤下
 * @property id 由 [NoticePillState] 自增分配,驱动宿主按「每条新提示重置计时器」
 */
data class ActiveNotice(
    val message: String,
    val durationMs: Long,
    val tag: String?,
    val id: Long,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

/**
 * 顶部轻提示胶囊的状态容器:[show] 换入新内容(旧内容保留在 [notice]),
 * 显隐由 [visible] 单独控制 —— 这样淡出动画期间内容仍在组合,不会瞬间掏空。
 *
 * 注意:[notice]/[visible] 对外只读,变更一律经 [show]/[dismiss]/[clearIfTag]。
 */
class NoticePillState {
    var notice by mutableStateOf<ActiveNotice?>(null)
        private set
    var visible by mutableStateOf(false)
        private set

    private var nextId = 0L

    /**
     * 立即展示一条轻提示:顶掉正在显示的上一条并整体重置消失计时。
     * 连续两条相同文案也会因 id 递增被识别为新的一条。
     */
    fun show(
        message: String,
        durationMs: Long,
        tag: String? = null,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ) {
        notice = ActiveNotice(message, durationMs, tag, nextId++, actionLabel, onAction)
        visible = true
    }

    /** 立即淡出(内容保留供退场动画渲染;下一次 [show] 直接覆盖)。 */
    fun dismiss() {
        visible = false
    }

    /** 仅当当前正在展示的是带 [tag] 标识的提示时才淡出(他人先弹出时不误伤)。 */
    fun clearIfTag(tag: String) {
        if (visible && notice?.tag == tag) dismiss()
    }
}

@Composable
fun rememberNoticePillState(): NoticePillState = remember { NoticePillState() }

/**
 * 顶部居中轻提示胶囊 —— 项目内轻量瞬时通知的统一形态(「已是最新批次」/
 * 离线兜底 / UiToasts 共用),替代 Material 默认 Snackbar。
 *
 * 视觉与浮动药丸家族(底栏 / WebView 回读提示)同款悬浮语言:
 * CircleShape 近实底 + 3dp 浮起阴影 + 玻璃边缘描边;进出场自上方滑入滑出
 * (enter 减速 / exit 加速,时长走 [Motion] 令牌)。
 *
 * 窗口层级: 仅在存在活动提示(含退场动画期间)按 `notice.id` 挂载独立无焦点、
 * 无遮罩、非模态顶部 [Dialog] 窗口,确保新弹出的轻提示永远浮于 [AppDialog] /
 * [AppBottomSheet] 等对话框窗口之上,同时不抢输入焦点、不收起软键盘、不拦截
 * 返回键与胶囊以外区域的触摸事件。
 *
 * @param state 经 [rememberNoticePillState] 创建的事件入口(各处可持有引用调 show)
 * @param modifier 附加到顶部胶囊容器的修饰符
 */
@Composable
fun NoticePillHost(
    state: NoticePillState,
    modifier: Modifier = Modifier
) {
    // 到点自动淡出:key 同时含 id 与 visible —— show() 换新条目即重启整段延时;
    // clearIfTag 提前淡出(visible→false)也即时作废残留计时,不存在陈旧回调。
    LaunchedEffect(state.notice?.id, state.visible) {
        val notice = state.notice
        if (!state.visible || notice == null) return@LaunchedEffect
        delay(notice.durationMs)
        state.dismiss()
    }

    val notice = state.notice ?: return
    val transitionState = remember(notice.id) { MutableTransitionState(false) }
    LaunchedEffect(notice.id, state.visible) {
        transitionState.targetState = state.visible
    }

    val showWindow = state.visible || transitionState.currentState || transitionState.targetState
    if (!showWindow) return

    // 按 notice.id 重建轻量顶层 Dialog，保证即便已有对话框打开，新提示也会排在 Z-order 最顶层。
    key(notice.id) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = true
            )
        ) {
            val view = LocalView.current
            SideEffect {
                val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.addFlags(
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                )
                window.setDimAmount(0f)
                window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                window.setWindowAnimations(0)
            }

            Box(
                modifier = modifier
                    .statusBarsPadding()
                    .padding(top = 8.dp, start = 16.dp, end = 16.dp, bottom = 8.dp)
            ) {
                AnimatedVisibility(
                    visibleState = transitionState,
                    enter = fadeIn(tween(Motion.SHORT, easing = Motion.EmphasizedDecel)) +
                        slideInVertically(
                            initialOffsetY = { -it / 2 },
                            animationSpec = tween(Motion.MEDIUM, easing = Motion.EmphasizedDecel)
                        ),
                    exit = fadeOut(tween(Motion.SHORT, easing = Motion.EmphasizedAccel)) +
                        slideOutVertically(
                            targetOffsetY = { -it / 2 },
                            animationSpec = tween(Motion.SHORT, easing = Motion.EmphasizedAccel)
                        )
                ) {
                    val cs = MaterialTheme.colorScheme
                    Surface(
                        shape = CircleShape,
                        color = cs.surfaceContainer.copy(alpha = AppAlpha.bottomBarSurface),
                        shadowElevation = 3.dp,
                        border = BorderStroke(1.dp, cs.outlineVariant)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = notice.message,
                                style = AppText.caption,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            // 可选动作钮(撤销等):primary 文字钮,点击回调后胶囊即刻撤下
                            if (notice.actionLabel != null && notice.onAction != null) {
                                val action = notice.onAction
                                Text(
                                    text = notice.actionLabel,
                                    style = AppText.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            action()
                                            state.dismiss()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
