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
        assertTrue(html.contains(".ainewshub-tr"))
        assertTrue(html.contains("""body[data-tr-mode="translated"]"""))
        assertTrue(html.contains("""body[data-tr-mode="original"]"""))
        assertTrue(html.contains("AI &lt;script&gt;alert(1)&lt;/script&gt; &amp; News"))
        assertFalse(html.contains("<script>alert(1)</script>"))
    }

    @Test
    fun `joinTranslatedText 跳过空块并以空行拼接`() {
        val joined = joinTranslatedText(listOf("第一段", null, "   ", "  第二段  "))
        assertEquals("第一段\n\n第二段", joined)
        assertEquals("", joinTranslatedText(null))
    }
}
