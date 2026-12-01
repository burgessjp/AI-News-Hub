package com.peng.ainewshub.ui.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 单栈导航状态机的契约(去底栏后:唯一根页「今天」+ 一条二级页栈)。
 * 纯 JVM:AppNavState 只依赖 Compose 的快照状态,不需要 Robolectric。
 */
class AppNavStateTest {

    @Test
    fun `push 入栈并把转场方向置为前进`() {
        val nav = AppNavState(emptyList())
        nav.isNavigatingBack = true

        nav.push(Page.More)
        nav.push(Page.Settings)

        assertEquals(listOf(Page.More, Page.Settings), nav.pages)
        assertFalse(nav.isRoot)
        assertFalse(nav.isNavigatingBack)
        assertEquals(Screen.Secondary(Page.Settings), nav.screen)
    }

    @Test
    fun `pop 弹栈顶并把转场方向置为返回`() {
        val nav = AppNavState(listOf(Page.More, Page.Settings))

        nav.pop()

        assertEquals(listOf(Page.More), nav.pages)
        assertTrue(nav.isNavigatingBack)
        assertEquals(Screen.Secondary(Page.More), nav.screen)
    }

    @Test
    fun `栈空时 pop 不动`() {
        // 根页的返回交给系统(退出 App),状态机不得改写转场方向
        val nav = AppNavState(emptyList())

        nav.pop()

        assertTrue(nav.isRoot)
        assertFalse(nav.isNavigatingBack)
        assertEquals(Screen.RootShell, nav.screen)
    }

    @Test
    fun `popToRoot 清空整条栈并置为返回方向`() {
        val nav = AppNavState(listOf(Page.More, Page.Settings, Page.Web("https://e.com", "t")))

        nav.popToRoot()

        assertTrue(nav.isRoot)
        assertTrue(nav.isNavigatingBack)
        assertEquals(Screen.RootShell, nav.screen)
    }

    @Test
    fun `根页上 popToRoot 不改写转场方向`() {
        val nav = AppNavState(emptyList())
        nav.isNavigatingBack = true

        nav.popToRoot()

        assertTrue(nav.isNavigatingBack)
    }
}
