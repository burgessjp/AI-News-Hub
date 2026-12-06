package com.peng.ainewshub.ui.nav

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.ReadLaterRepository
import com.peng.ainewshub.data.source.SourceKeys
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.overview.TodayScreen
import kotlinx.coroutines.launch

/**
 * 根容器的内容:唯一根页「今天」。各 onOpenXxx 入口统一在此经 [AppNavState.push] 构造,
 * 不经参数表层层传递(原 TabRoot 的「更多」分支随它改二级页移入了 PageView)。
 */
@Composable
internal fun TodayRoot(
    nav: AppNavState,
    readLaterRepo: ReadLaterRepository,
    onOpenUrl: (String, String, String?) -> Unit
) {
    val todayListState = rememberLazyListState()
    val readLaterCount = readLaterRepo.observeCount()
        .collectAsStateWithLifecycle(initialValue = 0).value
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    TodayScreen(
        onOpenUrl = onOpenUrl,
        // 报头右图标「搜索」→ 本地搜索独立页(查设备内索引,覆盖本 App 浏览过的 8 源数据)
        onOpenSearch = { nav.push(Page.LocalSearch()) },
        // 报头右图标「稍后读」→ 稍后读二级页
        onOpenReadLater = { nav.push(Page.ReadLater) },
        readLaterCount = readLaterCount,
        onAddReadLater = { url, title, source ->
            scope.launch {
                val added = readLaterRepo.add(url, title, source)
                UiToasts.show(
                    context.getString(
                        if (added) R.string.share_link_saved
                        else R.string.share_link_already_saved
                    )
                )
            }
        },
        // 报头右图标「更多」→ 更多二级页
        onOpenMore = { nav.push(Page.More) },
        // 周刊卡片 → 周刊二级页(杂志式周度读物,期次条切换往期)
        onOpenWeekly = { nav.push(Page.Weekly) },
        // 分源速览区块头「全部 N 源 ›」→ 8 源全集 Hub 二级页
        onOpenSources = { nav.push(Page.Sources) },
        // 分源卡片未就绪时的兜底出口 → 源完整列表二级页
        onOpenSource = { source -> nav.push(sourcePageOf(source)) },
        listState = todayListState
    )
}

/**
 * 源 key → 源完整列表二级页(「今天」页分源区块头「查看全部」的目标)。
 * 8 源全集经 [SourceKeys] 常量分发;未知 key 兜底回信息源 hub(不崩、有出口)。
 */
private fun sourcePageOf(source: String): Page = when (source) {
    SourceKeys.HACKERNEWS -> Page.HackerNews
    SourceKeys.GITHUB_TRENDING -> Page.GitHubTrending
    SourceKeys.HUGGINGFACE_PAPERS -> Page.HuggingFacePapers
    SourceKeys.STORMZHANG_AI -> Page.StormzhangAiNews
    SourceKeys.PRODUCTHUNT -> Page.ProductHunt
    SourceKeys.RUNDOWN_AI -> Page.RundownAi
    SourceKeys.OPENAI_ANTHROPIC_NEWS -> Page.OpenAiAnthropicNews
    SourceKeys.AIHOT_FEATURED -> Page.FeaturedHub
    else -> Page.Sources
}
