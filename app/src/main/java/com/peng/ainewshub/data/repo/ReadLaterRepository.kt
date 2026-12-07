package com.peng.ainewshub.data.repo

import com.peng.ainewshub.data.db.ReadLaterDao
import com.peng.ainewshub.data.db.ReadLaterEntity
import com.peng.ainewshub.data.net.PageTitleFetcher
import com.peng.ainewshub.data.net.WebTitleFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * 稍后读仓库 —— 对 [ReadLaterDao] 的薄封装，承载待读队列的领域逻辑：
 *  - URL 合法性校验（[isRecordable]）与域名提取（[hostOf]）
 *  - [add] 幂等加入（供外部分享弹窗/剪贴板检测/手动添加调用，避免重复触发反而删除）
 *  - [toggle] 切换状态（供 WebView 更多菜单调用）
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

    /** 稍后读总数流。 */
    fun observeCount(): Flow<Int> = dao.observeCount()

    /** 判断某 URL 是否已在稍后读队列中（剪贴板检测去重用）。 */
    suspend fun contains(url: String): Boolean = isRecordable(url) && dao.get(url) != null

    /**
     * 幂等加入稍后读（仅新增，不取消）。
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
        if (dao.get(url) != null) return false
        val trimmedTitle = title.trim()
        val needsTitleFetch = trimmedTitle.isEmpty() || trimmedTitle == url
        dao.upsert(
            ReadLaterEntity(
                url = url,
                title = trimmedTitle.ifEmpty { url },
                host = hostOf(url),
                source = source,
                addedAt = System.currentTimeMillis()
            )
        )
        if (needsTitleFetch) {
            fetchAndUpdateTitleAsync(url)
        }
        if (captureInBackground) {
            snapshotRepo?.enqueueCapture(url)
        }
        return true
    }

    /**
     * 切换稍后读状态（WebView 菜单用，默认由当前 WebView 页内即时提取正文，不重复走离屏抓取）。
     *
     * @return true = 本次加入；false = 本次移出（或 URL 不可记录）
     */
    suspend fun toggle(
        url: String,
        title: String,
        source: String?,
        captureInBackground: Boolean = false
    ): Boolean {
        if (!isRecordable(url)) return false
        return if (dao.get(url) != null) {
            dao.delete(url)
            snapshotRepo?.onItemRemoved(url)
            false
        } else {
            val trimmedTitle = title.trim()
            val needsTitleFetch = trimmedTitle.isEmpty() || trimmedTitle == url
            dao.upsert(
                ReadLaterEntity(
                    url = url,
                    title = trimmedTitle.ifEmpty { url },
                    host = hostOf(url),
                    source = source,
                    addedAt = System.currentTimeMillis()
                )
            )
            if (needsTitleFetch) {
                fetchAndUpdateTitleAsync(url)
            }
            if (captureInBackground) {
                snapshotRepo?.enqueueCapture(url)
            }
            true
        }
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
        dao.delete(url)
        snapshotRepo?.onItemRemoved(url)
    }

    /** 异步移出稍后读（供 WebView 退出后的轻提示回调安全调用，脱离页面协程作用域）。 */
    fun removeAsync(url: String) {
        bgScope.launch {
            dao.delete(url)
            snapshotRepo?.onItemRemoved(url)
        }
    }

    /** 原样恢复一条记录（撤销移出用），保留原 addedAt。 */
    suspend fun restore(entity: ReadLaterEntity) = dao.upsert(entity)

    /** 清空全部待读队列，并清理无引用正文存档与回收空间。 */
    suspend fun clearAll() {
        dao.clearAll()
        snapshotRepo?.pruneUnreferenced(vacuumIfDeleted = true)
    }

    /** 回写真实标题；未在稍后读或标题为原始链接/占位文案时静默跳过。 */
    suspend fun updateTitle(url: String, title: String) {
        val trimmed = title.trim()
        if (!WebTitleFilter.isUsableWebTitle(trimmed, url)) return
        dao.updateTitle(url, trimmed)
    }
}
