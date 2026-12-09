package com.peng.ainewshub.data.backup

import androidx.room.withTransaction
import com.peng.ainewshub.data.db.AppDatabase
import com.peng.ainewshub.data.db.ArticleSummaryEntity
import com.peng.ainewshub.data.db.FavoriteEntity
import com.peng.ainewshub.data.db.FavoriteGroupEntity
import com.peng.ainewshub.data.db.FavoriteTagEntity
import com.peng.ainewshub.data.db.ReadLaterEntity
import com.peng.ainewshub.data.net.WebTitleFilter
import com.peng.ainewshub.data.repo.FavoritesRepository
import com.peng.ainewshub.data.repo.hostOf
import com.peng.ainewshub.data.repo.isRecordable
import com.peng.ainewshub.data.repo.normalizeSummaryLang
import com.peng.ainewshub.ui.webview.cleanShareUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.UUID

/**
 * 个人核心数据备份与恢复仓库 —— 覆盖「稍后读」「收藏（含分组/标签）」「AI 总结」三类资产。
 *
 * 设计契约：
 *  - **零敏感信息**：不触碰 DataStore 中的 `ai_prefs.api_key`；不纳入可重建搜索索引与 90 天浏览历史；
 *  - **流体积护栏**：读取外部导入流时强制上限 [MAX_IMPORT_BYTES]（32 MB），防误选大文件导致 OOM；
 *  - **单事务幂等合并**：先在内存完成解析与校验，再在 Room 单一事务内增量合并，任何异常整批回滚；
 *  - **无批量抓取风暴**：恢复稍后读仅写入数据库，不触发批量后台标题抓取或离屏 WebView 提取。
 */
class BackupRepository(
    private val db: AppDatabase,
    private val nowProvider: () -> Long = System::currentTimeMillis
) {
    private val favoriteDao = db.favoriteDao()
    private val readLaterDao = db.readLaterDao()
    private val summaryDao = db.articleSummaryDao()

    /** 实时观察三类可备份资产的条数，供设置页副标题与导出弹层展示。 */
    fun observeAssetCounts(): Flow<BackupAssetCounts> = combine(
        readLaterDao.observeCount(),
        favoriteDao.observeCount(),
        summaryDao.observeCount()
    ) { readLater, favorites, summaries ->
        BackupAssetCounts(
            readLater = readLater,
            favorites = favorites,
            aiSummaries = summaries
        )
    }

    /** 按勾选范围组装当前数据库快照文档。 */
    suspend fun exportDocument(
        selection: BackupSelection = BackupSelection(),
        appVersion: String = ""
    ): BackupDocument = withContext(Dispatchers.IO) {
        val readLater = if (selection.includeReadLater) {
            readLaterDao.getAll().map { e ->
                BackupReadLaterItem(
                    url = e.url,
                    title = e.title,
                    host = e.host,
                    source = e.source,
                    addedAt = e.addedAt
                )
            }
        } else {
            emptyList()
        }

        val favoriteGroups: List<BackupFavoriteGroup>
        val favorites: List<BackupFavoriteItem>
        if (selection.includeFavorites) {
            favoriteGroups = favoriteDao.getGroups().map { g ->
                BackupFavoriteGroup(id = g.id, name = g.name, createdAt = g.createdAt)
            }
            val tagsByUrl = favoriteDao.getAllTags()
                .groupBy(keySelector = { it.favoriteUrl }, valueTransform = { it.tag })
            favorites = favoriteDao.getAll().map { f ->
                BackupFavoriteItem(
                    url = f.url,
                    title = f.title,
                    host = f.host,
                    source = f.source,
                    savedAt = f.savedAt,
                    groupId = f.groupId,
                    tags = tagsByUrl[f.url].orEmpty()
                )
            }
        } else {
            favoriteGroups = emptyList()
            favorites = emptyList()
        }

        val aiSummaries = if (selection.includeAiSummaries) {
            summaryDao.getAll().map { s ->
                BackupAiSummaryItem(
                    cleanUrl = s.cleanUrl,
                    lang = s.lang,
                    url = s.url,
                    title = s.title,
                    host = s.host,
                    source = s.source,
                    tldr = s.tldr,
                    keyPoints = parseJsonStringList(s.keyPointsJson),
                    contextNotes = parseJsonStringList(s.contextNotesJson),
                    fallbackText = s.fallbackText,
                    reasoningContent = s.reasoningContent,
                    model = s.model,
                    thinkingEnabled = s.thinkingEnabled,
                    reasoningEffort = s.reasoningEffort,
                    truncated = s.truncated,
                    generatedAt = s.generatedAt
                )
            }
        } else {
            emptyList()
        }

        BackupDocument(
            app = BackupDocument.APP_ID,
            schemaVersion = BackupDocument.CURRENT_SCHEMA_VERSION,
            appVersion = appVersion,
            exportedAt = nowProvider(),
            readLater = readLater,
            favoriteGroups = favoriteGroups,
            favorites = favorites,
            aiSummaries = aiSummaries
        )
    }

    /** 导出为 UTF-8 JSON 字符串（可供本应用导入恢复）。 */
    suspend fun exportJson(
        selection: BackupSelection = BackupSelection(),
        appVersion: String = ""
    ): String {
        val doc = exportDocument(selection, appVersion)
        return withContext(Dispatchers.Default) {
            BackupJsonCodec.encode(doc, pretty = true)
        }
    }

    /** 导出为 UTF-8 Markdown 文档（供外部笔记软件阅读归档）。 */
    suspend fun exportMarkdown(
        selection: BackupSelection = BackupSelection(),
        appVersion: String = "",
        isEnglish: Boolean = false
    ): String {
        val doc = exportDocument(selection, appVersion)
        return withContext(Dispatchers.Default) {
            BackupMarkdownFormatter.format(doc, isEnglish = isEnglish)
        }
    }

    /**
     * 读取并校验备份输入流（带 [MAX_IMPORT_BYTES] 内存护栏），返回解析后的 [BackupDocument] 供预览与导入。
     *
     * @throws BackupException.FileTooLarge 流超过体积上限
     * @throws BackupException.InvalidFormat 非法 JSON 或非本应用备份
     * @throws BackupException.UnsupportedSchemaVersion 备份版本高于当前应用支持范围
     */
    suspend fun parseBackupStream(inputStream: InputStream): BackupDocument = withContext(Dispatchers.IO) {
        val bytes = readBoundedBytes(inputStream, MAX_IMPORT_BYTES)
        val text = bytes.toString(Charsets.UTF_8)
        BackupJsonCodec.decode(text)
    }

    /**
     * 在单一 Room 事务内将 [doc] 增量合并至本地数据库（非破坏性，保留本机已有记录）。
     */
    suspend fun importDocument(doc: BackupDocument): BackupImportSummary = withContext(Dispatchers.IO) {
        val now = nowProvider()
        var groupsAdded = 0
        var favoritesAdded = 0
        var favoritesMerged = 0
        var favoritesSkipped = 0
        var readLaterAdded = 0
        var readLaterSkipped = 0
        var aiSummariesAdded = 0
        var aiSummariesUpdated = 0
        var aiSummariesSkipped = 0

        db.withTransaction {
            // 1. 收藏分组：按 id 复用，否则按忽略大小写名称归并到本地同名分组，彻底避免 UNIQUE(name) 冲突
            val existingGroups = favoriteDao.getGroups()
            val groupById = existingGroups.associateBy { it.id }.toMutableMap()
            val groupByLowerName = existingGroups.associateBy { it.name.lowercase() }.toMutableMap()
            val groupIdRemap = HashMap<String, String>()

            for (g in doc.favoriteGroups) {
                val backupId = g.id.trim()
                val normName = FavoritesRepository.normalizeGroupName(g.name)
                if (backupId.isEmpty() || normName.isEmpty()) continue

                val byId = groupById[backupId]
                if (byId != null) {
                    groupIdRemap[backupId] = byId.id
                    continue
                }
                val byName = groupByLowerName[normName.lowercase()]
                if (byName != null) {
                    groupIdRemap[backupId] = byName.id
                    continue
                }

                val newGroup = FavoriteGroupEntity(
                    id = backupId.ifBlank { UUID.randomUUID().toString() },
                    name = normName,
                    createdAt = g.createdAt.takeIf { it > 0L } ?: now
                )
                favoriteDao.insertGroup(newGroup)
                groupById[newGroup.id] = newGroup
                groupByLowerName[newGroup.name.lowercase()] = newGroup
                groupIdRemap[backupId] = newGroup.id
                groupsAdded++
            }

            // 2. 收藏与标签：新条直接写入；已存在条目互补元数据 + 标签忽略大小写取并集
            val existingFavs = favoriteDao.getAll().associateBy { it.url }.toMutableMap()
            val existingTagsByUrl = favoriteDao.getAllTags()
                .groupBy(keySelector = { it.favoriteUrl }, valueTransform = { it.tag })
                .mapValues { (_, list) -> list.toMutableList() }
                .toMutableMap()

            for (item in doc.favorites) {
                val url = item.url.trim()
                if (!isRecordable(url)) continue
                val mappedGroupId = item.groupId?.trim()?.takeIf { it.isNotEmpty() }?.let { groupIdRemap[it] }
                val cleanTitle = item.title.trim().ifEmpty { url }
                val cleanHost = item.host.trim().ifEmpty { hostOf(url) }
                val cleanSource = item.source?.trim()?.takeIf { it.isNotEmpty() }

                val local = existingFavs[url]
                if (local == null) {
                    val entity = FavoriteEntity(
                        url = url,
                        title = cleanTitle,
                        host = cleanHost,
                        source = cleanSource,
                        savedAt = item.savedAt.takeIf { it > 0L } ?: now,
                        groupId = mappedGroupId
                    )
                    favoriteDao.upsert(entity)
                    existingFavs[url] = entity

                    val normalizedTags = normalizeDistinctTags(item.tags, emptyList())
                    if (normalizedTags.isNotEmpty()) {
                        favoriteDao.insertTags(normalizedTags.map { FavoriteTagEntity(url, it) })
                        existingTagsByUrl[url] = normalizedTags.toMutableList()
                    }
                    favoritesAdded++
                } else {
                    var changed = false
                    val mergedTitle = if (
                        !WebTitleFilter.isUsableWebTitle(local.title, url) &&
                        WebTitleFilter.isUsableWebTitle(cleanTitle, url)
                    ) {
                        changed = true
                        cleanTitle
                    } else {
                        local.title
                    }
                    val mergedGroupId = if (local.groupId == null && mappedGroupId != null) {
                        changed = true
                        mappedGroupId
                    } else {
                        local.groupId
                    }
                    val mergedSource = if (local.source == null && cleanSource != null) {
                        changed = true
                        cleanSource
                    } else {
                        local.source
                    }
                    if (changed) {
                        val updated = local.copy(
                            title = mergedTitle,
                            groupId = mergedGroupId,
                            source = mergedSource
                        )
                        favoriteDao.upsert(updated)
                        existingFavs[url] = updated
                    }

                    val localTags = existingTagsByUrl.getOrPut(url) { mutableListOf() }
                    val newTags = normalizeDistinctTags(item.tags, localTags)
                    if (newTags.isNotEmpty()) {
                        favoriteDao.insertTags(newTags.map { FavoriteTagEntity(url, it) })
                        localTags.addAll(newTags)
                        changed = true
                    }

                    if (changed) favoritesMerged++ else favoritesSkipped++
                }
            }

            // 3. 稍后读：按 cleanShareUrl 归一化去重，避免同文异参重复入队；不触发后台抓取
            val existingReadLater = readLaterDao.getAll()
            val byCleanUrl = HashMap<String, ReadLaterEntity>(existingReadLater.size)
            for (rl in existingReadLater) {
                val key = cleanShareUrl(rl.url).ifEmpty { rl.url }
                byCleanUrl.putIfAbsent(key, rl)
            }

            for (item in doc.readLater) {
                val rawUrl = item.url.trim()
                if (!isRecordable(rawUrl)) continue
                val clean = cleanShareUrl(rawUrl).ifEmpty { rawUrl }
                val cleanTitle = item.title.trim().ifEmpty { clean }

                val local = byCleanUrl[clean]
                if (local != null) {
                    if (
                        !WebTitleFilter.isUsableWebTitle(local.title, local.url) &&
                        WebTitleFilter.isUsableWebTitle(cleanTitle, clean)
                    ) {
                        readLaterDao.updateTitle(local.url, cleanTitle)
                        byCleanUrl[clean] = local.copy(title = cleanTitle)
                    }
                    readLaterSkipped++
                } else {
                    val entity = ReadLaterEntity(
                        url = clean,
                        title = cleanTitle,
                        host = item.host.trim().ifEmpty { hostOf(clean) },
                        source = item.source?.trim()?.takeIf { it.isNotEmpty() },
                        addedAt = item.addedAt.takeIf { it > 0L } ?: now
                    )
                    readLaterDao.upsert(entity)
                    byCleanUrl[clean] = entity
                    readLaterAdded++
                }
            }

            // 4. AI 总结：按 (cleanUrl, lang) 复合主键匹配，冲突时按 generatedAt 取较新版本
            val existingSummaries = summaryDao.getAll()
                .associateBy { it.cleanUrl to it.lang }
                .toMutableMap()

            for (item in doc.aiSummaries) {
                val rawUrl = item.url.trim().ifEmpty { item.cleanUrl.trim() }
                val clean = cleanShareUrl(item.cleanUrl.trim().ifEmpty { rawUrl })
                if (clean.isEmpty()) continue
                if (item.tldr.isBlank() && item.keyPoints.isEmpty() && item.fallbackText.isBlank()) continue

                val lang = normalizeSummaryLang(item.lang)
                val key = clean to lang
                val entity = ArticleSummaryEntity(
                    cleanUrl = clean,
                    lang = lang,
                    url = rawUrl.ifEmpty { clean },
                    title = item.title.trim().ifEmpty { rawUrl.ifEmpty { clean } },
                    host = item.host.trim().ifEmpty { hostOf(rawUrl.ifEmpty { clean }) },
                    source = item.source?.trim()?.takeIf { it.isNotEmpty() },
                    tldr = item.tldr.trim(),
                    keyPointsJson = JSONArray(item.keyPoints).toString(),
                    contextNotesJson = JSONArray(item.contextNotes).toString(),
                    fallbackText = item.fallbackText.trim(),
                    reasoningContent = item.reasoningContent,
                    model = item.model.trim(),
                    thinkingEnabled = item.thinkingEnabled,
                    reasoningEffort = item.reasoningEffort?.trim()?.takeIf { it.isNotEmpty() },
                    truncated = item.truncated,
                    generatedAt = item.generatedAt.takeIf { it > 0L } ?: now
                )

                val local = existingSummaries[key]
                when {
                    local == null -> {
                        summaryDao.upsert(entity)
                        existingSummaries[key] = entity
                        aiSummariesAdded++
                    }
                    entity.generatedAt > local.generatedAt -> {
                        summaryDao.upsert(entity)
                        existingSummaries[key] = entity
                        aiSummariesUpdated++
                    }
                    else -> {
                        aiSummariesSkipped++
                    }
                }
            }
        }

        BackupImportSummary(
            readLaterAdded = readLaterAdded,
            readLaterSkipped = readLaterSkipped,
            favoritesAdded = favoritesAdded,
            favoritesMerged = favoritesMerged,
            favoritesSkipped = favoritesSkipped,
            groupsAdded = groupsAdded,
            aiSummariesAdded = aiSummariesAdded,
            aiSummariesUpdated = aiSummariesUpdated,
            aiSummariesSkipped = aiSummariesSkipped
        )
    }

    private fun normalizeDistinctTags(rawTags: List<String>, existing: List<String>): List<String> {
        if (rawTags.isEmpty()) return emptyList()
        val seenLower = HashSet<String>(existing.size + rawTags.size)
        existing.forEach { seenLower.add(it.lowercase()) }
        val result = ArrayList<String>(rawTags.size)
        for (raw in rawTags) {
            val tag = FavoritesRepository.normalizeTag(raw)
            if (tag.isEmpty()) continue
            if (seenLower.add(tag.lowercase())) {
                result.add(tag)
            }
        }
        return result
    }

    private fun parseJsonStringList(rawJson: String): List<String> {
        val arr = runCatching { JSONArray(rawJson) }.getOrNull() ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }

    companion object {
        /** 单次导入 JSON 最大字节数（32 MB），防误选无关大文件导致 OOM。 */
        const val MAX_IMPORT_BYTES = 32 * 1024 * 1024

        internal fun readBoundedBytes(inputStream: InputStream, maxBytes: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = inputStream.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw BackupException.FileTooLarge(maxBytes)
                }
                out.write(buf, 0, read)
            }
            return out.toByteArray()
        }
    }
}
