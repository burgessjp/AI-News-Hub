package com.peng.ainewshub.data.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageTitleFetcherTest {

    @Test
    fun `优先提取 og title 并支持属性顺序互换`() {
        val html = """
            <html><head>
              <title>Fallback Title</title>
              <meta content="OpenGraph &amp; Title &#8212; Demo" property="og:title" />
            </head></html>
        """.trimIndent()
        assertEquals("OpenGraph & Title — Demo", PageTitleFetcher.extractHtmlTitle(html))
    }

    @Test
    fun `无 og title 时依次回退 twitter title 和 title 标签`() {
        val withTwitter = """
            <html><head>
              <meta name="twitter:title" content="Twitter &quot;Headline&quot;">
              <title>Plain Title</title>
            </head></html>
        """.trimIndent()
        assertEquals("Twitter \"Headline\"", PageTitleFetcher.extractHtmlTitle(withTwitter))

        val plainOnly = """
            <html><head>
              <title>
                多行   标题 &nbsp; 测试 &#x1F680;
              </title>
            </head></html>
        """.trimIndent()
        assertEquals("多行 标题 测试 🚀", PageTitleFetcher.extractHtmlTitle(plainOnly))
    }

    @Test
    fun `空白或无标题 HTML 返回 null`() {
        assertNull(PageTitleFetcher.extractHtmlTitle(""))
        assertNull(PageTitleFetcher.extractHtmlTitle("<html><head><title>   </title></head></html>"))
    }
}
