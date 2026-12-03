package com.peng.ainewshub.ui.webview

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReaderArticleCacheTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `存取往返成功且带追踪参数的同文共享缓存`() = runBlocking {
        val dir = tmp.newFolder("reader_cache")
        val cache = ReaderArticleCache(cacheDir = dir)
        val article = ReaderArticle(
            title = "AI Agent 架构演进",
            byline = "JIA PENG",
            contentHtml = "<p>正文内容 <strong>OK</strong></p>"
        )
        cache.put("https://example.com/post?id=1&utm_source=twitter", article, nowMs = 1_000L)

        // 剥离 utm_source 后与裸业务链接命中同一缓存
        val hit = cache.get("https://example.com/post?id=1&fbclid=xyz", nowMs = 2_000L)
        assertEquals(article, hit)
    }

    @Test
    fun `超过 TTL 自动失效并清理缓存文件`() = runBlocking {
        val dir = tmp.newFolder("reader_cache_ttl")
        val cache = ReaderArticleCache(cacheDir = dir, ttlMs = 1_000L)
        val url = "https://example.com/old"
        cache.put(url, ReaderArticle("Old", "", "<p>old</p>"), nowMs = 10_000L)

        assertNotNull(cache.get(url, nowMs = 10_500L))
        assertNull(cache.get(url, nowMs = 11_500L))
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }

    @Test
    fun `超出条数上限按最旧 mtime 淘汰`() = runBlocking {
        val dir = tmp.newFolder("reader_cache_lru")
        val cache = ReaderArticleCache(cacheDir = dir, maxEntries = 2)
        cache.put("https://example.com/1", ReaderArticle("1", "", "<p>1</p>"), nowMs = 1_000L)
        cache.put("https://example.com/2", ReaderArticle("2", "", "<p>2</p>"), nowMs = 2_000L)
        // 读取 /1 触发 LRU 续命,使 /2 成为最旧
        assertNotNull(cache.get("https://example.com/1", nowMs = 3_000L))
        cache.put("https://example.com/3", ReaderArticle("3", "", "<p>3</p>"), nowMs = 4_000L)

        assertNotNull(cache.get("https://example.com/1", nowMs = 5_000L))
        assertNull(cache.get("https://example.com/2", nowMs = 5_000L))
        assertNotNull(cache.get("https://example.com/3", nowMs = 5_000L))
    }

    @Test
    fun `remove 删除指定缓存且损坏 JSON 容错返回 null`() = runBlocking {
        val dir = tmp.newFolder("reader_cache_remove")
        val cache = ReaderArticleCache(cacheDir = dir)
        val url = "https://example.com/a"
        cache.put(url, ReaderArticle("A", "", "<p>a</p>"), nowMs = 1_000L)
        cache.remove(url)
        assertNull(cache.get(url, nowMs = 2_000L))

        // 写入损坏 JSON 验证不抛异常且自动清理
        cache.put(url, ReaderArticle("A", "", "<p>a</p>"), nowMs = 1_000L)
        val file = dir.listFiles()!!.first { it.name.endsWith(".json") }
        File(file.absolutePath).writeText("{broken json")
        assertNull(cache.get(url, nowMs = 2_000L))
    }
}
