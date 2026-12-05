package com.peng.ainewshub.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.peng.ainewshub.data.db.ArticleSummaryEntity
import com.peng.ainewshub.data.repo.ArticleSummaryRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * AI 总结历史 ViewModel。
 *
 * 分页加载：默认展示前 [PAGE_SIZE] 条，滚动到底部递增 [visibleLimit]。
 */
class AiSummariesViewModel(
    private val repo: ArticleSummaryRepository
) : ViewModel() {

    private val _visibleLimit = MutableStateFlow(PAGE_SIZE)

    val count: StateFlow<Int> = repo.observeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val summaries: StateFlow<List<ArticleSummaryEntity>> =
        _visibleLimit.flatMapLatest { limit -> repo.observePage(limit) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hasMore: StateFlow<Boolean> =
        combine(summaries, count) { list, total -> list.size < total }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun loadMore() {
        _visibleLimit.value += PAGE_SIZE
    }

    fun delete(cleanUrl: String, lang: String) {
        viewModelScope.launch { repo.delete(cleanUrl, lang) }
    }

    fun restore(entity: ArticleSummaryEntity) {
        viewModelScope.launch { repo.restore(entity) }
    }

    fun clearAll() {
        _visibleLimit.value = PAGE_SIZE
        viewModelScope.launch { repo.clearAll() }
    }

    class Factory(private val repo: ArticleSummaryRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            AiSummariesViewModel(repo) as T
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
