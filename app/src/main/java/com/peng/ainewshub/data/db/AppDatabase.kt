package com.peng.ainewshub.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * App 数据库 —— 承载浏览历史与收藏(稍后读)。
 *
 * 单例:同一进程复用同一实例,避免 Room 打开多个文件句柄。
 *
 * 版本史:
 *  - v1:仅 browse_history(当时可丢,[fallbackToDestructiveMigration] 直接重建)
 *  - v2:新增 favorites 表。老设备升级走 [MIGRATION_1_2](仅 CREATE TABLE),
 *    保住既有浏览历史;destructive 兜底仍保留,迁移缺失时重建(开发期分支)。
 *  - v3:新增 search_items 本地搜索索引表([SearchItemEntity])。升级走
 *    [MIGRATION_2_3](仅 CREATE TABLE,旧表不受影响)。
 *  - v4:本地搜索索引改为只收本 App 归档数据 —— 清掉开发期由 aihot 实时 API
 *    流回填的站内阅读页条目(schema 不变,仅 DELETE,见 [MIGRATION_3_4])。
 *  - v5:browse_history 加 progress 列(阅读进度 0-100,仅 ADD COLUMN,
 *    旧数据默认 0 = 无进度,行为不变,见 [MIGRATION_4_5])。
 *  - v6:新增 article_summaries（AI 总结历史）与 read_later（稍后读待读队列）两张表，
 *    仅 CREATE TABLE + CREATE INDEX，不动旧表（见 [MIGRATION_5_6]）。
 *  - v7:收藏模块支持单层分组与扁平标签 —— `favorites` 新增 `groupId` 列及索引，
 *    新增 `favorite_groups` 与 `favorite_tags` 两张表（见 [MIGRATION_6_7]）。
 *  - v8:新增 `article_snapshots` 阅读模式正文存档表（承载收藏与稍后读的防删正文快照，
 *    仅 CREATE TABLE + CREATE INDEX，不回填存量条目，见 [MIGRATION_7_8]）。
 *
 * 自 v5 起:迁移链 1→6 完整,**移除 fallbackToDestructiveMigration**(用户
 * 浏览历史/收藏是真实数据,不允许任何未覆盖路径静默清库;命中未迁移路径会
 * 抛 IllegalStateException 崩溃暴露问题,而不是无声丢数据)。同时开启
 * schema 导出(app/schemas/,由 KSP room.schemaLocation 配置),自 v5 起
 * 的 schema 入库,后续版本可用 MigrationTestHelper 做迁移回归 —— v1-v4 的
 * schema 未导出无法追溯,历史迁移链只能靠升级真机验证。
 */
@Database(
    entities = [
        BrowseHistoryEntity::class,
        FavoriteEntity::class,
        FavoriteGroupEntity::class,
        FavoriteTagEntity::class,
        SearchItemEntity::class,
        ArticleSummaryEntity::class,
        ReadLaterEntity::class,
        ArticleSnapshotEntity::class
    ],
    version = 8,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun browseHistoryDao(): BrowseHistoryDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun searchItemDao(): SearchItemDao
    abstract fun articleSummaryDao(): ArticleSummaryDao
    abstract fun readLaterDao(): ReadLaterDao
    abstract fun articleSnapshotDao(): ArticleSnapshotDao

    /** 在事务外执行 SQLite VACUUM，供清空大批存档后回收物理磁盘空间。 */
    fun vacuum() {
        runCatching { openHelper.writableDatabase.execSQL("VACUUM") }
    }

    companion object {
        /** v1 → v2:新增收藏表(不影响既有 browse_history 数据)。 */
        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `favorites` (" +
                        "`url` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`host` TEXT NOT NULL, " +
                        "`source` TEXT, " +
                        "`savedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`url`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_favorites_savedAt` ON `favorites` (`savedAt`)"
                )
            }
        }

        /** v2 → v3:新增本地搜索索引表(不影响既有浏览历史/收藏数据)。 */
        private val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `search_items` (" +
                        "`url` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`summary` TEXT NOT NULL, " +
                        "`source` TEXT NOT NULL, " +
                        "`indexedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`url`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_search_items_indexedAt` ON `search_items` (`indexedAt`)"
                )
            }
        }

        /**
         * v3 → v4:本地搜索定位收窄为「本 App 归档数据」—— 删除开发期由 aihot
         * 实时 API 流(NewsRepository,后已移除回填)写入的站内阅读页条目。
         * 表结构不变,仅数据清理;其余行(归档源条目)保留。
         */
        private val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM `search_items` WHERE `url` LIKE 'https://aihot.virxact.com%'")
            }
        }

        /**
         * v4 → v5:browse_history 新增阅读进度列(0-100 百分比)。
         * 仅 ADD COLUMN 带默认值 0,既有行不受影响(0 = 无进度,不触发恢复提示)。
         */
        private val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `browse_history` ADD COLUMN `progress` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v5 → v6:新增 article_summaries（网页 AI 总结持久化）与 read_later（稍后读队列）。
         * 仅建新表与索引，不影响既有 browse_history / favorites / search_items 数据。
         */
        internal val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `article_summaries` (" +
                        "`cleanUrl` TEXT NOT NULL, " +
                        "`lang` TEXT NOT NULL, " +
                        "`url` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`host` TEXT NOT NULL, " +
                        "`source` TEXT, " +
                        "`tldr` TEXT NOT NULL, " +
                        "`keyPointsJson` TEXT NOT NULL, " +
                        "`contextNotesJson` TEXT NOT NULL, " +
                        "`fallbackText` TEXT NOT NULL, " +
                        "`reasoningContent` TEXT NOT NULL, " +
                        "`model` TEXT NOT NULL, " +
                        "`thinkingEnabled` INTEGER NOT NULL, " +
                        "`reasoningEffort` TEXT, " +
                        "`truncated` INTEGER NOT NULL, " +
                        "`generatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`cleanUrl`, `lang`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_article_summaries_generatedAt` ON `article_summaries` (`generatedAt`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `read_later` (" +
                        "`url` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`host` TEXT NOT NULL, " +
                        "`source` TEXT, " +
                        "`addedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`url`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_read_later_addedAt` ON `read_later` (`addedAt`)"
                )
            }
        }

        /**
         * v6 → v7:收藏模块新增单层分组与扁平标签。
         *  - `favorites` 新增可空 `groupId` 列及索引（既有收藏默认 NULL = 未分组）；
         *  - 新增 `favorite_groups` 分组表与 `favorite_tags` 标签关联表。
         */
        internal val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `favorites` ADD COLUMN `groupId` TEXT")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_favorites_groupId` ON `favorites` (`groupId`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `favorite_groups` (" +
                        "`id` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_favorite_groups_name` ON `favorite_groups` (`name`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `favorite_tags` (" +
                        "`favoriteUrl` TEXT NOT NULL, " +
                        "`tag` TEXT NOT NULL, " +
                        "PRIMARY KEY(`favoriteUrl`, `tag`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_favorite_tags_tag` ON `favorite_tags` (`tag`)"
                )
            }
        }

        /**
         * v7 → v8:新增 article_snapshots（收藏与稍后读阅读模式正文存档表）。
         * 仅建表与 status 索引；存量旧收藏 / 旧稍后读不在迁移期入队，仅在点开阅读时按需补存。
         */
        internal val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `article_snapshots` (" +
                        "`cleanUrl` TEXT NOT NULL, " +
                        "`url` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`byline` TEXT NOT NULL, " +
                        "`contentHtml` TEXT NOT NULL, " +
                        "`status` INTEGER NOT NULL, " +
                        "`attemptCount` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`cleanUrl`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_article_snapshots_status` ON `article_snapshots` (`status`)"
                )
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "ainewshub.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8
                    )
                    .build()
                    .also { instance = it }
            }
    }
}
