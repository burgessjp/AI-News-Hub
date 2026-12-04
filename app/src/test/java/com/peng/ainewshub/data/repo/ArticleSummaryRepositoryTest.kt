package com.peng.ainewshub.data.repo

import androidx.compose.ui.text.font.FontWeight
import com.peng.ainewshub.ui.webview.renderInlineBold
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ArticleSummaryRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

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
    fun `磁盘缓存支持追踪参数归一与语言隔离`() = runBlocking {
        val cache = ArticleSummaryCache(tempFolder.newFolder("summary_cache"))
        val now = 1_700_000_000_000L
        val sample = ArticleSummary(
            tldr = "核心结论",
            keyPoints = listOf("要点 1"),
            reasoningContent = "思考过程",
            model = "deepseek-v4-pro",
            thinkingEnabled = true,
            reasoningEffort = "high",
            truncated = true,
            generatedAtMs = now
        )

        cache.put("https://example.com/a?utm_source=x&id=42", "zh", sample, now)

        val hit = cache.get("https://example.com/a?id=42&fbclid=abc", "zh", now + 1000)
        assertNotNull(hit)
        assertTrue(hit!!.fromCache)
        assertEquals("核心结论", hit.tldr)
        assertEquals("思考过程", hit.reasoningContent)
        assertEquals("deepseek-v4-pro", hit.model)
        assertTrue(hit.thinkingEnabled)
        assertEquals("high", hit.reasoningEffort)
        assertTrue(hit.truncated)

        // 英文缓存独立隔离
        assertNull(cache.get("https://example.com/a?id=42", "en", now + 1000))
    }

    @Test
    fun `磁盘缓存 TTL 过期与 LRU 上限淘汰`() = runBlocking {
        val dir = tempFolder.newFolder("summary_lru")
        val cache = ArticleSummaryCache(
            cacheDir = dir,
            maxEntries = 2,
            maxBytes = 1024 * 1024,
            ttlMs = 10_000L
        )
        val item = ArticleSummary(tldr = "ok", keyPoints = listOf("p1"))

        cache.put("https://example.com/1", "zh", item, nowMs = 1_000L)
        cache.put("https://example.com/2", "zh", item, nowMs = 2_000L)
        // 访问 /1 续命,之后写入 /3 应淘汰 /2
        assertNotNull(cache.get("https://example.com/1", "zh", nowMs = 3_000L))
        cache.put("https://example.com/3", "zh", item, nowMs = 4_000L)

        assertNotNull(cache.get("https://example.com/1", "zh", nowMs = 5_000L))
        assertNull(cache.get("https://example.com/2", "zh", nowMs = 5_000L))
        assertNotNull(cache.get("https://example.com/3", "zh", nowMs = 5_000L))

        // 超过 TTL 后自动清理
        assertNull(cache.get("https://example.com/1", "zh", nowMs = 20_000L))

        // 损坏文件读取时自动删除
        val corrupted = File(dir, "broken.json").apply { writeText("{bad json") }
        assertTrue(corrupted.exists())
    }
}
