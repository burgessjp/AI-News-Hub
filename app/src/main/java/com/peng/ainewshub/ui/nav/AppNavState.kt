package com.peng.ainewshub.ui.nav

import android.os.Bundle
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * 外部深链要直达的根级位置(`ainewshub://tab/<today|more>`):
 * [Today] 回到根页并清空栈;[More] 在此之上进「更多」页(等同在根页点报头右耳)。
 */
internal enum class RootTarget { Today, More }

/**
 * 单栈导航状态机 —— 顶层壳 AiNewsHubApp 的导航模型。
 *
 * 模型:唯一根页(「今天」)+ 一条二级页栈(栈空 = 处于根)。
 *
 * 行为:
 *  - [push] 进二级页(前进方向);
 *  - [pop] 弹栈顶(返回方向),栈空不动,交系统默认退出 App;
 *  - [popToRoot] 清空整条栈回到「今天」(外部深链 `tab/today` / `tab/more` 用)。
 *
 * 取舍(2026-11-29 去底栏):原「每 tab 独立二级栈」随双 tab 一并退场 ——
 * 在「设置」里切回「今天」查东西再回来的路径,改为返回两次后重新进入。
 */
@Stable
internal class AppNavState(initialPages: List<Page>) {

    /** 二级页栈,自底向上;空 = 处于根页「今天」。 */
    var pages by mutableStateOf(initialPages)
        private set

    /** 转场方向:push 前进 false / pop 返回 true。预测返回手势开始时由宿主置 true。 */
    var isNavigatingBack by mutableStateOf(false)

    /** 是否处于根页(栈空)。 */
    val isRoot: Boolean get() = pages.isEmpty()

    /** 当前屏幕:根容器 或 二级页。用作外层转场的 currentState/targetState。 */
    val screen: Screen
        get() = if (isRoot) Screen.RootShell else Screen.Secondary(pages.last())

    /** 进入二级页:入栈(前进方向)。 */
    fun push(page: Page) {
        isNavigatingBack = false
        pages = pages + page
    }

    /** 弹栈顶(返回方向);栈空不动,交系统默认退出 App。 */
    fun pop() {
        if (pages.isEmpty()) return
        isNavigatingBack = true
        pages = pages.dropLast(1)
    }

    /** 回到根页:清空整条栈(返回方向);已在根页时不动。 */
    fun popToRoot() {
        if (pages.isEmpty()) return
        isNavigatingBack = true
        pages = emptyList()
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
    rememberSaveable(saver = appNavStateSaver(webFallbackTitle)) { AppNavState(emptyList()) }

/** 没有页栈存档键(全新启动,或去底栏前按 tab 分键的旧格式)→ 空栈 = 根页。 */
@Suppress("DEPRECATION")
private fun appNavStateSaver(webFallbackTitle: String) = Saver<AppNavState, Bundle>(
    save = { state ->
        Bundle().apply { putParcelableArrayList(SAVER_KEY_PAGES, pagesToBundle(state.pages)) }
    },
    restore = { AppNavState(pagesFromBundle(it, webFallbackTitle)) }
)

/** 取某个二级页持有的列表滚动状态(上提原因见 AiNewsHubApp 内说明)。 */
internal fun MutableMap<Page, LazyListState>.forPage(page: Page): LazyListState =
    getOrPut(page) { LazyListState() }
