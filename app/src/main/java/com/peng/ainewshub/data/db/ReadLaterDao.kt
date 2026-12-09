package com.peng.ainewshub.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 稍后读数据访问。
 *
 * 按 [ReadLaterEntity.addedAt] 倒序，最近加入的待读文章在最前。
 */
@Dao
interface ReadLaterDao {

    /** 分页列表（按加入时间倒序），取前 [limit] 条。 */
    @Query("SELECT * FROM read_later ORDER BY addedAt DESC LIMIT :limit")
    fun observePage(limit: Int): Flow<List<ReadLaterEntity>>

    /** 观察单条（WebView 更多菜单开关状态跟随当前 URL）。 */
    @Query("SELECT * FROM read_later WHERE url = :url LIMIT 1")
    fun observeByUrl(url: String): Flow<ReadLaterEntity?>

    /** 取单条（add / toggle 前判存在）。 */
    @Query("SELECT * FROM read_later WHERE url = :url LIMIT 1")
    suspend fun get(url: String): ReadLaterEntity?

    /** 读取同域名下所有稍后读 URL（供阅读存档判断同文异参引用）。 */
    @Query("SELECT url FROM read_later WHERE host = :host")
    suspend fun getUrlsByHost(host: String): List<String>

    /** 读取同域名下所有稍后读条目（供追踪参数清洗后的去重与标题回写匹配）。 */
    @Query("SELECT * FROM read_later WHERE host = :host")
    suspend fun getByHost(host: String): List<ReadLaterEntity>

    /** 观察给定域名集合内的稍后读条目（供 WebView 兼容重定向与追踪参数实时感知队列状态）。 */
    @Query("SELECT * FROM read_later WHERE host IN (:hosts)")
    fun observeByHosts(hosts: List<String>): Flow<List<ReadLaterEntity>>

    /** 读取全部稍后读 URL（供清空或孤儿存档清理比对）。 */
    @Query("SELECT url FROM read_later")
    suspend fun getAllUrls(): List<String>

    /** 一次性读取全部稍后读条目（按加入时间倒序，供数据备份导出与导入合并使用）。 */
    @Query("SELECT * FROM read_later ORDER BY addedAt DESC")
    suspend fun getAll(): List<ReadLaterEntity>

    /** 插入或整体替换。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ReadLaterEntity)

    /** 删除单条（标记已读移出 / 左滑移出）。 */
    @Query("DELETE FROM read_later WHERE url = :url")
    suspend fun delete(url: String)

    /** 清空全部。 */
    @Query("DELETE FROM read_later")
    suspend fun clearAll()

    /** 回写真实标题（WebView 加载完成后同步更新）。 */
    @Query("UPDATE read_later SET title = :title WHERE url = :url")
    suspend fun updateTitle(url: String, title: String)

    /** 稍后读总数流（更多页徽标 / 清空按钮显隐 / hasMore 判断）。 */
    @Query("SELECT COUNT(*) FROM read_later")
    fun observeCount(): Flow<Int>
}
