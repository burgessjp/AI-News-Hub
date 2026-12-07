package com.peng.ainewshub.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 阅读模式正文快照数据访问。
 *
 * 性能铁律：列表标记订阅、存在性检查、队列调度与孤儿清理一律只投影主键/元数据列，
 * 绝不批量读取 [ArticleSnapshotEntity.contentHtml]；仅单篇打开时经 [getReady] / [get] 按主键点查。
 */
@Dao
interface ArticleSnapshotDao {

    /** 观察全部已就绪存档的 [ArticleSnapshotEntity.cleanUrl] 列表（供收藏/稍后读列表绑定存档标记）。 */
    @Query("SELECT cleanUrl FROM article_snapshots WHERE status = 1")
    fun observeReadyCleanUrls(): Flow<List<String>>

    /** 观察指定 [cleanUrl] 是否已有就绪存档。 */
    @Query("SELECT EXISTS(SELECT 1 FROM article_snapshots WHERE cleanUrl = :cleanUrl AND status = 1)")
    fun observeHasReady(cleanUrl: String): Flow<Boolean>

    /** 判断指定 [cleanUrl] 是否已有就绪存档（不加载 contentHtml）。 */
    @Query("SELECT EXISTS(SELECT 1 FROM article_snapshots WHERE cleanUrl = :cleanUrl AND status = 1)")
    suspend fun hasReady(cleanUrl: String): Boolean

    /** 读取单条快照轻量元数据（不加载 contentHtml）。 */
    @Query("SELECT cleanUrl, url, status, attemptCount, updatedAt FROM article_snapshots WHERE cleanUrl = :cleanUrl LIMIT 1")
    suspend fun getMeta(cleanUrl: String): ArticleSnapshotMeta?

    /** 读取单条已就绪快照（含完整 contentHtml，供阅读模式渲染与 AI 总结使用）。 */
    @Query("SELECT * FROM article_snapshots WHERE cleanUrl = :cleanUrl AND status = 1 LIMIT 1")
    suspend fun getReady(cleanUrl: String): ArticleSnapshotEntity?

    /** 读取单条完整记录（供删除前暂存以支持 Undo 撤销恢复）。 */
    @Query("SELECT * FROM article_snapshots WHERE cleanUrl = :cleanUrl LIMIT 1")
    suspend fun get(cleanUrl: String): ArticleSnapshotEntity?

    /** 取待后台抓取队列（按更新时间升序，不加载 contentHtml）。 */
    @Query(
        """
        SELECT cleanUrl, url, status, attemptCount, updatedAt
        FROM article_snapshots
        WHERE status = 0 AND attemptCount < :maxAttempts
        ORDER BY updatedAt ASC
        LIMIT :limit
        """
    )
    suspend fun getPendingMetas(maxAttempts: Int, limit: Int): List<ArticleSnapshotMeta>

    /** 读取全表所有 cleanUrl（供孤儿清理比对，不加载 contentHtml）。 */
    @Query("SELECT cleanUrl FROM article_snapshots")
    suspend fun getAllCleanUrls(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ArticleSnapshotEntity)

    @Query("DELETE FROM article_snapshots WHERE cleanUrl = :cleanUrl")
    suspend fun deleteByCleanUrl(cleanUrl: String): Int

    @Query("DELETE FROM article_snapshots WHERE cleanUrl IN (:cleanUrls)")
    suspend fun deleteByCleanUrls(cleanUrls: List<String>): Int
}
