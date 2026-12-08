package com.peng.ainewshub.ui.more

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.YearMonth

/**
 * 历史日报日期弹层按年月分组逻辑回归。
 */
class HistoryHubDateHelperTest {

    @Test
    fun `按年月分组保持倒序并兼容非法日期`() {
        val grouped = groupDatesByMonth(
            listOf("2026-12-08", "2026-12-01", "2026-11-30", "2026-11-29", "invalid")
        )
        assertEquals(3, grouped.size)
        assertEquals(YearMonth.of(2026, 12) to listOf("2026-12-08", "2026-12-01"), grouped[0])
        assertEquals(YearMonth.of(2026, 11) to listOf("2026-11-30", "2026-11-29"), grouped[1])
        assertEquals(null to listOf("invalid"), grouped[2])
        assertEquals(emptyList<Pair<YearMonth?, List<String>>>(), groupDatesByMonth(emptyList()))
    }
}
