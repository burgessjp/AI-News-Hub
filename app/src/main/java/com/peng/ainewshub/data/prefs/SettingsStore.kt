package com.peng.ainewshub.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.peng.ainewshub.data.prefs.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.peng.ainewshub.data.source.DEFAULT_SOURCE_ORDER

/**
 * 显示偏好(主题模式 + 动态取色 + 字号档位 + 应用内语言)持久化;
 * 搜索历史([searchHistoryFlow],最近 10 条)同存于此文件,与显示偏好语义轻绑定。
 *
 * 此前 [themeMode] 仅靠 rememberSaveable 存内存,App 冷启动
 * 即丢失回到默认。这里用独立 DataStore 文件 `display_prefs`(与 AI 服务配置
 * `ai_prefs` 分开,语义清晰)持久化,枚举按 [name] 存取。
 *
 * 历史遗留键 `source_mode`(实时/归档双模式)已随 LIVE 模式删除:存量用户
 * 盘上该键的旧值成为不可读残留,无副作用,无需清理迁移。历史遗留键
 * `font_choice`(字体族三选一)同此处理 —— 设置项已删,全 App 恒纸墨宋体。
 *
 * [sourceOrderFlow] 持久化用户在「信息源」页拖拽自定义的 8 源顺序(默认
 * [DEFAULT_SOURCE_ORDER]),摘要 Tab 跟随该顺序;关于页固定默认顺序不跟随。
 *
 * 每日更新通知已整体移除:存量 `daily_notify` / `last_notified_overview_at` /
 * `last_notify_check_at` 键停止读写,留在盘上不迁移(与 skin/font 键删除同口径)。
 * 关注关键词已随「我的关注」功能移除:存量 `followed_keywords` 键同口径留盘。
 */
private val Context.displayDataStore: DataStore<Preferences> by preferencesDataStore("display_prefs")

class SettingsStore(context: Context) {

    private val dataStore = context.applicationContext.displayDataStore

    data class DisplayPrefs(
        val themeMode: ThemeMode = ThemeMode.System,
        val fontScale: FontScale = FontScale.Standard,
        val language: AppLanguage = AppLanguage.SYSTEM
    )

    val prefsFlow: Flow<DisplayPrefs> = dataStore.data.map { p ->
        DisplayPrefs(
            themeMode = p[KEY_THEME]?.let { name -> runCatching { ThemeMode.valueOf(name) }.getOrNull() }
                ?: ThemeMode.System,
            fontScale = p[KEY_FONT_SCALE]?.let { name -> runCatching { FontScale.valueOf(name) }.getOrNull() }
                ?: FontScale.Standard,
            language = p[KEY_LANGUAGE]?.let { name -> runCatching { AppLanguage.valueOf(name) }.getOrNull() }
                ?: AppLanguage.SYSTEM
        )
    }

    suspend fun updateTheme(mode: ThemeMode) {
        dataStore.edit { it[KEY_THEME] = mode.name }
    }

    suspend fun updateFontScale(scale: FontScale) {
        dataStore.edit { it[KEY_FONT_SCALE] = scale.name }
    }

    suspend fun updateLanguage(lang: AppLanguage) {
        dataStore.edit { it[KEY_LANGUAGE] = lang.name }
    }

    // ===== 首次启动引导 =====

    /**
     * 首次启动引导是否已完成;false = 尚未展示过。一次性标志,不进 [DisplayPrefs]。
     * 布尔键无历史版本记录:存量老用户升级到引导功能上线版本后也会看到一次
     * (正好借此传达「批次制更新」的产品心智,见 ui/nav/OnboardingSheet.kt)。
     */
    val onboardingDoneFlow: Flow<Boolean> = dataStore.data.map { p ->
        p[KEY_ONBOARDING_DONE] ?: false
    }

    suspend fun setOnboardingDone() {
        dataStore.edit { it[KEY_ONBOARDING_DONE] = true }
    }

    // ===== 剪贴板链接检测（默认关闭） =====

    /** 回到前台时自动检测剪贴板中的网页链接（默认 false，需用户在设置页主动开启）。 */
    val clipboardLinkDetectFlow: Flow<Boolean> = dataStore.data.map { p ->
        p[KEY_CLIPBOARD_LINK_DETECT] ?: false
    }

    suspend fun setClipboardLinkDetect(enabled: Boolean) {
        dataStore.edit { it[KEY_CLIPBOARD_LINK_DETECT] = enabled }
    }

    /** 上次已提示/已跳过的剪贴板链接（持久化，冷启动后不重复弹窗）。 */
    suspend fun getLastClipboardUrl(): String? =
        dataStore.data.first()[KEY_LAST_CLIPBOARD_URL]

    suspend fun setLastClipboardUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        dataStore.edit { it[KEY_LAST_CLIPBOARD_URL] = trimmed }
    }

    // ===== 搜索历史 =====

    /**
     * 搜索历史流 —— 最新在前,最多 [MAX_SEARCH_HISTORY] 条。
     *
     * 存储格式:换行分隔的纯字符串(搜索框为单行输入,词条不可能含换行),
     * 读取时 trim + 过滤空串,对历史脏数据容错。
     */
    val searchHistoryFlow: Flow<List<String>> = dataStore.data.map { p ->
        p[KEY_SEARCH_HISTORY].orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_SEARCH_HISTORY)
    }

    /**
     * 记录一条搜索历史:去首尾空白、空串不存、大小写敏感去重(已存在则移到最前)、
     * 只保留最近 [MAX_SEARCH_HISTORY] 条。
     */
    suspend fun addSearchHistory(term: String) {
        val t = term.trim()
        if (t.isEmpty()) return
        dataStore.edit { p ->
            val old = p[KEY_SEARCH_HISTORY].orEmpty()
                .split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val new = (listOf(t) + old.filter { it != t }).take(MAX_SEARCH_HISTORY)
            p[KEY_SEARCH_HISTORY] = new.joinToString("\n")
        }
    }

    /** 清空搜索历史(条目少,调用方直接清空,无需二次确认)。 */
    suspend fun clearSearchHistory() {
        dataStore.edit { it.remove(KEY_SEARCH_HISTORY) }
    }

    // ===== 信息源顺序 =====

    /**
     * 信息源顺序流 —— 用户在「信息源」页拖拽自定义的 8 源排列,默认 [DEFAULT_SOURCE_ORDER]。
     *
     * 存储格式:换行分隔的源 key 字符串(与搜索历史同模式,规避 stringListPreferencesKey)。
     * 读取容错:只保留 [DEFAULT_SOURCE_ORDER] 中已知 key(过滤历史脏数据/已下线源),
     * 再把缺失的 key 按默认顺序补到末尾 —— 保证旧用户升级 / 未来新增源时不丢条目、
     * 数据迁移无需写脚本。
     */
    val sourceOrderFlow: Flow<List<String>> = dataStore.data.map { p ->
        val stored = p[KEY_SOURCE_ORDER].orEmpty()
            .split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        val known = DEFAULT_SOURCE_ORDER.toSet()
        val ordered = stored.filter { it in known }
        // 去重(保留首次出现)+ 补全缺失 key 到末尾
        val seen = linkedSetOf<String>()
        ordered.forEach { seen.add(it) }
        DEFAULT_SOURCE_ORDER.forEach { if (it !in seen) seen.add(it) }
        seen.toList()
    }

    /** 持久化用户拖拽后的源顺序(8 源 key 的全排列)。 */
    suspend fun updateSourceOrder(order: List<String>) {
        dataStore.edit { p ->
            p[KEY_SOURCE_ORDER] = order.joinToString("\n")
        }
    }

    // ===== 摘要源「已查看」指纹(摘要 Tab chips 未读圆点) =====

    /**
     * 摘要源已查看指纹流 —— source → 用户上次查看该源摘要页时的快照指纹
     * (快照落盘时刻 fetchedAtMs)。chips 未读圆点的判定依据:
     * 当前指纹 ≠ 已查看指纹 = 该源有新内容未查看 → 亮圆点;查看页面即写入
     * 当前指纹,圆点熄灭;下一批新快照指纹变化 → 重新亮起。
     *
     * 存储格式:换行分隔的 "源key=毫秒" 行(同搜索历史的单字符串模式),
     * 读取时容错跳过格式异常行。
     */
    val summarySeenFlow: Flow<Map<String, Long>> = dataStore.data.map { p ->
        parseSummarySeen(p[KEY_SUMMARY_SEEN].orEmpty())
    }

    /** 记录「已查看某源的当前指纹」(查看即写入,同指纹幂等;圆点消隐用)。 */
    suspend fun markSummarySeen(source: String, fingerprintMs: Long) {
        if (source.isEmpty() || fingerprintMs <= 0) return
        dataStore.edit { p ->
            val old = parseSummarySeen(p[KEY_SUMMARY_SEEN].orEmpty())
            p[KEY_SUMMARY_SEEN] = (old + (source to fingerprintMs))
                .entries.joinToString("\n") { "${it.key}=${it.value}" }
        }
    }

    /** 解析 "key=毫秒" 换行分隔存储,格式异常行容错跳过。 */
    private fun parseSummarySeen(raw: String): Map<String, Long> =
        raw.split('\n').mapNotNull { line ->
            val idx = line.indexOf('=')
            if (idx <= 0 || idx == line.lastIndex) return@mapNotNull null
            val key = line.substring(0, idx).trim()
            val ms = line.substring(idx + 1).trim().toLongOrNull() ?: return@mapNotNull null
            if (key.isEmpty()) null else key to ms
        }.toMap()

    // ===== 按域名自动进入阅读模式 =====

    /** 已开启「自动进入阅读模式」的归一化域名集合(小写,去 www./m.)。 */
    val autoReaderHostsFlow: Flow<Set<String>> = dataStore.data.map { p ->
        p[KEY_AUTO_READER_HOSTS].orEmpty()
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    /**
     * 切换某域名的自动阅读开关。
     * @return 切换后的新状态(true=已开启,false=已关闭)。
     */
    suspend fun toggleAutoReaderHost(host: String): Boolean {
        val key = host.trim().lowercase()
        if (key.isEmpty()) return false
        var enabled = false
        dataStore.edit { p ->
            val old = p[KEY_AUTO_READER_HOSTS].orEmpty()
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .toMutableSet()
            enabled = if (key in old) {
                old.remove(key)
                false
            } else {
                // 上限保护:超出时按字典序裁旧防无限膨胀
                if (old.size >= MAX_AUTO_READER_HOSTS) {
                    old.sorted().firstOrNull()?.let { old.remove(it) }
                }
                old.add(key)
                true
            }
            p[KEY_AUTO_READER_HOSTS] = old
        }
        return enabled
    }

    private companion object {
        val KEY_THEME = stringPreferencesKey("theme_mode")
        val KEY_FONT_SCALE = stringPreferencesKey("font_scale")
        val KEY_LANGUAGE = stringPreferencesKey("language")
        val KEY_SEARCH_HISTORY = stringPreferencesKey("search_history")
        val KEY_SOURCE_ORDER = stringPreferencesKey("source_order")
        val KEY_SUMMARY_SEEN = stringPreferencesKey("summary_seen")
        val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val KEY_CLIPBOARD_LINK_DETECT = booleanPreferencesKey("clipboard_link_detect")
        val KEY_LAST_CLIPBOARD_URL = stringPreferencesKey("last_clipboard_url")
        val KEY_AUTO_READER_HOSTS = stringSetPreferencesKey("auto_reader_hosts")
        const val MAX_SEARCH_HISTORY = 10
        const val MAX_AUTO_READER_HOSTS = 200
    }
}
