package com.peng.ainewshub.ui.webview

import java.net.URI

/**
 * 分享链接清洗与文本格式化 —— 纯 Kotlin 逻辑(无 Android 框架依赖,JVM 单测直测)。
 */

/** 常见营销/来源追踪参数名(小写匹配);另外所有 `utm_*` 前缀一律剥离。 */
private val TRACKING_PARAMS = setOf(
    "fbclid",
    "gclid",
    "gbraid",
    "wbraid",
    "dclid",
    "msclkid",
    "mc_cid",
    "mc_eid",
    "igshid",
    "igsh",
    "si",
    "spm",
    "scm",
    "from",
    "isappinstalled",
    "nsukey",
    "ref",
    "ref_src",
    "ref_url",
    "share_token",
    "share_id",
    "vd_source"
)

/**
 * 剥离 URL 中常见追踪参数,保留所有业务参数、顺序与 fragment。
 * 非 http(s) 或解析异常时原样返回。
 */
internal fun cleanShareUrl(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return trimmed
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return trimmed

    val rawQuery = uri.rawQuery ?: return trimmed
    if (rawQuery.isBlank()) return trimmed

    val kept = rawQuery.split('&').filter { pair ->
        if (pair.isEmpty()) return@filter false
        val key = pair.substringBefore('=').lowercase()
        !key.startsWith("utm_") && key !in TRACKING_PARAMS
    }

    // 未移除任何参数时原样返回,避免改变编码细节
    val originalPairs = rawQuery.split('&').filter { it.isNotEmpty() }
    if (kept.size == originalPairs.size) return trimmed

    val qIndex = trimmed.indexOf('?')
    if (qIndex < 0) return trimmed
    val hashIndex = trimmed.indexOf('#', startIndex = qIndex)
    val base = trimmed.substring(0, qIndex)
    val fragment = if (hashIndex >= 0) trimmed.substring(hashIndex) else ""

    return buildString {
        append(base)
        if (kept.isNotEmpty()) {
            append('?')
            append(kept.joinToString("&"))
        }
        append(fragment)
    }
}

/**
 * 拼接默认分享文案:「标题 + 换行 + 清洗后的链接」。
 * 标题为空时退化为纯链接。
 */
internal fun formatShareText(title: String, url: String): String {
    val cleanUrl = cleanShareUrl(url)
    val cleanTitle = title.trim()
    if (cleanTitle.isEmpty()) return cleanUrl
    return "$cleanTitle\n$cleanUrl"
}

/**
 * 生成 Markdown 链接:`[标题](清洗后的链接)`。
 * 转义标题中的方括号;标题为空时回退为域名或链接。
 */
internal fun formatMarkdownLink(title: String, url: String): String {
    val cleanUrl = cleanShareUrl(url)
    val label = title.trim()
        .ifEmpty { extractDisplayHost(cleanUrl).ifEmpty { cleanUrl } }
        .replace("[", "\\[")
        .replace("]", "\\]")
    return "[$label]($cleanUrl)"
}

/** 提取用于展示的干净域名(去除前导 `www.`)。 */
internal fun extractDisplayHost(url: String): String {
    val host = runCatching { URI(url.trim()).host }.getOrNull().orEmpty()
    return host.removePrefix("www.")
}

/**
 * 归一化域名供「按域名自动阅读」匹配:仅接受 http(s),转小写并去除 `www.` / `m.` 前缀。
 * 非 http(s) 或解析失败返回 null。
 */
internal fun normalizeReaderHost(url: String): String? {
    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host?.lowercase()?.trim().orEmpty()
    if (host.isEmpty()) return null
    return host.removePrefix("www.").removePrefix("m.").takeIf { it.isNotEmpty() }
}

private const val MAX_QUOTE_CHARS = 320

/**
 * 规范化网页划词摘录:压缩行内多余空格与连续空行,过长截断并补省略号。
 * 纯空白返回 null。
 */
internal fun normalizeSelectionQuote(raw: String): String? {
    val cleaned = raw
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .lines()
        .map { it.replace(Regex("[ \\t\\u00A0]+"), " ").trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
        .trim()
    if (cleaned.isEmpty()) return null
    return if (cleaned.length > MAX_QUOTE_CHARS) {
        cleaned.take(MAX_QUOTE_CHARS - 1).trimEnd() + "…"
    } else {
        cleaned
    }
}

/**
 * 格式化「复制引用」文本:适配群聊与 Markdown 笔记。
 * 例:
 * > 金句内容
 *
 * -- 文章标题
 * https://clean-url
 */
internal fun formatQuoteText(quote: String, title: String, url: String): String {
    val cleanQuote = normalizeSelectionQuote(quote) ?: return formatShareText(title, url)
    val cleanUrl = cleanShareUrl(url)
    val cleanTitle = title.trim()
    val quotedLines = cleanQuote.lines().joinToString("\n") { "> $it" }
    return buildString {
        append(quotedLines)
        append("\n\n")
        if (cleanTitle.isNotEmpty()) {
            append("-- ")
            append(cleanTitle)
            append('\n')
        }
        append(cleanUrl)
    }
}
