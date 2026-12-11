package com.peng.ainewshub.data.repo

import androidx.compose.ui.text.font.FontWeight
import com.peng.ainewshub.data.db.ArticleSummaryEntity
import com.peng.ainewshub.ui.webview.renderInlineBold
import com.peng.ainewshub.ui.webview.renderStreamingInlineBold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleSummaryRepositoryTest {

    @Test
    fun `正文过短返回 null 避免无效调用`() {
        assertNull(prepareSummaryInput("   太短了\n\n只有几个字   "))
    }

    @Test
    fun `正常长度正文清洗空白且不截断`() {
        val text = "第一段  内容   " + "A".repeat(200) + "\r\n\r\n第二段"
        val prepared = prepareSummaryInput(text, maxChars = 1000)

        assertNotNull(prepared)
        assertFalse(prepared!!.truncated)
        assertTrue(prepared.text.startsWith("第一段 内容"))
        assertTrue(prepared.text.endsWith("\n第二段"))
    }

    @Test
    fun `超长正文按首尾比例截断并标记 truncated`() {
        val head = "HEAD_START_" + "a".repeat(800)
        val middle = "MIDDLE_DROPPED_" + "m".repeat(1000)
        val tail = "b".repeat(400) + "_TAIL_END"
        val prepared = prepareSummaryInput(head + middle + tail, maxChars = 500)

        assertNotNull(prepared)
        assertTrue(prepared!!.truncated)
        assertTrue(prepared.text.startsWith("HEAD_START_"))
        assertTrue(prepared.text.contains("[...]"))
        assertTrue(prepared.text.endsWith("_TAIL_END"))
        assertFalse(prepared.text.contains("MIDDLE_DROPPED_"))
    }

    @Test
    fun `解析标准 JSON 与带围栏 JSON`() {
        val raw = """
            ```json
            {
              "tldr": "DeepSeek 发布新版本，推理速度翻倍。",
              "key_points": ["支持多档 reasoning_effort", "价格下调 30%"],
              "context_notes": ["长上下文场景仍受限"]
            }
            ```
        """.trimIndent()

        val parsed = parseSummaryResponse(raw)
        assertTrue(parsed.isStructured)
        assertEquals("DeepSeek 发布新版本，推理速度翻倍。", parsed.tldr)
        assertEquals(listOf("支持多档 reasoning_effort", "价格下调 30%"), parsed.keyPoints)
        assertEquals(listOf("长上下文场景仍受限"), parsed.contextNotes)
        assertEquals("", parsed.fallbackText)
    }

    @Test
    fun `非 JSON 响应安全降级为纯文本展示`() {
        val raw = "这是一段直接输出的自然语言总结，未遵循 JSON 格式。"
        val parsed = parseSummaryResponse(raw)

        assertFalse(parsed.isStructured)
        assertEquals(raw, parsed.fallbackText)
    }

    @Test
    fun `格式化复制文本包含结构化内容并剥离追踪参数`() {
        val summary = ArticleSummary(
            tldr = "一句话结论",
            keyPoints = listOf("要点一", "要点二"),
            contextNotes = listOf("背景补充")
        )
        val text = formatSummaryForCopy(
            title = "测试文章",
            url = "https://example.com/post?id=1&utm_source=hn&ref=home",
            summary = summary,
            isEnglish = false
        )

        assertTrue(text.contains("测试文章"))
        assertTrue(text.contains("核心结论：一句话结论"))
        assertTrue(text.contains("- 要点一"))
        assertTrue(text.contains("AI 洞察："))
        assertTrue(text.contains("- 背景补充"))
        assertTrue(text.endsWith("https://example.com/post?id=1"))
    }

    @Test
    fun `行内加粗解析正确提取小标题样式且未闭合时原样兜底`() {
        val formatted = renderInlineBold("**推理提速**：延迟下降 50%，同时保持精度。")
        assertEquals("推理提速：延迟下降 50%，同时保持精度。", formatted.text)
        assertEquals(1, formatted.spanStyles.size)
        assertEquals(0, formatted.spanStyles[0].start)
        assertEquals(4, formatted.spanStyles[0].end)
        assertEquals(FontWeight.SemiBold, formatted.spanStyles[0].item.fontWeight)

        val unclosed = renderInlineBold("**未闭合标题")
        assertEquals("**未闭合标题", unclosed.text)
        assertTrue(unclosed.spanStyles.isEmpty())
    }

    @Test
    fun `实体转领域对象正确还原结构化字段与语言归一`() {
        assertEquals("zh", normalizeSummaryLang("  ZH "))
        assertEquals("en", normalizeSummaryLang("EN"))
        assertEquals("zh", normalizeSummaryLang(""))

        val entity = ArticleSummaryEntity(
            cleanUrl = "https://example.com/a?id=42",
            lang = "zh",
            url = "https://example.com/a?id=42&utm_source=x",
            title = "测试标题",
            host = "example.com",
            source = "HackerNews",
            tldr = "核心结论",
            keyPointsJson = """["要点 1","要点 2"]""",
            contextNotesJson = """["洞察 1"]""",
            fallbackText = "",
            reasoningContent = "思考过程",
            model = "deepseek-v4-pro",
            thinkingEnabled = true,
            reasoningEffort = "high",
            truncated = true,
            generatedAt = 1_700_000_000_000L
        )
        val summary = entity.toArticleSummary(fromCache = true)
        assertTrue(summary.fromCache)
        assertTrue(summary.isStructured)
        assertEquals("核心结论", summary.tldr)
        assertEquals(listOf("要点 1", "要点 2"), summary.keyPoints)
        assertEquals(listOf("洞察 1"), summary.contextNotes)
        assertEquals("思考过程", summary.reasoningContent)
        assertEquals("deepseek-v4-pro", summary.model)
        assertTrue(summary.thinkingEnabled)
        assertEquals("high", summary.reasoningEffort)
        assertTrue(summary.truncated)
        assertEquals(1_700_000_000_000L, summary.generatedAtMs)
    }

    @Test
    fun `流式增量解析在首段未闭合前即可提取 tldr 且屏蔽围栏与不完整转义`() {
        // 仅收到代码围栏或未闭合 key 时不展示半截噪音
        assertFalse(parseStreamingSummary("```json").hasVisibleContent)
        assertFalse(parseStreamingSummary("```json\n{\"tl").hasVisibleContent)

        // tldr 正在吐字且末尾截断在转义斜杠或半截 \u 序列上
        val midTldr = """```json
            |{"tldr": "发布 \"v2\" 版本，支持\u4e2d\u6587，延迟\u4e""".trimMargin()
        val p1 = parseStreamingSummary(midTldr)
        assertTrue(p1.hasVisibleContent)
        assertEquals("发布 \"v2\" 版本，支持中文，延迟", p1.tldr)
        assertEquals(PartialArticleSummary.ActiveField.TLDR, p1.activeField)

        val trailingSlash = """{"tldr": "第一行\n第二行\"""
        val p2 = parseStreamingSummary(trailingSlash)
        assertEquals("第一行\n第二行", p2.tldr)
    }

    @Test
    fun `流式增量解析逐条吐出要点与洞察并跳过空白与孤立星号前缀`() {
        // 第二条刚吐出开头的 "**" 时尚未形成可读文字，避免出现空圆点
        val onlyStars = """{"tldr": "一句话结论", "key_points": ["**要点一**：内容一", "**"""
        val pStars = parseStreamingSummary(onlyStars)
        assertEquals("一句话结论", pStars.tldr)
        assertEquals(listOf("**要点一**：内容一"), pStars.keyPoints)
        assertEquals(PartialArticleSummary.ActiveField.KEY_POINTS, pStars.activeField)

        // 出现正文文字后立即纳入，同时兼容未知字段与 camelCase 键
        val growing = """{
            "meta": {"lang": "zh", "tags": ["ai"]},
            "tldr": "一句话结论",
            "keyPoints": ["**要点一**：内容一", "**要点二**：正在"],
            "contextNotes": ["**洞察**：对移动端"""
        val pGrowing = parseStreamingSummary(growing)
        assertEquals("一句话结论", pGrowing.tldr)
        assertEquals(listOf("**要点一**：内容一", "**要点二**：正在"), pGrowing.keyPoints)
        assertEquals(listOf("**洞察**：对移动端"), pGrowing.contextNotes)
        assertEquals(PartialArticleSummary.ActiveField.CONTEXT_NOTES, pGrowing.activeField)

        // 完整闭合后 activeField 归零
        val done = """{"tldr":"结论","key_points":["a"],"context_notes":["b"]}"""
        val pDone = parseStreamingSummary(done)
        assertEquals(PartialArticleSummary.ActiveField.NONE, pDone.activeField)
        assertEquals("结论", pDone.tldr)
        assertEquals(listOf("a"), pDone.keyPoints)
        assertEquals(listOf("b"), pDone.contextNotes)
    }

    @Test
    fun `流式增量解析在非 JSON 长文本响应时安全降级为纯文本流`() {
        // 短文本先等待，避免误判带前缀说明的 JSON
        assertFalse(parseStreamingSummary("正在分析：").hasVisibleContent)

        val plain = "这是一段模型忽略 JSON 约束直接输出的纯文本总结内容，应当能流式展示。"
        val parsed = parseStreamingSummary(plain)
        assertTrue(parsed.hasVisibleContent)
        assertEquals(plain, parsed.fallbackText)
        assertEquals(PartialArticleSummary.ActiveField.FALLBACK, parsed.activeField)
    }

    @Test
    fun `流式行内加粗提前渲染未闭合小标题且不闪烁孤立星号`() {
        val unclosed = renderStreamingInlineBold("**推理提速")
        assertEquals("推理提速", unclosed.text)
        assertEquals(1, unclosed.spanStyles.size)
        assertEquals(0, unclosed.spanStyles[0].start)
        assertEquals(4, unclosed.spanStyles[0].end)
        assertEquals(FontWeight.SemiBold, unclosed.spanStyles[0].item.fontWeight)

        val halfClosing = renderStreamingInlineBold("**推理提速*")
        assertEquals("推理提速", halfClosing.text)
        assertEquals(1, halfClosing.spanStyles.size)

        val closed = renderStreamingInlineBold("**推理提速**：延迟下降 50%")
        assertEquals("推理提速：延迟下降 50%", closed.text)
        assertEquals(1, closed.spanStyles.size)
        assertEquals(0, closed.spanStyles[0].start)
        assertEquals(4, closed.spanStyles[0].end)
    }
}
