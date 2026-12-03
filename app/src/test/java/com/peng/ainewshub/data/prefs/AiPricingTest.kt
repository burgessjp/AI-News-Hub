package com.peng.ainewshub.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AiPricingTest {

    private fun shanghaiMs(year: Int, month1Based: Int, day: Int, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai")).apply {
            clear()
            set(year, month1Based - 1, day, hour, minute, 0)
        }
        return cal.timeInMillis
    }

    @Test
    fun `DeepSeek 预设仅保留 deepseek-flash 且具备峰谷双档单价`() {
        val models = AiProvider.DEEPSEEK.models
        assertEquals(1, models.size)
        val flash = models.first()
        assertEquals("deepseek-flash", flash.id)
        assertTrue(flash.hasPeakOffPeakPricing)
        assertEquals(2.0, flash.inputPricePerMillion, 1e-6)
        assertEquals(8.0, flash.outputPricePerMillion, 1e-6)
        assertEquals(1.0, flash.offPeakInputPricePerMillion!!, 1e-6)
        assertEquals(4.0, flash.offPeakOutputPricePerMillion!!, 1e-6)
    }

    @Test
    fun `工作日峰谷边界与周末判定准确`() {
        // 2026-12-03 为周四
        assertTrue(isDeepSeekOffPeak(shanghaiMs(2026, 12, 3, 8, 59)))
        assertFalse(isDeepSeekOffPeak(shanghaiMs(2026, 12, 3, 9, 0)))
        assertFalse(isDeepSeekOffPeak(shanghaiMs(2026, 12, 3, 11, 59)))
        assertTrue(isDeepSeekOffPeak(shanghaiMs(2026, 12, 3, 12, 0)))
        assertTrue(isDeepSeekOffPeak(shanghaiMs(2026, 12, 3, 13, 59)))
        assertFalse(isDeepSeekOffPeak(shanghaiMs(2026, 12, 3, 14, 0)))
        assertFalse(isDeepSeekOffPeak(shanghaiMs(2026, 12, 3, 17, 59)))
        assertTrue(isDeepSeekOffPeak(shanghaiMs(2026, 12, 3, 18, 0)))

        // 2026-12-05 周六、2026-12-06 周日高峰点位均属低谷
        assertTrue(isDeepSeekOffPeak(shanghaiMs(2026, 12, 5, 10, 0)))
        assertTrue(isDeepSeekOffPeak(shanghaiMs(2026, 12, 6, 15, 30)))
    }

    @Test
    fun `峰谷混合 token 费用计算准确且兼容历史旧模型`() {
        val flash = AiConfig.builtinModelOf("deepseek-flash")
        assertNotNull(flash)
        // 总输入 1M(低谷 0.4M + 高峰 0.6M): 0.4*1 + 0.6*2 = 1.6 元
        // 总输出 1M(低谷 0.5M + 高峰 0.5M): 0.5*4 + 0.5*8 = 6.0 元
        val cost = flash!!.estimateCost(
            promptTokens = 1_000_000,
            completionTokens = 1_000_000,
            offPeakPromptTokens = 400_000,
            offPeakCompletionTokens = 500_000
        )
        assertEquals(7.6, cost, 1e-6)

        // 历史已下线模型仍可查价,避免旧用量记录失去估算
        assertEquals(1.0 to 2.0, AiConfig.builtinPricingOf("deepseek-v4-flash"))
        assertEquals(3.0 to 6.0, AiConfig.builtinPricingOf("deepseek-v4-pro"))
    }
}
