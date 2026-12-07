package com.peng.ainewshub.data.net

import java.net.URI

/**
 * 网页标题有效性校验 —— 防止 WebView 加载初期、重定向或出错时返回的原始 URL / 占位标题
 * 覆写收藏、稍后读、浏览历史中已经保存好的有效标题。
 */
object WebTitleFilter {

    private const val READER_SENTINEL = "#ainewshub-reader"

    private val SCHEME_PREFIXES = listOf(
        "http://",
        "https://",
        "file://",
        "data:",
        "about:",
        "chrome-error://",
        "javascript:",
        "blob:"
    )

    private val PLACEHOLDER_TITLES = setOf(
        "about:blank",
        "webpage not available",
        "网页无法打开",
        "无法打开网页",
        "untitled",
        "loading",
        "loading...",
        "loading…",
        "加载中",
        "加载中...",
        "加载中…"
    )

    /** 匹配无 scheme、但包含域名与路径的 URL 形态（如 `example.com/a/b`、`sub.domain.org:8080/x`）。 */
    private val SCHEMELESS_URL_WITH_PATH_REGEX = Regex(
        """^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)*\.[a-z]{2,}(?::\d+)?/.*$""",
        RegexOption.IGNORE_CASE
    )

    /**
     * 判断 [candidate] 是否可作为真实网页标题使用/回写。
     *
     * 过滤掉：
     *  - 空白、阅读模式哨兵、已知占位/错误页标题；
     *  - 带 scheme 的 URL（`http(s)://`、`about:`、`chrome-error://` 等）；
     *  - Chromium 在 `<title>` 未就绪时回传的无 scheme URL（与 [pageUrl] 去 scheme/www 后一致或呈前缀关系，或呈 `domain.tld/path` 形态）。
     */
    fun isUsableWebTitle(candidate: String?, pageUrl: String? = null): Boolean {
        val trimmed = candidate?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        if (trimmed.contains(READER_SENTINEL, ignoreCase = true)) return false

        val lower = trimmed.lowercase()
        if (lower in PLACEHOLDER_TITLES) return false
        if (SCHEME_PREFIXES.any { lower.startsWith(it) }) return false

        val hasWhitespace = trimmed.any { it.isWhitespace() }
        if (!hasWhitespace) {
            if (SCHEMELESS_URL_WITH_PATH_REGEX.matches(trimmed)) return false

            if (!pageUrl.isNullOrBlank()) {
                val normCandidate = normalizeForUrlCompare(trimmed)
                val normPage = normalizeForUrlCompare(pageUrl)
                if (normCandidate.isNotEmpty() && normPage.isNotEmpty()) {
                    if (normCandidate == normPage) return false
                    // WebView 常省略 query/hash 或仅保留域名/路径前缀
                    if (normPage.startsWith("$normCandidate/") ||
                        normPage.startsWith("$normCandidate?") ||
                        normPage.startsWith("$normCandidate#")
                    ) return false
                    if (normCandidate.startsWith("$normPage/") ||
                        normCandidate.startsWith("$normPage?") ||
                        normCandidate.startsWith("$normPage#")
                    ) return false
                }
                val pageHost = extractNormalizedHost(pageUrl)
                if (pageHost != null && normCandidate == pageHost) return false
            }
        }
        return true
    }

    private fun normalizeForUrlCompare(raw: String): String {
        var s = raw.trim()
            .substringBefore(READER_SENTINEL)
            .lowercase()
        if (s.startsWith("https://")) s = s.removePrefix("https://")
        else if (s.startsWith("http://")) s = s.removePrefix("http://")
        if (s.startsWith("www.")) s = s.removePrefix("www.")
        return s.trimEnd('/')
    }

    private fun extractNormalizedHost(url: String): String? = runCatching {
        URI(url.trim().substringBefore(READER_SENTINEL))
            .host
            ?.lowercase()
            ?.removePrefix("www.")
            ?.takeIf { it.isNotEmpty() }
    }.getOrNull()
}
