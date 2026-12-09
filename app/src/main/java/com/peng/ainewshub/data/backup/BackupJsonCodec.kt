package com.peng.ainewshub.data.backup

import org.json.JSONArray
import org.json.JSONObject

/**
 * 备份文档的纯 `org.json` 编解码器（零第三方依赖、零反射，R8 无需额外 keep 规则）。
 *
 * 约定：
 *  - 可空字段缺失时不写 `"null"` 字面量，读取时显式判断 `isNull` 规避 Android `org.json` 历史坑；
 *  - 解码时强制校验 `app` 魔数与 `schemaVersion`，拒绝无关 JSON 与更高版本的未知结构。
 */
object BackupJsonCodec {

    private const val KEY_APP = "app"
    private const val KEY_SCHEMA_VERSION = "schemaVersion"
    private const val KEY_APP_VERSION = "appVersion"
    private const val KEY_EXPORTED_AT = "exportedAt"
    private const val KEY_MODULES = "modules"
    private const val KEY_READ_LATER = "readLater"
    private const val KEY_FAVORITES = "favorites"
    private const val KEY_GROUPS = "groups"
    private const val KEY_ITEMS = "items"
    private const val KEY_AI_SUMMARIES = "aiSummaries"

    /** 将 [BackupDocument] 编码为 UTF-8 JSON 字符串。 */
    fun encode(doc: BackupDocument, pretty: Boolean = true): String {
        val root = JSONObject().apply {
            put(KEY_APP, doc.app)
            put(KEY_SCHEMA_VERSION, doc.schemaVersion)
            if (doc.appVersion.isNotBlank()) {
                put(KEY_APP_VERSION, doc.appVersion)
            }
            put(KEY_EXPORTED_AT, doc.exportedAt)

            val modules = JSONArray()
            if (doc.readLater.isNotEmpty()) modules.put("read_later")
            if (doc.favorites.isNotEmpty() || doc.favoriteGroups.isNotEmpty()) modules.put("favorites")
            if (doc.aiSummaries.isNotEmpty()) modules.put("ai_summaries")
            put(KEY_MODULES, modules)

            put(KEY_READ_LATER, JSONArray().apply {
                doc.readLater.forEach { put(it.toJson()) }
            })

            put(KEY_FAVORITES, JSONObject().apply {
                put(KEY_GROUPS, JSONArray().apply {
                    doc.favoriteGroups.forEach { put(it.toJson()) }
                })
                put(KEY_ITEMS, JSONArray().apply {
                    doc.favorites.forEach { put(it.toJson()) }
                })
            })

            put(KEY_AI_SUMMARIES, JSONArray().apply {
                doc.aiSummaries.forEach { put(it.toJson()) }
            })
        }
        return if (pretty) root.toString(2) else root.toString()
    }

    /**
     * 解码并校验备份 JSON。
     *
     * @throws BackupException.InvalidFormat JSON 语法错误或缺少本应用标识
     * @throws BackupException.UnsupportedSchemaVersion 备份 schemaVersion 高于当前版本
     */
    fun decode(raw: String): BackupDocument {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            throw BackupException.InvalidFormat("Empty backup content")
        }
        val root = try {
            JSONObject(trimmed)
        } catch (e: Exception) {
            throw BackupException.InvalidFormat("Invalid JSON: ${e.message}")
        }

        val app = root.optNullableString(KEY_APP)
        if (app != BackupDocument.APP_ID) {
            throw BackupException.InvalidFormat("Unrecognized backup app id: $app")
        }

        val schemaVersion = root.optInt(KEY_SCHEMA_VERSION, -1)
        if (schemaVersion < 1) {
            throw BackupException.InvalidFormat("Missing or invalid schemaVersion")
        }
        if (schemaVersion > BackupDocument.CURRENT_SCHEMA_VERSION) {
            throw BackupException.UnsupportedSchemaVersion(schemaVersion)
        }

        val readLater = parseReadLater(root.optJSONArray(KEY_READ_LATER))
        val favoritesObj = root.optJSONObject(KEY_FAVORITES)
        val favoriteGroups = parseFavoriteGroups(favoritesObj?.optJSONArray(KEY_GROUPS))
        val favorites = parseFavorites(favoritesObj?.optJSONArray(KEY_ITEMS))
        val aiSummaries = parseAiSummaries(root.optJSONArray(KEY_AI_SUMMARIES))

        return BackupDocument(
            app = app,
            schemaVersion = schemaVersion,
            appVersion = root.optNullableString(KEY_APP_VERSION).orEmpty(),
            exportedAt = root.optLong(KEY_EXPORTED_AT, 0L).coerceAtLeast(0L),
            readLater = readLater,
            favoriteGroups = favoriteGroups,
            favorites = favorites,
            aiSummaries = aiSummaries
        )
    }

    private fun BackupReadLaterItem.toJson(): JSONObject = JSONObject().apply {
        put("url", url)
        put("title", title)
        put("host", host)
        source?.takeIf { it.isNotBlank() }?.let { put("source", it) }
        put("addedAt", addedAt)
    }

    private fun BackupFavoriteGroup.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("createdAt", createdAt)
    }

    private fun BackupFavoriteItem.toJson(): JSONObject = JSONObject().apply {
        put("url", url)
        put("title", title)
        put("host", host)
        source?.takeIf { it.isNotBlank() }?.let { put("source", it) }
        put("savedAt", savedAt)
        groupId?.takeIf { it.isNotBlank() }?.let { put("groupId", it) }
        if (tags.isNotEmpty()) {
            put("tags", JSONArray().apply { tags.forEach { put(it) } })
        }
    }

    private fun BackupAiSummaryItem.toJson(): JSONObject = JSONObject().apply {
        put("cleanUrl", cleanUrl)
        put("lang", lang)
        put("url", url)
        put("title", title)
        put("host", host)
        source?.takeIf { it.isNotBlank() }?.let { put("source", it) }
        put("tldr", tldr)
        put("keyPoints", JSONArray().apply { keyPoints.forEach { put(it) } })
        put("contextNotes", JSONArray().apply { contextNotes.forEach { put(it) } })
        if (fallbackText.isNotEmpty()) put("fallbackText", fallbackText)
        if (reasoningContent.isNotEmpty()) put("reasoningContent", reasoningContent)
        if (model.isNotEmpty()) put("model", model)
        put("thinkingEnabled", thinkingEnabled)
        reasoningEffort?.takeIf { it.isNotBlank() }?.let { put("reasoningEffort", it) }
        put("truncated", truncated)
        put("generatedAt", generatedAt)
    }

    private fun parseReadLater(arr: JSONArray?): List<BackupReadLaterItem> {
        if (arr == null) return emptyList()
        val out = ArrayList<BackupReadLaterItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optNullableString("url")?.trim().orEmpty()
            if (url.isEmpty()) continue
            out.add(
                BackupReadLaterItem(
                    url = url,
                    title = o.optNullableString("title")?.trim().orEmpty(),
                    host = o.optNullableString("host")?.trim().orEmpty(),
                    source = o.optNullableString("source")?.trim(),
                    addedAt = o.optLong("addedAt", 0L).coerceAtLeast(0L)
                )
            )
        }
        return out
    }

    private fun parseFavoriteGroups(arr: JSONArray?): List<BackupFavoriteGroup> {
        if (arr == null) return emptyList()
        val out = ArrayList<BackupFavoriteGroup>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optNullableString("id")?.trim().orEmpty()
            val name = o.optNullableString("name")?.trim().orEmpty()
            if (id.isEmpty() || name.isEmpty()) continue
            out.add(
                BackupFavoriteGroup(
                    id = id,
                    name = name,
                    createdAt = o.optLong("createdAt", 0L).coerceAtLeast(0L)
                )
            )
        }
        return out
    }

    private fun parseFavorites(arr: JSONArray?): List<BackupFavoriteItem> {
        if (arr == null) return emptyList()
        val out = ArrayList<BackupFavoriteItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optNullableString("url")?.trim().orEmpty()
            if (url.isEmpty()) continue
            out.add(
                BackupFavoriteItem(
                    url = url,
                    title = o.optNullableString("title")?.trim().orEmpty(),
                    host = o.optNullableString("host")?.trim().orEmpty(),
                    source = o.optNullableString("source")?.trim(),
                    savedAt = o.optLong("savedAt", 0L).coerceAtLeast(0L),
                    groupId = o.optNullableString("groupId")?.trim(),
                    tags = o.optJSONArray("tags").toCleanStringList()
                )
            )
        }
        return out
    }

    private fun parseAiSummaries(arr: JSONArray?): List<BackupAiSummaryItem> {
        if (arr == null) return emptyList()
        val out = ArrayList<BackupAiSummaryItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val cleanUrl = o.optNullableString("cleanUrl")?.trim().orEmpty()
            val url = o.optNullableString("url")?.trim().orEmpty().ifEmpty { cleanUrl }
            if (url.isEmpty() && cleanUrl.isEmpty()) continue
            out.add(
                BackupAiSummaryItem(
                    cleanUrl = cleanUrl.ifEmpty { url },
                    lang = o.optNullableString("lang")?.trim().orEmpty().ifEmpty { "zh" },
                    url = url,
                    title = o.optNullableString("title")?.trim().orEmpty(),
                    host = o.optNullableString("host")?.trim().orEmpty(),
                    source = o.optNullableString("source")?.trim(),
                    tldr = o.optNullableString("tldr")?.trim().orEmpty(),
                    keyPoints = o.optJSONArray("keyPoints").toCleanStringList(),
                    contextNotes = o.optJSONArray("contextNotes").toCleanStringList(),
                    fallbackText = o.optNullableString("fallbackText")?.trim().orEmpty(),
                    reasoningContent = o.optNullableString("reasoningContent").orEmpty(),
                    model = o.optNullableString("model")?.trim().orEmpty(),
                    thinkingEnabled = o.optBoolean("thinkingEnabled", false),
                    reasoningEffort = o.optNullableString("reasoningEffort")?.trim(),
                    truncated = o.optBoolean("truncated", false),
                    generatedAt = o.optLong("generatedAt", 0L).coerceAtLeast(0L)
                )
            )
        }
        return out
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key, "").takeIf { it.isNotEmpty() }
    }

    private fun JSONArray?.toCleanStringList(): List<String> {
        if (this == null) return emptyList()
        val out = ArrayList<String>(length())
        for (i in 0 until length()) {
            if (isNull(i)) continue
            val s = optString(i, "").trim()
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }
}
