package com.peng.ainewshub.data.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

/**
 * 轻量级网页标题抓取器 —— 供稍后读后台异步补全纯 URL 条目的标题。
 *
 * 约束与安全边界：
 *  - 经 [HttpClients.base] 派生短超时 client（不自建连接池）；
 *  - 仅接受 HTML/XHTML 响应，流式读取最多 [MAX_HTML_BYTES]（64 KB），避免误下大文件或二进制流；
 *  - 优先提取 `og:title` / `twitter:title`，回退 `<title>`；任何异常静默返回 null。
 */
object PageTitleFetcher {

    private const val MAX_HTML_BYTES = 64 * 1024
    private const val MAX_TITLE_LENGTH = 140

    private val client: OkHttpClient by lazy {
        HttpClients.base.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /** 在 IO 线程抓取网页头部并解析标题；失败或非 HTML 返回 null。 */
    suspend fun fetchTitle(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", HttpClients.DEFAULT_BROWSER_UA)
                .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.1")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body ?: return@runCatching null
                val contentType = body.contentType()
                val mime = contentType?.let { "${it.type}/${it.subtype}".lowercase() }
                if (mime != null && !mime.contains("html") && !mime.contains("xhtml")) {
                    return@runCatching null
                }
                val charset = contentType?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                val headBytes = readUpTo(body.byteStream(), MAX_HTML_BYTES)
                val html = decodeHtmlBytes(headBytes, charset)
                extractHtmlTitle(html)
            }
        }.getOrNull()
    }

    private fun readUpTo(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(maxBytes, 8192))
        val buf = ByteArray(4096)
        var total = 0
        while (total < maxBytes) {
            val n = input.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
            // 读到 </head> 即可提前停，省流量
            if (total >= 512 && out.toString("ISO-8859-1").contains("</head>", ignoreCase = true)) {
                break
            }
        }
        return out.toByteArray()
    }

    private fun decodeHtmlBytes(bytes: ByteArray, headerCharset: Charset): String {
        val text = String(bytes, headerCharset)
        // 若响应头未声明非 UTF-8 编码而 meta 声明了 GBK/GB18030，做一次兜底重解码
        if (headerCharset == Charsets.UTF_8) {
            val metaCharset = META_CHARSET_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim()
            if (!metaCharset.isNullOrEmpty() && !metaCharset.equals("utf-8", ignoreCase = true)) {
                val resolved = runCatching { Charset.forName(metaCharset) }.getOrNull()
                if (resolved != null) {
                    return String(bytes, resolved)
                }
            }
        }
        return text
    }

    private val META_CHARSET_REGEX = Regex(
        """<meta[^>]+charset\s*=\s*["']?([a-zA-Z0-9_-]+)""",
        RegexOption.IGNORE_CASE
    )
    private val META_TAG_REGEX = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTR_REGEX = Regex(
        """([a-zA-Z_:][-a-zA-Z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))"""
    )
    private val TITLE_TAG_REGEX = Regex(
        """<title\b[^>]*>([\s\S]*?)</title>""",
        RegexOption.IGNORE_CASE
    )
    private val NUMERIC_ENTITY_REGEX = Regex("""&#(x?[0-9a-fA-F]+);""")

    /**
     * 从 HTML 片段中提取文章标题：优先 `og:title` / `twitter:title`，回退 `<title>`。
     * 纯函数，不依赖 Android 框架，便于单测覆盖。
     */
    internal fun extractHtmlTitle(html: String): String? {
        if (html.isBlank()) return null

        var ogTitle: String? = null
        var twitterTitle: String? = null
        for (match in META_TAG_REGEX.findAll(html)) {
            val attrs = parseAttributes(match.value)
            val content = attrs["content"]?.trim().orEmpty()
            if (content.isEmpty()) continue
            val prop = attrs["property"]?.lowercase()
            val name = attrs["name"]?.lowercase()
            when {
                prop == "og:title" && ogTitle == null -> ogTitle = content
                (name == "twitter:title" || prop == "twitter:title") && twitterTitle == null ->
                    twitterTitle = content
            }
            if (ogTitle != null) break
        }

        val raw = ogTitle
            ?: twitterTitle
            ?: TITLE_TAG_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?: return null

        val cleaned = decodeHtmlEntities(raw)
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length > MAX_TITLE_LENGTH) {
            cleaned.take(MAX_TITLE_LENGTH).trimEnd()
        } else {
            cleaned
        }
    }

    private fun parseAttributes(tag: String): Map<String, String> {
        val map = HashMap<String, String>(4)
        for (m in ATTR_REGEX.findAll(tag)) {
            val key = m.groupValues[1].lowercase()
            val value = m.groupValues[2].ifEmpty {
                m.groupValues[3].ifEmpty { m.groupValues[4] }
            }
            map[key] = value
        }
        return map
    }

    internal fun decodeHtmlEntities(input: String): String {
        val named = input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&middot;", "·")
            .replace("&hellip;", "…")
        return NUMERIC_ENTITY_REGEX.replace(named) { m ->
            val raw = m.groupValues[1]
            val code = if (raw.startsWith("x", ignoreCase = true)) {
                raw.substring(1).toIntOrNull(16)
            } else {
                raw.toIntOrNull(10)
            }
            if (code != null && Character.isValidCodePoint(code)) {
                String(Character.toChars(code))
            } else {
                m.value
            }
        }
    }
}
