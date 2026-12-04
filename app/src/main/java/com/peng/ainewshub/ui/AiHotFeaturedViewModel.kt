package com.peng.ainewshub.ui

import android.app.Application
import com.peng.ainewshub.data.model.AiHotFeaturedItem
import com.peng.ainewshub.data.model.SourceListResult
import com.peng.ainewshub.data.source.AiHotFeaturedArchiveRepository

/**
 * AIHot 精选归档列表 ViewModel。
 *
 * 继承 [SourceListViewModel]:数据恒走 gitcode 归档([AiHotFeaturedArchiveRepository]),
 * 与其余 7 个归档源完全一致,不再单独请求实时 API。
 */
class AiHotFeaturedViewModel(application: Application) : SourceListViewModel<AiHotFeaturedItem>(application) {

    private val archiveRepo = AiHotFeaturedArchiveRepository()

    override suspend fun doFetch(): SourceListResult<AiHotFeaturedItem> = archiveRepo.fetch()

    override suspend fun doForceRefresh(): SourceListResult<AiHotFeaturedItem> = archiveRepo.forceRefresh()
}
