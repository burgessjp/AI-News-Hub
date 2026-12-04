package com.peng.ainewshub.ui.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [extractSharedLink] 契约单测 —— 钉住系统 `ACTION_SEND` (`text/plain`) 的 URL 提取、
 * 尾部标点裁剪、标题归并与非法 scheme 拒绝规则。纯 Kotlin 用例，不依赖 Robolectric。
 */
class SharedLinkParserTest {

    @Test
    fun `纯 HTTPS 链接返回空标题`() {
        val link = extractSharedLink("https://example.com/posts/ai-2026")
        assertEquals(SharedLink("https://example.com/posts/ai-2026", ""), link)
    }

    @Test
    fun `标题加链接混排拆分出 URL 与标题`() {
        val link = extractSharedLink("OpenAI 发布新模型 https://openai.com/index/new-model")
        assertEquals(SharedLink("https://openai.com/index/new-model", "OpenAI 发布新模型"), link)
    }

    @Test
    fun `subject 优先于正文残余文案作为标题`() {
        val link = extractSharedLink(
            text = "分享自浏览器 https://blog.example.org/a",
            subject = "文章正式标题"
        )
        assertEquals(SharedLink("https://blog.example.org/a", "文章正式标题"), link)
    }

    @Test
    fun `subject 本身是 URL 时回退用正文残余文案`() {
        val link = extractSharedLink(
            text = "深度解析：https://blog.example.org/a",
            subject = "https://blog.example.org/a"
        )
        assertEquals(SharedLink("https://blog.example.org/a", "深度解析"), link)
    }

    @Test
    fun `裁剪尾部中英文标点与未配对闭括号`() {
        assertEquals(
            "https://example.com/a",
            extractSharedLink("推荐阅读（https://example.com/a）。")?.url
        )
        assertEquals(
            "https://example.com/b",
            extractSharedLink("See (https://example.com/b), very useful!")?.url
        )
    }

    @Test
    fun `保留 URL 内部成对括号`() {
        val url = "https://en.wikipedia.org/wiki/AI_(film)"
        assertEquals(url, extractSharedLink("Wiki: $url")?.url)
        assertEquals(url, extractSharedLink("($url)")?.url)
    }

    @Test
    fun `多个链接时取首个合法 http 链接`() {
        val link = extractSharedLink("第一篇 https://first.example.com/1 第二篇 https://second.example.com/2")
        assertEquals("https://first.example.com/1", link?.url)
    }

    @Test
    fun `拒绝非 http scheme 与空 host 链接`() {
        assertNull(extractSharedLink("file:///etc/passwd"))
        assertNull(extractSharedLink("javascript:alert(1)"))
        assertNull(extractSharedLink("ainewshub://web?url=https://example.com"))
        assertNull(extractSharedLink("https://"))
        assertNull(extractSharedLink("   "))
        assertNull(extractSharedLink(null))
    }

    @Test
    fun `纯文本无链接返回 null`() {
        assertNull(extractSharedLink("这是一段没有网址的普通分享文字"))
    }
}
