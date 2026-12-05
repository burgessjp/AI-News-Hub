package com.peng.ainewshub.ui.nav

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * 单栈导航状态机 —— 顶层壳 AiNewsHubApp 的导航模型。
 *
 * 模型:唯一根页(「今天」)+ 一条二级页栈([entries],栈空 = 处于根)。
 * 每个栈条目携带唯一 [NavEntry.id],供 `SaveableStateHolder` 跨 push/pop 保存与恢复页内状态。
 *
 * 行为:
 *  - [push] 进二级页(前进方向):自动拦截转场中重复点击与栈顶同页重复入栈;
 *  - [pop] 弹栈顶(返回方向),栈空不动,交系统默认退出 App;
 *  - [popToRoot] 清空整条栈回到「今天」。
 *
 * 取舍(2026-11-29 去底栏):原「每 tab 独立二级栈」随双 tab 一并退场 ——
 * 在「设置」里切回「今天」查东西再回来的路径,改为返回两次后重新进入。
 */
@Stable
internal class AppNavState(
    initialEntries: List<NavEntry>,
    nextEntryId: Long = (initialEntries.maxOfOrNull { it.id } ?: 0L) + 1L
) {
    constructor(initialPages: List<Page>) : this(
        initialEntries = initialPages.mapIndexed { idx, page -> NavEntry(idx + 1L, page) },
        nextEntryId = initialPages.size + 1L
    )

    private var nextId: Long = nextEntryId.coerceAtLeast(1L)

    /** 二级页栈条目(含唯一 stateKey),自底向上;空 = 处于根页「今天」。 */
    var entries by mutableStateOf(initialEntries)
        private set

    /** 二级页栈(仅页面值视图),自底向上;空 = 处于根页「今天」。 */
    val pages: List<Page> get() = entries.map { it.page }

    /** 转场方向:push 前进 false / pop 返回 true。预测返回手势开始时由宿主置 true。 */
    var isNavigatingBack by mutableStateOf(false)

    /**
     * 宿主注入的转场进行中判定(如 `currentState != screen || seekMode`):
     * 转场动画或预测返回手势期间忽略用户侧 [push],防止退出页误触或连点。
     */
    var isTransitioningProvider: () -> Boolean = { false }

    /** 是否处于根页(栈空)。 */
    val isRoot: Boolean get() = entries.isEmpty()

    /** 当前屏幕:根容器 或 二级页。用作外层转场的 currentState/targetState。 */
    val screen: Screen
        get() {
            val top = entries.lastOrNull() ?: return Screen.RootShell
            return Screen.Secondary(top.page, top.id)
        }

    /** 供 Saver 持久化下一可用 ID,确保恢复后再入栈不会复用已用 ID。 */
    internal fun peekNextId(): Long = nextId

    /**
     * 进入二级页:入栈(前进方向)。
     *
     * @param ignoreTransitionGuard 深链等程序化导航置 true,不因转场中而丢弃;
     *  用户点击保持 false,转场期间忽略二次触发。无论此值如何,栈顶同页始终去重。
     * @return 是否实际入栈(false 表示被去重或转场期拦截)。
     */
    fun push(page: Page, ignoreTransitionGuard: Boolean = false): Boolean {
        if (!ignoreTransitionGuard && isTransitioningProvider()) return false
        if (entries.lastOrNull()?.page == page) return false
        isNavigatingBack = false
        entries = entries + NavEntry(nextId++, page)
        return true
    }

    /** 弹栈顶(返回方向);栈空不动,交系统默认退出 App。 */
    fun pop() {
        if (entries.isEmpty()) return
        isNavigatingBack = true
        entries = entries.dropLast(1)
    }

    /** 回到根页:清空整条栈(返回方向);已在根页时不动。 */
    fun popToRoot() {
        if (entries.isEmpty()) return
        isNavigatingBack = true
        entries = emptyList()
    }

    /**
     * 从根页直达指定二级页（桌面快捷方式等外部直达入口）：
     * 清空既有二级页栈并以 [page] 作为唯一栈条目，使按一次返回即回到「今天」。
     * 已处于「单页即 [page]」状态时不动并返回 false。
     */
    fun replaceWith(page: Page): Boolean {
        if (entries.size == 1 && entries[0].page == page) return false
        isNavigatingBack = false
        entries = listOf(NavEntry(nextId++, page))
        return true
    }
}

/**
 * [AppNavState] 的持久化入口:页栈经 rememberSaveable 持久化,转屏/进程被杀后
 * 仍可恢复(需自定义 Saver,因 Page 含业务对象;Bundle 格式见 [pagesToBundle])。
 *
 * webFallbackTitle:恢复 Web 页且 Bundle 缺 title 时的占位文案(随语言取词,common_loading)。
 */
@Composable
internal fun rememberAppNavState(webFallbackTitle: String): AppNavState =
    rememberSaveable(saver = appNavStateSaver(webFallbackTitle)) { AppNavState(emptyList<Page>()) }

/** 没有页栈存档键(全新启动,或去底栏前按 tab 分键的旧格式)→ 空栈 = 根页。 */
@Suppress("DEPRECATION")
private fun appNavStateSaver(webFallbackTitle: String) = Saver<AppNavState, Bundle>(
    save = { state ->
        Bundle().apply {
            putParcelableArrayList(SAVER_KEY_PAGES, pagesToBundle(state.pages))
            putLongArray(SAVER_KEY_ENTRY_IDS, state.entries.map { it.id }.toLongArray())
            putLong(SAVER_KEY_NEXT_ID, state.peekNextId())
        }
    },
    restore = { bundle ->
        val pages = pagesFromBundle(bundle, webFallbackTitle)
        val savedIds = bundle.getLongArray(SAVER_KEY_ENTRY_IDS)
        val entries = if (savedIds != null && savedIds.size == pages.size) {
            pages.mapIndexed { idx, page -> NavEntry(savedIds[idx], page) }
        } else {
            pages.mapIndexed { idx, page -> NavEntry(idx + 1L, page) }
        }
        val minNext = (entries.maxOfOrNull { it.id } ?: 0L) + 1L
        val nextId = bundle.getLong(SAVER_KEY_NEXT_ID, minNext).coerceAtLeast(minNext)
        AppNavState(entries, nextId)
    }
)
