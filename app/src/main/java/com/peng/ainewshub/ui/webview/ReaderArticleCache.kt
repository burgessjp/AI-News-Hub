package com.peng.ainewshub.ui.webview

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 阅读模式正文磁盘缓存(`cacheDir/reader_cache/`) —— 已提取过的文章二次打开毫秒级瞬开,
 * 断网亦可读;位于 `cacheDir` 下,自动纳入 [com.peng.ainewshub.data.CacheManager] 统计与清理。
 *
 * 设计要点:
 *  - Key = `sha256(cleanShareUrl(url))`:剥离 utm_* 等追踪参数,同一文章不同来源共享缓存;
 *  - 原子落盘(.tmp → renameTo)防并发读写半截文件;
 *  - 读取命中刷新 mtime(LRU),写入后按 200 篇 / 10MB 上限淘汰最旧文件;
 *  - 14 天 TTL,过期或损坏文件读取时自动清理并返回 null。
 */
internal class ReaderArticleCache(
    private val cacheDir: File,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val ttlMs: Long = DEFAULT_TTL_MS
) {
    constructor(context: Context) : this(File(context.cacheDir, CACHE_DIR_NAME))

    /** 读取有效缓存;未命中、过期或文件损坏返回 null。 */
    suspend fun get(url: String, nowMs: Long = System.currentTimeMillis()): ReaderArticle? =
        withContext(Dispatchers.IO) {
            val file = fileFor(url) ?: return@withContext null
            if (!file.isFile) return@withContext null
            runCatching {
                val obj = JSONObject(file.readText(Charsets.UTF_8))
                val savedAt = obj.optLong("savedAtMs", 0L)
                if (savedAt <= 0L || nowMs - savedAt > ttlMs) {
                    file.delete()
                    return@runCatching null
                }
                val content = obj.optString("contentHtml")
                if (content.isBlank()) {
                    file.delete()
                    return@runCatching null
                }
                // LRU 续命
                file.setLastModified(nowMs)
                ReaderArticle(
                    title = obj.optString("title"),
                    byline = obj.optString("byline"),
                    contentHtml = content
                )
            }.getOrElse {
                runCatching { file.delete() }
                null
            }
        }

    /** 写入或更新正文缓存,并按条数/容量上限淘汰最旧文件。 */
    suspend fun put(
        url: String,
        article: ReaderArticle,
        nowMs: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        if (article.contentHtml.isBlank()) return@withContext
        val target = fileFor(url) ?: return@withContext
        runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val payload = JSONObject().apply {
                put("title", article.title)
                put("byline", article.byline)
                put("contentHtml", article.contentHtml)
                put("savedAtMs", nowMs)
            }.toString()
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeText(payload, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target.setLastModified(nowMs)
            pruneIfNeeded()
        }
    }

    /** 删除指定 URL 的缓存(例如用户手动刷新原网页时失效旧正文)。 */
    suspend fun remove(url: String) = withContext(Dispatchers.IO) {
        runCatching { fileFor(url)?.delete() }
        Unit
    }

    private fun fileFor(url: String): File? {
        val clean = cleanShareUrl(url)
        if (clean.isEmpty()) return null
        return File(cacheDir, "${sha256Hex(clean)}.json")
    }

    private fun pruneIfNeeded() {
        val files = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return
        var totalBytes = files.sumOf { it.length() }
        if (files.size <= maxEntries && totalBytes <= maxBytes) return

        // 最旧在前依次删除,直到同时满足条数与总容量上限
        val sorted = files.sortedBy { it.lastModified() }
        var remaining = sorted.size
        for (f in sorted) {
            if (remaining <= maxEntries && totalBytes <= maxBytes) break
            val len = f.length()
            if (f.delete()) {
                remaining--
                totalBytes -= len
            }
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append(HEX[v ushr 4])
                append(HEX[v and 0x0F])
            }
        }
    }

    companion object {
        const val CACHE_DIR_NAME = "reader_cache"
        private const val DEFAULT_MAX_ENTRIES = 200
        private const val DEFAULT_MAX_BYTES = 10L * 1024L * 1024L
        private const val DEFAULT_TTL_MS = 14L * 24L * 60L * 60L * 1000L
        private const val HEX = "0123456789abcdef"
    }
}
