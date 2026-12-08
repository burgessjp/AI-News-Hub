package com.peng.ainewshub.ui

import com.peng.ainewshub.data.db.ReadLaterEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * 稍后读时间分组（今天 / 昨天 / 近 7 天 / 更早）纯逻辑回归测试。
 */
class ReadLaterTimeBucketTest {

    private val tz: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    private fun ms(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        Calendar.getInstance(tz).apply {
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun item(id: Int, addedAt: Long) = ReadLaterEntity(
        url = "https://example.com/$id",
        title = "Title $id",
        host = "example.com",
        source = null,
        addedAt = addedAt
    )

    @Test
    fun `bucketOfReadLater 按自然日零点正确划分四档`() {
        val now = ms(2026, 12, 6, 13, 30)

        assertEquals(ReadLaterTimeBucket.TODAY, bucketOfReadLater(ms(2026, 12, 6, 0, 0), now, tz))
        assertEquals(ReadLaterTimeBucket.TODAY, bucketOfReadLater(ms(2026, 12, 6, 13, 0), now, tz))
        assertEquals(ReadLaterTimeBucket.YESTERDAY, bucketOfReadLater(ms(2026, 12, 5, 23, 59), now, tz))
        assertEquals(ReadLaterTimeBucket.YESTERDAY, bucketOfReadLater(ms(2026, 12, 5, 0, 0), now, tz))
        // 含今天在内近 7 天：12/06..11/30，其中 12/04..11/30 落入 LAST_7_DAYS
        assertEquals(ReadLaterTimeBucket.LAST_7_DAYS, bucketOfReadLater(ms(2026, 12, 4, 23, 59), now, tz))
        assertEquals(ReadLaterTimeBucket.LAST_7_DAYS, bucketOfReadLater(ms(2026, 11, 30, 0, 0), now, tz))
        // 超过 7 天落入 EARLIER
        assertEquals(ReadLaterTimeBucket.EARLIER, bucketOfReadLater(ms(2026, 11, 29, 23, 59), now, tz))
    }

    @Test
    fun `groupReadLaterByTime 跳过空分组并保持组内原序`() {
        val now = ms(2026, 12, 6, 13, 30)
        val items = listOf(
            item(1, ms(2026, 12, 6, 12, 0)),
            item(2, ms(2026, 12, 6, 9, 0)),
            item(3, ms(2026, 12, 2, 10, 0)),
            item(4, ms(2026, 11, 1, 8, 0))
        )
        val groups = groupReadLaterByTime(items, now, tz)
        assertEquals(3, groups.size)
        assertEquals(ReadLaterTimeBucket.TODAY, groups[0].first)
        assertEquals(listOf("Title 1", "Title 2"), groups[0].second.map { it.title })
        assertEquals(ReadLaterTimeBucket.LAST_7_DAYS, groups[1].first)
        assertEquals(listOf("Title 3"), groups[1].second.map { it.title })
        assertEquals(ReadLaterTimeBucket.EARLIER, groups[2].first)
        assertEquals(listOf("Title 4"), groups[2].second.map { it.title })
    }

    @Test
    fun `groupReadLaterByTime 空列表返回空`() {
        assertTrue(groupReadLaterByTime(emptyList(), ms(2026, 12, 6, 13, 30), tz).isEmpty())
    }

    @Test
    fun `lookupReadLaterProgress 兼容带追踪参数链接并取最高进度`() {
        val raw = mapOf(
            "https://example.com/post?utm_source=x" to 30,
            "https://example.com/post?spm=abc" to 78,
            "https://other.dev/read" to 95
        )
        val cleanIndex = indexReadProgressByCleanUrl(raw)

        // 干净链接回退匹配同文多条带参历史里的最高进度
        assertEquals(true to 78, lookupReadLaterProgress("https://example.com/post", raw, cleanIndex))
        // 带参链接匹配到干净历史进度
        assertEquals(
            true to 95,
            lookupReadLaterProgress("https://other.dev/read?utm_campaign=daily", raw, cleanIndex)
        )
        // 精确命中优先
        assertEquals(true to 30, lookupReadLaterProgress("https://example.com/post?utm_source=x", raw, cleanIndex))
        // 未打开过返回 false to 0
        assertEquals(false to 0, lookupReadLaterProgress("https://unvisited.dev/a", raw, cleanIndex))
    }
}
