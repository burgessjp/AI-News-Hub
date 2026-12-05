package com.peng.ainewshub.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.peng.ainewshub.data.db.ReadLaterEntity
import com.peng.ainewshub.data.repo.BrowseHistoryRepository
import com.peng.ainewshub.data.repo.FavoritesRepository
import com.peng.ainewshub.data.repo.ReadLaterRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 稍后读（待读队列）ViewModel。
 *
 * 组合 [ReadLaterRepository] 与 [BrowseHistoryRepository.observeReadProgress]，
 * 为每条待读文章提供未读/阅读进度状态，并支持「标为已读并移出」与「转入收藏」。
 */
class ReadLaterViewModel(
    private val readLaterRepo: ReadLaterRepository,
    private val favoritesRepo: FavoritesRepository,
    browseHistoryRepo: BrowseHistoryRepository
) : ViewModel() {

    private val _visibleLimit = MutableStateFlow(PAGE_SIZE)

    val count: StateFlow<Int> = readLaterRepo.observeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val items: StateFlow<List<ReadLaterEntity>> =
        _visibleLimit.flatMapLatest { limit -> readLaterRepo.observePage(limit) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hasMore: StateFlow<Boolean> =
        combine(items, count) { list, total -> list.size < total }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** 已读 URL → 阅读进度(0-100) 映射（url 不在 map 中表示未打开过）。 */
    val readProgress: StateFlow<Map<String, Int>> = browseHistoryRepo.observeReadProgress()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun loadMore() {
        _visibleLimit.value += PAGE_SIZE
    }

    /** 手动添加链接到稍后读队列，[onResult] 回传 true=新加入 / false=已存在。 */
    fun add(url: String, title: String, source: String?, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val added = readLaterRepo.add(url, title, source)
            onResult(added)
        }
    }

    fun remove(url: String) {
        viewModelScope.launch { readLaterRepo.delete(url) }
    }

    fun restore(entity: ReadLaterEntity) {
        viewModelScope.launch { readLaterRepo.restore(entity) }
    }

    /** 转入收藏并移出稍后读队列。 */
    fun moveToFavorites(entity: ReadLaterEntity) {
        viewModelScope.launch {
            favoritesRepo.save(entity.url, entity.title, entity.source)
            readLaterRepo.delete(entity.url)
        }
    }

    fun clearAll() {
        _visibleLimit.value = PAGE_SIZE
        viewModelScope.launch { readLaterRepo.clearAll() }
    }

    class Factory(
        private val readLaterRepo: ReadLaterRepository,
        private val favoritesRepo: FavoritesRepository,
        private val browseHistoryRepo: BrowseHistoryRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ReadLaterViewModel(readLaterRepo, favoritesRepo, browseHistoryRepo) as T
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
