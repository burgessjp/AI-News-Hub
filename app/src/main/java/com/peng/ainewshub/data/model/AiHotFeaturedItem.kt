package com.peng.ainewshub.data.model

import androidx.compose.runtime.Immutable
import org.json.JSONObject

/**
 * AIHot 精选归档单条(来源:数据流水线 `scripts/sources/aihot_featured.py` 抓取的 TOP20 快照)。
 *
 * 与 [OpenAiAnthropicNews] / [RundownAiArticle] / [ProductHunt] 平行,
 * 纯归档源:App 端不直连 aihot 实时 API,统一经 [com.peng.ainewshub.data.source.AiHotFeaturedArchiveRepository]
 * 读取 gitcode 归档快照并点击进内置 WebView。
 */
@Immutable
data class AiHotFeaturedItem(
    val rank: Int,
    val id: String,
    val title: String,
    val url: String,
    val summary: String = "",
    val source: String = "",
    val category: String = "",
    val publishedAt: String = "",
    val score: Int = 0
) {
    companion object {
        /**
         * 从归档快照的一个 item JSON 解析精选条目。
         *
         * 落地 URL 口径对齐 `scripts/sources/aihot_featured.py` 的 `item_url`:
         * 站内阅读页深链 `permalink` 优先,为空回退原文 `url`。
         */
        fun fromJson(obj: JSONObject, fallbackRank: Int): AiHotFeaturedItem? {
            val title = obj.optString("title").trim()
            val permalink = obj.optString("permalink").trim()
            val originalUrl = obj.optString("url").trim()
            val resolvedUrl = permalink.ifBlank { originalUrl }
            if (title.isBlank() || resolvedUrl.isBlank()) return null
            val id = obj.optString("id").trim().ifBlank { resolvedUrl }
            return AiHotFeaturedItem(
                rank = obj.optInt("rank", fallbackRank),
                id = id,
                title = title,
                url = resolvedUrl,
                summary = obj.optString("summary").trim(),
                source = obj.optString("source").trim(),
                category = obj.optString("category").trim(),
                publishedAt = obj.optString("publishedAt").trim(),
                score = obj.optInt("score", 0)
            )
        }
    }
}

/**
 * AIHot 精选拉取结果(带数据新鲜度),对齐 [OpenAiAnthropicNewsResult]。
 */
data class AiHotFeaturedResult(
    override val fetchedAt: Long,
    override val items: List<AiHotFeaturedItem>
) : SourceListResult<AiHotFeaturedItem>
