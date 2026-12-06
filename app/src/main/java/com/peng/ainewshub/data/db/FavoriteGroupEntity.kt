package com.peng.ainewshub.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 收藏自定义分组 —— 单层互斥分类桶，一篇文章最多归属一个分组。
 *
 * 使用 UUID 作为主键 [id] 而非自增 Long：
 *  - 重命名分组无需改动 `favorites.groupId` 外键引用；
 *  - 为后续云存储同步合并预留跨设备无冲突主键。
 */
@Entity(
    tableName = "favorite_groups",
    indices = [Index(value = ["name"], unique = true)]
)
data class FavoriteGroupEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val createdAt: Long
)

/** 分组列表聚合行：带当前分组内收藏条数。 */
data class FavoriteGroupWithCount(
    val id: String,
    val name: String,
    val createdAt: Long,
    val count: Int
)
