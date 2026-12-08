package com.peng.ainewshub.ui

import android.content.Context
import androidx.room.Room
import com.peng.ainewshub.data.db.AppDatabase
import com.peng.ainewshub.data.repo.ArticleSnapshotRepository
import com.peng.ainewshub.data.repo.BrowseHistoryRepository
import com.peng.ainewshub.data.repo.FavoritesRepository
import com.peng.ainewshub.data.repo.ReadLaterRepository
import com.peng.ainewshub.ui.webview.ReaderArticle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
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
 * 稍后读「转入收藏 → 撤销」端到端状态与快照引用计数回归测试。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ReadLaterViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private suspend fun awaitCondition(timeoutMs: Long = 3_000L, predicate: suspend () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) {
                delay(15)
            }
        }
    }

    @Test
    fun `转入收藏后撤销：原本未收藏的条目同步回滚收藏，且全程保留离线正文快照`() = runBlocking {
        val snapshotRepo = ArticleSnapshotRepository(
            snapshotDao = db.articleSnapshotDao(),
            favoriteDao = db.favoriteDao(),
            readLaterDao = db.readLaterDao()
        )
        val readLaterRepo = ReadLaterRepository(db.readLaterDao(), snapshotRepo) { null }
        val favoritesRepo = FavoritesRepository(db.favoriteDao(), snapshotRepo)
        val browseHistoryRepo = BrowseHistoryRepository(db.browseHistoryDao())
        val vm = ReadLaterViewModel(readLaterRepo, favoritesRepo, browseHistoryRepo, snapshotRepo = snapshotRepo)

        val url = "https://example.com/deep-article"
        assertTrue(readLaterRepo.add(url, "深度长文", "日报", captureInBackground = false))
        assertTrue(snapshotRepo.saveReady(url, ReaderArticle("深度长文", "", "<p>body</p>")))
        val entity = db.readLaterDao().get(url)!!

        val undoDeferred = CompletableDeferred<() -> Unit>()
        vm.moveToFavoritesWithUndo(entity) { undo -> undoDeferred.complete(undo) }
        val undoAction = withTimeout(3_000L) { undoDeferred.await() }

        // 转入后：稍后读移除、收藏新增、快照因收藏引用保留
        assertNull(db.readLaterDao().get(url))
        assertNotNull(db.favoriteDao().get(url))
        assertTrue(snapshotRepo.hasReady(url))

        // 执行撤销：稍后读原样恢复、刚写入的收藏被同步回滚，且快照全程未断链
        undoAction.invoke()
        awaitCondition { db.readLaterDao().get(url) != null && db.favoriteDao().get(url) == null }
        assertNotNull(db.readLaterDao().get(url))
        assertNull(db.favoriteDao().get(url))
        assertTrue(snapshotRepo.hasReady(url))
    }

    @Test
    fun `转入收藏后撤销：原本已在收藏中的条目撤销时不误删既有收藏`() = runBlocking {
        val snapshotRepo = ArticleSnapshotRepository(
            snapshotDao = db.articleSnapshotDao(),
            favoriteDao = db.favoriteDao(),
            readLaterDao = db.readLaterDao()
        )
        val readLaterRepo = ReadLaterRepository(db.readLaterDao(), snapshotRepo) { null }
        val favoritesRepo = FavoritesRepository(db.favoriteDao(), snapshotRepo)
        val browseHistoryRepo = BrowseHistoryRepository(db.browseHistoryDao())
        val vm = ReadLaterViewModel(readLaterRepo, favoritesRepo, browseHistoryRepo, snapshotRepo = snapshotRepo)

        val url = "https://example.com/already-fav"
        assertTrue(favoritesRepo.save(url, "既有收藏", "日报"))
        assertTrue(readLaterRepo.add(url, "既有收藏", "日报", captureInBackground = false))
        val entity = db.readLaterDao().get(url)!!

        val undoDeferred = CompletableDeferred<() -> Unit>()
        vm.moveToFavoritesWithUndo(entity) { undo -> undoDeferred.complete(undo) }
        val undoAction = withTimeout(3_000L) { undoDeferred.await() }

        assertNull(db.readLaterDao().get(url))
        assertNotNull(db.favoriteDao().get(url))

        undoAction.invoke()
        awaitCondition { db.readLaterDao().get(url) != null }
        assertNotNull(db.readLaterDao().get(url))
        assertNotNull(db.favoriteDao().get(url))
        assertFalse(favoritesRepo.save(url, "既有收藏", "日报"))
    }
}
