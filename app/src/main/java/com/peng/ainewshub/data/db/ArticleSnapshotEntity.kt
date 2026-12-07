package com.peng.ainewshub.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 阅读模式正文快照 —— 为「收藏」与「稍后读」提供防原文删除/离线可读存档。
 *
 * 设计约束：
 *  - 独立于 `favorites` / `read_later` 建表，列表查询不加载大字段 [contentHtml]，
 *    避免分页卡顿与 Android SQLite `CursorWindow`（2 MB）溢出；
 *  - 以归一化后的 [cleanUrl]（剥离 `utm_*` 等追踪参数）为主键，同一文章在稍后读与收藏间共享同一份快照；
 *  - 生命周期严格跟随引用关系：当某 [cleanUrl] 同时不在 `favorites` 和 `read_later` 中时立即物理删除，防止数据库无限膨胀；
 *  - `CacheManager.clear` 不触碰本表。
 */
@Entity(
    tableName = "article_snapshots",
    indices = [Index(value = ["status"])]
)
data class ArticleSnapshotEntity(
    @PrimaryKey val cleanUrl: String,
    val url: String,
    val title: String,
    val byline: String,
    val contentHtml: String,
    /** 抓取状态：[STATUS_PENDING] / [STATUS_READY] / [STATUS_FAILED]。 */
    val status: Int,
    val attemptCount: Int,
    val updatedAt: Long
) {
    companion object {
        const val STATUS_PENDING = 0
        const val STATUS_READY = 1
        const val STATUS_FAILED = 2
    }
}

/** 不含 [ArticleSnapshotEntity.contentHtml] 大字段的轻量元数据投影，供队列调度与状态判定使用。 */
data class ArticleSnapshotMeta(
    val cleanUrl: String,
    val url: String,
    val status: Int,
    val attemptCount: Int,
    val updatedAt: Long
)
