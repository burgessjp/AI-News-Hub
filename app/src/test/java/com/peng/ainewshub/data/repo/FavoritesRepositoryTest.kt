package com.peng.ainewshub.data.repo

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.peng.ainewshub.data.db.AppDatabase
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

/**
 * 收藏模块（分组、标签、联合筛选与 v6→v7 迁移）集成单测。
 *
 * 使用 Robolectric + Room 内存库直接验证真实 SQLite 行为，钉住：
 *  - 分组创建 / 重命名（忽略大小写判重）/ 删除时文章退回未分组不丢失；
 *  - 标签规范化（去前导 #、去空格）/ 同文忽略大小写去重 / 频次统计；
 *  - 分组 + 标签 + 关键词（含 # 前缀）全库联合筛选与分页；
 *  - 删除与撤销恢复连带分组与标签、清空收藏保留自定义分组；
 *  - MIGRATION_6_7 保留存量收藏数据并可正常读写新表。
 */
@RunWith(RobolectricTestRunner::class)
class FavoritesRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: FavoritesRepository

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = FavoritesRepository(db.favoriteDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `分组创建重命名判重与删除时保留文章退回未分组`() = runBlocking {
        val url = "https://example.com/a"
        assertTrue(repo.save(url, "Agent 架构实践", "Hacker News"))

        // 空白名被拒绝；首尾空格自动折叠
        assertNull(repo.createGroup("   "))
        val g1 = repo.createGroup("  AI   工程  ")
        assertNotNull(g1)
        assertEquals("AI 工程", g1!!.name)

        // 忽略大小写判重
        assertNull(repo.createGroup("ai 工程"))

        val g2 = repo.createGroup("Android")
        assertNotNull(g2)

        // 归入分组并核对计数
        repo.setGroup(url, g1.id)
        val groups = repo.observeGroupsWithCount().first()
        assertEquals(1, groups.first { it.id == g1.id }.count)
        assertEquals(0, groups.first { it.id == g2!!.id }.count)
        assertEquals(0, repo.observeUngroupedCount().first())

        // 重命名不可与其他分组冲突，允许自身改大小写或新名
        assertFalse(repo.renameGroup(g1.id, "android"))
        assertTrue(repo.renameGroup(g1.id, "AI 架构"))
        assertEquals("AI 架构", repo.observeGroupsWithCount().first().first { it.id == g1.id }.name)

        // 删除分组：文章不删，groupId 退回 null
        repo.deleteGroup(g1.id)
        val saved = repo.observeByUrl(url).first()
        assertNotNull(saved)
        assertNull(saved!!.groupId)
        assertEquals(1, repo.observeUngroupedCount().first())
    }

    @Test
    fun `标签规范化去重、高频排序以及撤销恢复与清空语义`() = runBlocking {
        val u1 = "https://example.com/1"
        val u2 = "https://example.com/2"
        repo.save(u1, "Compose 重组优化", "Android Weekly")
        repo.save(u2, "Compose 稳定性注解", "GitHub")
        val group = repo.createGroup("Android")!!
        repo.setGroup(u1, group.id)

        // 前导 # 与空白被规范化；同文忽略大小写去重
        assertFalse(repo.addTag(u1, "  ###  "))
        assertTrue(repo.addTag(u1, "  #Compose  "))
        assertFalse(repo.addTag(u1, "compose"))
        assertTrue(repo.addTag(u1, "性能"))
        assertTrue(repo.addTag(u2, "Compose"))

        // 高频标签按使用次数倒序
        val tagCounts = repo.observeAllTagCounts().first()
        assertEquals("Compose", tagCounts.first().tag)
        assertEquals(2, tagCounts.first().count)

        // 删除单条后标签同步清理；撤销恢复连同原分组与原标签一起还原
        val snapshotEntity = repo.observeByUrl(u1).first()!!
        val snapshotTags = repo.observeTagsForUrl(u1).first()
        repo.delete(u1)
        assertNull(repo.observeByUrl(u1).first())
        assertTrue(repo.observeTagsForUrl(u1).first().isEmpty())

        repo.restore(snapshotEntity, snapshotTags)
        val restored = repo.observeByUrl(u1).first()!!
        assertEquals(group.id, restored.groupId)
        assertEquals(listOf("Compose", "性能"), repo.observeTagsForUrl(u1).first())

        // 清空收藏：清空文章与标签关联，但保留自定义分组定义
        repo.clearAll()
        assertEquals(0, repo.observeCount().first())
        assertTrue(repo.observeAllTagCounts().first().isEmpty())
        assertEquals(1, repo.observeGroupsWithCount().first().size)
    }

    @Test
    fun `updateTitle 忽略原始链接与占位标题，仅用有效真实标题更新`() = runBlocking {
        val url = "https://www.example.com/articles/compose-tips?ref=top"
        repo.save(url, "Jetpack Compose 实战笔记", "Blog")

        // 原始 URL / 去协议 URL / 仅域名 / 占位文案均不得覆写已存好的标题
        repo.updateTitle(url, url)
        repo.updateTitle(url, "example.com/articles/compose-tips")
        repo.updateTitle(url, "example.com")
        repo.updateTitle(url, "about:blank")
        repo.updateTitle(url, "网页无法打开")
        assertEquals("Jetpack Compose 实战笔记", repo.observeByUrl(url).first()!!.title)

        // 真实有效标题可正常更新
        repo.updateTitle(url, "Jetpack Compose 性能优化指南")
        assertEquals("Jetpack Compose 性能优化指南", repo.observeByUrl(url).first()!!.title)
    }

    @Test
    fun `分组标签与关键词联合全库筛选及分页准确`() = runBlocking {
        val gAi = repo.createGroup("AI")!!
        val gAndroid = repo.createGroup("Android")!!

        val u1 = "https://a.com/1"
        val u2 = "https://b.com/2"
        val u3 = "https://c.com/3"
        repo.save(u1, "Building Agents", "HN")
        repo.save(u2, "Jetpack Compose Tips", "Blog")
        repo.save(u3, "Ungrouped DeepSeek Notes", "AI HOT")

        repo.setGroup(u1, gAi.id)
        repo.setGroup(u2, gAndroid.id)
        repo.addTag(u1, "agent")
        repo.addTag(u1, "llm")
        repo.addTag(u2, "compose")
        repo.addTag(u3, "llm")

        // 指定分组筛选
        val aiList = repo.observeFilteredPage(FavoriteGroupFilter.Group(gAi.id), null, "", 20).first()
        assertEquals(listOf(u1), aiList.map { it.url })

        // 未分组筛选
        val ungrouped = repo.observeFilteredPage(FavoriteGroupFilter.Ungrouped, null, "", 20).first()
        assertEquals(listOf(u3), ungrouped.map { it.url })

        // 分组 + 标签交集筛选
        val aiLlm = repo.observeFilteredPage(FavoriteGroupFilter.Group(gAi.id), "llm", "", 20).first()
        assertEquals(listOf(u1), aiLlm.map { it.url })
        val androidLlm = repo.observeFilteredPage(FavoriteGroupFilter.Group(gAndroid.id), "llm", "", 20).first()
        assertTrue(androidLlm.isEmpty())

        // 关键词带 # 前缀可命中标签
        val byTagQuery = repo.observeFilteredPage(FavoriteGroupFilter.All, null, "#compose", 20).first()
        assertEquals(listOf(u2), byTagQuery.map { it.url })

        // 当前分组可用标签统计仅包含该分组内文章的标签
        val aiTags = repo.observeTagCountsForGroup(FavoriteGroupFilter.Group(gAi.id)).first().map { it.tag }
        assertEquals(listOf("agent", "llm"), aiTags)

        // 分页计数与窗口一致
        val page1 = repo.observeFilteredPage(FavoriteGroupFilter.All, null, "", 2).first()
        val total = repo.observeFilteredCount(FavoriteGroupFilter.All, null, "").first()
        assertEquals(2, page1.size)
        assertEquals(3, total)
    }

    @Test
    fun `MIGRATION_6_7 保留存量收藏且新表结构可正常写入`() {
        val dbName = "migration_6_7_test.db"
        context.deleteDatabase(dbName)

        // 先用原生 SQLite 建 v6 版本的 favorites 表并写入存量数据
        val rawDb: SQLiteDatabase = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        rawDb.execSQL(
            "CREATE TABLE IF NOT EXISTS `favorites` (" +
                "`url` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, " +
                "`host` TEXT NOT NULL, " +
                "`source` TEXT, " +
                "`savedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`url`))"
        )
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_favorites_savedAt` ON `favorites` (`savedAt`)")
        rawDb.execSQL(
            "INSERT INTO `favorites` (`url`, `title`, `host`, `source`, `savedAt`) " +
                "VALUES ('https://legacy.example.com/1', 'Legacy Title', 'legacy.example.com', 'HN', 1700000000000)"
        )
        rawDb.version = 6
        rawDb.close()

        // 通过 FrameworkSQLiteOpenHelper 直接触发 MIGRATION_6_7 验证 DDL 与数据完整性
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(7) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        AppDatabase.MIGRATION_6_7.migrate(db)
                    }
                })
                .build()
        )
        val migrated = helper.writableDatabase
        migrated.query("SELECT url, title, groupId FROM favorites WHERE url = 'https://legacy.example.com/1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Legacy Title", c.getString(1))
            assertTrue(c.isNull(2))
        }
        migrated.execSQL("INSERT INTO favorite_groups (id, name, createdAt) VALUES ('g1', 'AI', 100)")
        migrated.execSQL("UPDATE favorites SET groupId = 'g1' WHERE url = 'https://legacy.example.com/1'")
        migrated.execSQL("INSERT INTO favorite_tags (favoriteUrl, tag) VALUES ('https://legacy.example.com/1', 'llm')")
        migrated.query("SELECT tag FROM favorite_tags WHERE favoriteUrl = 'https://legacy.example.com/1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("llm", c.getString(0))
        }
        helper.close()
        context.deleteDatabase(dbName)
    }
}
