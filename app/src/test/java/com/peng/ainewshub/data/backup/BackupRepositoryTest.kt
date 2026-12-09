package com.peng.ainewshub.data.backup

import android.content.Context
import androidx.room.Room
import com.peng.ainewshub.data.db.AppDatabase
import com.peng.ainewshub.data.db.ArticleSummaryEntity
import com.peng.ainewshub.data.db.FavoriteEntity
import com.peng.ainewshub.data.db.FavoriteGroupEntity
import com.peng.ainewshub.data.db.FavoriteTagEntity
import com.peng.ainewshub.data.db.ReadLaterEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayInputStream

/**
 * [BackupRepository] 端到端集成单测（Robolectric + Room 内存库）：
 *  - 钉住导出 JSON → 另一空库恢复后的完整保真（含分组、标签、稍后读、双语 AI 总结）；
 *  - 钉住分组「同名异 ID」归并映射，不触发 SQLite UNIQUE(name) 冲突；
 *  - 钉住收藏互补合并与标签忽略大小写取并集；
 *  - 钉住稍后读按 `cleanShareUrl` 去重（同文带不同 `utm_*` 不重复入队）；
 *  - 钉住 AI 总结按 `generatedAt` 新旧裁决；
 *  - 钉住超大流体积护栏（超过 MAX_IMPORT_BYTES 立即拒绝）。
 */
@RunWith(RobolectricTestRunner::class)
class BackupRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: BackupRepository

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = BackupRepository(db, nowProvider = { 1_800_000_000_000L })
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `全量导出 JSON 后导入到全新空库逐表完整恢复`() = runBlocking {
        // 写入源数据
        db.favoriteDao().insertGroup(FavoriteGroupEntity("g-1", "Agent", 1000L))
        db.favoriteDao().upsert(
            FavoriteEntity("https://example.com/f1", "Fav 1", "example.com", "HN", 2000L, "g-1")
        )
        db.favoriteDao().insertTags(
            listOf(FavoriteTagEntity("https://example.com/f1", "Kotlin"), FavoriteTagEntity("https://example.com/f1", "AI"))
        )
        db.readLaterDao().upsert(
            ReadLaterEntity("https://example.com/rl1", "RL 1", "example.com", "GitHub", 3000L)
        )
        db.articleSummaryDao().upsert(
            ArticleSummaryEntity(
                cleanUrl = "https://example.com/f1",
                lang = "zh",
                url = "https://example.com/f1",
                title = "Fav 1",
                host = "example.com",
                source = "HN",
                tldr = "核心结论",
                keyPointsJson = """["**要点1**：说明"]""",
                contextNotesJson = """["洞察1"]""",
                fallbackText = "",
                reasoningContent = "思维链",
                model = "deepseek-flash",
                thinkingEnabled = true,
                reasoningEffort = "medium",
                truncated = false,
                generatedAt = 4000L
            )
        )

        val counts = repo.observeAssetCounts().first()
        assertEquals(BackupAssetCounts(readLater = 1, favorites = 1, aiSummaries = 1), counts)

        val json = repo.exportJson(BackupSelection(), appVersion = "2.3.0")

        // 目标全新空库
        val targetDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val targetRepo = BackupRepository(targetDb)
            val parsed = targetRepo.parseBackupStream(ByteArrayInputStream(json.toByteArray(Charsets.UTF_8)))
            val summary = targetRepo.importDocument(parsed)

            assertEquals(1, summary.groupsAdded)
            assertEquals(1, summary.favoritesAdded)
            assertEquals(1, summary.readLaterAdded)
            assertEquals(1, summary.aiSummariesAdded)
            assertEquals(0, summary.totalSkipped)

            val restoredFav = targetDb.favoriteDao().get("https://example.com/f1")!!
            assertEquals("g-1", restoredFav.groupId)
            assertEquals(listOf("AI", "Kotlin"), targetDb.favoriteDao().getTagsForUrl("https://example.com/f1"))
            assertEquals("RL 1", targetDb.readLaterDao().get("https://example.com/rl1")!!.title)
            val restoredSummary = targetDb.articleSummaryDao().get("https://example.com/f1", "zh")!!
            assertEquals("核心结论", restoredSummary.tldr)
            assertEquals("思维链", restoredSummary.reasoningContent)
        } finally {
            targetDb.close()
        }
    }

    @Test
    fun `增量合并正确处理分组同名异ID冲突、收藏标签并集、稍后读追踪参数去重与总结新旧裁决`() = runBlocking {
        // 本机预置数据
        db.favoriteDao().insertGroup(FavoriteGroupEntity("local-group-id", "Agent", 500L))
        db.favoriteDao().upsert(
            FavoriteEntity(
                url = "https://example.com/shared-fav",
                title = "https://example.com/shared-fav", // 裸 URL 标题，待备份补全
                host = "example.com",
                source = null,
                savedAt = 1000L,
                groupId = null // 未分组，待备份补全
            )
        )
        db.favoriteDao().insertTag(FavoriteTagEntity("https://example.com/shared-fav", "Compose"))

        db.readLaterDao().upsert(
            ReadLaterEntity("https://example.com/article", "Existing Title", "example.com", "HN", 1000L)
        )

        db.articleSummaryDao().upsert(
            ArticleSummaryEntity(
                cleanUrl = "https://example.com/old-summary",
                lang = "zh",
                url = "https://example.com/old-summary",
                title = "Old",
                host = "example.com",
                source = null,
                tldr = "旧版结论",
                keyPointsJson = "[]",
                contextNotesJson = "[]",
                fallbackText = "",
                reasoningContent = "",
                model = "deepseek-flash",
                thinkingEnabled = false,
                reasoningEffort = null,
                truncated = false,
                generatedAt = 2000L
            )
        )
        db.articleSummaryDao().upsert(
            ArticleSummaryEntity(
                cleanUrl = "https://example.com/newer-local",
                lang = "zh",
                url = "https://example.com/newer-local",
                title = "Newer Local",
                host = "example.com",
                source = null,
                tldr = "本机更新的结论",
                keyPointsJson = "[]",
                contextNotesJson = "[]",
                fallbackText = "",
                reasoningContent = "",
                model = "deepseek-flash",
                thinkingEnabled = false,
                reasoningEffort = null,
                truncated = false,
                generatedAt = 9000L
            )
        )

        // 构造外部备份文档：
        // - 分组名 "agent" 与本地 "Agent" 同名但 UUID 不同；
        // - 收藏包含本地已存在条目的真实标题、分组与新旧混合标签；
        // - 稍后读包含带 utm_source 的同文链接（应被去重跳过）；
        // - AI 总结一条比本地新（应更新），一条比本地旧（应跳过）。
        val backupDoc = BackupDocument(
            exportedAt = 5000L,
            favoriteGroups = listOf(
                BackupFavoriteGroup(id = "remote-group-id", name = "agent", createdAt = 800L)
            ),
            favorites = listOf(
                BackupFavoriteItem(
                    url = "https://example.com/shared-fav",
                    title = "Real Article Title",
                    host = "example.com",
                    source = "GitHub",
                    savedAt = 2500L,
                    groupId = "remote-group-id",
                    tags = listOf("#compose", "Android")
                )
            ),
            readLater = listOf(
                BackupReadLaterItem(
                    url = "https://example.com/article?utm_source=twitter&utm_medium=social",
                    title = "Duplicate With UTM",
                    host = "example.com",
                    source = "X",
                    addedAt = 3000L
                )
            ),
            aiSummaries = listOf(
                BackupAiSummaryItem(
                    cleanUrl = "https://example.com/old-summary",
                    lang = "zh",
                    url = "https://example.com/old-summary",
                    title = "Old",
                    host = "example.com",
                    source = null,
                    tldr = "新版结论",
                    generatedAt = 5000L
                ),
                BackupAiSummaryItem(
                    cleanUrl = "https://example.com/newer-local",
                    lang = "zh",
                    url = "https://example.com/newer-local",
                    title = "Newer Local",
                    host = "example.com",
                    source = null,
                    tldr = "更旧的备份结论",
                    generatedAt = 3000L
                )
            )
        )

        val result = repo.importDocument(backupDoc)

        // 1. 分组归并到本地 "local-group-id"，未新增重复分组
        assertEquals(0, result.groupsAdded)
        assertEquals(1, db.favoriteDao().getGroups().size)

        // 2. 收藏互补更新：保留本机 savedAt，补全标题/来源/分组，标签取并集（不重复插大小写冲突的 compose）
        assertEquals(0, result.favoritesAdded)
        assertEquals(1, result.favoritesMerged)
        val fav = db.favoriteDao().get("https://example.com/shared-fav")!!
        assertEquals("Real Article Title", fav.title)
        assertEquals("local-group-id", fav.groupId)
        assertEquals("GitHub", fav.source)
        assertEquals(1000L, fav.savedAt)
        assertEquals(listOf("Android", "Compose"), db.favoriteDao().getTagsForUrl("https://example.com/shared-fav"))

        // 3. 稍后读同文带 utm_* 参数被去重跳过
        assertEquals(0, result.readLaterAdded)
        assertEquals(1, result.readLaterSkipped)
        assertEquals(1, db.readLaterDao().getAll().size)

        // 4. AI 总结新旧裁决
        assertEquals(0, result.aiSummariesAdded)
        assertEquals(1, result.aiSummariesUpdated)
        assertEquals(1, result.aiSummariesSkipped)
        assertEquals("新版结论", db.articleSummaryDao().get("https://example.com/old-summary", "zh")!!.tldr)
        assertEquals("本机更新的结论", db.articleSummaryDao().get("https://example.com/newer-local", "zh")!!.tldr)
    }

    @Test
    fun `输入流超过上限立即抛出 FileTooLarge 防止 OOM`() {
        val oversized = ByteArray(1025) { 'a'.code.toByte() }
        try {
            BackupRepository.readBoundedBytes(ByteArrayInputStream(oversized), maxBytes = 1024)
            fail("Expected FileTooLarge")
        } catch (e: BackupException.FileTooLarge) {
            assertEquals(1024, e.maxBytes)
            assertTrue(e.message!!.contains("1024"))
        }
    }
}
