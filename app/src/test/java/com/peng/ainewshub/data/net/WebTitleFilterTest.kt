package com.peng.ainewshub.data.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [WebTitleFilter] 单元测试 —— 钉住 WebView 回传原始 URL / 占位标题时的过滤边界，
 * 确保不会覆写已存好的标题，同时不误杀合法的文章与项目标题。
 */
class WebTitleFilterTest {

    @Test
    fun `拒绝空串、占位文案与阅读模式哨兵`() {
        assertFalse(WebTitleFilter.isUsableWebTitle(null, "https://example.com/a"))
        assertFalse(WebTitleFilter.isUsableWebTitle("   ", "https://example.com/a"))
        assertFalse(WebTitleFilter.isUsableWebTitle("about:blank", "https://example.com/a"))
        assertFalse(WebTitleFilter.isUsableWebTitle("Webpage not available", "https://example.com/a"))
        assertFalse(WebTitleFilter.isUsableWebTitle("网页无法打开", "https://example.com/a"))
        assertFalse(WebTitleFilter.isUsableWebTitle("加载中…", "https://example.com/a"))
        assertFalse(WebTitleFilter.isUsableWebTitle("https://example.com/a#ainewshub-reader", "https://example.com/a"))
    }

    @Test
    fun `拒绝带协议与无协议的原始链接地址`() {
        val url = "https://www.example.com/posts/ai-agents?utm_source=hn#top"
        assertFalse(WebTitleFilter.isUsableWebTitle(url, url))
        assertFalse(WebTitleFilter.isUsableWebTitle("https://example.com/posts/ai-agents", url))
        assertFalse(WebTitleFilter.isUsableWebTitle("http://example.com/posts/ai-agents", url))
        assertFalse(WebTitleFilter.isUsableWebTitle("www.example.com/posts/ai-agents", url))
        assertFalse(WebTitleFilter.isUsableWebTitle("example.com/posts/ai-agents", url))
        assertFalse(WebTitleFilter.isUsableWebTitle("example.com", url))
        assertFalse(WebTitleFilter.isUsableWebTitle("www.example.com", url))
        assertFalse(WebTitleFilter.isUsableWebTitle("mp.weixin.qq.com/s/abc123", null))
        assertFalse(WebTitleFilter.isUsableWebTitle("chrome-error://chromewebdata/", url))
    }

    @Test
    fun `放行真实文章标题与技术名词`() {
        val url = "https://nextjs.org/blog/next-15"
        assertTrue(WebTitleFilter.isUsableWebTitle("Next.js 15 发布说明", url))
        assertTrue(WebTitleFilter.isUsableWebTitle("Next.js", url))
        assertTrue(WebTitleFilter.isUsableWebTitle("openai/codex", "https://github.com/openai/codex"))
        assertTrue(WebTitleFilter.isUsableWebTitle("Building Effective Agents — Anthropic", "https://www.anthropic.com/research/building-effective-agents"))
        assertTrue(WebTitleFilter.isUsableWebTitle("How example.com scales to 1M RPS", "https://example.com/blog/scale"))
    }
}
