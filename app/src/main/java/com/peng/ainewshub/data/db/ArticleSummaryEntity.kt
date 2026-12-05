package com.peng.ainewshub.data.db

import androidx.room.Entity
import androidx.room.Index

/**
 * 网页 AI 总结持久化记录 —— 按 `(cleanUrl, lang)` 复合主键去重，替代原 `cacheDir/ai_summary_cache/`。
 *
 * 总结是用户主动触发且消耗 token 生成的资产：
 *  - 不受 14 天 TTL 淘汰约束；
 *  - 缓存清理（`CacheManager.clear`）任何开关都不触碰本表；
 *  - 同一篇文章的中/英文总结互不覆盖，列表按 [generatedAt] 倒序展示。
 */
@Entity(
    tableName = "article_summaries",
    primaryKeys = ["cleanUrl", "lang"],
    indices = [Index(value = ["generatedAt"])]
)
data class ArticleSummaryEntity(
    val cleanUrl: String,
    val lang: String,
    val url: String,
    val title: String,
    val host: String,
    val source: String?,
    val tldr: String,
    val keyPointsJson: String,
    val contextNotesJson: String,
    val fallbackText: String,
    val reasoningContent: String,
    val model: String,
    val thinkingEnabled: Boolean,
    val reasoningEffort: String?,
    val truncated: Boolean,
    val generatedAt: Long
)
