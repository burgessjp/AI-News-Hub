package com.peng.ainewshub.data.db

import androidx.room.Entity
import androidx.room.Index

/**
 * 收藏标签关联表 —— 一条收藏可对应多个扁平标签，标签随文章存在，无独立生命周期。
 *
 * 不声明 SQLite ON DELETE CASCADE，避免 `favorites` 表将来使用 REPLACE 写操作时误清标签；
 * 删除收藏 / 清空收藏 / 撤销恢复均由 [FavoriteDao] 事务显式维护。
 */
@Entity(
    tableName = "favorite_tags",
    primaryKeys = ["favoriteUrl", "tag"],
    indices = [Index(value = ["tag"])]
)
data class FavoriteTagEntity(
    val favoriteUrl: String,
    val tag: String
)

/** 标签频次聚合行（用于筛选条与归类弹层高频推荐）。 */
data class FavoriteTagCount(
    val tag: String,
    val count: Int
)
