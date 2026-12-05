package com.peng.ainewshub.ui.webview

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareFormatsTest {

    @Test
    fun `cleanShareUrl 剥离追踪参数并保留业务参数与 fragment`() {
        val raw = "https://example.com/post?id=42&utm_source=twitter&utm_medium=social&ref=hn&page=2&fbclid=abc#section-1"
        assertEquals(
            "https://example.com/post?id=42&page=2#section-1",
            cleanShareUrl(raw)
        )
    }

    @Test
    fun `cleanShareUrl 全部为追踪参数时移除问号并保留 fragment`() {
        val raw = "https://openai.com/blog/test?utm_campaign=launch&spm=1001#intro"
        assertEquals(
            "https://openai.com/blog/test#intro",
            cleanShareUrl(raw)
        )
    }

    @Test
    fun `cleanShareUrl 保留 YouTube 时间戳与 WordPress 搜索等业务参数`() {
        val yt = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=120s&si=track123"
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=120s", cleanShareUrl(yt))

        val wp = "https://blog.example.com/?s=agent&utm_source=feed"
        assertEquals("https://blog.example.com/?s=agent", cleanShareUrl(wp))
    }

    @Test
    fun `cleanShareUrl 非法或非 http 链接原样返回`() {
        assertEquals("mailto:test@example.com?subject=hi", cleanShareUrl("mailto:test@example.com?subject=hi"))
        assertEquals("not a url", cleanShareUrl("not a url"))
        assertEquals("", cleanShareUrl("   "))
    }

    @Test
    fun `formatShareText 拼接标题与清洗后链接，空标题退化为纯链接`() {
        assertEquals(
            "GPT-5 发布\nhttps://openai.com/news",
            formatShareText("  GPT-5 发布  ", "https://openai.com/news?utm_source=x")
        )
        assertEquals(
            "https://openai.com/news",
            formatShareText("   ", "https://openai.com/news?utm_source=x")
        )
    }

    @Test
    fun `extractDisplayHost 去除 www 前缀`() {
        assertEquals("github.com", extractDisplayHost("https://www.github.com/trending"))
        assertEquals("openai.com", extractDisplayHost("https://openai.com/index"))
        assertEquals("", extractDisplayHost("not-a-valid-url"))
    }

    @Test
    fun `normalizeSelectionQuote 压缩空白与空行并截断超长摘录`() {
        assertEquals("第一句\n第二句", normalizeSelectionQuote("  第一句  \r\n\r\n  第二句 \t "))
        assertEquals(null, normalizeSelectionQuote("   \n\t  "))
        val longText = "字".repeat(400)
        val normalized = normalizeSelectionQuote(longText)!!
        assertEquals(320, normalized.length)
        assertEquals('…', normalized.last())
    }

    @Test
    fun `formatQuoteText 生成带引用前缀与清洗链接的摘录`() {
        assertEquals(
            "> 第一行金句\n> 第二行金句\n\n-- 深度解析\nhttps://example.com/a",
            formatQuoteText("第一行金句\n\n第二行金句", "深度解析", "https://example.com/a?utm_source=x")
        )
    }

    @Test
    fun `normalizeReaderHost 统一大小写并剥离 www 与 m 前缀`() {
        assertEquals("medium.com", normalizeReaderHost("https://WWW.Medium.com/p/123"))
        assertEquals("medium.com", normalizeReaderHost("https://m.medium.com/p/123"))
        assertEquals("openai.com", normalizeReaderHost("http://openai.com/blog"))
        assertEquals(null, normalizeReaderHost("mailto:hi@openai.com"))
        assertEquals(null, normalizeReaderHost("not-a-url"))
    }

    @Test
    fun `isExternalLinkSource 识别中英文外部链接占位词且忽略大小写与空白`() {
        assertEquals(true, isExternalLinkSource("外部链接"))
        assertEquals(true, isExternalLinkSource("  外部链接  "))
        assertEquals(true, isExternalLinkSource("Shared link"))
        assertEquals(true, isExternalLinkSource("SHARED LINK"))
        assertEquals(false, isExternalLinkSource("机器之心"))
        assertEquals(false, isExternalLinkSource(null))
        assertEquals(false, isExternalLinkSource(""))
    }

    @Test
    fun `normalizeSiteName 过滤域名与过长串并保留干净站点名`() {
        assertEquals("少数派", normalizeSiteName("  少数派  "))
        assertEquals("OpenAI Blog", normalizeSiteName("OpenAI   Blog"))
        assertEquals(null, normalizeSiteName("mp.weixin.qq.com"))
        assertEquals(null, normalizeSiteName("github.com"))
        assertEquals(null, normalizeSiteName("https://openai.com"))
        assertEquals(null, normalizeSiteName("www.example.com"))
        assertEquals(null, normalizeSiteName("这是一个超过二十四个字符的极长网站 SEO 标题字符串用于测试过滤"))
        assertEquals(null, normalizeSiteName("   "))
        assertEquals(null, normalizeSiteName(null))
    }

    @Test
    fun `resolveShareCardSource 优先站内来源，外部链接回退站点名，均无则返回 null`() {
        assertEquals("机器之心", resolveShareCardSource("机器之心", "少数派"))
        assertEquals("少数派", resolveShareCardSource("外部链接", "少数派"))
        assertEquals("GitHub", resolveShareCardSource("Shared link", "GitHub"))
        assertEquals(null, resolveShareCardSource("外部链接", "mp.weixin.qq.com"))
        assertEquals(null, resolveShareCardSource("外部链接", null))
        assertEquals(null, resolveShareCardSource(null, null))
    }
}
