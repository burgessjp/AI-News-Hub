package com.peng.ainewshub.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * 收藏、分组与标签数据访问。
 *
 * - 所有收藏列表按 [FavoriteEntity.savedAt] 倒序，保证最近收藏在最前。
 * - 删除收藏 / 清空收藏 / 撤销恢复通过 `@Transaction` 显式同步维护 `favorite_tags`，
 *   避免依赖 SQLite CASCADE 与 REPLACE 语义冲突。
 */
@Dao
interface FavoriteDao {

    // ===== 收藏基础查询与写入 =====

    /** 全量分页列表（按收藏时间倒序），取前 [limit] 条。 */
    @Query("SELECT * FROM favorites ORDER BY savedAt DESC LIMIT :limit")
    fun observePage(limit: Int): Flow<List<FavoriteEntity>>

    /**
     * 按分组 + 标签 + 关键词联合筛选的分页查询（全库命中，按收藏时间倒序）。
     *
     * @param groupMode 0 = 全部，1 = 仅未分组（groupId IS NULL），2 = 指定 [groupId]
     * @param groupId 当 [groupMode] == 2 时生效的分组 ID
     * @param tag 可选标签精确筛选（null 表示不限）
     * @param query 已 trim + lowercase 的关键词（空串表示不限），匹配标题 / host / 来源 / 标签
     */
    @Query(
        """
        SELECT f.* FROM favorites f
        WHERE (
            :groupMode = 0
            OR (:groupMode = 1 AND f.groupId IS NULL)
            OR (:groupMode = 2 AND f.groupId = :groupId)
        )
        AND (
            :tag IS NULL
            OR EXISTS (
                SELECT 1 FROM favorite_tags t
                WHERE t.favoriteUrl = f.url AND t.tag = :tag
            )
        )
        AND (
            :query = ''
            OR LOWER(f.title) LIKE '%' || :query || '%'
            OR LOWER(f.host) LIKE '%' || :query || '%'
            OR LOWER(COALESCE(f.source, '')) LIKE '%' || :query || '%'
            OR EXISTS (
                SELECT 1 FROM favorite_tags t
                WHERE t.favoriteUrl = f.url AND LOWER(t.tag) LIKE '%' || :query || '%'
            )
        )
        ORDER BY f.savedAt DESC
        LIMIT :limit
        """
    )
    fun observeFilteredPage(
        groupMode: Int,
        groupId: String?,
        tag: String?,
        query: String,
        limit: Int
    ): Flow<List<FavoriteEntity>>

    /** 与 [observeFilteredPage] 同条件的总条数（用于 hasMore 分页判断）。 */
    @Query(
        """
        SELECT COUNT(*) FROM favorites f
        WHERE (
            :groupMode = 0
            OR (:groupMode = 1 AND f.groupId IS NULL)
            OR (:groupMode = 2 AND f.groupId = :groupId)
        )
        AND (
            :tag IS NULL
            OR EXISTS (
                SELECT 1 FROM favorite_tags t
                WHERE t.favoriteUrl = f.url AND t.tag = :tag
            )
        )
        AND (
            :query = ''
            OR LOWER(f.title) LIKE '%' || :query || '%'
            OR LOWER(f.host) LIKE '%' || :query || '%'
            OR LOWER(COALESCE(f.source, '')) LIKE '%' || :query || '%'
            OR EXISTS (
                SELECT 1 FROM favorite_tags t
                WHERE t.favoriteUrl = f.url AND LOWER(t.tag) LIKE '%' || :query || '%'
            )
        )
        """
    )
    fun observeFilteredCount(
        groupMode: Int,
        groupId: String?,
        tag: String?,
        query: String
    ): Flow<Int>

    /** 观察单条（WebView 星标状态跟随当前 URL）。 */
    @Query("SELECT * FROM favorites WHERE url = :url LIMIT 1")
    fun observeByUrl(url: String): Flow<FavoriteEntity?>

    /** 取单条（toggle / 幂等写入前判存在）。 */
    @Query("SELECT * FROM favorites WHERE url = :url LIMIT 1")
    suspend fun get(url: String): FavoriteEntity?

    /** 读取同域名下所有收藏 URL（供阅读存档判断同文异参引用）。 */
    @Query("SELECT url FROM favorites WHERE host = :host")
    suspend fun getUrlsByHost(host: String): List<String>

    /** 读取全部收藏 URL（供清空或孤儿存档清理比对）。 */
    @Query("SELECT url FROM favorites")
    suspend fun getAllUrls(): List<String>

    /** 一次性读取全部收藏记录（按收藏时间倒序，供数据备份导出与导入合并使用）。 */
    @Query("SELECT * FROM favorites ORDER BY savedAt DESC")
    suspend fun getAll(): List<FavoriteEntity>

    /** 一次性读取全部标签关联行（供数据备份导出与导入合并使用）。 */
    @Query("SELECT * FROM favorite_tags ORDER BY favoriteUrl ASC, tag ASC")
    suspend fun getAllTags(): List<FavoriteTagEntity>

    /** 插入或整体替换（主键冲突时 REPLACE）。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FavoriteEntity)

    /** 删除单条收藏记录。 */
    @Query("DELETE FROM favorites WHERE url = :url")
    suspend fun delete(url: String)

    /** 清空全部收藏记录。 */
    @Query("DELETE FROM favorites")
    suspend fun clearAll()

    /** 回写真实标题（WebView 加载完成后同步更新已收藏条目）。 */
    @Query("UPDATE favorites SET title = :title WHERE url = :url")
    suspend fun updateTitle(url: String, title: String)

    /** 更新单条收藏的所属分组（null = 移回未分组）。 */
    @Query("UPDATE favorites SET groupId = :groupId WHERE url = :url")
    suspend fun updateGroup(url: String, groupId: String?)

    /** 收藏总数（顶栏清空按钮显隐 / 全部计数）。 */
    @Query("SELECT COUNT(*) FROM favorites")
    fun observeCount(): Flow<Int>

    /** 未分组收藏总数（用于「未分组」Chip 显隐与计数）。 */
    @Query("SELECT COUNT(*) FROM favorites WHERE groupId IS NULL")
    fun observeUngroupedCount(): Flow<Int>

    // ===== 分组 CRUD =====

    /** 观察全部分组及其收藏计数（按创建时间升序）。 */
    @Query(
        """
        SELECT g.id, g.name, g.createdAt, COUNT(f.url) AS count
        FROM favorite_groups g
        LEFT JOIN favorites f ON f.groupId = g.id
        GROUP BY g.id
        ORDER BY g.createdAt ASC
        """
    )
    fun observeGroupsWithCount(): Flow<List<FavoriteGroupWithCount>>

    /** 读取全部分组（用于不区分大小写的重名校验）。 */
    @Query("SELECT * FROM favorite_groups ORDER BY createdAt ASC")
    suspend fun getGroups(): List<FavoriteGroupEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertGroup(group: FavoriteGroupEntity)

    @Query("UPDATE favorite_groups SET name = :name WHERE id = :groupId")
    suspend fun renameGroup(groupId: String, name: String)

    @Query("UPDATE favorites SET groupId = NULL WHERE groupId = :groupId")
    suspend fun clearGroupFromFavorites(groupId: String)

    @Query("DELETE FROM favorite_groups WHERE id = :groupId")
    suspend fun deleteGroup(groupId: String)

    /** 原子删除分组：组内文章退回未分组，不删除文章本身。 */
    @Transaction
    suspend fun deleteGroupAndUnassign(groupId: String) {
        clearGroupFromFavorites(groupId)
        deleteGroup(groupId)
    }

    // ===== 标签 CRUD =====

    /** 观察全部标签关联行（供列表一次性拼装各条收藏的标签，免 N+1 查询）。 */
    @Query("SELECT * FROM favorite_tags ORDER BY tag ASC")
    fun observeAllTagEntries(): Flow<List<FavoriteTagEntity>>

    /** 观察单条收藏的标签列表（供归类弹层实时刷新）。 */
    @Query("SELECT tag FROM favorite_tags WHERE favoriteUrl = :url ORDER BY tag ASC")
    fun observeTagsForUrl(url: String): Flow<List<String>>

    /** 读取单条收藏的标签列表（用于不区分大小写去重 / 删除前快照）。 */
    @Query("SELECT tag FROM favorite_tags WHERE favoriteUrl = :url ORDER BY tag ASC")
    suspend fun getTagsForUrl(url: String): List<String>

    /** 全局高频标签（按使用次数倒序，供归类弹层快捷复用）。 */
    @Query(
        """
        SELECT tag, COUNT(*) AS count
        FROM favorite_tags
        GROUP BY tag
        ORDER BY count DESC, tag ASC
        """
    )
    fun observeAllTagCounts(): Flow<List<FavoriteTagCount>>

    /**
     * 当前分组视图下存在的所有标签及频次（供收藏页标签筛选条按需展示）。
     *
     * @param groupMode 0 = 全部，1 = 未分组，2 = 指定 [groupId]
     */
    @Query(
        """
        SELECT t.tag, COUNT(*) AS count
        FROM favorite_tags t
        INNER JOIN favorites f ON f.url = t.favoriteUrl
        WHERE (
            :groupMode = 0
            OR (:groupMode = 1 AND f.groupId IS NULL)
            OR (:groupMode = 2 AND f.groupId = :groupId)
        )
        GROUP BY t.tag
        ORDER BY count DESC, t.tag ASC
        """
    )
    fun observeTagCountsForGroup(groupMode: Int, groupId: String?): Flow<List<FavoriteTagCount>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTag(tag: FavoriteTagEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTags(tags: List<FavoriteTagEntity>)

    @Query("DELETE FROM favorite_tags WHERE favoriteUrl = :url AND tag = :tag")
    suspend fun deleteTag(url: String, tag: String)

    @Query("DELETE FROM favorite_tags WHERE favoriteUrl = :url")
    suspend fun deleteTagsForUrl(url: String)

    @Query("DELETE FROM favorite_tags")
    suspend fun clearAllTags()

    // ===== 原子组合写操作 =====

    /** 原子删除单条收藏及其关联标签。 */
    @Transaction
    suspend fun deleteFavoriteWithTags(url: String) {
        deleteTagsForUrl(url)
        delete(url)
    }

    /** 原子清空全部收藏与标签关联（保留自定义分组定义）。 */
    @Transaction
    suspend fun clearFavoritesAndTags() {
        clearAllTags()
        clearAll()
    }

    /** 原子恢复单条收藏及其标签（撤销删除用）。 */
    @Transaction
    suspend fun restoreFavoriteWithTags(entity: FavoriteEntity, tags: List<String>) {
        upsert(entity)
        if (tags.isNotEmpty()) {
            insertTags(tags.map { FavoriteTagEntity(entity.url, it) })
        }
    }
}
