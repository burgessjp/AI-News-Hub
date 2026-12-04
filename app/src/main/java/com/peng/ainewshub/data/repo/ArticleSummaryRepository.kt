package com.peng.ainewshub.data.repo

import android.content.Context
import com.peng.ainewshub.data.HtmlUtil
import com.peng.ainewshub.data.net.AiChatClient
import com.peng.ainewshub.data.prefs.AiConfig
import com.peng.ainewshub.data.prefs.AiUsageStore
import com.peng.ainewshub.ui.webview.cleanShareUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 网页 AI 结构化总结结果。
 *
 * - 结构化解析成功:[tldr] 与 [keyPoints] 渲染为「一句话结论 + 核心要点 + 可选背景/局限」;
 * - 模型未严格按 JSON 返回时降级:[fallbackText] 非空,UI 直接以纯文本展示,不误报失败;
 * - [reasoningContent] 保留开启思考模式时的思维链,供 UI 折叠查看。
 */
data class ArticleSummary(
    val tldr: String,
    val keyPoints: List<String>,
    val contextNotes: List<String> = emptyList(),
    val fallbackText: String = "",
    val reasoningContent: String = "",
    val model: String = "",
    val thinkingEnabled: Boolean = false,
    val reasoningEffort: String? = null,
    val truncated: Boolean = false,
    val fromCache: Boolean = false,
    val generatedAtMs: Long = 0L
) {
    val isStructured: Boolean
        get() = tldr.isNotBlank() || keyPoints.isNotEmpty()
}

/** 清洗并截断后的正文输入。 */
internal data class PreparedSummaryInput(
    val text: String,
    val truncated: Boolean
)

/**
 * 网页 AI 总结磁盘缓存(`cacheDir/ai_summary_cache/`) —— 同 [com.peng.ainewshub.ui.webview.ReaderArticleCache] 范式:
 * - Key = `sha256(cleanShareUrl(url) + "|" + lang)`;
 * - 原子落盘(.tmp → renameTo),14 天 TTL,200 篇 / 5MB LRU 淘汰;
 * - 位于 `cacheDir` 下,自动纳入 [com.peng.ainewshub.data.CacheManager] 统计与清理。
 */
internal class ArticleSummaryCache(
    private val cacheDir: File,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val ttlMs: Long = DEFAULT_TTL_MS
) {
    constructor(context: Context) : this(File(context.cacheDir, CACHE_DIR_NAME))

    suspend fun get(
        url: String,
        lang: String,
        nowMs: Long = System.currentTimeMillis()
    ): ArticleSummary? = withContext(Dispatchers.IO) {
        val file = fileFor(url, lang) ?: return@withContext null
        if (!file.isFile) return@withContext null
        runCatching {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val savedAt = obj.optLong("generatedAtMs", 0L)
            if (savedAt <= 0L || nowMs - savedAt > ttlMs) {
                file.delete()
                return@runCatching null
            }
            val summary = ArticleSummary(
                tldr = obj.optString("tldr"),
                keyPoints = obj.optJSONArray("keyPoints").toTrimmedStrings(),
                contextNotes = obj.optJSONArray("contextNotes").toTrimmedStrings(),
                fallbackText = obj.optString("fallbackText"),
                reasoningContent = obj.optString("reasoningContent"),
                model = obj.optString("model"),
                thinkingEnabled = obj.optBoolean("thinkingEnabled", false),
                reasoningEffort = obj.optString("reasoningEffort").takeIf { it.isNotBlank() },
                truncated = obj.optBoolean("truncated", false),
                fromCache = true,
                generatedAtMs = savedAt
            )
            if (!summary.isStructured && summary.fallbackText.isBlank()) {
                file.delete()
                return@runCatching null
            }
            file.setLastModified(nowMs)
            summary
        }.getOrElse {
            runCatching { file.delete() }
            null
        }
    }

    suspend fun has(url: String, lang: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        get(url, lang, nowMs) != null

    suspend fun put(
        url: String,
        lang: String,
        summary: ArticleSummary,
        nowMs: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        if (!summary.isStructured && summary.fallbackText.isBlank()) return@withContext
        val target = fileFor(url, lang) ?: return@withContext
        runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val payload = JSONObject().apply {
                put("tldr", summary.tldr)
                put("keyPoints", JSONArray(summary.keyPoints))
                put("contextNotes", JSONArray(summary.contextNotes))
                put("fallbackText", summary.fallbackText)
                put("reasoningContent", summary.reasoningContent)
                put("model", summary.model)
                put("thinkingEnabled", summary.thinkingEnabled)
                if (!summary.reasoningEffort.isNullOrBlank()) {
                    put("reasoningEffort", summary.reasoningEffort)
                }
                put("truncated", summary.truncated)
                put("generatedAtMs", summary.generatedAtMs.takeIf { it > 0L } ?: nowMs)
            }.toString()
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeText(payload, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target.setLastModified(nowMs)
            pruneIfNeeded()
        }
    }

    suspend fun remove(url: String, lang: String) = withContext(Dispatchers.IO) {
        runCatching { fileFor(url, lang)?.delete() }
        Unit
    }

    private fun fileFor(url: String, lang: String): File? {
        val clean = cleanShareUrl(url)
        if (clean.isEmpty()) return null
        val normLang = lang.trim().lowercase().ifEmpty { "zh" }
        return File(cacheDir, "${sha256Hex("$clean|$normLang")}.json")
    }

    private fun pruneIfNeeded() {
        val files = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return
        var totalBytes = files.sumOf { it.length() }
        if (files.size <= maxEntries && totalBytes <= maxBytes) return

        val sorted = files.sortedBy { it.lastModified() }
        var remaining = sorted.size
        for (f in sorted) {
            if (remaining <= maxEntries && totalBytes <= maxBytes) break
            val len = f.length()
            if (f.delete()) {
                remaining--
                totalBytes -= len
            }
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append(HEX[v ushr 4])
                append(HEX[v and 0x0F])
            }
        }
    }

    companion object {
        const val CACHE_DIR_NAME = "ai_summary_cache"
        private const val DEFAULT_MAX_ENTRIES = 200
        private const val DEFAULT_MAX_BYTES = 5L * 1024L * 1024L
        private const val DEFAULT_TTL_MS = 14L * 24L * 60L * 60L * 1000L
        private val HEX = "0123456789abcdef".toCharArray()
    }
}

/**
 * 网页 AI 总结 Repository:复用 [AiChatClient] 与 [AiUsageStore],带磁盘缓存与同 URL 并发去重。
 */
class ArticleSummaryRepository(
    context: Context,
    private val chatClient: AiChatClient = AiChatClient()
) {
    private val appContext = context.applicationContext
    private val cache = ArticleSummaryCache(appContext)
    private val usageStore = AiUsageStore(appContext)
    private val locks = mutableMapOf<String, Mutex>()
    private val locksGuard = Mutex()

    private suspend fun lockFor(key: String): Mutex = locksGuard.withLock {
        locks.getOrPut(key) { Mutex() }
    }

    /** 读取指定 URL 的有效缓存(不发网络请求);未命中返回 null。 */
    suspend fun getCached(url: String, lang: String): ArticleSummary? =
        cache.get(url, lang)

    /** 仅判断是否存在有效缓存(用于顶栏按钮高亮)。 */
    suspend fun hasCached(url: String, lang: String): Boolean =
        cache.has(url, lang)

    /**
     * 总结网页正文。
     *
     * @param url 当前页 URL(内部会剥离追踪参数做缓存 Key)
     * @param title 网页标题(作为上下文线索给模型)
     * @param rawContent 网页纯文本或 HTML(内部若含 HTML 标签可由调用方先剥离,也可经 [stripHtmlToPlainText])
     * @param lang 输出语言:`"zh"` 或 `"en"`
     * @param config 用户 AI 配置(须 [AiConfig.isSummaryReady])
     * @param forceRefresh true 绕过缓存强制重新生成并覆盖缓存
     */
    suspend fun summarize(
        url: String,
        title: String,
        rawContent: String,
        lang: String,
        config: AiConfig,
        forceRefresh: Boolean = false
    ): Result<ArticleSummary> {
        val lockKey = "${cleanShareUrl(url)}|$lang"
        val mutex = lockFor(lockKey)
        return try {
            mutex.withLock {
                if (!forceRefresh) {
                    cache.get(url, lang)?.let { return@withLock Result.success(it) }
                }

                val prepared = withContext(Dispatchers.Default) {
                    prepareSummaryInput(rawContent)
                } ?: return@withLock Result.failure(ShortContentException())

                val summaryConfig = config.forSummary()
                val effectiveEffort = if (config.summaryThinkingEnabled) {
                    config.summaryReasoningEffort.effectiveFor(config.provider)
                } else {
                    null
                }
                val thinking = if (config.summaryThinkingEnabled && effectiveEffort != null) {
                    AiChatClient.ThinkingOption.Enabled(effectiveEffort)
                } else {
                    AiChatClient.ThinkingOption.Disabled
                }

                val isEnglish = lang.lowercase().startsWith("en")
                val systemPrompt = if (isEnglish) SYSTEM_PROMPT_EN else SYSTEM_PROMPT_ZH
                val userPrompt = buildUserPrompt(title, prepared.text, isEnglish)

                val chatResult = chatClient.chat(
                    config = summaryConfig,
                    system = systemPrompt,
                    user = userPrompt,
                    temperature = 0.3,
                    longOutput = true,
                    thinking = thinking
                ).getOrElse { e ->
                    return@withLock Result.failure(e)
                }

                usageStore.record(
                    model = summaryConfig.model,
                    promptTokens = chatResult.promptTokens,
                    completionTokens = chatResult.completionTokens
                )

                val now = System.currentTimeMillis()
                val parsed = parseSummaryResponse(chatResult.content).copy(
                    reasoningContent = chatResult.reasoningContent,
                    model = summaryConfig.model,
                    thinkingEnabled = config.summaryThinkingEnabled,
                    reasoningEffort = effectiveEffort?.apiValue,
                    truncated = prepared.truncated,
                    fromCache = false,
                    generatedAtMs = now
                )
                cache.put(url, lang, parsed, now)
                Result.success(parsed)
            }
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            locksGuard.withLock {
                if (!mutex.isLocked) locks.remove(lockKey, mutex)
            }
        }
    }

    companion object {
        internal const val MIN_CONTENT_CHARS = 150
        internal const val DEFAULT_MAX_CHARS = 12_000
        private const val TRUNCATE_MARKER = "\n\n[...]\n\n"

        private val SYSTEM_PROMPT_ZH = """
            你是一个资深的科技与 AI 领域编辑。请阅读用户提供的网页正文，提炼出高信息密度、忠于原文且有洞察力的中文结构化总结。
            严格输出一个合法的 JSON 对象，不要包含任何多余说明或 Markdown 代码块围栏，字段如下：
            {
              "tldr": "一句话核心结论（40-80字，直击文章最重要的观点、发布内容或结论，帮助读者 3 秒判断是否值得精读）",
              "key_points": [
                "**精炼小标题**：具体说明（保留关键数据、技术名或结论，避免空话）",
                "**精炼小标题**：具体说明",
                "**精炼小标题**：具体说明"
              ],
              "context_notes": [
                "1-2 条 AI 洞察：基于原文分析对开发者或行业的实际影响、适用前提、潜在局限或值得关注的风险；若原文信息极少可返回 []"
              ]
            }
            要求：
            1. key_points 控制在 3-5 条，每条必须以「**2-8字小标题**：」开头，后接 1-2 句具体说明。
            2. context_notes 侧重提炼影响、前提与局限，避免简单重复 key_points。
            3. 严禁编造原文未提及的事实、数字或结论。
            4. 技术术语、产品名、代码标识符保留英文原文，其余全部使用简体中文。
        """.trimIndent()

        private val SYSTEM_PROMPT_EN = """
            You are a senior tech and AI editor. Read the provided web article and produce a high-signal, faithful, and insightful structured summary in English.
            Output strictly a single valid JSON object with no extra text or Markdown code fences:
            {
              "tldr": "One-sentence bottom-line takeaway (concise, helping the reader decide in 3 seconds if it's worth a deep read)",
              "key_points": [
                "**Short Label**: Specific explanation retaining concrete numbers, names, or findings",
                "**Short Label**: Specific explanation",
                "**Short Label**: Specific explanation"
              ],
              "context_notes": [
                "1-2 AI insights: practical impact for developers/industry, key assumptions, caveats, or limitations grounded in the article; return [] if none"
              ]
            }
            Rules:
            1. Keep key_points to 3-5 items; start each item with "**Short Label**: " followed by 1-2 concise sentences.
            2. Focus context_notes on implications, assumptions, or limitations rather than repeating key_points.
            3. Never invent facts, numbers, or claims not supported by the source text.
        """.trimIndent()
    }
}

/** 将 HTML 片段转为纯文本(供 ReaderArticleCache 命中路径复用)。 */
internal fun stripHtmlToPlainText(html: String): String =
    HtmlUtil.stripHtml(html)

/**
 * 清洗正文并按字符预算截断:
 * - 合并多余空白行/空格;
 * - 少于 [ArticleSummaryRepository.MIN_CONTENT_CHARS] 返回 null(不值得调 AI);
 * - 超出 [maxChars] 按「前 75% + 省略标记 + 后 25%」截取,兼顾开头背景与结尾结论。
 */
internal fun prepareSummaryInput(
    rawText: String,
    maxChars: Int = ArticleSummaryRepository.DEFAULT_MAX_CHARS
): PreparedSummaryInput? {
    val cleaned = rawText
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .lines()
        .map { it.trim().replace(Regex("[ \\t]+"), " ") }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
        .trim()
    if (cleaned.length < ArticleSummaryRepository.MIN_CONTENT_CHARS) return null
    if (cleaned.length <= maxChars) {
        return PreparedSummaryInput(text = cleaned, truncated = false)
    }
    val marker = "\n\n[...]\n\n"
    val budget = (maxChars - marker.length).coerceAtLeast(ArticleSummaryRepository.MIN_CONTENT_CHARS)
    val headLen = (budget * 3) / 4
    val tailLen = budget - headLen
    val head = cleaned.substring(0, headLen).trimEnd()
    val tail = cleaned.substring(cleaned.length - tailLen).trimStart()
    return PreparedSummaryInput(
        text = "$head$marker$tail",
        truncated = true
    )
}

internal fun buildUserPrompt(title: String, body: String, isEnglish: Boolean): String = buildString {
    val cleanTitle = title.trim()
    if (cleanTitle.isNotEmpty()) {
        append(if (isEnglish) "Title: " else "标题：")
        append(cleanTitle)
        append("\n\n")
    }
    append(if (isEnglish) "Article content:\n" else "正文内容：\n")
    append(body)
}

/**
 * 解析模型返回的 JSON 总结;剥离 Markdown 代码围栏与前后杂文,解析失败则安全降级为 [ArticleSummary.fallbackText]。
 */
internal fun parseSummaryResponse(raw: String): ArticleSummary {
    val trimmed = raw.trim()
    val candidate = stripCodeFence(trimmed)
    val jsonSlice = extractJsonObjectSlice(candidate)
    if (jsonSlice != null) {
        val parsed = runCatching { JSONObject(jsonSlice) }.getOrNull()
        if (parsed != null) {
            val tldr = parsed.optString("tldr").trim()
            val points = parsed.optJSONArray("key_points").toTrimmedStrings()
                .ifEmpty { parsed.optJSONArray("keyPoints").toTrimmedStrings() }
            val notes = parsed.optJSONArray("context_notes").toTrimmedStrings()
                .ifEmpty { parsed.optJSONArray("contextNotes").toTrimmedStrings() }
            if (tldr.isNotBlank() || points.isNotEmpty()) {
                return ArticleSummary(
                    tldr = tldr,
                    keyPoints = points,
                    contextNotes = notes
                )
            }
        }
    }
    return ArticleSummary(
        tldr = "",
        keyPoints = emptyList(),
        contextNotes = emptyList(),
        fallbackText = candidate.ifBlank { trimmed }
    )
}

/** 将总结格式化为适合复制/粘贴到笔记或聊天的纯文本。 */
internal fun formatSummaryForCopy(
    title: String,
    url: String,
    summary: ArticleSummary,
    isEnglish: Boolean
): String = buildString {
    val cleanTitle = title.trim()
    if (cleanTitle.isNotEmpty()) {
        append(cleanTitle)
        append("\n\n")
    }
    if (summary.isStructured) {
        if (summary.tldr.isNotBlank()) {
            append(if (isEnglish) "TL;DR: " else "核心结论：")
            append(summary.tldr)
            append("\n")
        }
        if (summary.keyPoints.isNotEmpty()) {
            if (summary.tldr.isNotBlank()) append("\n")
            append(if (isEnglish) "Key Points:\n" else "核心要点：\n")
            summary.keyPoints.forEach { point ->
                append("- ")
                append(point)
                append("\n")
            }
        }
        if (summary.contextNotes.isNotEmpty()) {
            append("\n")
            append(if (isEnglish) "AI Insights:\n" else "AI 洞察：\n")
            summary.contextNotes.forEach { note ->
                append("- ")
                append(note)
                append("\n")
            }
        }
    } else if (summary.fallbackText.isNotBlank()) {
        append(summary.fallbackText)
        append("\n")
    }
    val cleanUrl = cleanShareUrl(url)
    if (cleanUrl.isNotEmpty()) {
        append("\n")
        append(cleanUrl)
    }
}.trim()

private fun stripCodeFence(text: String): String {
    val match = Regex("^```(?:json)?\\s*\\n([\\s\\S]*?)\\n```$", RegexOption.IGNORE_CASE)
        .find(text.trim())
    return match?.groupValues?.get(1)?.trim() ?: text.trim()
}

private fun extractJsonObjectSlice(text: String): String? {
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start < 0 || end <= start) return null
    return text.substring(start, end + 1)
}

private fun JSONArray?.toTrimmedStrings(): List<String> {
    if (this == null) return emptyList()
    val out = ArrayList<String>(length())
    for (i in 0 until length()) {
        val s = optString(i).trim()
        if (s.isNotEmpty()) out.add(s)
    }
    return out
}
