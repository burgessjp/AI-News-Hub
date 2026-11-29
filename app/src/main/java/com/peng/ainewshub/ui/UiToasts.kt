package com.peng.ainewshub.ui

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * 全局轻提示通道 —— 系统 Toast 的应用内替代。
 *
 * 任意调用点(含非组合上下文:Activity 回调、下载 Helper 等)经 [show] 发文字,
 * 根组件(AiNewsHubApp)订阅后经顶部胶囊([NoticePill])展示,与离线提示/
 * 「已是最新批次」同宿主。文案由调用方自行取词/拼装完成(与 [RefreshNotices]
 * 同款消费模式)。
 *
 * 可选动作(如「撤销」):带 [actionLabel] 的提示在胶囊上多一枚文字动作钮,
 * 点击回调 [onAction] 后胶囊即刻撤下;见收藏/浏览历史的滑删撤销。
 *
 * 仅适用于 App 前台场景(宿主在主界面组合内);无 UI 的中断路径
 * (如翻译浮层启动前的配置缺失)仍走系统 Toast。
 */
object UiToasts {

    /** 一条轻提示事件:文案 + 可选动作(撤销等)。 */
    data class Event(
        val text: String,
        val actionLabel: String? = null,
        val onAction: (() -> Unit)? = null
    )

    /** 缓冲 4 条容纳瞬时并发;满时丢最旧(同类提示连发本就该被顶掉)。 */
    private val _events = MutableSharedFlow<Event>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /** 订阅入口:值 = 已拼装好的最终文案(与可选动作)。 */
    val events: SharedFlow<Event> = _events

    /** 发一条轻提示(非挂起,任意线程可调)。 */
    fun show(text: String) {
        _events.tryEmit(Event(text))
    }

    /**
     * 发一条带动作的轻提示(如「已删除 · 撤销」)。
     * [onAction] 由胶囊宿主在用户点击动作时调用(主线程)。
     */
    fun show(text: String, actionLabel: String, onAction: () -> Unit) {
        _events.tryEmit(Event(text, actionLabel, onAction))
    }
}
