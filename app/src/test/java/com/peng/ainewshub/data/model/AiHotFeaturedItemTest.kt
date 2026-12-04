package com.peng.ainewshub.data.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiHotFeaturedItemTest {

    @Test
    fun `完整字段解析优先使用 permalink 作为落地 URL`() {
        val json = JSONObject(
            """
            {
              "rank": 2,
              "id": "cuid-123",
              "title": "端侧模型推理突破",
              "summary": "最新端侧量化方案带来 2 倍提速。",
              "url": "https://example.com/original",
              "permalink": "https://aihot.news/items/cuid-123",
              "source": "HackerNews",
              "category": "模型",
              "publishedAt": "2026-12-04T08:00:00Z",
              "score": 88
            }
            """.trimIndent()
        )
        val item = AiHotFeaturedItem.fromJson(json, fallbackRank = 1)!!
        assertEquals(2, item.rank)
        assertEquals("cuid-123", item.id)
        assertEquals("端侧模型推理突破", item.title)
        assertEquals("https://aihot.news/items/cuid-123", item.url)
        assertEquals("最新端侧量化方案带来 2 倍提速。", item.summary)
        assertEquals("HackerNews", item.source)
        assertEquals("模型", item.category)
        assertEquals("2026-12-04T08:00:00Z", item.publishedAt)
        assertEquals(88, item.score)
    }

    @Test
    fun `缺少 permalink 时回退原文 url 且缺少 rank 用 fallbackRank`() {
        val json = JSONObject(
            """
            {
              "title": "回退测试",
              "url": "https://example.com/fallback"
            }
            """.trimIndent()
        )
        val item = AiHotFeaturedItem.fromJson(json, fallbackRank = 5)!!
        assertEquals(5, item.rank)
        assertEquals("https://example.com/fallback", item.url)
        assertEquals("https://example.com/fallback", item.id)
    }

    @Test
    fun `标题或链接均为空时返回 null`() {
        assertNull(AiHotFeaturedItem.fromJson(JSONObject("""{"title": "无链接"}"""), fallbackRank = 1))
        assertNull(AiHotFeaturedItem.fromJson(JSONObject("""{"url": "https://example.com"}"""), fallbackRank = 1))
    }
}
