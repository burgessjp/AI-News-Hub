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
            brandLabel = "AI HubReader",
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
            brandLabel = "AI HubReader",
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
            brandLabel = "AI HubReader",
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

    @Test
    fun `AI 总结卡片支持纸白与墨底双版式渲染`() {
        val summaryData = ShareCardData(
            title = "DeepSeek 新架构发布：推理延迟下降 50%",
            url = "https://example.com/deepseek?utm_source=hn",
            source = "HackerNews",
            excerpt = null,
            dateLabel = "2026.12.04",
            brandLabel = "AI HubReader",
            scanHint = "扫码阅读原文",
            summary = com.peng.ainewshub.data.repo.ArticleSummary(
                tldr = "文章介绍了新一代推理架构，在保持精度的同时将长上下文延迟减半。",
                keyPoints = listOf(
                    "**稀疏注意力**：通过动态块选择降低 KV Cache 占用",
                    "**分时计费**：低谷时段成本降低一半"
                ),
                contextNotes = listOf("对端侧与高频总结场景的成本下降尤为明显。")
            ),
            summaryBadgeLabel = "✦ AI 总结",
            summaryTldrLabel = "核心结论",
            summaryPointsLabel = "核心要点",
            summaryInsightLabel = "✦ AI 洞察"
        )
        val light = renderShareCard(summaryData, darkStyle = false)
        val dark = renderShareCard(summaryData, darkStyle = true)

        assertEquals(1080, light.width)
        assertEquals(1080, dark.width)
        assertEquals(light.height, dark.height)
        assertTrue(light.height >= 900)
    }

    @Test
    fun `AI 总结卡片包含多条要点与多条洞察时不截断且高度随内容完整伸展`() {
        val fivePoints = ShareCardData(
            title = "AI 总结完整渲染测试",
            url = "https://example.com/summary",
            source = "HackerNews",
            excerpt = null,
            dateLabel = "2026.12.09",
            brandLabel = "AI HubReader",
            scanHint = "扫码阅读原文",
            summary = com.peng.ainewshub.data.repo.ArticleSummary(
                tldr = "核心结论第一行\n核心结论第二行",
                keyPoints = (1..5).map { "**要点 $it**：内容说明" },
                contextNotes = listOf("第一条洞察")
            ),
            summaryBadgeLabel = "✦ AI 总结",
            summaryTldrLabel = "核心结论",
            summaryPointsLabel = "核心要点",
            summaryInsightLabel = "✦ AI 洞察"
        )
        val eightPoints = fivePoints.copy(
            summary = fivePoints.summary!!.copy(
                keyPoints = (1..8).map { "**要点 $it**：内容说明" }
            )
        )
        val multiInsights = eightPoints.copy(
            summary = eightPoints.summary!!.copy(
                contextNotes = listOf("第一条洞察", "第二条洞察", "第三条洞察")
            )
        )
        val shortFallback = fivePoints.copy(
            summary = com.peng.ainewshub.data.repo.ArticleSummary(
                tldr = "",
                keyPoints = emptyList(),
                contextNotes = emptyList(),
                fallbackText = (1..6).joinToString("\n") { "第 $it 行" }
            )
        )
        val longFallback = fivePoints.copy(
            summary = com.peng.ainewshub.data.repo.ArticleSummary(
                tldr = "",
                keyPoints = emptyList(),
                contextNotes = emptyList(),
                fallbackText = (1..15).joinToString("\n") { "第 $it 行" }
            )
        )

        val bmpFive = renderShareCard(fivePoints, darkStyle = false)
        val bmpEight = renderShareCard(eightPoints, darkStyle = false)
        val bmpMultiInsights = renderShareCard(multiInsights, darkStyle = false)
        val bmpShortFallback = renderShareCard(shortFallback, darkStyle = false)
        val bmpLongFallback = renderShareCard(longFallback, darkStyle = false)

        assertEquals(1080, bmpMultiInsights.width)
        assertTrue("超过 5 条要点不应截断", bmpEight.height > bmpFive.height)
        assertTrue("多条 AI 洞察不应只取首条", bmpMultiInsights.height > bmpEight.height)
        assertTrue("超过 10 行非结构化总结不应截断", bmpLongFallback.height > bmpShortFallback.height)
    }

    @Test
    fun `外部链接占位来源与底栏副文案开关均能正常渲染`() {
        val withSubtitle = ShareCardData(
            title = "一篇从外部浏览器分享进来的技术长文",
            url = "https://mp.weixin.qq.com/s/abcdefg",
            source = "外部链接",
            excerpt = null,
            dateLabel = "2026.12.05",
            brandLabel = "AI HubReader",
            scanHint = "扫码阅读原文",
            footerSubtitle = "每日 AI 资讯聚合"
        )
        val withoutSubtitle = withSubtitle.copy(source = "Shared link", footerSubtitle = "")

        val bmp1 = renderShareCard(withSubtitle, darkStyle = false)
        val bmp2 = renderShareCard(withoutSubtitle, darkStyle = true)

        assertEquals(1080, bmp1.width)
        assertEquals(1080, bmp2.width)
        assertEquals(bmp1.height, bmp2.height)
    }

    @Test
    fun `非默认品牌文案回退纯衬线绘制不崩溃`() {
        val customBrand = ShareCardData(
            title = "自定义品牌报头回退测试",
            url = "https://example.com/custom-brand",
            source = "HackerNews",
            excerpt = null,
            dateLabel = "2026.12.09",
            brandLabel = "Custom Reader",
            scanHint = "扫码阅读原文"
        )
        val bmp = renderShareCard(customBrand, darkStyle = false)
        assertEquals(1080, bmp.width)
        assertTrue(bmp.height >= 600)
    }
}
