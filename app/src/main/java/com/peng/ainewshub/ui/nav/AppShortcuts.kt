package com.peng.ainewshub.ui.nav

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.peng.ainewshub.MainActivity
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.i18n.localized

/**
 * 桌面长按 App 图标的快捷菜单项定义（Android App Shortcuts）。
 *
 * 枚举声明顺序即桌面菜单显示顺序（rank 0..N-1）：稍后读 → 收藏 → AI 总结。
 * 文案复用 [R.string.more_read_later_title] 等既有双语资源，避免重复造词条。
 */
internal enum class AppShortcut(
    val id: String,
    val targetKey: String,
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int
) {
    READ_LATER(
        id = "shortcut_read_later",
        targetKey = "read_later",
        labelRes = R.string.more_read_later_title,
        iconRes = R.drawable.ic_shortcut_read_later
    ),
    FAVORITES(
        id = "shortcut_favorites",
        targetKey = "favorites",
        labelRes = R.string.more_favorites_title,
        iconRes = R.drawable.ic_shortcut_favorites
    ),
    AI_SUMMARIES(
        id = "shortcut_ai_summaries",
        targetKey = "ai_summaries",
        labelRes = R.string.more_ai_summaries_title,
        iconRes = R.drawable.ic_shortcut_ai_summaries
    );

    fun toPage(): Page = when (this) {
        READ_LATER -> Page.ReadLater
        FAVORITES -> Page.Favorites
        AI_SUMMARIES -> Page.AiSummaries
    }

    companion object {
        fun fromTargetKey(key: String?): AppShortcut? =
            entries.firstOrNull { it.targetKey == key }
    }
}

/**
 * 动态桌面快捷方式管理：
 *  - 使用 [ShortcutManagerCompat.setDynamicShortcuts] 动态注册，自动适配 debug 包
 *    `.debug` 后缀（静态 shortcuts.xml 不支持 `${applicationId}` 占位符）；
 *  - 通过 [Context.localized] 取词，在 `App.onCreate` 与 `AppLocale.select` 调用，
 *    使桌面快捷菜单文案与应用内语言保持一致。
 */
internal object AppShortcuts {

    const val ACTION_OPEN_SHORTCUT = "com.peng.ainewshub.action.OPEN_SHORTCUT"
    const val EXTRA_SHORTCUT_TARGET = "com.peng.ainewshub.extra.SHORTCUT_TARGET"

    /** 注册或刷新全量动态快捷方式；异常静默吞掉，避免个别 ROM 的 IPC 故障影响启动。 */
    fun register(context: Context) {
        val appContext = context.applicationContext
        val localizedContext = appContext.localized()
        val shortcuts = AppShortcut.entries.mapIndexed { index, item ->
            val label = localizedContext.getString(item.labelRes)
            val intent = Intent(ACTION_OPEN_SHORTCUT)
                .setClass(appContext, MainActivity::class.java)
                .putExtra(EXTRA_SHORTCUT_TARGET, item.targetKey)
            ShortcutInfoCompat.Builder(appContext, item.id)
                .setShortLabel(label)
                .setLongLabel(label)
                .setIcon(IconCompat.createWithResource(appContext, item.iconRes))
                .setIntent(intent)
                .setRank(index)
                .build()
        }
        runCatching {
            ShortcutManagerCompat.setDynamicShortcuts(appContext, shortcuts)
        }
    }

    /** 从启动 Intent 解析快捷方式目标页；非快捷方式 Intent 或未知目标返回 null。 */
    fun extractTargetPage(intent: Intent?): Page? =
        AppShortcut.fromTargetKey(intent?.getStringExtra(EXTRA_SHORTCUT_TARGET))?.toPage()
}
