package com.peng.ainewshub.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 稍后读（待读队列）单条 —— 一条记录对应一个唯一 URL。
 *
 * 与收藏（`favorites`）的语义区分：
 *  - 稍后读是消耗型待读队列（外部分享链接、暂时没空看的文章），读完后可移出或转入收藏；
 *  - 收藏是沉淀型永久书签，长期留存备查。
 *
 * 缓存清理的任何开关都不触碰本表。
 */
@Entity(
    tableName = "read_later",
    indices = [Index(value = ["addedAt"])]
)
data class ReadLaterEntity(
    @PrimaryKey
    val url: String,
    val title: String,
    val host: String,
    val source: String?,
    val addedAt: Long
)
