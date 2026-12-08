package com.peng.ainewshub.data.repo

import com.peng.ainewshub.data.db.ReadLaterDao
import com.peng.ainewshub.data.db.ReadLaterEntity
import com.peng.ainewshub.data.net.PageTitleFetcher
import com.peng.ainewshub.data.net.WebTitleFilter
import com.peng.ainewshub.ui.webview.cleanShareUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 在候选稍后读条目中按优先级匹配当前阅读页：
 *  1) [currentUrl] 精确匹配；
 *  2) [currentUrl] 清洗追踪参数后的归一化匹配；
 *  3) 若未离开入口文章（[entryUrl] 非空），依次按 [entryUrl] 精确匹配与归一化匹配。
 *
 * 纯函数便于单测，兼容短链 / HTTP→HTTPS / 追踪参数重定向。
 */
internal fun matchReadLaterEntity(
    candidates: List<ReadLaterEntity>,
    currentUrl: String,
    entryUrl: String? = null
): ReadLaterEntity? {
    if (candidates.isEmpty()) return null
    val curRaw = currentUrl.trim()
    if (curRaw.isNotEmpty()) {
        candidates.firstOrNull { it.url == curRaw }?.let { return it }
        val curClean = cleanShareUrl(curRaw)
        candidates.firstOrNull { cleanShareUrl(it.url) == curClean }?.let { return it }
    }
    val entRaw = entryUrl?.trim().orEmpty()
    if (entRaw.isNotEmpty() && entRaw != curRaw) {
        candidates.firstOrNull { it.url == entRaw }?.let { return it }
        val entClean = cleanShareUrl(entRaw)
        candidates.firstOrNull { cleanShareUrl(it.url) == entClean }?.let { return it }
    }
    return null
}

/**
 * 稍后读仓库 —— 对 [ReadLaterDao] 的薄封装，承载待读队列的领域逻辑：
 *  - URL 合法性校验（[isRecordable]）、追踪参数清洗（[cleanShareUrl]）与域名提取（[hostOf]）
 *  - [add] 幂等加入（供外部分享弹窗/剪贴板检测/手动添加调用，按清洗后 URL 判重避免同文重复入队）
 *  - [toggle] 切换状态（供 WebView 更多菜单调用，支持重定向前入口条目精准移出）
 *  - 纯 URL 入队后后台异步抓取网页标题并回写（[titleFetcher]），失败静默保留原值
 */
class ReadLaterRepository(
    private val dao: ReadLaterDao,
    private val snapshotRepo: ArticleSnapshotRepository? = null,
    private val titleFetcher: suspend (String) -> String? = PageTitleFetcher::fetchTitle
) {
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 分页稍后读（加入时间倒序），取前 [limit] 条。 */
    fun observePage(limit: Int): Flow<List<ReadLaterEntity>> = dao.observePage(limit)

    /** 观察某 URL 是否在稍后读队列中。 */
    fun observeByUrl(url: String): Flow<ReadLaterEntity?> = dao.observeByUrl(url)

    /**
     * 观察当前阅读页对应的稍后读条目，同时兼容：
     *  - 同文带不同追踪参数（`utm_*`/`spm` 等）；
     *  - WebView 打开入口链接后自动重定向（短链 / `http`→`https` / canonical 跳转）时，
     *    只要未点击离开入口页，[entryUrl] 仍能持续命中原队列记录。
     */
    fun observeMatch(currentUrl: String, entryUrl: String? = null): Flow<ReadLaterEntity?> {
        val hosts = buildList {
            val cur = currentUrl.trim()
            if (cur.isNotEmpty()) {
                hostOf(cur).takeIf { it.isNotEmpty() }?.let(::add)
                hostOf(cleanShareUrl(cur)).takeIf { it.isNotEmpty() }?.let(::add)
            }
            val ent = entryUrl?.trim().orEmpty()
            if (ent.isNotEmpty() && ent != cur) {
                hostOf(ent).takeIf { it.isNotEmpty() }?.let(::add)
                hostOf(cleanShareUrl(ent)).takeIf { it.isNotEmpty() }?.let(::add)
            }
        }.distinct()
        if (hosts.isEmpty()) return flowOf(null)
        return dao.observeByHosts(hosts)
            .map { list -> matchReadLaterEntity(list, currentUrl, entryUrl) }
            .distinctUntilChanged()
    }

    /** 稍后读总数流。 */
    fun observeCount(): Flow<Int> = dao.observeCount()

    /** 判断某 URL 是否已在稍后读队列中（剪贴板检测去重用，忽略追踪参数差异）。 */
    suspend fun contains(url: String): Boolean = isRecordable(url) && findExisting(url) != null

    /**
     * 幂等加入稍后读（仅新增，不取消）。
     * 入队前剥离常见追踪参数并按归一化 URL 判重，兼容存量带参记录；
     * 若未提供有效标题（空串或与 URL 相同），入队后在后台自动抓取网页标题并回写。
     *
     * @return true = 本次新加入；false = 已在稍后读中或 URL 不可记录
     */
    suspend fun add(
        url: String,
        title: String,
        source: String?,
        captureInBackground: Boolean = true
    ): Boolean {
        if (!isRecordable(url)) return false
        if (findExisting(url) != null) return false
        val rawUrl = url.trim()
        val storedUrl = cleanShareUrl(rawUrl).ifEmpty { rawUrl }
        val trimmedTitle = title.trim()
        val needsTitleFetch = trimmedTitle.isEmpty() || trimmedTitle == rawUrl || trimmedTitle == storedUrl
        dao.upsert(
            ReadLaterEntity(
                url = storedUrl,
                title = trimmedTitle.ifEmpty { storedUrl },
                host = hostOf(storedUrl),
                source = source,
                addedAt = System.currentTimeMillis()
            )
        )
        if (needsTitleFetch) {
            fetchAndUpdateTitleAsync(storedUrl)
        }
        if (captureInBackground) {
            snapshotRepo?.enqueueCapture(storedUrl)
        }
        return true
    }

    /**
     * 切换稍后读状态（WebView 菜单用，默认由当前 WebView 页内即时提取正文，不重复走离屏抓取）。
     *
     * @param matchedUrl 若已通过 [observeMatch] 命中重定向前的原始队列记录，传入该记录主键以便精准移出
     * @return true = 本次加入；false = 本次移出（或 URL 不可记录）
     */
    suspend fun toggle(
        url: String,
        title: String,
        source: String?,
        captureInBackground: Boolean = false,
        matchedUrl: String? = null
    ): Boolean {
        val existing = matchedUrl?.takeIf { it.isNotBlank() }?.let { findExisting(it) }
            ?: if (isRecordable(url)) findExisting(url) else null
        if (existing != null) {
            dao.delete(existing.url)
            snapshotRepo?.onItemRemoved(existing.url)
            return false
        }
        if (!isRecordable(url)) return false
        val rawUrl = url.trim()
        val storedUrl = cleanShareUrl(rawUrl).ifEmpty { rawUrl }
        val trimmedTitle = title.trim()
        val needsTitleFetch = trimmedTitle.isEmpty() || trimmedTitle == rawUrl || trimmedTitle == storedUrl
        dao.upsert(
            ReadLaterEntity(
                url = storedUrl,
                title = trimmedTitle.ifEmpty { storedUrl },
                host = hostOf(storedUrl),
                source = source,
                addedAt = System.currentTimeMillis()
            )
        )
        if (needsTitleFetch) {
            fetchAndUpdateTitleAsync(storedUrl)
        }
        if (captureInBackground) {
            snapshotRepo?.enqueueCapture(storedUrl)
        }
        return true
    }

    private fun fetchAndUpdateTitleAsync(url: String) {
        bgScope.launch {
            val resolved = runCatching { titleFetcher(url) }.getOrNull()?.trim()
            if (WebTitleFilter.isUsableWebTitle(resolved, url)) {
                dao.updateTitle(url, resolved!!)
            }
        }
    }

    /** 删除单条（移出稍后读），并在无收藏引用时同步删除正文存档。 */
    suspend fun delete(url: String) {
        val targetUrl = findExisting(url)?.url ?: url
        dao.delete(targetUrl)
        snapshotRepo?.onItemRemoved(targetUrl)
    }

    /** 异步移出稍后读（供 WebView 退出后的轻提示回调安全调用，脱离页面协程作用域）。 */
    fun removeAsync(url: String) {
        bgScope.launch {
            delete(url)
        }
    }

    /** 原样恢复一条记录（撤销移出用），保留原 addedAt。 */
    suspend fun restore(entity: ReadLaterEntity) = dao.upsert(entity)

    /** 清空全部待读队列，并清理无引用正文存档与回收空间。 */
    suspend fun clearAll() {
        dao.clearAll()
        snapshotRepo?.pruneUnreferenced(vacuumIfDeleted = true)
    }

    /** 回写真实标题；未在稍后读或标题为原始链接/占位文案时静默跳过（兼容带追踪参数存量条目）。 */
    suspend fun updateTitle(url: String, title: String) {
        val trimmed = title.trim()
        val existing = findExisting(url) ?: return
        if (!WebTitleFilter.isUsableWebTitle(trimmed, existing.url)) return
        dao.updateTitle(existing.url, trimmed)
    }

    /** 按原始 URL → 清洗后 URL → 同域名归一化 URL 顺序查找已存在记录。 */
    private suspend fun findExisting(url: String): ReadLaterEntity? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        dao.get(trimmed)?.let { return it }
        val clean = cleanShareUrl(trimmed)
        if (clean != trimmed) {
            dao.get(clean)?.let { return it }
        }
        val host = hostOf(clean).ifEmpty { hostOf(trimmed) }
        if (host.isEmpty()) return null
        return dao.getByHost(host).firstOrNull { cleanShareUrl(it.url) == clean }
    }
}
