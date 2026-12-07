package com.peng.ainewshub.data.repo

import com.peng.ainewshub.data.db.ArticleSnapshotDao
import com.peng.ainewshub.data.db.ArticleSnapshotEntity
import com.peng.ainewshub.data.db.FavoriteDao
import com.peng.ainewshub.data.db.ReadLaterDao
import com.peng.ainewshub.data.net.WebTitleFilter
import com.peng.ainewshub.ui.webview.ReaderArticle
import com.peng.ainewshub.ui.webview.cleanShareUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 阅读模式正文存档仓库 —— 统一协调「收藏」与「稍后读」的正文快照存取、后台串行补抓与防膨胀清理。
 *
 * 核心契约：
 *  1. **引用计数生存期**：快照仅服务于 `favorites` 与 `read_later`；写入前与抓取完成后均核对引用，
 *     取消收藏或移出稍后读导致两边均无引用时立即物理删除，清空列表时额外触发 `VACUUM` 回收文件页。
 *  2. **容量与 CursorWindow 护栏**：落库前剥离超长内联 `data:` Base64 资源并将单篇 HTML 限制在
 *     [MAX_CONTENT_CHARS] 以内，杜绝图片二进制混入数据库或触发 Android SQLite 2 MB `CursorWindow` 崩溃。
 *  3. **串行后台补抓**：外部入队（无现成 WebView DOM）时标记 `PENDING` 并由单协程 [queueMutex] 串行调用
 *     [extractor]；单条最多尝试 [MAX_ATTEMPTS] 次，失败后停在 `FAILED` 不再盲目重试，待用户点开阅读时按需补存。
 */
class ArticleSnapshotRepository(
    private val snapshotDao: ArticleSnapshotDao,
    private val favoriteDao: FavoriteDao,
    private val readLaterDao: ReadLaterDao,
    private val extractor: suspend (url: String) -> ReaderArticle? = { null },
    private val onTitleResolved: (suspend (url: String, title: String) -> Unit)? = null,
    private val onVacuum: (() -> Unit)? = null,
    private val nowProvider: () -> Long = System::currentTimeMillis
) {
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueMutex = Mutex()

    /** 观察全部已就绪存档的 `cleanUrl` 集合（仅投影主键列，供列表行绑定「已存档」徽章）。 */
    fun observeReadyCleanUrls(): Flow<Set<String>> =
        snapshotDao.observeReadyCleanUrls()
            .map { it.toHashSet() }
            .distinctUntilChanged()

    /** 观察指定 [url] 是否已有就绪的本地存档。 */
    fun observeHasReady(url: String): Flow<Boolean> {
        if (!isRecordable(url)) return flowOf(false)
        val clean = cleanShareUrl(url)
        if (clean.isEmpty()) return flowOf(false)
        return snapshotDao.observeHasReady(clean).distinctUntilChanged()
    }

    /** 判断指定 [url] 是否已有就绪存档（不加载大字段 contentHtml）。 */
    suspend fun hasReady(url: String): Boolean = withContext(Dispatchers.IO) {
        if (!isRecordable(url)) return@withContext false
        val clean = cleanShareUrl(url)
        clean.isNotEmpty() && snapshotDao.hasReady(clean)
    }

    /**
     * 判断当前打开的 [url] 是否属于收藏/稍后读且需要页内提取存档：
     * 供存量旧条目点开按需补存，以及手动刷新页面后更新存档使用（普通未收藏网页返回 false，零额外 JS 开销）。
     */
    suspend fun needsOnDemandCapture(url: String, forceRefresh: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            if (!isRecordable(url)) return@withContext false
            val clean = cleanShareUrl(url)
            if (clean.isEmpty() || !isReferenced(url, clean)) return@withContext false
            forceRefresh || !snapshotDao.hasReady(clean)
        }

    /** 读取指定 [url] 已就绪的阅读模式正文；未命中或未就绪返回 null。 */
    suspend fun getReadyArticle(url: String): ReaderArticle? = withContext(Dispatchers.IO) {
        if (!isRecordable(url)) return@withContext null
        val clean = cleanShareUrl(url)
        if (clean.isEmpty()) return@withContext null
        val entity = snapshotDao.getReady(clean) ?: return@withContext null
        if (entity.contentHtml.isBlank()) return@withContext null
        ReaderArticle(
            title = entity.title,
            byline = entity.byline,
            contentHtml = entity.contentHtml
        )
    }

    /**
     * 将已提取好的 [ReaderArticle] 直接写入存档表（供 WebView 页内收藏/稍后读与按需补存调用）。
     *
     * 若当前 [url] 既不在收藏也不在稍后读中，直接拒绝写入以防产生孤儿快照。
     *
     * @param overwrite 已有 READY 快照时是否覆盖（手动刷新页面后传 true；首次按需补存可传 false）
     */
    suspend fun saveReady(
        url: String,
        article: ReaderArticle,
        overwrite: Boolean = true
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isRecordable(url)) return@withContext false
        val clean = cleanShareUrl(url)
        if (clean.isEmpty()) return@withContext false
        if (!isReferenced(url, clean)) return@withContext false
        if (!overwrite && snapshotDao.hasReady(clean)) return@withContext false

        val sanitized = sanitizeSnapshotHtml(article.contentHtml)
        if (sanitized.isBlank()) return@withContext false

        val cleanTitle = article.title.trim()
        snapshotDao.upsert(
            ArticleSnapshotEntity(
                cleanUrl = clean,
                url = url.trim(),
                title = cleanTitle,
                byline = article.byline.trim(),
                contentHtml = sanitized,
                status = ArticleSnapshotEntity.STATUS_READY,
                attemptCount = 0,
                updatedAt = nowProvider()
            )
        )
        if (WebTitleFilter.isUsableWebTitle(cleanTitle, url)) {
            runCatching { onTitleResolved?.invoke(url, cleanTitle) }
        }
        true
    }

    /**
     * 将外部新加入稍后读/收藏的 [url] 放入后台提取队列。
     * 若该文章已有 `READY` 存档，或已不在收藏/稍后读中，则静默跳过。
     */
    suspend fun enqueueCapture(url: String) = withContext(Dispatchers.IO) {
        if (!isRecordable(url)) return@withContext
        val clean = cleanShareUrl(url)
        if (clean.isEmpty()) return@withContext
        if (!isReferenced(url, clean)) return@withContext

        val existing = snapshotDao.getMeta(clean)
        if (existing?.status == ArticleSnapshotEntity.STATUS_READY) return@withContext

        snapshotDao.upsert(
            ArticleSnapshotEntity(
                cleanUrl = clean,
                url = url.trim(),
                title = "",
                byline = "",
                contentHtml = "",
                status = ArticleSnapshotEntity.STATUS_PENDING,
                attemptCount = 0,
                updatedAt = nowProvider()
            )
        )
        triggerQueueAsync()
    }

    /** 非挂起版后台入队（供 WebView `onDispose` 等同步生命周期钩子兜底调用）。 */
    fun enqueueCaptureAsync(url: String) {
        bgScope.launch { enqueueCapture(url) }
    }

    /**
     * 冷启动闲时恢复入口：先清理可能残留的无引用孤儿快照，再消费上次进程退出前未抓完的 `PENDING` 任务。
     * 不扫描存量旧收藏 / 旧稍后读（存量旧条目仅在点开阅读时按需补存）。
     */
    suspend fun resumePendingCaptures() = withContext(Dispatchers.IO) {
        pruneUnreferenced(vacuumIfDeleted = false)
        drainPendingQueue()
    }

    /**
     * 单条收藏取消或稍后读移出后立即调用：若另一张表也不再引用该 `cleanUrl`，立即物理删除快照。
     */
    suspend fun onItemRemoved(url: String) = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        val clean = cleanShareUrl(trimmed)
        if (clean.isEmpty()) return@withContext
        if (!isReferenced(trimmed, clean)) {
            snapshotDao.deleteByCleanUrl(clean)
        }
    }

    /**
     * 全表扫描清理所有不在 `favorites` 与 `read_later` 中的孤儿快照。
     *
     * @param vacuumIfDeleted 若本次确实删除了记录，是否在事务外执行 `VACUUM` 收缩数据库文件（供「清空」操作调用）
     * @return 本次清理的快照行数
     */
    suspend fun pruneUnreferenced(vacuumIfDeleted: Boolean = false): Int = withContext(Dispatchers.IO) {
        val activeCleanUrls = HashSet<String>()
        favoriteDao.getAllUrls().forEach { u ->
            val c = cleanShareUrl(u)
            if (c.isNotEmpty()) activeCleanUrls.add(c)
        }
        readLaterDao.getAllUrls().forEach { u ->
            val c = cleanShareUrl(u)
            if (c.isNotEmpty()) activeCleanUrls.add(c)
        }

        val orphans = snapshotDao.getAllCleanUrls().filter { it !in activeCleanUrls }
        if (orphans.isEmpty()) return@withContext 0

        var deleted = 0
        orphans.chunked(SQLITE_BIND_BATCH).forEach { batch ->
            deleted += snapshotDao.deleteByCleanUrls(batch)
        }
        if (deleted > 0 && vacuumIfDeleted) {
            runCatching { onVacuum?.invoke() }
        }
        deleted
    }

    /** 列表单条删除前读取现有快照，供「撤销（Undo）」时免重抓原样恢复。 */
    suspend fun getSnapshotForUndo(url: String): ArticleSnapshotEntity? = withContext(Dispatchers.IO) {
        val clean = cleanShareUrl(url)
        if (clean.isEmpty()) null else snapshotDao.get(clean)
    }

    /** 配合列表「撤销（Undo）」恢复此前快照：若原为 `READY` 直接还原，若原为 `PENDING` 则重新入队。 */
    suspend fun restoreFromUndo(url: String, previous: ArticleSnapshotEntity?) = withContext(Dispatchers.IO) {
        val clean = cleanShareUrl(url)
        if (clean.isEmpty() || !isReferenced(url, clean)) return@withContext
        when {
            previous == null -> Unit
            previous.status == ArticleSnapshotEntity.STATUS_READY && previous.contentHtml.isNotBlank() -> {
                snapshotDao.upsert(previous)
            }
            previous.status == ArticleSnapshotEntity.STATUS_PENDING -> {
                enqueueCapture(url)
            }
        }
    }

    private fun triggerQueueAsync() {
        bgScope.launch { drainPendingQueue() }
    }

    /** 串行消费全部待抓取任务（并发度恒为 1，保护内存与主线程）。 */
    suspend fun drainPendingQueue() = withContext(Dispatchers.IO) {
        queueMutex.withLock {
            while (true) {
                val batch = snapshotDao.getPendingMetas(MAX_ATTEMPTS, limit = 8)
                if (batch.isEmpty()) break
                for (meta in batch) {
                    if (!isReferenced(meta.url, meta.cleanUrl)) {
                        snapshotDao.deleteByCleanUrl(meta.cleanUrl)
                        continue
                    }
                    // 若排队期间用户已点进 WebView 完成页内补存，直接跳过
                    if (snapshotDao.hasReady(meta.cleanUrl)) continue

                    val article = runCatching { extractor(meta.url) }.getOrNull()
                    val sanitized = article?.let { sanitizeSnapshotHtml(it.contentHtml) }.orEmpty()

                    // 提取耗时可能数秒，写回前再次核对引用，防止提取期间用户已取消收藏
                    if (!isReferenced(meta.url, meta.cleanUrl)) {
                        snapshotDao.deleteByCleanUrl(meta.cleanUrl)
                        continue
                    }

                    if (article != null && sanitized.isNotBlank()) {
                        val cleanTitle = article.title.trim()
                        snapshotDao.upsert(
                            ArticleSnapshotEntity(
                                cleanUrl = meta.cleanUrl,
                                url = meta.url,
                                title = cleanTitle,
                                byline = article.byline.trim(),
                                contentHtml = sanitized,
                                status = ArticleSnapshotEntity.STATUS_READY,
                                attemptCount = meta.attemptCount + 1,
                                updatedAt = nowProvider()
                            )
                        )
                        if (WebTitleFilter.isUsableWebTitle(cleanTitle, meta.url)) {
                            runCatching { onTitleResolved?.invoke(meta.url, cleanTitle) }
                        }
                    } else {
                        val nextAttempts = meta.attemptCount + 1
                        val nextStatus = if (nextAttempts >= MAX_ATTEMPTS) {
                            ArticleSnapshotEntity.STATUS_FAILED
                        } else {
                            ArticleSnapshotEntity.STATUS_PENDING
                        }
                        snapshotDao.upsert(
                            ArticleSnapshotEntity(
                                cleanUrl = meta.cleanUrl,
                                url = meta.url,
                                title = "",
                                byline = "",
                                contentHtml = "",
                                status = nextStatus,
                                attemptCount = nextAttempts,
                                updatedAt = nowProvider()
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * 检查 [cleanUrl] 是否仍被 `favorites` 或 `read_later` 中的任一条目引用。
     * 先走主键 O(1) 点查，未命中再查同域名候选集兼容不同 `utm_*` 追踪参数。
     */
    private suspend fun isReferenced(rawHintUrl: String, cleanUrl: String): Boolean {
        val trimmed = rawHintUrl.trim()
        if (trimmed.isNotEmpty()) {
            if (favoriteDao.get(trimmed) != null || readLaterDao.get(trimmed) != null) return true
        }
        if (cleanUrl != trimmed) {
            if (favoriteDao.get(cleanUrl) != null || readLaterDao.get(cleanUrl) != null) return true
        }
        val host = hostOf(cleanUrl).ifEmpty { hostOf(trimmed) }
        if (host.isNotEmpty()) {
            if (favoriteDao.getUrlsByHost(host).any { cleanShareUrl(it) == cleanUrl }) return true
            if (readLaterDao.getUrlsByHost(host).any { cleanShareUrl(it) == cleanUrl }) return true
        }
        return false
    }

    companion object {
        /** 单篇存档 HTML 最大字符数（~500 KB - 1 MB），严格低于 SQLite CursorWindow 2 MB 上限。 */
        internal const val MAX_CONTENT_CHARS = 500_000
        internal const val MAX_ATTEMPTS = 2
        private const val SQLITE_BIND_BATCH = 500

        /** 匹配长度超过 2 KB 的内联 `data:` 属性（如 Base64 内嵌大图），防止二进制资源撑爆数据库。 */
        private val INLINE_LARGE_DATA_URI_REGEX = Regex(
            """\b(?:src|href|poster)\s*=\s*(?:"data:[^"]{2048,}"|'data:[^']{2048,}')""",
            RegexOption.IGNORE_CASE
        )

        private val SAFE_CLOSING_TAGS = listOf(
            "</p>", "</div>", "</pre>", "</li>", "</blockquote>", "</section>", "</article>", "</table>"
        )

        /**
         * 清洗并裁剪快照 HTML：剥离大体积内联 Base64 资源，并在超限时对齐闭合标签安全截断。
         */
        internal fun sanitizeSnapshotHtml(rawHtml: String): String {
            val trimmed = rawHtml.trim()
            if (trimmed.isEmpty()) return ""
            val stripped = INLINE_LARGE_DATA_URI_REGEX.replace(trimmed, "")
            if (stripped.length <= MAX_CONTENT_CHARS) return stripped

            val slice = stripped.substring(0, MAX_CONTENT_CHARS)
            val minBoundary = MAX_CONTENT_CHARS / 2
            var bestCut = -1
            for (tag in SAFE_CLOSING_TAGS) {
                val idx = slice.lastIndexOf(tag, ignoreCase = true)
                if (idx >= minBoundary) {
                    val end = idx + tag.length
                    if (end > bestCut) bestCut = end
                }
            }
            return if (bestCut > 0) slice.substring(0, bestCut) else slice
        }
    }
}
