package com.peng.ainewshub.ui.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ImageLightboxTest {

    @Test
    fun `parseLightboxPayload 解析多图与 alt 并过滤非法协议`() {
        val json = """
            {
              "index": 1,
              "images": [
                {"url": "https://example.com/a.png", "alt": "架构图"},
                {"url": "javascript:alert(1)", "alt": "bad"},
                {"url": "data:image/png;base64,iVBORw0KGgo=", "alt": "图表"}
              ]
            }
        """.trimIndent()
        val state = parseLightboxPayload(json)
        assertNotNull(state)
        state!!
        assertEquals(2, state.images.size)
        assertEquals(1, state.initialIndex)
        assertEquals("https://example.com/a.png", state.images[0].url)
        assertEquals("架构图", state.images[0].alt)
        assertEquals("图表", state.images[1].alt)
    }

    @Test
    fun `parseLightboxPayload 越界下标钳制到合法范围`() {
        val json = """{"index": 99, "images": [{"url": "https://example.com/1.jpg"}]}"""
        val state = parseLightboxPayload(json)!!
        assertEquals(0, state.initialIndex)
    }

    @Test
    fun `parseLightboxPayload 空图集或非法 JSON 返回 null`() {
        assertNull(parseLightboxPayload("""{"index": 0, "images": []}"""))
        assertNull(parseLightboxPayload("not-json"))
    }
}
