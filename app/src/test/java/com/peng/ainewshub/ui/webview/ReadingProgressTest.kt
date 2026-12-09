package com.peng.ainewshub.ui.webview

import com.peng.ainewshub.ui.items.ReadLaterProgressDisplay
import com.peng.ainewshub.ui.items.resolveReadLaterProgress
import com.peng.ainewshub.ui.items.resolveReadLaterSourceLabel
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 阅读进度纯计算与稍后读展示状态映射单测。
 *
 * 钉住：Chromium 滚动指标换算精度、底端 98% 归 100%、恢复位置对称性，
 * 以及稍后读「未读不标 / 已打开未滑动 0% / 阅读中 xx% / 到达底端已读完」四态口径。
 */
class ReadingProgressTest {

    @Test
    fun `不可滚动或位于顶部时进度恒为 0`() {
        assertEquals(0, computeReadingPercent(scrollOffset = 0, scrollRange = 1000, scrollExtent = 1000))
        assertEquals(0, computeReadingPercent(scrollOffset = 50, scrollRange = 800, scrollExtent = 1000))
        assertEquals(0, computeReadingPercent(scrollOffset = 0, scrollRange = 5000, scrollExtent = 1000))
        assertEquals(0, computeReadingPercent(scrollOffset = -10, scrollRange = 5000, scrollExtent = 1000))
    }

    @Test
    fun `中间滚动位置按四舍五入精确计算`() {
        // maxScroll = 3000 - 1000 = 2000
        assertEquals(50, computeReadingPercent(scrollOffset = 1000, scrollRange = 3000, scrollExtent = 1000))
        // 1/3 ≈ 33.33 -> 33; 2/3 ≈ 66.67 -> 67
        assertEquals(33, computeReadingPercent(scrollOffset = 1000, scrollRange = 4000, scrollExtent = 1000))
        assertEquals(67, computeReadingPercent(scrollOffset = 2000, scrollRange = 4000, scrollExtent = 1000))
        // 极微小偏移 (< 0.5%) 不误报非零
        assertEquals(0, computeReadingPercent(scrollOffset = 4, scrollRange = 2000, scrollExtent = 1000))
        assertEquals(1, computeReadingPercent(scrollOffset = 5, scrollRange = 2000, scrollExtent = 1000))
    }

    @Test
    fun `到达底端阈值及以上统一归为 100`() {
        // maxScroll = 1000
        assertEquals(97, computeReadingPercent(scrollOffset = 970, scrollRange = 2000, scrollExtent = 1000))
        assertEquals(100, computeReadingPercent(scrollOffset = 980, scrollRange = 2000, scrollExtent = 1000))
        assertEquals(100, computeReadingPercent(scrollOffset = 994, scrollRange = 2000, scrollExtent = 1000))
        assertEquals(100, computeReadingPercent(scrollOffset = 1000, scrollRange = 2000, scrollExtent = 1000))
        // overscroll 超界仍钳制在 100
        assertEquals(100, computeReadingPercent(scrollOffset = 1200, scrollRange = 2000, scrollExtent = 1000))
    }

    @Test
    fun `恢复阅读跳转位置与百分比计算对称`() {
        assertEquals(0, computeResumeScrollY(percent = 50, maxScroll = 0))
        assertEquals(0, computeResumeScrollY(percent = 0, maxScroll = 2000))
        assertEquals(0, computeResumeScrollY(percent = -5, maxScroll = 2000))
        assertEquals(1000, computeResumeScrollY(percent = 50, maxScroll = 2000))
        assertEquals(2000, computeResumeScrollY(percent = 100, maxScroll = 2000))
        assertEquals(2000, computeResumeScrollY(percent = 120, maxScroll = 2000))

        // 往返一致性：恢复后再算百分比应与原百分比一致
        val restoredY = computeResumeScrollY(percent = 63, maxScroll = 3456)
        assertEquals(63, computeReadingPercent(scrollOffset = restoredY, scrollRange = 4456, scrollExtent = 1000))
    }

    @Test
    fun `稍后读展示态符合未读不标与四态划分`() {
        assertEquals(ReadLaterProgressDisplay.Unread, resolveReadLaterProgress(visited = false, progress = 0))
        assertEquals(ReadLaterProgressDisplay.Unread, resolveReadLaterProgress(visited = false, progress = 50))

        assertEquals(ReadLaterProgressDisplay.Zero, resolveReadLaterProgress(visited = true, progress = 0))
        assertEquals(ReadLaterProgressDisplay.Zero, resolveReadLaterProgress(visited = true, progress = -1))

        assertEquals(ReadLaterProgressDisplay.InProgress(1), resolveReadLaterProgress(visited = true, progress = 1))
        assertEquals(ReadLaterProgressDisplay.InProgress(55), resolveReadLaterProgress(visited = true, progress = 55))
        assertEquals(ReadLaterProgressDisplay.InProgress(97), resolveReadLaterProgress(visited = true, progress = 97))

        assertEquals(ReadLaterProgressDisplay.Finished, resolveReadLaterProgress(visited = true, progress = 98))
        assertEquals(ReadLaterProgressDisplay.Finished, resolveReadLaterProgress(visited = true, progress = 99))
        assertEquals(ReadLaterProgressDisplay.Finished, resolveReadLaterProgress(visited = true, progress = 100))
        assertEquals(ReadLaterProgressDisplay.Finished, resolveReadLaterProgress(visited = true, progress = 150))
    }

    @Test
    fun `稍后读来源标识去重：聚合源优先源名，外部链接优先域名`() {
        assertEquals(
            "HackerNews",
            resolveReadLaterSourceLabel(host = "openrouter.ai", source = "HackerNews", externalSourceLabel = "外部链接")
        )
        assertEquals(
            "mp.weixin.qq.com",
            resolveReadLaterSourceLabel(host = "mp.weixin.qq.com", source = "外部链接", externalSourceLabel = "外部链接")
        )
        assertEquals(
            "x.com",
            resolveReadLaterSourceLabel(host = "x.com", source = "Shared link", externalSourceLabel = "外部链接")
        )
        assertEquals(
            "developer.android.com",
            resolveReadLaterSourceLabel(host = "developer.android.com", source = null, externalSourceLabel = "外部链接")
        )
        assertEquals(
            "外部链接",
            resolveReadLaterSourceLabel(host = "", source = "外部链接", externalSourceLabel = "外部链接")
        )
    }
}
