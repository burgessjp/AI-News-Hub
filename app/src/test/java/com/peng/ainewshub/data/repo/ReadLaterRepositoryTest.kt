package com.peng.ainewshub.data.repo

import com.peng.ainewshub.data.db.ReadLaterDao
import com.peng.ainewshub.data.db.ReadLaterEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class ReadLaterRepositoryTest {

    private class FakeReadLaterDao : ReadLaterDao {
        private val store = MutableStateFlow<Map<String, ReadLaterEntity>>(emptyMap())

        override fun observePage(limit: Int): Flow<List<ReadLaterEntity>> =
            store.map { it.values.sortedByDescending { e -> e.addedAt }.take(limit) }

        override fun observeByUrl(url: String): Flow<ReadLaterEntity?> =
            store.map { it[url] }

        override suspend fun get(url: String): ReadLaterEntity? = store.value[url]

        override suspend fun getUrlsByHost(host: String): List<String> =
            store.value.values.filter { it.host == host }.map { it.url }

        override suspend fun getByHost(host: String): List<ReadLaterEntity> =
            store.value.values.filter { it.host == host }

        override fun observeByHosts(hosts: List<String>): Flow<List<ReadLaterEntity>> =
            store.map { map -> map.values.filter { it.host in hosts } }

        override suspend fun getAllUrls(): List<String> = store.value.keys.toList()

        override suspend fun getAll(): List<ReadLaterEntity> =
            store.value.values.sortedByDescending { it.addedAt }

        override suspend fun upsert(entity: ReadLaterEntity) {
            store.value = store.value + (entity.url to entity)
        }

        override suspend fun delete(url: String) {
            store.value = store.value - url
        }

        override suspend fun clearAll() {
            store.value = emptyMap()
        }

        override suspend fun updateTitle(url: String, title: String) {
            val cur = store.value[url] ?: return
            store.value = store.value + (url to cur.copy(title = title))
        }

        override fun observeCount(): Flow<Int> = store.map { it.size }
    }

    @Test
    fun `幂等加入与非法 URL 过滤`() = runBlocking {
        val dao = FakeReadLaterDao()
        val repo = ReadLaterRepository(dao, titleFetcher = { null })

        assertFalse(repo.add("", "空链接", null))
        assertFalse(repo.add("javascript:alert(1)", "非法协议", null))

        assertTrue(repo.add("https://example.com/post", "标题 A", "外部链接"))
        // 重复 add 幂等返回 false，不覆盖也不删除
        assertFalse(repo.add("https://example.com/post", "标题 B", "外部链接"))
        val saved = dao.get("https://example.com/post")
        assertNotNull(saved)
        assertEquals("标题 A", saved!!.title)
        assertEquals("example.com", saved.host)
        assertEquals("外部链接", saved.source)
    }

    @Test
    fun `toggle 切换与标题回写、撤销恢复`() = runBlocking {
        val dao = FakeReadLaterDao()
        val repo = ReadLaterRepository(dao, titleFetcher = { null })
        val url = "https://example.com/article"

        assertTrue(repo.toggle(url, "", null))
        assertEquals(url, dao.get(url)?.title)

        repo.updateTitle(url, "真实网页标题")
        assertEquals("真实网页标题", dao.get(url)?.title)

        val snapshot = dao.get(url)!!
        assertFalse(repo.toggle(url, "真实网页标题", null))
        assertNull(dao.get(url))

        repo.restore(snapshot)
        assertEquals(snapshot, dao.get(url))
    }

    @Test
    fun `纯 URL 加入后后台自动解析并回写标题，已有标题不重复抓取`() = runBlocking {
        val dao = FakeReadLaterDao()
        val fetchCount = AtomicInteger(0)
        val repo = ReadLaterRepository(dao) {
            fetchCount.incrementAndGet()
            "后台解析出的文章标题"
        }

        // 已有明确标题：不触发后台抓取
        assertTrue(repo.add("https://example.com/has-title", "现成标题", "外部链接"))
        delay(50)
        assertEquals(0, fetchCount.get())
        assertEquals("现成标题", dao.get("https://example.com/has-title")?.title)

        // 纯 URL（空标题）：自动后台抓取并回写
        val bareUrl = "https://example.com/bare"
        assertTrue(repo.add(bareUrl, "", "外部链接"))
        repeat(20) {
            if (dao.get(bareUrl)?.title == "后台解析出的文章标题") return@repeat
            delay(20)
        }
        assertEquals(1, fetchCount.get())
        assertEquals("后台解析出的文章标题", dao.get(bareUrl)?.title)
    }

    @Test
    fun `入队清洗追踪参数且同文带参幂等判重，兼容存量带参记录`() = runBlocking {
        val dao = FakeReadLaterDao()
        val repo = ReadLaterRepository(dao, titleFetcher = { null })

        // 新入队带追踪参数的链接：自动清洗为干净 URL 落库
        val dirty = "https://example.com/post?id=42&utm_source=wechat&spm=1001"
        val clean = "https://example.com/post?id=42"
        assertTrue(repo.add(dirty, "文章 A", "外部链接"))
        assertNull(dao.get(dirty))
        assertNotNull(dao.get(clean))

        // 干净链接或换一套追踪参数再次入队均判重
        assertFalse(repo.add(clean, "文章 A2", "日报"))
        assertFalse(repo.add("https://example.com/post?id=42&fbclid=xyz", "文章 A3", "外部链接"))
        assertTrue(repo.contains(dirty))
        assertTrue(repo.contains(clean))

        // 兼容存量旧表里直接带有 utm 参数的记录：不重复入队且标题回写能命中原主键
        val legacyUrl = "https://legacy.dev/guide?utm_medium=social"
        dao.upsert(
            ReadLaterEntity(
                url = legacyUrl,
                title = legacyUrl,
                host = "legacy.dev",
                source = "外部链接",
                addedAt = 1000L
            )
        )
        assertTrue(repo.contains("https://legacy.dev/guide"))
        assertFalse(repo.add("https://legacy.dev/guide", "新标题", "日报"))
        repo.updateTitle("https://legacy.dev/guide", "回写后的真实标题")
        assertEquals("回写后的真实标题", dao.get(legacyUrl)?.title)
    }

    @Test
    fun `observeMatch 与 toggle 兼容跨域名重定向及追踪参数`() = runBlocking {
        val dao = FakeReadLaterDao()
        val repo = ReadLaterRepository(dao, titleFetcher = { null })

        val shortUrl = "https://t.co/abc123"
        val redirectedUrl = "https://blog.example.com/deep-dive?utm_source=twitter"
        assertTrue(repo.add(shortUrl, "短链文章", "外部链接"))

        // 发生跨域名重定向且未离开入口文章：传入 entryUrl 仍能实时命中原短链条目
        val matched = repo.observeMatch(currentUrl = redirectedUrl, entryUrl = shortUrl).first()
        assertNotNull(matched)
        assertEquals(shortUrl, matched!!.url)

        // 用户点击站内其他链接离开入口页（不再传 entryUrl）：不再误命中原短链条目
        val afterLeave = repo.observeMatch(currentUrl = redirectedUrl, entryUrl = null).first()
        assertNull(afterLeave)

        // WebView 菜单点击移出：携带 matchedUrl 精准删除原短链记录，不会重复插入重定向后 URL
        assertFalse(
            repo.toggle(
                url = redirectedUrl,
                title = "Deep Dive",
                source = "外部链接",
                matchedUrl = matched.url
            )
        )
        assertNull(dao.get(shortUrl))
        assertNull(dao.get("https://blog.example.com/deep-dive"))
    }
}
