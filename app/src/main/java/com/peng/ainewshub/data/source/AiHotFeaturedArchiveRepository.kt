package com.peng.ainewshub.data.source

import com.peng.ainewshub.data.model.AiHotFeaturedItem
import com.peng.ainewshub.data.model.AiHotFeaturedResult
import com.peng.ainewshub.data.repo.SearchIndexRepository

/**
 * AIHot 精选的 [gitcode 归档]数据源。
 *
 * 数据来自数据流水线 `scripts/sources/aihot_featured.py` 抓取的 TOP20 快照,
 * 缓存与强刷语义完全对齐 [OpenAiAnthropicNewsArchiveRepository]。
 */
class AiHotFeaturedArchiveRepository {

    suspend fun fetch(): AiHotFeaturedResult = load()

    suspend fun forceRefresh(): AiHotFeaturedResult = load(force = true)

    private suspend fun load(force: Boolean = false): AiHotFeaturedResult {
        val (fetchedAt, items) = ArchiveHttpClient.fetchItemsList(SourceKeys.AIHOT_FEATURED, force = force) { obj, i ->
            AiHotFeaturedItem.fromJson(obj, fallbackRank = i + 1)
        }
        SearchIndexRepository.index(
            items.map {
                SearchIndexRepository.SearchDoc(it.url, it.title, it.summary, SourceKeys.AIHOT_FEATURED)
            }
        )
        return AiHotFeaturedResult(fetchedAt, items)
    }
}
