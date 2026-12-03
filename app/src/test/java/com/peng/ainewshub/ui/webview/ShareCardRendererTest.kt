package com.peng.ainewshub.ui.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ShareCardRendererTest {

    @Test
    fun `纸白与墨底模式均能生成 1080 宽杂志卡片且有摘要时高度更大`() {
        val base = ShareCardData(
            title = "Anthropic 发布新一代推理模型，长上下文与编码能力显著提升",
            url = "https://www.anthropic.com/news/model?utm_source=hn",
            source = "OpenAI / Anthropic",
            excerpt = null,
            dateLabel = "2026.12.03",
            brandLabel = "AI News Hub",
            scanHint = "扫码阅读原文"
        )
        val withExcerpt = base.copy(
            excerpt = "新模型在多步骤代理任务与代码仓库级重构测试中刷新纪录，同时保持更低延迟与成本。"
        )

        val lightNoExcerpt = renderShareCard(base, darkStyle = false)
        val darkWithExcerpt = renderShareCard(withExcerpt, darkStyle = true)

        assertEquals(1080, lightNoExcerpt.width)
        assertEquals(1080, darkWithExcerpt.width)
        assertTrue(lightNoExcerpt.height >= 600)
        assertTrue(darkWithExcerpt.height >= lightNoExcerpt.height)
    }

    @Test
    fun `超长 URL 无二维码与空标题边界不崩溃`() {
        val edge = ShareCardData(
            title = "",
            url = "https://example.com/" + "a".repeat(500),
            source = null,
            excerpt = null,
            dateLabel = "2026.12.03",
            brandLabel = "AI News Hub",
            scanHint = "Scan to read full article"
        )
        val bmp = renderShareCard(edge, darkStyle = false)
        assertEquals(1080, bmp.width)
        assertTrue(bmp.height >= 600)
    }

    @Test
    fun `划词金句卡片在纸白与墨底模式均能正确绘制`() {
        val quoteData = ShareCardData(
            title = "Building Effective Agents",
            url = "https://www.anthropic.com/research/building-effective-agents?utm_source=feed",
            source = "Anthropic",
            excerpt = null,
            dateLabel = "2026.12.03",
            brandLabel = "AI News Hub",
            scanHint = "扫码阅读原文",
            quote = "The most successful implementations weren't using complex frameworks. Instead, they were building with simple, composable patterns."
        )
        val lightQuote = renderShareCard(quoteData, darkStyle = false)
        val darkQuote = renderShareCard(quoteData, darkStyle = true)

        assertEquals(1080, lightQuote.width)
        assertEquals(1080, darkQuote.width)
        assertEquals(lightQuote.height, darkQuote.height)
        assertTrue(lightQuote.height >= 700)
    }
}
