package com.peng.ainewshub.data.repo

import com.peng.ainewshub.data.db.FavoriteDao
import com.peng.ainewshub.data.db.FavoriteEntity
import com.peng.ainewshub.data.db.FavoriteGroupEntity
import com.peng.ainewshub.data.db.FavoriteGroupWithCount
import com.peng.ainewshub.data.db.FavoriteTagCount
import com.peng.ainewshub.data.db.FavoriteTagEntity
import com.peng.ainewshub.data.net.WebTitleFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/** 收藏分组筛选模式（与 [FavoriteDao] 的 groupMode 参数对齐）。 */
sealed interface FavoriteGroupFilter {
    data object All : FavoriteGroupFilter
    data object Ungrouped : FavoriteGroupFilter
    data class Group(val groupId: String) : FavoriteGroupFilter
}

/**
 * 收藏仓库 —— 对 [FavoriteDao] 的封装，负责收藏、单层分组与扁平标签的领域逻辑：
 *  - URL 合法性校验与域名解析；
 *  - toggle / 幂等收藏语义；
 *  - 分组名与标签名的规范化、长度裁剪与忽略大小写判重；
 *  - 删除 / 清空 / 撤销恢复与标签关联表的原子一致性。
 */
class FavoritesRepository(
    private val dao: FavoriteDao,
    private val snapshotRepo: ArticleSnapshotRepository? = null
) {

    /** 全量分页收藏（时间倒序），取前 [limit] 条。 */
    fun observePage(limit: Int): Flow<List<FavoriteEntity>> = dao.observePage(limit)

    /** 按分组 + 标签 + 关键词联合筛选的分页收藏。 */
    fun observeFilteredPage(
        groupFilter: FavoriteGroupFilter,
        tag: String?,
        query: String,
        limit: Int
    ): Flow<List<FavoriteEntity>> {
        val (mode, gid) = groupFilter.toSqlParams()
        return dao.observeFilteredPage(
            groupMode = mode,
            groupId = gid,
            tag = tag,
            query = normalizeSearchQuery(query),
            limit = limit
        )
    }

    /** 与 [observeFilteredPage] 同条件的总条数。 */
    fun observeFilteredCount(
        groupFilter: FavoriteGroupFilter,
        tag: String?,
        query: String
    ): Flow<Int> {
        val (mode, gid) = groupFilter.toSqlParams()
        return dao.observeFilteredCount(
            groupMode = mode,
            groupId = gid,
            tag = tag,
            query = normalizeSearchQuery(query)
        )
    }

    /** 观察某 URL 是否已收藏（WebView 星标状态）。 */
    fun observeByUrl(url: String): Flow<FavoriteEntity?> = dao.observeByUrl(url)

    /**
     * 切换收藏状态。
     *
     * @return true = 本次为收藏；false = 本次为取消收藏（或 URL 不可收藏被丢弃）
     */
    suspend fun toggle(
        url: String,
        title: String,
        source: String?,
        captureInBackground: Boolean = false
    ): Boolean {
        if (!isRecordable(url)) return false
        return if (dao.get(url) != null) {
            dao.deleteFavoriteWithTags(url)
            snapshotRepo?.onItemRemoved(url)
            false
        } else {
            dao.upsert(
                FavoriteEntity(
                    url = url,
                    title = title.ifBlank { url },
                    host = hostOf(url),
                    source = source,
                    savedAt = System.currentTimeMillis()
                )
            )
            if (captureInBackground) {
                snapshotRepo?.enqueueCapture(url)
            }
            true
        }
    }

    /**
     * 幂等收藏（仅新增，不取消）：供外部链接与稍后读「转入收藏」调用，
     * 避免已收藏的链接被误删。
     *
     * @return true = 本次新加入收藏；false = 已在收藏中（或 URL 不可收藏）
     */
    suspend fun save(url: String, title: String, source: String?): Boolean {
        if (!isRecordable(url)) return false
        if (dao.get(url) != null) return false
        dao.upsert(
            FavoriteEntity(
                url = url,
                title = title.ifBlank { url },
                host = hostOf(url),
                source = source,
                savedAt = System.currentTimeMillis()
            )
        )
        return true
    }

    /** 删除单条收藏及其关联标签，并在无稍后读引用时同步删除正文存档。 */
    suspend fun delete(url: String) {
        dao.deleteFavoriteWithTags(url)
        snapshotRepo?.onItemRemoved(url)
    }

    /**
     * 原样恢复一条记录及其原标签（撤销删除用），保留原 savedAt 与 groupId。
     */
    suspend fun restore(entity: FavoriteEntity, tags: List<String> = emptyList()) {
        dao.restoreFavoriteWithTags(entity, tags)
    }

    /** 清空全部收藏与标签关联（保留自定义分组定义），并清理无引用正文存档与回收空间。 */
    suspend fun clearAll() {
        dao.clearFavoritesAndTags()
        snapshotRepo?.pruneUnreferenced(vacuumIfDeleted = true)
    }

    /** 回写真实标题；未收藏该 URL 或标题为原始链接/占位文案时静默跳过。 */
    suspend fun updateTitle(url: String, title: String) {
        val trimmed = title.trim()
        if (!WebTitleFilter.isUsableWebTitle(trimmed, url)) return
        dao.updateTitle(url, trimmed)
    }

    /** 收藏总数流。 */
    fun observeCount(): Flow<Int> = dao.observeCount()

    /** 未分组收藏总数流。 */
    fun observeUngroupedCount(): Flow<Int> = dao.observeUngroupedCount()

    // ===== 分组管理 =====

    /** 观察全部分组及其收藏条数。 */
    fun observeGroupsWithCount(): Flow<List<FavoriteGroupWithCount>> = dao.observeGroupsWithCount()

    /**
     * 新建分组：规范化名称后忽略大小写判重，空串或重名返回 null。
     */
    suspend fun createGroup(rawName: String): FavoriteGroupEntity? {
        val name = normalizeGroupName(rawName)
        if (name.isEmpty()) return null
        val exists = dao.getGroups().any { it.name.equals(name, ignoreCase = true) }
        if (exists) return null
        val entity = FavoriteGroupEntity(
            id = UUID.randomUUID().toString(),
            name = name,
            createdAt = System.currentTimeMillis()
        )
        dao.insertGroup(entity)
        return entity
    }

    /**
     * 重命名分组：规范化名称后忽略大小写判重（排除自身），空串或与其他分组重名返回 false。
     */
    suspend fun renameGroup(groupId: String, rawName: String): Boolean {
        val name = normalizeGroupName(rawName)
        if (name.isEmpty()) return false
        val conflict = dao.getGroups().any { it.id != groupId && it.name.equals(name, ignoreCase = true) }
        if (conflict) return false
        dao.renameGroup(groupId, name)
        return true
    }

    /** 删除分组（组内文章退回未分组，文章本身保留）。 */
    suspend fun deleteGroup(groupId: String) = dao.deleteGroupAndUnassign(groupId)

    /** 设置单条收藏的所属分组（null 表示移回未分组）。 */
    suspend fun setGroup(url: String, groupId: String?) = dao.updateGroup(url, groupId)

    // ===== 标签管理 =====

    /** 观察全部标签映射 `url -> List<tag>`，供列表一次性绑定。 */
    fun observeTagsByUrl(): Flow<Map<String, List<String>>> =
        dao.observeAllTagEntries().map { entries ->
            entries.groupBy(
                keySelector = { it.favoriteUrl },
                valueTransform = { it.tag }
            )
        }

    /** 观察单条收藏的标签列表。 */
    fun observeTagsForUrl(url: String): Flow<List<String>> = dao.observeTagsForUrl(url)

    /** 观察全局高频标签（归类弹层推荐用）。 */
    fun observeAllTagCounts(): Flow<List<FavoriteTagCount>> = dao.observeAllTagCounts()

    /** 观察当前分组视图下存在的标签及频次（收藏页筛选条用）。 */
    fun observeTagCountsForGroup(groupFilter: FavoriteGroupFilter): Flow<List<FavoriteTagCount>> {
        val (mode, gid) = groupFilter.toSqlParams()
        return dao.observeTagCountsForGroup(mode, gid)
    }

    /**
     * 为单条收藏添加一个标签：去首尾空格、去前导 `#`、忽略大小写去重。
     *
     * @return true = 本次新增；false = 空串或该收藏已存在同名标签
     */
    suspend fun addTag(url: String, rawTag: String): Boolean {
        val tag = normalizeTag(rawTag)
        if (tag.isEmpty()) return false
        val existing = dao.getTagsForUrl(url)
        if (existing.any { it.equals(tag, ignoreCase = true) }) return false
        dao.insertTag(FavoriteTagEntity(favoriteUrl = url, tag = tag))
        return true
    }

    /** 移除单条收藏的指定标签。 */
    suspend fun removeTag(url: String, tag: String) = dao.deleteTag(url, tag)

    companion object {
        const val MAX_NAME_LENGTH = 24

        /** 规范化分组名：去首尾空白、折叠连续空白并裁剪长度。 */
        fun normalizeGroupName(raw: String): String =
            raw.trim().replace(Regex("\\s+"), " ").take(MAX_NAME_LENGTH)

        /** 规范化标签名：去首尾空白、剥离前导 `#`、折叠连续空白并裁剪长度。 */
        fun normalizeTag(raw: String): String =
            raw.trim().trimStart('#').trim().replace(Regex("\\s+"), " ").take(MAX_NAME_LENGTH)

        /** 规范化搜索词：去首尾空白、剥离前导 `#` 并转小写（支持 `#compose` 与 `compose`）。 */
        fun normalizeSearchQuery(raw: String): String =
            raw.trim().trimStart('#').trim().lowercase()
    }
}

private fun FavoriteGroupFilter.toSqlParams(): Pair<Int, String?> = when (this) {
    FavoriteGroupFilter.All -> 0 to null
    FavoriteGroupFilter.Ungrouped -> 1 to null
    is FavoriteGroupFilter.Group -> 2 to groupId
}
