package com.peng.ainewshub.ui.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderModeTest {

    @Test
    fun `TranslateDisplayMode 三态循环顺序固定`() {
        assertEquals(TranslateDisplayMode.TranslatedOnly, TranslateDisplayMode.Bilingual.next())
        assertEquals(TranslateDisplayMode.OriginalOnly, TranslateDisplayMode.TranslatedOnly.next())
        assertEquals(TranslateDisplayMode.Bilingual, TranslateDisplayMode.OriginalOnly.next())
    }

    @Test
    fun `buildReaderHtml 包含原位双语样式且转义标题防注入`() {
        val html = buildReaderHtml(
            ReaderArticle(
                title = "AI <script>alert(1)</script> & News",
                byline = "Alice <bob>",
                contentHtml = "<p>Hello world</p>"
            )
        )
        assertTrue(html.contains("""data-tr-mode="bilingual""""))
        assertTrue(html.contains("""<meta name="referrer" content="no-referrer">"""))
        assertTrue(html.contains(".ainewshub-tr"))
        assertTrue(html.contains("""body[data-tr-mode="translated"]"""))
        assertTrue(html.contains("""body[data-tr-mode="original"]"""))
        assertTrue(html.contains("AI &lt;script&gt;alert(1)&lt;/script&gt; &amp; News"))
        assertFalse(html.contains("<script>alert(1)</script>"))
    }

    @Test
    fun `READER_PREPROCESS_IMAGES_JS 覆盖微信与通用懒加载图片还原逻辑`() {
        assertTrue(READER_PREPROCESS_IMAGES_JS.contains("data-src"))
        assertTrue(READER_PREPROCESS_IMAGES_JS.contains("data-original"))
        assertTrue(READER_PREPROCESS_IMAGES_JS.contains("data-actualsrc"))
        assertTrue(READER_PREPROCESS_IMAGES_JS.contains("data-srcset"))
        assertTrue(READER_PREPROCESS_IMAGES_JS.contains("js_content"))
        assertTrue(READER_PREPROCESS_IMAGES_JS.contains("NOSCRIPT"))
    }

    @Test
    fun `joinTranslatedText 跳过空块并以空行拼接`() {
        val joined = joinTranslatedText(listOf("第一段", null, "   ", "  第二段  "))
        assertEquals("第一段\n\n第二段", joined)
        assertEquals("", joinTranslatedText(null))
    }

    @Test
    fun `selectTranslationBatch 支持长文分批截断与续译跳过已译块`() {
        val texts = listOf("aaaaa", "   ", "bbbbb", "ccccc", "ddddd")
        // 首批上限 8 字符:先拿 0(5 chars)，再拿 2(累计 10 chars >= 8)，剩余 3、4 两块
        val first = selectTranslationBatch(texts, existingResults = null, maxChars = 8)
        assertEquals(listOf(0, 2), first.indices)
        assertEquals(2, first.remainingAfterBatch)

        // 模拟首批已译完成，续译应跳过 0、2 与空白块 1，选中 3、4 且剩余归零
        val partial = listOf("译0", null, "译2", null, null)
        val second = selectTranslationBatch(texts, existingResults = partial, maxChars = 10)
        assertEquals(listOf(3, 4), second.indices)
        assertEquals(0, second.remainingAfterBatch)
    }

    @Test
    fun `buildExplainPrompts 包含标题上下文与选中文本`() {
        val (sysZh, userZh) = buildExplainPrompts(
            selectedText = "KV Cache",
            paragraphContext = "KV Cache reduces attention compute during decoding.",
            pageTitle = "LLM Inference Guide",
            isEnglish = false
        )
        assertTrue(sysZh.contains("中文"))
        assertTrue(userZh.contains("LLM Inference Guide"))
        assertTrue(userZh.contains("KV Cache reduces attention"))
        assertTrue(userZh.contains("KV Cache"))

        val (sysEn, userEn) = buildExplainPrompts(
            selectedText = "FlashAttention",
            paragraphContext = "FlashAttention",
            pageTitle = "",
            isEnglish = true
        )
        assertTrue(sysEn.contains("English"))
        // 上下文与选区相同时不重复附带 Context
        assertFalse(userEn.contains("Context:"))
        assertTrue(userEn.contains("FlashAttention"))
    }
}
