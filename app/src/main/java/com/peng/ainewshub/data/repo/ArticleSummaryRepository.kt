package com.peng.ainewshub.data.repo

import android.content.Context
import com.peng.ainewshub.data.HtmlUtil
import com.peng.ainewshub.data.db.AppDatabase
import com.peng.ainewshub.data.db.ArticleSummaryDao
import com.peng.ainewshub.data.db.ArticleSummaryEntity
import com.peng.ainewshub.data.net.AiChatClient
import com.peng.ainewshub.data.prefs.AiConfig
import com.peng.ainewshub.data.prefs.AiUsageStore
import com.peng.ainewshub.ui.webview.cleanShareUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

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
 * 流式增量解析出的部分结构化总结：未闭合的字段随 SSE 吐字实时更新，
 * 让 UI 直接复用正式排版渲染，实现边生成边可读、结束零跳变。
 */
internal data class PartialArticleSummary(
    val tldr: String = "",
    val keyPoints: List<String> = emptyList(),
    val contextNotes: List<String> = emptyList(),
    val fallbackText: String = "",
    val activeField: ActiveField = ActiveField.NONE
) {
    enum class ActiveField { NONE, TLDR, KEY_POINTS, CONTEXT_NOTES, FALLBACK }

    val hasVisibleContent: Boolean
        get() = tldr.isNotBlank() ||
            keyPoints.isNotEmpty() ||
            contextNotes.isNotEmpty() ||
            fallbackText.isNotBlank()
}

/** 归一化总结语言键，保证 `article_summaries` 复合主键一致。 */
internal fun normalizeSummaryLang(lang: String): String =
    lang.trim().lowercase().ifEmpty { "zh" }

/** 将持久化实体转为 UI 消费的 [ArticleSummary]。 */
fun ArticleSummaryEntity.toArticleSummary(fromCache: Boolean = true): ArticleSummary =
    ArticleSummary(
        tldr = tldr,
        keyPoints = runCatching { JSONArray(keyPointsJson) }.getOrNull().toTrimmedStrings(),
        contextNotes = runCatching { JSONArray(contextNotesJson) }.getOrNull().toTrimmedStrings(),
        fallbackText = fallbackText,
        reasoningContent = reasoningContent,
        model = model,
        thinkingEnabled = thinkingEnabled,
        reasoningEffort = reasoningEffort?.takeIf { it.isNotBlank() },
        truncated = truncated,
        fromCache = fromCache,
        generatedAtMs = generatedAt
    )

/**
 * 网页 AI 总结 Repository:复用 [AiChatClient] 与 [AiUsageStore]，持久化于 Room
 * `article_summaries` 表（替代旧 `cacheDir/ai_summary_cache/`），带同 URL 并发去重。
 */
class ArticleSummaryRepository(
    context: Context,
    private val dao: ArticleSummaryDao = AppDatabase.get(context).articleSummaryDao(),
    private val chatClient: AiChatClient = AiChatClient()
) {
    private val appContext = context.applicationContext
    private val usageStore = AiUsageStore(appContext)
    private val locks = mutableMapOf<String, Mutex>()
    private val locksGuard = Mutex()

    private suspend fun lockFor(key: String): Mutex = locksGuard.withLock {
        locks.getOrPut(key) { Mutex() }
    }

    /** 分页总结列表（按生成时间倒序）。 */
    fun observePage(limit: Int): Flow<List<ArticleSummaryEntity>> = dao.observePage(limit)

    /** 全部总结记录流（按生成时间倒序，供稍后读等列表联动展示）。 */
    fun observeAll(): Flow<List<ArticleSummaryEntity>> = dao.observeAll()

    /** 总结总数流。 */
    fun observeCount(): Flow<Int> = dao.observeCount()

    /** 删除单条总结记录。 */
    suspend fun delete(cleanUrl: String, lang: String) = dao.delete(cleanUrl, lang)

    /** 原样恢复一条总结记录（撤销删除用）。 */
    suspend fun restore(entity: ArticleSummaryEntity) = dao.upsert(entity)

    /** 清空全部总结记录。 */
    suspend fun clearAll() = dao.clearAll()

    /** 读取指定 URL 的有效持久化总结（不发网络请求）；未命中返回 null。 */
    suspend fun getCached(url: String, lang: String): ArticleSummary? {
        val clean = cleanShareUrl(url)
        if (clean.isEmpty()) return null
        val normLang = normalizeSummaryLang(lang)
        val entity = dao.get(clean, normLang) ?: return null
        val summary = entity.toArticleSummary(fromCache = true)
        return if (summary.isStructured || summary.fallbackText.isNotBlank()) summary else null
    }

    /** 仅判断是否存在已保存总结（用于顶栏按钮高亮）。 */
    suspend fun hasCached(url: String, lang: String): Boolean =
        getCached(url, lang) != null

    /**
     * 总结网页正文。
     *
     * @param url 当前页 URL(内部会剥离追踪参数做主键 cleanUrl)
     * @param title 网页标题(作为上下文线索给模型并持久化展示)
     * @param rawContent 网页纯文本或 HTML(内部若含 HTML 标签可由调用方先剥离,也可经 [stripHtmlToPlainText])
     * @param lang 输出语言:`"zh"` 或 `"en"`
     * @param config 用户 AI 配置(须 [AiConfig.isSummaryReady])
     * @param source 来源标签（可空，供 AI 总结历史列表展示）
     * @param forceRefresh true 绕过已保存记录强制重新生成并覆盖
     */
    suspend fun summarize(
        url: String,
        title: String,
        rawContent: String,
        lang: String,
        config: AiConfig,
        source: String? = null,
        forceRefresh: Boolean = false,
        onStreamProgress: ((reasoning: String, content: String) -> Unit)? = null
    ): Result<ArticleSummary> {
        val clean = cleanShareUrl(url)
        val normLang = normalizeSummaryLang(lang)
        val lockKey = "$clean|$normLang"
        val mutex = lockFor(lockKey)
        return try {
            mutex.withLock {
                if (!forceRefresh) {
                    getCached(url, normLang)?.let { return@withLock Result.success(it) }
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

                val isEnglish = normLang.startsWith("en")
                val systemPrompt = if (isEnglish) SYSTEM_PROMPT_EN else SYSTEM_PROMPT_ZH
                val userPrompt = buildUserPrompt(title, prepared.text, isEnglish)

                val chatResult = if (onStreamProgress != null) {
                    val accReasoning = StringBuilder()
                    val accContent = StringBuilder()
                    chatClient.chatStream(
                        config = summaryConfig,
                        system = systemPrompt,
                        user = userPrompt,
                        temperature = 0.3,
                        longOutput = true,
                        thinking = thinking
                    ) { contentDelta, reasoningDelta ->
                        if (reasoningDelta.isNotEmpty()) accReasoning.append(reasoningDelta)
                        if (contentDelta.isNotEmpty()) accContent.append(contentDelta)
                        onStreamProgress(accReasoning.toString(), accContent.toString())
                    }.getOrElse { e ->
                        return@withLock Result.failure(e)
                    }
                } else {
                    chatClient.chat(
                        config = summaryConfig,
                        system = systemPrompt,
                        user = userPrompt,
                        temperature = 0.3,
                        longOutput = true,
                        thinking = thinking
                    ).getOrElse { e ->
                        return@withLock Result.failure(e)
                    }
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
                if (clean.isNotEmpty() && (parsed.isStructured || parsed.fallbackText.isNotBlank())) {
                    val existing = dao.get(clean, normLang)
                    dao.upsert(
                        ArticleSummaryEntity(
                            cleanUrl = clean,
                            lang = normLang,
                            url = url,
                            title = title.trim().ifBlank { existing?.title ?: url },
                            host = hostOf(url),
                            source = source ?: existing?.source,
                            tldr = parsed.tldr,
                            keyPointsJson = JSONArray(parsed.keyPoints).toString(),
                            contextNotesJson = JSONArray(parsed.contextNotes).toString(),
                            fallbackText = parsed.fallbackText,
                            reasoningContent = parsed.reasoningContent,
                            model = parsed.model,
                            thinkingEnabled = parsed.thinkingEnabled,
                            reasoningEffort = parsed.reasoningEffort,
                            truncated = parsed.truncated,
                            generatedAt = now
                        )
                    )
                }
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

/**
 * 容错增量解析 SSE 吐出中的半成品 JSON 总结：
 * - 支持可选 Markdown 代码围栏前缀；
 * - 未闭合的 `tldr` 字符串及 `key_points` / `context_notes` 数组尾项均可实时提取；
 * - 末尾不完整转义符（如孤立 `\` 或截断的 `\u4e`）暂缓输出，避免 UI 闪烁乱码；
 * - 若模型明显未输出 JSON（前 20+ 字符无 `{` 且非围栏），安全降级为流式纯文本。
 */
internal fun parseStreamingSummary(raw: String): PartialArticleSummary {
    if (raw.isBlank()) return PartialArticleSummary()
    val trimmedStart = raw.trimStart()
    val body = if (trimmedStart.startsWith("```")) {
        val newlineIdx = trimmedStart.indexOf('\n')
        if (newlineIdx < 0) return PartialArticleSummary()
        trimmedStart.substring(newlineIdx + 1)
    } else {
        trimmedStart
    }

    val openBrace = body.indexOf('{')
    if (openBrace < 0) {
        val trimmed = body.trim()
        return if (trimmed.length >= 20 && !trimmed.startsWith("`")) {
            PartialArticleSummary(
                fallbackText = body.trimStart(),
                activeField = PartialArticleSummary.ActiveField.FALLBACK
            )
        } else {
            PartialArticleSummary()
        }
    }

    var tldr = ""
    val keyPoints = mutableListOf<String>()
    val contextNotes = mutableListOf<String>()
    var activeField = PartialArticleSummary.ActiveField.NONE

    var i = openBrace + 1
    while (i < body.length) {
        i = skipJsonWsAndCommas(body, i)
        if (i >= body.length || body[i] == '}') break
        if (body[i] != '"') break

        val keyRes = readPartialJsonString(body, i)
        if (!keyRes.closed) break
        i = skipJsonWs(body, keyRes.nextIndex)
        if (i >= body.length || body[i] != ':') break
        i = skipJsonWs(body, i + 1)
        if (i >= body.length) break

        when (keyRes.value) {
            "tldr" -> {
                if (body[i] == '"') {
                    val valRes = readPartialJsonString(body, i)
                    tldr = if (valRes.closed) valRes.value.trim() else valRes.value.trimStart()
                    i = valRes.nextIndex
                    if (!valRes.closed) {
                        activeField = PartialArticleSummary.ActiveField.TLDR
                        break
                    }
                } else {
                    val skipped = skipJsonValue(body, i)
                    if (!skipped.closed) break
                    i = skipped.nextIndex
                }
            }
            "key_points", "keyPoints" -> {
                if (body[i] == '[') {
                    val arrRes = readPartialJsonStringArray(body, i)
                    keyPoints.addAll(arrRes.items)
                    i = arrRes.nextIndex
                    if (!arrRes.closed) {
                        activeField = PartialArticleSummary.ActiveField.KEY_POINTS
                        break
                    }
                } else {
                    val skipped = skipJsonValue(body, i)
                    if (!skipped.closed) break
                    i = skipped.nextIndex
                }
            }
            "context_notes", "contextNotes" -> {
                if (body[i] == '[') {
                    val arrRes = readPartialJsonStringArray(body, i)
                    contextNotes.addAll(arrRes.items)
                    i = arrRes.nextIndex
                    if (!arrRes.closed) {
                        activeField = PartialArticleSummary.ActiveField.CONTEXT_NOTES
                        break
                    }
                } else {
                    val skipped = skipJsonValue(body, i)
                    if (!skipped.closed) break
                    i = skipped.nextIndex
                }
            }
            else -> {
                val skipped = skipJsonValue(body, i)
                if (!skipped.closed) break
                i = skipped.nextIndex
            }
        }
    }

    return PartialArticleSummary(
        tldr = tldr,
        keyPoints = keyPoints,
        contextNotes = contextNotes,
        activeField = activeField
    )
}

private data class PartialStringResult(val value: String, val closed: Boolean, val nextIndex: Int)
private data class PartialArrayResult(val items: List<String>, val closed: Boolean, val nextIndex: Int)
private data class SkipResult(val closed: Boolean, val nextIndex: Int)

private fun skipJsonWs(src: String, start: Int): Int {
    var i = start
    while (i < src.length && src[i].isWhitespace()) i++
    return i
}

private fun skipJsonWsAndCommas(src: String, start: Int): Int {
    var i = start
    while (i < src.length && (src[i].isWhitespace() || src[i] == ',')) i++
    return i
}

/** 从开引号 [startQuote] 起读取 JSON 字符串；流未闭合时暂缓不完整转义序列。 */
private fun readPartialJsonString(src: String, startQuote: Int): PartialStringResult {
    val sb = StringBuilder()
    var i = startQuote + 1
    while (i < src.length) {
        val ch = src[i]
        if (ch == '"') {
            return PartialStringResult(sb.toString(), closed = true, nextIndex = i + 1)
        }
        if (ch == '\\') {
            if (i + 1 >= src.length) {
                return PartialStringResult(sb.toString(), closed = false, nextIndex = src.length)
            }
            when (val esc = src[i + 1]) {
                '"', '\\', '/' -> {
                    sb.append(esc)
                    i += 2
                }
                'n' -> {
                    sb.append('\n')
                    i += 2
                }
                'r' -> {
                    sb.append('\r')
                    i += 2
                }
                't' -> {
                    sb.append('\t')
                    i += 2
                }
                'b' -> {
                    sb.append('\b')
                    i += 2
                }
                'f' -> {
                    sb.append('\u000C')
                    i += 2
                }
                'u' -> {
                    if (i + 6 > src.length) {
                        return PartialStringResult(sb.toString(), closed = false, nextIndex = src.length)
                    }
                    val code = src.substring(i + 2, i + 6).toIntOrNull(16)
                    if (code != null) {
                        sb.append(code.toChar())
                        i += 6
                    } else {
                        sb.append(esc)
                        i += 2
                    }
                }
                else -> {
                    sb.append(esc)
                    i += 2
                }
            }
        } else {
            sb.append(ch)
            i++
        }
    }
    return PartialStringResult(sb.toString(), closed = false, nextIndex = src.length)
}

/** 从开括号 `[` 起读取字符串数组；最后一项未闭合且已有可读文字时实时纳入。 */
private fun readPartialJsonStringArray(src: String, startBracket: Int): PartialArrayResult {
    val items = mutableListOf<String>()
    var i = startBracket + 1
    while (i < src.length) {
        i = skipJsonWsAndCommas(src, i)
        if (i >= src.length) return PartialArrayResult(items, closed = false, nextIndex = i)
        if (src[i] == ']') return PartialArrayResult(items, closed = true, nextIndex = i + 1)
        if (src[i] == '"') {
            val strRes = readPartialJsonString(src, i)
            i = strRes.nextIndex
            if (strRes.closed) {
                val clean = strRes.value.trim()
                if (clean.isNotEmpty()) items.add(clean)
            } else {
                val clean = strRes.value.trimStart()
                // 避免刚吐出 "*" 或 "**" 时渲染出空心孤立圆点
                if (clean.isNotEmpty() && !clean.all { it == '*' || it.isWhitespace() }) {
                    items.add(clean)
                }
                return PartialArrayResult(items, closed = false, nextIndex = i)
            }
        } else {
            val skipped = skipJsonValue(src, i)
            if (!skipped.closed) return PartialArrayResult(items, closed = false, nextIndex = skipped.nextIndex)
            i = skipped.nextIndex
        }
    }
    return PartialArrayResult(items, closed = false, nextIndex = i)
}

/** 跳过未知字段的任意 JSON 值（字符串 / 嵌套对象 / 嵌套数组 / 原始字面量）。 */
private fun skipJsonValue(src: String, start: Int): SkipResult {
    if (start >= src.length) return SkipResult(closed = false, nextIndex = start)
    return when (src[start]) {
        '"' -> {
            val res = readPartialJsonString(src, start)
            SkipResult(closed = res.closed, nextIndex = res.nextIndex)
        }
        '{', '[' -> {
            var depth = 0
            var i = start
            while (i < src.length) {
                when (src[i]) {
                    '"' -> {
                        val res = readPartialJsonString(src, i)
                        if (!res.closed) return SkipResult(closed = false, nextIndex = res.nextIndex)
                        i = res.nextIndex
                    }
                    '{', '[' -> {
                        depth++
                        i++
                    }
                    '}', ']' -> {
                        depth--
                        i++
                        if (depth == 0) return SkipResult(closed = true, nextIndex = i)
                    }
                    else -> i++
                }
            }
            SkipResult(closed = false, nextIndex = src.length)
        }
        else -> {
            var i = start
            while (i < src.length && src[i] != ',' && src[i] != '}' && src[i] != ']' && !src[i].isWhitespace()) {
                i++
            }
            SkipResult(closed = i < src.length, nextIndex = i)
        }
    }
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
