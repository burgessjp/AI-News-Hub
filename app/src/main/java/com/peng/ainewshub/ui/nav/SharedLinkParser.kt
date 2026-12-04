package com.peng.ainewshub.ui.nav

import java.net.URI

/**
 * 外部 App 经系统分享面板(`ACTION_SEND` + `text/plain`)传入的网页链接。
 *
 * @property url 已校验为合法的 `http://` 或 `https://` URL
 * @property title 从分享主题/正文提取的初始标题(可能为空,打开 WebView 后由页面标题回写)
 */
internal data class SharedLink(
    val url: String,
    val title: String
)

private val HTTP_URL_REGEX = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)

/** 识别以非 http(s) scheme 开头的单段 URI(如 `ainewshub://...`、`file://...`)。 */
private val NON_HTTP_URI_PREFIX = Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*://""")

/** 容易在自然语言文本中被顺带吞入 URL 尾部的标点。 */
private const val TRAILING_PUNCTUATION = ".,;:!?'\"。，；：！？、》」』】）〕〉’”"

/** 标题清洗后可接受的最大长度,避免把整段长分享文案当作标题。 */
private const val MAX_TITLE_LENGTH = 120

/**
 * 从系统 `ACTION_SEND` 分享文本中提取首个合法 `http(s)` 链接与可选标题。
 *
 * 规则:
 *  - URL: 匹配首个 `http://` 或 `https://` 片段,智能剥离尾部非配对括号与中英文标点,
 *    经 [URI] 校验 host 非空(拒绝 `file://`/`javascript:` 及裸 `https://`)。
 *  - 标题: 优先取非空且非纯 URL 的 [subject];否则取 [text] 剔除 URL 后的残余文案。
 *  - 提取不到合法链接返回 `null`。
 */
internal fun extractSharedLink(text: String?, subject: String? = null): SharedLink? {
    val rawText = text?.trim().orEmpty()
    if (rawText.isEmpty()) return null
    // 整段是其他自定义 scheme 的单段 URI(如 `ainewshub://web?url=https://...`),不从中抠内嵌 URL
    if (!rawText.any { it.isWhitespace() } &&
        NON_HTTP_URI_PREFIX.containsMatchIn(rawText) &&
        !rawText.startsWith("http://", ignoreCase = true) &&
        !rawText.startsWith("https://", ignoreCase = true)
    ) {
        return null
    }

    var matchedRaw: String? = null
    var cleanUrl: String? = null
    for (match in HTTP_URL_REGEX.findAll(rawText)) {
        // 避免从 `foo=https://...` 等参数片段中误抠内嵌 URL
        val prev = rawText.getOrNull(match.range.first - 1)
        if (prev != null && (prev == '=' || prev in 'a'..'z' || prev in 'A'..'Z' || prev in '0'..'9')) {
            continue
        }
        val candidate = trimTrailingUrlNoise(match.value)
        if (isValidHttpUrl(candidate)) {
            matchedRaw = match.value
            cleanUrl = candidate
            break
        }
    }
    val url = cleanUrl ?: return null

    val resolvedTitle = resolveTitle(subject = subject, rawText = rawText, matchedUrl = matchedRaw!!)
    return SharedLink(url = url, title = resolvedTitle)
}

/** 剥离 URL 尾部标点与未配对的闭括号(保留如 Wikipedia `AI_(film)` 的成对括号)。 */
private fun trimTrailingUrlNoise(raw: String): String {
    var end = raw.length
    while (end > 0) {
        val ch = raw[end - 1]
        when {
            ch in TRAILING_PUNCTUATION -> end--
            ch == ')' && hasUnmatchedCloser(raw, end, '(', ')') -> end--
            ch == ']' && hasUnmatchedCloser(raw, end, '[', ']') -> end--
            ch == '}' && hasUnmatchedCloser(raw, end, '{', '}') -> end--
            else -> break
        }
    }
    return raw.substring(0, end)
}

private fun hasUnmatchedCloser(s: String, endExclusive: Int, open: Char, close: Char): Boolean {
    var opens = 0
    var closes = 0
    for (i in 0 until endExclusive) {
        when (s[i]) {
            open -> opens++
            close -> closes++
        }
    }
    return closes > opens
}

private fun isValidHttpUrl(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != "http" && scheme != "https") return false
    return !uri.host.isNullOrBlank()
}

private fun resolveTitle(subject: String?, rawText: String, matchedUrl: String): String {
    val cleanSubject = subject?.trim().orEmpty()
    if (cleanSubject.isNotEmpty() && !isValidHttpUrl(cleanSubject)) {
        return normalizeTitle(cleanSubject)
    }
    val remainder = rawText
        .replaceFirst(matchedUrl, " ")
        .trim()
        .trim('-', '|', ':', '：', '—', '–', '(', ')', '[', ']', '（', '）')
        .trim()
    return normalizeTitle(remainder)
}

private fun normalizeTitle(raw: String): String {
    val collapsed = raw.replace(Regex("""\s+"""), " ").trim()
    return if (collapsed.length > MAX_TITLE_LENGTH) {
        collapsed.take(MAX_TITLE_LENGTH).trimEnd()
    } else {
        collapsed
    }
}
