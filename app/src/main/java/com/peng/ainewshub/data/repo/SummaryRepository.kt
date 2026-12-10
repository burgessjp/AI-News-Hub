package com.peng.ainewshub.data.repo

import android.content.Context
import androidx.annotation.StringRes
import com.peng.ainewshub.R
import org.json.JSONObject
import com.peng.ainewshub.data.source.ArchiveHttpClient
import com.peng.ainewshub.data.AppException
import com.peng.ainewshub.data.source.SourceKeys

/**
 * 单个归档源的 AI 摘要结果 —— 摘要正文 + 该源快照落盘时刻(用于 UI 标注数据新鲜度)。
 *
 * [fetchedAtMs] 直接取自归档快照的 `fetched_at_ms`(北京时间每日 06:00/14:00 附近),
 * 与「摘要生成时刻」区分:用户关心的是「这份数据是哪天的」,而非「AI 何时跑的」。
 */
data class SourceSummary(
    val content: SummaryContent,
    val fetchedAtMs: Long
)

/**
 * 摘要正文。兼容三种形态:
 * - [Structured]:新格式 `ai_summary_v2`(JSON 数组,每项含 title + desc + url),数据流水线只产出这种;
 * - [Plain]:旧格式 `ai_summary`(纯文本 `• **标题**：描述` 串),仅历史快照存在,作回退;
 * - [Unavailable]:本批 AI 摘要缺失(流水线 AI 调用失败)但快照 items 仍可用 ——
 *   降级而非失败,UI 提示「本批未生成」并引导查看完整列表(重试无意义)。
 */
sealed interface SummaryContent {
    /** v2:结构化条目列表。 */
    data class Structured(val items: List<SummaryItem>) : SummaryContent
    /** v1:整段纯文本(含 markdown 加粗与 bullet)。 */
    data class Plain(val text: String) : SummaryContent
    /** 本批 AI 摘要缺失,快照 items 可用。 */
    data object Unavailable : SummaryContent
}

/**
 * v2 摘要的单个条目:title 为加粗导语,desc 为 2-3 句正文。
 *
 * [url] 为该条对应的原始条目链接(流水线按 AI 返回的 ref 编号回填,见
 * scripts/ai_summary.py);为空串(历史快照 / ref 无效)时 UI 不可点。
 */
data class SummaryItem(
    val title: String,
    val desc: String,
    val url: String = ""
)

/**
 * 各归档源的展示元信息 —— 摘要卡片的标题。
 *
 * 摘要正文本身不再由 App 生成,而是直接读数据流水线
 * ([scripts/ai_summary.py](../../../../../../scripts/ai_summary.py))在抓取时
 * 写入快照顶层的 `ai_summary_v2` 字段(JSON 数组);历史快照仅有旧 `ai_summary`
 * 纯文本,作回退。这里只保留 key / title 用于 UI 展示与反查。
 */
private enum class SummarySource(val key: String, @StringRes val titleRes: Int) {
    HACKERNEWS(SourceKeys.HACKERNEWS, R.string.source_title_hackernews),
    GITHUB_TRENDING(SourceKeys.GITHUB_TRENDING, R.string.source_title_github_trending),
    HUGGINGFACE_PAPERS(SourceKeys.HUGGINGFACE_PAPERS, R.string.source_title_huggingface),
    STORMZHANG_AI(SourceKeys.STORMZHANG_AI, R.string.source_title_stormzhang),
    PRODUCTHUNT(SourceKeys.PRODUCTHUNT, R.string.source_title_producthunt),
    RUNDOWN_AI(SourceKeys.RUNDOWN_AI, R.string.source_title_rundown),
    OPENAI_ANTHROPIC_NEWS(SourceKeys.OPENAI_ANTHROPIC_NEWS, R.string.source_title_openai_anthropic),
    AIHOT_FEATURED(SourceKeys.AIHOT_FEATURED, R.string.source_title_aihot_featured);

    companion object {
        /** 按归档源的 key 反查枚举;未知 key 返回 null。 */
        fun fromKey(key: String): SummarySource? = entries.firstOrNull { it.key == key }
    }
}

/**
 * AI 摘要 Repository —— 读取各归档源当日快照里预生成的 `ai_summary_v2` 字段。
 *
 * 摘要由数据流水线在抓取时生成(OpenAI 兼容调用 + 8 个针对各源定制的 system prompt,
 * 实现见 `scripts/ai_summary.py`),写入快照顶层 `ai_summary_v2`(JSON 数组,每项含
 * title + desc + url)。App 端不再运行时调用 AI API,直接读字段即可 —— 快照本身就是缓存
 * (gitcode CDN + [ArchiveHttpClient] 的 index.json 2 分钟 TTL),无需额外的本地缓存或锁。
 *
 * - 数据始终取自 gitcode 归档([ArchiveHttpClient] 每日快照),与全局
 *   恒定走归档 —— 归档数据稳定、代表「今日」,
 *   适合做每日摘要;实时源波动大、用户可直接看列表。
 * - 「历史摘要」经 [summarizeOn] / [availableDates] 走 index.json 的 `history` 索引
 *   按日期寻址(流水线每源仅保留最近 31 天)。
 * - 同时兼容三种形态:优先读结构化 `ai_summary_v2`,缺失则回退旧纯文本 `ai_summary`
 *   (仅历史快照);两者都缺失但快照 items 仍在(当天流水线 AI 调用失败 / 源不支持)时
 *   返回 [SummaryContent.Unavailable] 降级,UI 引导查看完整列表;连 items 都缺失才
 *   返回失败(UI 显示「暂无摘要 + 重试」)。
 * - 不再依赖任何 AI 服务配置:无 baseUrl/apiKey/model 依赖,无需 [AiConfigStore]。
 */
class SummaryRepository {

    /**
     * 读取某归档源当日的 AI 摘要。返回 [Result]:成功为 [SourceSummary](含正文与快照时刻),
     * 失败为异常(归档拉取失败 / ai_summary 缺失)。
     *
     * **聚合包优先**:先取根级 `today.json`(「今天」页单请求载体,与 Overview/
     * Weekly 两 Repository 共享一次网络请求)内该源的 `summary` 全量条目(「查看
     * 全部」弹层同源数据);包缺失 / 该源键缺席(单源抓取失败批次、v1 纯文本
     * 批次)/ 条目全空时回退快照路径(该源独立一次请求)。
     *
     * @param source 归档源 key(hackernews / github-trending / huggingface-papers /
     * stormzhang-ai / producthunt / rundown-ai / openai-anthropic-news / aihot-featured)
     * @param force true 绕过 2 分钟缓存(摘要 Tab 下拉刷新)
     */
    suspend fun summarize(source: String, force: Boolean = false): Result<SourceSummary> {
        val src = SummarySource.fromKey(source)
            ?: return Result.failure(IllegalArgumentException("未知源:$source"))

        // 聚合包路径:sources.<key> = { fetchedAtMs, summary[] },字段口径与快照
        // 顶层 ai_summary_v2 完全一致(pipeline 原样搬运),过滤规则同 parseSummary。
        // 取包失败(网络/5xx)如实失败,不回退旧路径重复打网络(与 loadDigest 同语义)
        val bundle = runCatching { ArchiveHttpClient.fetchTodayBundle(force) }
            .getOrElse { return Result.failure(it) }
        bundle?.optJSONObject("sources")
            ?.optJSONObject(src.key)
            ?.let { entry ->
                val content = parseBundleSummary(entry.optJSONArray("summary"))
                if (content != null) {
                    indexStructured(src.key, content)
                    return Result.success(
                        SourceSummary(content = content, fetchedAtMs = entry.optLong("fetchedAtMs", 0L))
                    )
                }
            }

        // 回退:拉归档快照(含 ai_summary_v2 / ai_summary,覆盖 Plain/Unavailable 旧形态)
        val snapshot = runCatching { ArchiveHttpClient.fetchLatestSnapshot(src.key, force) }
            .getOrElse { return Result.failure(it) }

        return parseSummary(snapshot).map { content ->
            // 本地搜索索引回填:v2 结构化条目(带原文 URL;url 为空的只读条目由 index 内部过滤)。
            // 摘要 Tab 是日常阅读主路径,这是索引覆盖 8 源的主入口
            indexStructured(src.key, content)
            SourceSummary(content = content, fetchedAtMs = snapshot.optLong("fetched_at_ms", 0L))
        }
    }

    /**
     * 解析聚合包内单源摘要数组(`today.json sources.<key>.summary`,口径同快照
     * 顶层 `ai_summary_v2`):逐条过滤 title/desc 为空的项;全空返回 null
     * (调用方回退快照路径,由其给出 Plain/Unavailable/NoData 完整语义)。
     */
    private fun parseBundleSummary(arr: org.json.JSONArray?): SummaryContent.Structured? {
        if (arr == null || arr.length() == 0) return null
        val items = (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = obj.optString("title").orEmpty().trim()
            val desc = obj.optString("desc").orEmpty().trim()
            val url = obj.optString("url").orEmpty().trim()
            if (title.isNotEmpty() && desc.isNotEmpty()) SummaryItem(title, desc, url) else null
        }
        return items.takeIf { it.isNotEmpty() }?.let { SummaryContent.Structured(it) }
    }

    /**
     * 读取某归档源指定日期的 AI 摘要(「过刊」页用)。
     *
     * **每日合刊包优先**:先读 `daily/<relPath>` 的 `sources.<key>`(与过刊总览及其他
     * 7 源共享同 URL in-flight 去重缓存,切日 9 → 1 请求);合刊索引缺失 / 该日不在合刊 /
     * 该源键缺席时回退 `history.json` + 单源完整快照旧路径。取包网络/5xx 失败如实返回,
     * 不重复打旧路径。
     *
     * @param source 归档源 key
     * @param date 北京日期,形如 2026-07-19
     */
    suspend fun summarizeOn(source: String, date: String): Result<SourceSummary> {
        val src = SummarySource.fromKey(source)
            ?: return Result.failure(IllegalArgumentException("未知源:$source"))

        val dailyBundle = runCatching { ArchiveHttpClient.fetchDailyBundle(date) }
            .getOrElse { return Result.failure(it) }
        dailyBundle?.optJSONObject("sources")
            ?.optJSONObject(src.key)
            ?.let { entry ->
                val content = parseBundleSummary(entry.optJSONArray("summary"))
                if (content != null) {
                    indexStructured(src.key, content)
                    return Result.success(
                        SourceSummary(content = content, fetchedAtMs = entry.optLong("fetchedAtMs", 0L))
                    )
                }
            }

        val history = runCatching { ArchiveHttpClient.fetchHistory() }
            .getOrElse { return Result.failure(it) }
        val relPath = history[src.key]?.get(date)
            ?: return Result.failure(AppException.NoData())

        val snapshot = runCatching { ArchiveHttpClient.fetchSnapshot(src.key, relPath) }
            .getOrElse { return Result.failure(it) }

        return parseSummary(snapshot).map { content ->
            // 历史摘要同样回填:浏览历史日期也能把过往条目纳入本地搜索
            indexStructured(src.key, content)
            SourceSummary(content = content, fetchedAtMs = snapshot.optLong("fetched_at_ms", 0L))
        }
    }

    /** 把 v2 结构化摘要条目回填进本地搜索索引(尽力而为,纯文本旧格式无条目可回填)。 */
    private suspend fun indexStructured(sourceKey: String, content: SummaryContent) {
        val structured = content as? SummaryContent.Structured ?: return
        SearchIndexRepository.index(
            structured.items.map {
                SearchIndexRepository.SearchDoc(it.url, it.title, it.desc, sourceKey)
            }
        )
    }

    /**
     * 从归档快照顶层解析摘要正文(兼容三种形态):
     * - 优先读 `ai_summary_v2`(JSON 数组,每项 title + desc + url)→ [SummaryContent.Structured];
     * - 回退读 `ai_summary`(纯文本)→ [SummaryContent.Plain];
     * - 两者都缺失但快照 `items` 仍在(仅 AI 生成失败,原始数据完好)→
     *   [SummaryContent.Unavailable] 降级;连 `items` 都缺失 → 失败 [AppException.NoData]。
     */
    private fun parseSummary(snapshot: JSONObject): Result<SummaryContent> {
        // 优先 v2 结构化数组
        val v2 = snapshot.optJSONArray("ai_summary_v2")
        if (v2 != null && v2.length() > 0) {
            val items = (0 until v2.length()).mapNotNull { i ->
                val obj = v2.optJSONObject(i) ?: return@mapNotNull null
                val title = obj.optString("title").orEmpty().trim()
                val desc = obj.optString("desc").orEmpty().trim()
                val url = obj.optString("url").orEmpty().trim()
                if (title.isNotEmpty() && desc.isNotEmpty()) SummaryItem(title, desc, url) else null
            }
            if (items.isNotEmpty()) {
                return Result.success(SummaryContent.Structured(items))
            }
        }
        // 回退 v1 纯文本(仅历史快照存在)
        val text = snapshot.optString("ai_summary").orEmpty().trim()
        if (text.isNotBlank()) {
            return Result.success(SummaryContent.Plain(text))
        }
        // 两者都缺失:仅 AI 摘要生成失败(items 完好)→ 降级引导看完整列表,而非误导性的失败态
        val itemCount = snapshot.optJSONArray("items")?.length() ?: 0
        if (itemCount > 0) {
            return Result.success(SummaryContent.Unavailable)
        }
        return Result.failure(AppException.NoData())
    }

    /**
     * 「过刊」分源摘要可选日期列表:优先 `daily_history`(90 天全量合刊索引,避免首次
     * 进入多拉 `history.json`);缺失/为空(404)时回退 `history`(31 天单源索引)。
     */
    suspend fun availableDates(): List<Pair<String, Int>> {
        val dailyDates = ArchiveHttpClient.fetchDailyHistory().keys
        if (dailyDates.isNotEmpty()) {
            return dailyDates.sortedDescending().map { it to SOURCE_KEYS.size }
        }
        val history = ArchiveHttpClient.fetchHistory()
        val counts = mutableMapOf<String, Int>()
        SOURCE_KEYS.forEach { key ->
            history[key]?.keys?.forEach { date ->
                counts[date] = (counts[date] ?: 0) + 1
            }
        }
        return counts.entries.sortedByDescending { it.key }.map { it.key to it.value }
    }

    companion object {
        /**
         * 8 个支持的归档源 key(全集),供 OverviewRepository 等需要遍历所有归档源的场合。
         *
         * 顺序即全 App 默认源顺序(对齐 [com.peng.ainewshub.data.source.DEFAULT_SOURCE_ORDER]):
         * HackerNews → GitHub Trending → OpenAI×Anthropic → HuggingFace Papers →
         * Product Hunt → The Rundown AI → AIHot 精选 → stormzhang AI。
         *
         * **注意**:摘要 Tab 的实际展示顺序跟随用户在「信息源」页拖拽自定义的顺序
         * (见 [com.peng.ainewshub.data.prefs.SettingsStore.sourceOrderFlow]),
         * 应经 [orderedSourceKeys] 获取,不要直接用本常量当展示顺序。
         */
        val SOURCE_KEYS = listOf(
            SummarySource.HACKERNEWS.key,
            SummarySource.GITHUB_TRENDING.key,
            SummarySource.OPENAI_ANTHROPIC_NEWS.key,
            SummarySource.HUGGINGFACE_PAPERS.key,
            SummarySource.PRODUCTHUNT.key,
            SummarySource.RUNDOWN_AI.key,
            SummarySource.AIHOT_FEATURED.key,
            SummarySource.STORMZHANG_AI.key
        )

        /** 源 key → 展示标题(按当前语言取词;未知 key 回退原始 key)。 */
        fun titleOf(context: Context, source: String): String =
            SummarySource.fromKey(source)?.let { context.getString(it.titleRes) } ?: source
    }
}
