package com.peng.ainewshub.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.peng.ainewshub.data.db.ArticleSummaryEntity
import com.peng.ainewshub.data.db.ReadLaterEntity
import com.peng.ainewshub.data.repo.ArticleSnapshotRepository
import com.peng.ainewshub.data.repo.ArticleSummaryRepository
import com.peng.ainewshub.data.repo.BrowseHistoryRepository
import com.peng.ainewshub.data.repo.FavoritesRepository
import com.peng.ainewshub.data.repo.ReadLaterRepository
import com.peng.ainewshub.ui.webview.cleanShareUrl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone

/** 稍后读时间分组档位：今天 / 昨天 / 近 7 天 / 更早。 */
enum class ReadLaterTimeBucket {
    TODAY,
    YESTERDAY,
    LAST_7_DAYS,
    EARLIER
}

/** 计算给定入队时间 [addedAtMs] 相对于 [nowMs] 所属的时间分组（按自然日零点切分）。 */
fun bucketOfReadLater(
    addedAtMs: Long,
    nowMs: Long,
    timeZone: TimeZone = TimeZone.getDefault()
): ReadLaterTimeBucket {
    val cal = Calendar.getInstance(timeZone).apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val todayStart = cal.timeInMillis
    cal.add(Calendar.DAY_OF_YEAR, -1)
    val yesterdayStart = cal.timeInMillis
    cal.add(Calendar.DAY_OF_YEAR, -5) // 含今天在内共 7 天
    val last7DaysStart = cal.timeInMillis
    return when {
        addedAtMs >= todayStart -> ReadLaterTimeBucket.TODAY
        addedAtMs >= yesterdayStart -> ReadLaterTimeBucket.YESTERDAY
        addedAtMs >= last7DaysStart -> ReadLaterTimeBucket.LAST_7_DAYS
        else -> ReadLaterTimeBucket.EARLIER
    }
}

/**
 * 将稍后读列表按时间桶分组，保持各组内原有顺序并跳过空分组。
 */
fun groupReadLaterByTime(
    items: List<ReadLaterEntity>,
    nowMs: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getDefault()
): List<Pair<ReadLaterTimeBucket, List<ReadLaterEntity>>> {
    if (items.isEmpty()) return emptyList()
    val grouped = LinkedHashMap<ReadLaterTimeBucket, MutableList<ReadLaterEntity>>()
    for (item in items) {
        val bucket = bucketOfReadLater(item.addedAt, nowMs, timeZone)
        grouped.getOrPut(bucket) { mutableListOf() }.add(item)
    }
    return ReadLaterTimeBucket.entries.mapNotNull { bucket ->
        grouped[bucket]?.let { bucket to it }
    }
}

/**
 * 将原始 `url -> progress` 映射按 [cleanShareUrl] 折叠为归一化进度索引，
 * 同一文章存在多条带不同追踪参数的历史记录时取最高阅读进度。
 */
internal fun indexReadProgressByCleanUrl(rawProgress: Map<String, Int>): Map<String, Int> {
    if (rawProgress.isEmpty()) return emptyMap()
    val result = HashMap<String, Int>(rawProgress.size)
    for ((url, progress) in rawProgress) {
        val clean = cleanShareUrl(url)
        if (clean.isEmpty()) continue
        val prev = result[clean]
        if (prev == null || progress > prev) {
            result[clean] = progress
        }
    }
    return result
}

/**
 * 解析单条稍后读文章的访问态与阅读进度：优先精确匹配原始 URL，未命中时回退至
 * 清洗追踪参数后的归一化索引，兼容外部分享带 `utm_*` 与信息流干净链接的联动。
 *
 * @return `visited` to `progress`（未打开过返回 `false to 0`）
 */
internal fun lookupReadLaterProgress(
    url: String,
    exactProgress: Map<String, Int>,
    cleanProgress: Map<String, Int>
): Pair<Boolean, Int> {
    val exact = exactProgress[url]
    if (exact != null) return true to exact
    val clean = cleanShareUrl(url)
    val byClean = if (clean.isNotEmpty()) cleanProgress[clean] else null
    return if (byClean != null) true to byClean else false to 0
}

/**
 * 稍后读（待读队列）ViewModel。
 *
 * 组合 [ReadLaterRepository]、[BrowseHistoryRepository.observeReadProgress] 与
 * [ArticleSummaryRepository.observeAll]，为每条待读文章提供未读/阅读进度与 AI 总结状态，
 * 并支持「标为已读并移出」与「转入收藏」。
 */
class ReadLaterViewModel(
    private val readLaterRepo: ReadLaterRepository,
    private val favoritesRepo: FavoritesRepository,
    browseHistoryRepo: BrowseHistoryRepository,
    articleSummaryRepo: ArticleSummaryRepository? = null,
    private val snapshotRepo: ArticleSnapshotRepository? = null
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

    /** 清洗追踪参数后的 cleanUrl → 最高阅读进度映射，兼容带参分享与信息流链接联动。 */
    val readProgressByCleanUrl: StateFlow<Map<String, Int>> = readProgress
        .map(::indexReadProgressByCleanUrl)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** cleanUrl → 最新 AI 总结映射（列表按 generatedAt DESC 排列，首个即最新）。 */
    val summariesByCleanUrl: StateFlow<Map<String, ArticleSummaryEntity>> =
        (articleSummaryRepo?.observeAll() ?: flowOf(emptyList()))
            .map { list ->
                val map = LinkedHashMap<String, ArticleSummaryEntity>(list.size)
                for (entity in list) {
                    map.putIfAbsent(entity.cleanUrl, entity)
                }
                map
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** 已完成本地阅读模式存档的 cleanUrl 集合。 */
    val savedSnapshotCleanUrls: StateFlow<Set<String>> =
        (snapshotRepo?.observeReadyCleanUrls() ?: flowOf(emptySet()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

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

    /** 移出稍后读并即时清理无引用存档，同时暂存快照供「撤销」时免重抓还原。 */
    fun removeWithUndo(entity: ReadLaterEntity, onRemoved: (undo: () -> Unit) -> Unit) {
        viewModelScope.launch {
            val prevSnapshot = snapshotRepo?.getSnapshotForUndo(entity.url)
            readLaterRepo.delete(entity.url)
            onRemoved {
                viewModelScope.launch {
                    readLaterRepo.restore(entity)
                    snapshotRepo?.restoreFromUndo(entity.url, prevSnapshot)
                }
            }
        }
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

    /**
     * 转入收藏并移出稍后读队列，提供可完整回滚本次变更的撤销回调：
     * 撤销时先恢复稍后读再按需删除刚新增的收藏（若原本已收藏则保留），保证正文存档引用计数全程不断链。
     */
    fun moveToFavoritesWithUndo(entity: ReadLaterEntity, onMoved: (undo: () -> Unit) -> Unit) {
        viewModelScope.launch {
            val newlyFavorited = favoritesRepo.save(entity.url, entity.title, entity.source)
            readLaterRepo.delete(entity.url)
            onMoved {
                viewModelScope.launch {
                    readLaterRepo.restore(entity)
                    if (newlyFavorited) {
                        favoritesRepo.delete(entity.url)
                    }
                }
            }
        }
    }

    fun clearAll() {
        _visibleLimit.value = PAGE_SIZE
        viewModelScope.launch { readLaterRepo.clearAll() }
    }

    class Factory(
        private val readLaterRepo: ReadLaterRepository,
        private val favoritesRepo: FavoritesRepository,
        private val browseHistoryRepo: BrowseHistoryRepository,
        private val articleSummaryRepo: ArticleSummaryRepository? = null,
        private val snapshotRepo: ArticleSnapshotRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ReadLaterViewModel(
                readLaterRepo,
                favoritesRepo,
                browseHistoryRepo,
                articleSummaryRepo,
                snapshotRepo
            ) as T
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
