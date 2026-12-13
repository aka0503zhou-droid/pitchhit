package com.pitchhit.app.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 长期进步分析单测：趋势与短板排行不能靠肉眼看列表猜。 */
class ProgressAnalyticsTest {

    private fun rec(
        solfege: String,
        cents: Double,
        ts: Long,
        verdict: String = "音准",
    ) = PracticeRecord(
        id = "$ts-$solfege",
        timestamp = ts,
        targetNote = "C4",
        solfege = solfege,
        freq = 261.63,
        cents = cents,
        verdict = verdict,
    )

    @Test
    fun `空记录返回安全空态`() {
        val s = ProgressAnalytics.analyze(emptyList())
        assertEquals(0, s.total)
        assertEquals(0.0, s.accurateRate, 1e-9)
        assertTrue(s.trend.isEmpty())
        assertTrue(s.advice.isNotEmpty())
    }

    @Test
    fun `命中率按25音分口径统计`() {
        val s = ProgressAnalytics.analyze(
            listOf(rec("do", 10.0, 1), rec("do", -20.0, 2), rec("do", 30.0, 3), rec("do", -60.0, 4))
        )
        assertEquals(4, s.total)
        assertEquals(2, s.hitCount)
        assertEquals(0.5, s.accurateRate, 1e-9)
    }

    @Test
    fun `单个唱名统计量正确`() {
        val s = ProgressAnalytics.analyze(listOf(rec("do", 10.0, 1), rec("do", -10.0, 2)))
        val stat = s.perSolfege.single()
        assertEquals("do", stat.solfege)
        assertEquals(2, stat.count)
        assertEquals(10.0, stat.avgAbsCents, 1e-6)
        assertEquals(0.0, stat.avgCents, 1e-6)
        assertEquals(1.0, stat.hitRate, 1e-9)
    }

    @Test
    fun `短板按平均绝对偏差降序且最多三个`() {
        val records = listOf(
            rec("do", 5.0, 1),
            rec("re", 30.0, 2),
            rec("mi", 80.0, 3),
            rec("fa", 50.0, 4),
            rec("so", 10.0, 5),
        )
        val s = ProgressAnalytics.analyze(records)
        assertEquals(listOf("mi", "fa", "re"), s.worstSolfeges)
        assertEquals("do", s.bestSolfege)
    }

    @Test
    fun `趋势按时间正序排列`() {
        // 输入是时间倒序（HistoryManager 的存储格式），趋势必须回正
        val s = ProgressAnalytics.analyze(
            listOf(rec("do", 30.0, 300), rec("do", 10.0, 200), rec("do", -10.0, 100))
        )
        assertEquals(3, s.trend.size)
        assertEquals(-10.0, s.trend[0].cents, 1e-6)
        assertEquals(30.0, s.trend[2].cents, 1e-6)
    }

    @Test
    fun `整体偏高时建议提示放松`() {
        val s = ProgressAnalytics.analyze(listOf(rec("do", 40.0, 1), rec("re", 30.0, 2)))
        assertEquals(35.0, s.tendencyCents, 1e-6)
        assertTrue(s.advice.contains("偏高"))
        assertTrue(s.advice.contains("放松"))
    }
}
