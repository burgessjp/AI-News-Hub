package com.peng.ainewshub.ui.nav

import android.content.Intent
import androidx.core.content.pm.ShortcutManagerCompat
import com.peng.ainewshub.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 动态桌面快捷方式（App Shortcuts）注册与 Intent 解析契约。
 * 使用 Robolectric 验证 ShortcutManagerCompat 写入结果、包名隔离与往返路由。
 */
@RunWith(RobolectricTestRunner::class)
class AppShortcutsTest {

    @Test
    fun `register 注册三条动态快捷方式且顺序与目标正确`() {
        val context = RuntimeEnvironment.getApplication()

        AppShortcuts.register(context)

        val shortcuts = ShortcutManagerCompat.getDynamicShortcuts(context)
            .sortedBy { it.rank }
        assertEquals(
            listOf("shortcut_read_later", "shortcut_favorites", "shortcut_ai_summaries"),
            shortcuts.map { it.id }
        )
        assertEquals(listOf(0, 1, 2), shortcuts.map { it.rank })

        val resolvedPages = shortcuts.map { info ->
            val intent = info.intent
            assertEquals(AppShortcuts.ACTION_OPEN_SHORTCUT, intent.action)
            assertEquals(context.packageName, intent.component?.packageName)
            assertEquals(MainActivity::class.java.name, intent.component?.className)
            AppShortcuts.extractTargetPage(intent)
        }
        assertEquals(
            listOf(Page.ReadLater, Page.Favorites, Page.AiSummaries),
            resolvedPages
        )
    }

    @Test
    fun `extractTargetPage 忽略空 Intent 与未知目标键`() {
        assertNull(AppShortcuts.extractTargetPage(null))
        assertNull(AppShortcuts.extractTargetPage(Intent(Intent.ACTION_MAIN)))
        assertNull(
            AppShortcuts.extractTargetPage(
                Intent(AppShortcuts.ACTION_OPEN_SHORTCUT)
                    .putExtra(AppShortcuts.EXTRA_SHORTCUT_TARGET, "unknown_target")
            )
        )
    }
}
