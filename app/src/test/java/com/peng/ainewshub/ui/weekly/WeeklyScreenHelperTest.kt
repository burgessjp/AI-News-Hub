package com.peng.ainewshub.ui.weekly

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 周刊页纯逻辑辅助函数回归:期号推算、周日结束日推算、按年份分组。
 */
class WeeklyScreenHelperTest {

    @Test
    fun `期号推算与流水线纪元对齐`() {
        assertEquals(1, weeklyIssueNo("2026-09-21"))
        assertEquals(2, weeklyIssueNo("2026-09-28"))
        assertEquals(4, weeklyIssueNo("2026-10-12"))
        assertNull(weeklyIssueNo("2026-09-14"))
        assertNull(weeklyIssueNo("invalid-date"))
    }

    @Test
    fun `周日结束日由周一加六天推算`() {
        assertEquals("2026-09-27", weeklyEndDate("2026-09-21"))
        assertEquals("2027-01-03", weeklyEndDate("2026-12-28"))
        assertNull(weeklyEndDate("bad"))
    }

    @Test
    fun `往期按年份分组保持倒序并处理非法日期`() {
        val grouped = groupWeeksByYear(
            listOf("2027-01-04", "2026-12-28", "2026-12-21", "bad-date")
        )
        assertEquals(3, grouped.size)
        assertEquals(2027 to listOf("2027-01-04"), grouped[0])
        assertEquals(2026 to listOf("2026-12-28", "2026-12-21"), grouped[1])
        assertEquals(null to listOf("bad-date"), grouped[2])
        assertEquals(emptyList<Pair<Int?, List<String>>>(), groupWeeksByYear(emptyList()))
    }
}
