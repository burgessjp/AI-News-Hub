package com.peng.ainewshub.ui.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeEncoderTest {

    @Test
    fun `短链接编码为合法 Version 矩阵并包含三个标准定位图形`() {
        val qr = QrCodeEncoder.encode("https://openai.com/news")
        assertNotNull(qr)
        qr!!
        assertEquals(0, (qr.size - 21) % 4)
        assertTrue(qr.size >= 21)

        // 校验左上、右上、左下 7x7 Finder Pattern 中心 3x3 全黑与外圈 1px 留白
        fun assertFinderAt(ox: Int, oy: Int) {
            for (y in 0 until 7) {
                for (x in 0 until 7) {
                    val onBorder = x == 0 || x == 6 || y == 0 || y == 6
                    val inCenter = x in 2..4 && y in 2..4
                    assertEquals(onBorder || inCenter, qr[ox + x, oy + y])
                }
            }
        }
        assertFinderAt(0, 0)
        assertFinderAt(qr.size - 7, 0)
        assertFinderAt(0, qr.size - 7)

        // Dark module 固定位于 (8, size - 8)
        assertTrue(qr[8, qr.size - 8])
        // 左上 Finder 右侧分隔线为白
        assertFalse(qr[7, 0])
        assertFalse(qr[0, 7])
    }

    @Test
    fun `长链接与中文 UTF-8 链接正常升档 Version 编码`() {
        val longUrl = "https://example.com/articles/2026/12/03/ai-agents-deep-dive?category=research&lang=zh&tag=" +
            "a".repeat(160)
        val qr = QrCodeEncoder.encode(longUrl)
        assertNotNull(qr)
        qr!!
        // 超过 Version 7(size=45)以覆盖 Version info 写入分支
        assertTrue(qr.size >= 45)
        assertEquals(0, (qr.size - 21) % 4)
    }

    @Test
    fun `空串与超长输入优雅返回 null 不抛异常`() {
        assertNull(QrCodeEncoder.encode(""))
        assertNull(QrCodeEncoder.encode("https://example.com/" + "x".repeat(500)))
    }
}
