package com.peng.ainewshub.data.repo

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.peng.ainewshub.data.db.AppDatabase
import com.peng.ainewshub.data.db.ArticleSnapshotEntity
import com.peng.ainewshub.ui.webview.ReaderArticle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.atomic.AtomicInteger

/**
 * 阅读模式正文存档仓库与 v7→v8 迁移集成单测。
 *
 * 钉住核心契约：
 *  - 未被收藏/稍后读引用的普通网页禁止写入存档，防止日常浏览污染数据库；
 *  - 跟随取消收藏 / 移出稍后读即时物理删除，同文跨表共享（含不同 utm_* 参数与转入收藏）时引用计数准确；
 *  - 清空收藏/稍后读仅删除无另一侧引用的存档并触发 VACUUM；单条删除支持 Undo 原样还原；
 *  - 外部入队后台串行抓取、失败最多 2 次封顶、存量旧条目不批量扫库且仅在点开时按需补存；
 *  - 超长内联 Base64 图片剥离与 50 万字符上限安全截断；
 *  - MIGRATION_7_8 升级无损且表/索引结构与 Room schema 一致。
 */
@RunWith(RobolectricTestRunner::class)
class ArticleSnapshotRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `普通未收藏链接拒绝落库，收藏与稍后读共享同文异参存档且全部移除后立即物理删除`() = runBlocking {
        val vacuumCalls = AtomicInteger(0)
        val snapshotRepo = ArticleSnapshotRepository(
            snapshotDao = db.articleSnapshotDao(),
            favoriteDao = db.favoriteDao(),
            readLaterDao = db.readLaterDao(),
            onVacuum = { vacuumCalls.incrementAndGet() }
        )
        val favoritesRepo = FavoritesRepository(db.favoriteDao(), snapshotRepo)
        val readLaterRepo = ReadLaterRepository(db.readLaterDao(), snapshotRepo, titleFetcher = { null })

        val cleanUrl = "https://example.com/posts/agent-design"
        val urlFromHn = "$cleanUrl?utm_source=hackernews"
        val urlFromShare = "$cleanUrl?utm_source=twitter&fbclid=abc"
        val article = ReaderArticle("Agent Design", "By Author", "<p>Core reader content</p>")

        // 未收藏也未加入稍后读时，拒绝写入快照且不触发按需补存
        assertFalse(snapshotRepo.needsOnDemandCapture(urlFromHn))
        assertFalse(snapshotRepo.saveReady(urlFromHn, article))
        assertNull(snapshotRepo.getReadyArticle(cleanUrl))

        // 加入稍后读（页内模式不走后台提取）并写入快照
        assertTrue(readLaterRepo.add(urlFromShare, "Agent Design", "Share", captureInBackground = false))
        assertTrue(snapshotRepo.needsOnDemandCapture(urlFromShare))
        assertTrue(snapshotRepo.saveReady(urlFromShare, article))
        assertEquals(setOf(cleanUrl), snapshotRepo.observeReadyCleanUrls().first())
        assertFalse(snapshotRepo.needsOnDemandCapture(urlFromShare))

        // 同一篇文章带不同追踪参数加入收藏：共享同一份存档
        assertTrue(favoritesRepo.toggle(urlFromHn, "Agent Design", "HN"))
        assertNotNull(snapshotRepo.getReadyArticle(urlFromHn))

        // 从稍后读移出：因收藏仍在引用同一 cleanUrl，存档必须保留
        readLaterRepo.delete(urlFromShare)
        assertNotNull(snapshotRepo.getReadyArticle(urlFromHn))
        assertEquals(setOf(cleanUrl), snapshotRepo.observeReadyCleanUrls().first())

        // 再取消收藏：两边均无引用，存档必须立即从数据库物理删除
        assertFalse(favoritesRepo.toggle(urlFromHn, "Agent Design", "HN"))
        assertNull(snapshotRepo.getReadyArticle(cleanUrl))
        assertNull(db.articleSnapshotDao().get(cleanUrl))
        assertTrue(snapshotRepo.observeReadyCleanUrls().first().isEmpty())
    }

    @Test
    fun `清空列表仅清理无另一侧引用的存档并触发 VACUUM，单条删除支持撤销还原`() = runBlocking {
        val vacuumCalls = AtomicInteger(0)
        val snapshotRepo = ArticleSnapshotRepository(
            snapshotDao = db.articleSnapshotDao(),
            favoriteDao = db.favoriteDao(),
            readLaterDao = db.readLaterDao(),
            onVacuum = { vacuumCalls.incrementAndGet() }
        )
        val favoritesRepo = FavoritesRepository(db.favoriteDao(), snapshotRepo)
        val readLaterRepo = ReadLaterRepository(db.readLaterDao(), snapshotRepo, titleFetcher = { null })

        val onlyFavUrl = "https://example.com/only-fav"
        val sharedUrl = "https://example.com/shared"
        favoritesRepo.save(onlyFavUrl, "Only Fav", null)
        favoritesRepo.save(sharedUrl, "Shared", null)
        readLaterRepo.add(sharedUrl, "Shared", null, captureInBackground = false)

        snapshotRepo.saveReady(onlyFavUrl, ReaderArticle("Only Fav", "", "<p>Fav body</p>"))
        snapshotRepo.saveReady(sharedUrl, ReaderArticle("Shared", "", "<p>Shared body</p>"))

        // 单条删除前取出快照 -> 删除后立即物理移除 -> Undo 恢复后免重抓原样回来
        val undoBackup = snapshotRepo.getSnapshotForUndo(onlyFavUrl)
        assertNotNull(undoBackup)
        favoritesRepo.delete(onlyFavUrl)
        assertNull(snapshotRepo.getReadyArticle(onlyFavUrl))

        val restoredEntity = com.peng.ainewshub.data.db.FavoriteEntity(
            url = onlyFavUrl,
            title = "Only Fav",
            host = "example.com",
            source = null,
            savedAt = 1000L
        )
        favoritesRepo.restore(restoredEntity)
        snapshotRepo.restoreFromUndo(onlyFavUrl, undoBackup)
        assertEquals("<p>Fav body</p>", snapshotRepo.getReadyArticle(onlyFavUrl)?.contentHtml)

        // 清空收藏：onlyFavUrl 被清掉并触发一次 VACUUM，但仍在稍后读中的 sharedUrl 存档完好保留
        favoritesRepo.clearAll()
        assertEquals(1, vacuumCalls.get())
        assertNull(snapshotRepo.getReadyArticle(onlyFavUrl))
        assertEquals("<p>Shared body</p>", snapshotRepo.getReadyArticle(sharedUrl)?.contentHtml)

        // 再清空稍后读：剩余存档全部清空并再次触发 VACUUM
        readLaterRepo.clearAll()
        assertEquals(2, vacuumCalls.get())
        assertTrue(db.articleSnapshotDao().getAllCleanUrls().isEmpty())
    }

    @Test
    fun `外部入队后台串行补抓、回写纯链接标题、失败封顶且存量旧条目仅点开按需补存`() = runBlocking {
        val extractCalls = AtomicInteger(0)
        val titleUpdates = mutableMapOf<String, String>()
        val snapshotRepo = ArticleSnapshotRepository(
            snapshotDao = db.articleSnapshotDao(),
            favoriteDao = db.favoriteDao(),
            readLaterDao = db.readLaterDao(),
            extractor = { url ->
                extractCalls.incrementAndGet()
                if (url.contains("ok")) {
                    ReaderArticle("Extracted Deep Dive", "Jane Doe", "<article><p>Offline text</p></article>")
                } else {
                    null
                }
            },
            onTitleResolved = { u, t -> titleUpdates[u] = t }
        )
        val favoritesRepo = FavoritesRepository(db.favoriteDao(), snapshotRepo)
        val readLaterRepo = ReadLaterRepository(db.readLaterDao(), snapshotRepo, titleFetcher = { null })

        // 1. 模拟升级前的存量旧收藏（无 article_snapshots 行）：resumePendingCaptures 绝不主动抓它，但点开时标记需要补存
        val legacyFavUrl = "https://example.com/legacy-ok"
        favoritesRepo.save(legacyFavUrl, "Legacy Article", "HN")
        snapshotRepo.resumePendingCaptures()
        assertEquals(0, extractCalls.get())
        assertTrue(snapshotRepo.needsOnDemandCapture(legacyFavUrl))

        // 2. 新外部链接加入稍后读：自动入队后台提取并成功落库、回写标题
        val newOkUrl = "https://example.com/new-ok"
        assertTrue(readLaterRepo.add(newOkUrl, "", "External"))
        repeat(30) {
            if (snapshotRepo.hasReady(newOkUrl)) return@repeat
            delay(20)
        }
        assertTrue(snapshotRepo.hasReady(newOkUrl))
        assertEquals("Extracted Deep Dive", titleUpdates[newOkUrl])
        assertEquals("<article><p>Offline text</p></article>", snapshotRepo.getReadyArticle(newOkUrl)?.contentHtml)

        // 3. 抓取失败的链接：最多重试 MAX_ATTEMPTS(2) 次后进入 FAILED 态，不再盲目重抓；点开时仍允许页内补存覆盖
        val failUrl = "https://example.com/blocked"
        val callsBeforeFail = extractCalls.get()
        assertTrue(readLaterRepo.add(failUrl, "Blocked Post", "External"))
        repeat(30) {
            if (db.articleSnapshotDao().getMeta(failUrl)?.status == ArticleSnapshotEntity.STATUS_FAILED) return@repeat
            delay(20)
        }
        val meta = db.articleSnapshotDao().getMeta(failUrl)
        assertNotNull(meta)
        assertEquals(ArticleSnapshotEntity.STATUS_FAILED, meta!!.status)
        assertEquals(ArticleSnapshotRepository.MAX_ATTEMPTS, meta.attemptCount)
        assertEquals(callsBeforeFail + ArticleSnapshotRepository.MAX_ATTEMPTS, extractCalls.get())

        // 再次调用 resumePendingCaptures 不会对 FAILED 条目继续发请求
        snapshotRepo.resumePendingCaptures()
        assertEquals(callsBeforeFail + ArticleSnapshotRepository.MAX_ATTEMPTS, extractCalls.get())

        // 用户在 WebView 亲自点开该页后，needsOnDemandCapture 为 true，页内提取可直接覆盖修复为 READY
        assertTrue(snapshotRepo.needsOnDemandCapture(failUrl))
        assertTrue(snapshotRepo.saveReady(failUrl, ReaderArticle("Blocked Post", "", "<p>In-page rescued</p>")))
        assertEquals("<p>In-page rescued</p>", snapshotRepo.getReadyArticle(failUrl)?.contentHtml)
    }

    @Test
    fun `HTML 清洗剥离大体积内联 Base64 图片并按闭合标签安全截断超长正文`() {
        val hugeBase64 = "a".repeat(3000)
        val normalImg = """<img src="https://cdn.example.com/diagram.png" alt="arch">"""
        val inlineImg = """<img alt="inline" src="data:image/png;base64,$hugeBase64">"""
        val cleaned = ArticleSnapshotRepository.sanitizeSnapshotHtml("<p>Hello</p>$normalImg$inlineImg")
        assertTrue(cleaned.contains("https://cdn.example.com/diagram.png"))
        assertFalse(cleaned.contains(hugeBase64))

        // 构造超过 MAX_CONTENT_CHARS 的超长正文，验证截断后严格不超上限且对齐到 </p>
        val paragraph = "<p>${"x".repeat(1000)}</p>"
        val oversized = paragraph.repeat(600) // > 600,000 chars
        val truncated = ArticleSnapshotRepository.sanitizeSnapshotHtml(oversized)
        assertTrue(truncated.length <= ArticleSnapshotRepository.MAX_CONTENT_CHARS)
        assertTrue(truncated.endsWith("</p>"))
    }

    @Test
    fun `MIGRATION_7_8 无损升级且新表可读写`() {
        val dbName = "migration_7_8_test.db"
        context.deleteDatabase(dbName)

        val rawDb: SQLiteDatabase = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        rawDb.execSQL(
            "CREATE TABLE IF NOT EXISTS `favorites` (" +
                "`url` TEXT NOT NULL, `title` TEXT NOT NULL, `host` TEXT NOT NULL, " +
                "`source` TEXT, `savedAt` INTEGER NOT NULL, `groupId` TEXT, PRIMARY KEY(`url`))"
        )
        rawDb.execSQL(
            "INSERT INTO `favorites` (`url`, `title`, `host`, `source`, `savedAt`, `groupId`) " +
                "VALUES ('https://example.com/1', 'Keep Me', 'example.com', 'HN', 1700000000000, NULL)"
        )
        rawDb.version = 7
        rawDb.close()

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(8) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        AppDatabase.MIGRATION_7_8.migrate(db)
                    }
                })
                .build()
        )
        val migrated = helper.writableDatabase
        migrated.query("SELECT title FROM favorites WHERE url = 'https://example.com/1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Keep Me", c.getString(0))
        }
        migrated.execSQL(
            "INSERT INTO article_snapshots (cleanUrl, url, title, byline, contentHtml, status, attemptCount, updatedAt) " +
                "VALUES ('https://example.com/1', 'https://example.com/1', 'Keep Me', '', '<p>ok</p>', 1, 1, 1700000000000)"
        )
        migrated.query("SELECT contentHtml FROM article_snapshots WHERE cleanUrl = 'https://example.com/1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("<p>ok</p>", c.getString(0))
        }
        helper.close()
        context.deleteDatabase(dbName)
    }
}
