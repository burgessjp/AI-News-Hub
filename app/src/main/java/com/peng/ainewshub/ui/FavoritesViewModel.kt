package com.peng.ainewshub.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.peng.ainewshub.data.db.FavoriteEntity
import com.peng.ainewshub.data.db.FavoriteGroupWithCount
import com.peng.ainewshub.data.db.FavoriteTagCount
import com.peng.ainewshub.data.repo.ArticleSnapshotRepository
import com.peng.ainewshub.data.repo.FavoriteGroupFilter
import com.peng.ainewshub.data.repo.FavoritesRepository
import com.peng.ainewshub.ui.webview.cleanShareUrl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 收藏列表展示项 —— 拼装收藏本体、所属分组名、标签列表与本地阅读存档状态。 */
data class FavoriteItemUi(
    val entity: FavoriteEntity,
    val groupName: String?,
    val tags: List<String>,
    val hasSnapshot: Boolean = false
)

/**
 * 收藏列表原子快照 —— 将筛选条件与对应查询结果打包在同一帧下发，
 * 避免切换分组/标签时先变更分组徽章显隐、数帧后列表数据才替换导致的闪烁与重排。
 */
data class FavoritesListSnapshot(
    val group: FavoriteGroupFilter = FavoriteGroupFilter.All,
    val tag: String? = null,
    val items: List<FavoriteItemUi> = emptyList(),
    val hasMore: Boolean = false
)

/**
 * 收藏屏 ViewModel —— 负责分组、标签、关键词的全库联合筛选与分页加载。
 *
 * 所有筛选条件（分组 / 标签 / 关键词）统一沉入 Room 查询，确保收藏超过首页条数时
 * 搜索与筛选结果依然准确，分页 `hasMore` 与当前筛选条件严格一致。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FavoritesViewModel(
    private val repo: FavoritesRepository,
    private val snapshotRepo: ArticleSnapshotRepository? = null
) : ViewModel() {

    private val _selectedGroup = MutableStateFlow<FavoriteGroupFilter>(FavoriteGroupFilter.All)
    val selectedGroup: StateFlow<FavoriteGroupFilter> = _selectedGroup.asStateFlow()

    private val _selectedTag = MutableStateFlow<String?>(null)
    val selectedTag: StateFlow<String?> = _selectedTag.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    /** 当前请求展示的条数上限（随 loadMore 递增，筛选条件变化时重置）。 */
    private val _visibleLimit = MutableStateFlow(PAGE_SIZE)

    /** 收藏总数（用于空态判定、清空按钮显隐与「全部」Chip 计数）。 */
    val totalCount: StateFlow<Int> = repo.observeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** 未分组收藏总数（用于「未分组」Chip 显隐与计数）。 */
    val ungroupedCount: StateFlow<Int> = repo.observeUngroupedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** 全部分组及其条数。 */
    val groups: StateFlow<List<FavoriteGroupWithCount>> = repo.observeGroupsWithCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 当前分组视图下可用的标签（按使用频次倒序）。 */
    val availableTags: StateFlow<List<FavoriteTagCount>> =
        _selectedGroup
            .flatMapLatest { groupFilter -> repo.observeTagCountsForGroup(groupFilter) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val tagsByUrl: StateFlow<Map<String, List<String>>> = repo.observeTagsByUrl()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val readySnapshotCleanUrls: StateFlow<Set<String>> =
        (snapshotRepo?.observeReadyCleanUrls() ?: flowOf(emptySet()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private data class QueryParams(
        val group: FavoriteGroupFilter,
        val tag: String?,
        val query: String,
        val limit: Int
    )

    private val queryParams = combine(_selectedGroup, _selectedTag, _searchQuery, _visibleLimit) { g, t, q, l ->
        QueryParams(group = g, tag = t, query = q, limit = l)
    }

    /** 当前窗口的收藏列表原子快照（筛选条件、拼装后的列表项与分页标志同一帧下发）。 */
    val listSnapshot: StateFlow<FavoritesListSnapshot> =
        queryParams
            .flatMapLatest { p ->
                combine(
                    repo.observeFilteredPage(
                        groupFilter = p.group,
                        tag = p.tag,
                        query = p.query,
                        limit = p.limit
                    ),
                    repo.observeFilteredCount(
                        groupFilter = p.group,
                        tag = p.tag,
                        query = p.query
                    ),
                    groups,
                    tagsByUrl,
                    readySnapshotCleanUrls
                ) { entities, total, groupList, tagMap, readyUrls ->
                    val groupNameMap = groupList.associate { it.id to it.name }
                    val uiItems = entities.map { entity ->
                        FavoriteItemUi(
                            entity = entity,
                            groupName = entity.groupId?.let { groupNameMap[it] },
                            tags = tagMap[entity.url].orEmpty(),
                            hasSnapshot = cleanShareUrl(entity.url) in readyUrls
                        )
                    }
                    FavoritesListSnapshot(
                        group = p.group,
                        tag = p.tag,
                        items = uiItems,
                        hasMore = entities.size < total
                    )
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FavoritesListSnapshot())

    init {
        // 分组被删或未分组归零时自动退回「全部」，避免停留在无效筛选态
        viewModelScope.launch {
            combine(groups, ungroupedCount) { g, u -> g to u }.collect { (groupList, ungrouped) ->
                when (val cur = _selectedGroup.value) {
                    FavoriteGroupFilter.All -> Unit
                    FavoriteGroupFilter.Ungrouped -> {
                        if (ungrouped == 0 || groupList.isEmpty()) {
                            _selectedGroup.value = FavoriteGroupFilter.All
                            _selectedTag.value = null
                        }
                    }
                    is FavoriteGroupFilter.Group -> {
                        if (groupList.none { it.id == cur.groupId }) {
                            _selectedGroup.value = FavoriteGroupFilter.All
                            _selectedTag.value = null
                        }
                    }
                }
            }
        }
        // 当前选中的标签被全部移除时自动清除选中态
        viewModelScope.launch {
            availableTags.collect { tagCounts ->
                val curTag = _selectedTag.value ?: return@collect
                if (tagCounts.none { it.tag == curTag }) {
                    _selectedTag.value = null
                }
            }
        }
    }

    fun selectGroup(filter: FavoriteGroupFilter) {
        if (_selectedGroup.value == filter) return
        _selectedGroup.value = filter
        _selectedTag.value = null
        _visibleLimit.value = PAGE_SIZE
    }

    fun toggleTag(tag: String) {
        _selectedTag.value = if (_selectedTag.value == tag) null else tag
        _visibleLimit.value = PAGE_SIZE
    }

    fun setSearchQuery(query: String) {
        if (_searchQuery.value == query) return
        _searchQuery.value = query
        _visibleLimit.value = PAGE_SIZE
    }

    fun loadMore() {
        _visibleLimit.value += PAGE_SIZE
    }

    fun delete(url: String) {
        viewModelScope.launch { repo.delete(url) }
    }

    /** 删除单条收藏并同步清理无引用存档，同时暂存快照供「撤销」时原样还原。 */
    fun deleteWithUndo(item: FavoriteItemUi, onDeleted: (undo: () -> Unit) -> Unit) {
        viewModelScope.launch {
            val prevSnapshot = snapshotRepo?.getSnapshotForUndo(item.entity.url)
            repo.delete(item.entity.url)
            onDeleted {
                viewModelScope.launch {
                    repo.restore(item.entity, item.tags)
                    snapshotRepo?.restoreFromUndo(item.entity.url, prevSnapshot)
                }
            }
        }
    }

    /** 撤销删除：原样恢复实体（含原 groupId / savedAt）与原标签。 */
    fun restore(item: FavoriteItemUi) {
        viewModelScope.launch { repo.restore(item.entity, item.tags) }
    }

    fun clearAll() {
        _selectedGroup.value = FavoriteGroupFilter.All
        _selectedTag.value = null
        _searchQuery.value = ""
        _visibleLimit.value = PAGE_SIZE
        viewModelScope.launch { repo.clearAll() }
    }

    suspend fun createGroup(rawName: String): Boolean = repo.createGroup(rawName) != null

    suspend fun renameGroup(groupId: String, rawName: String): Boolean =
        repo.renameGroup(groupId, rawName)

    fun deleteGroup(groupId: String) {
        viewModelScope.launch { repo.deleteGroup(groupId) }
    }

    /** Factory:把 MainActivity 构造的 Repository 注入 VM。 */
    class Factory(
        private val repo: FavoritesRepository,
        private val snapshotRepo: ArticleSnapshotRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            FavoritesViewModel(repo, snapshotRepo) as T
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
