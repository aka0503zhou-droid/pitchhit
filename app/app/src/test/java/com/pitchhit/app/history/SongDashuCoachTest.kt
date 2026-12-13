package com.pitchhit.app.history

import com.pitchhit.app.vm.PitchMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 历史对比与唱法建议的纯 Kotlin 单测。 */
class SongDashuCoachTest {

    private fun record(targetNote: String, freq: Double, cents: Double, verdict: String = "音准") =
        PracticeRecord(
            id = "t-1",
            timestamp = 1000L,
            targetNote = targetNote,
            solfege = "do",
            freq = freq,
            cents = cents,
            verdict = verdict,
        )

    private fun freqAtCents(cents: Double): Double =
        261.6256 * Math.pow(2.0, cents / 1200.0)

    @Test
    fun `音名解析覆盖升降号与非法输入`() {
        assertEquals(440.0, PitchMath.parseNoteName("A4"), 1e-6)
        assertEquals(261.6256, PitchMath.parseNoteName("C4"), 1e-3)
        assertEquals(PitchMath.parseNoteName("A#3"), PitchMath.parseNoteName("Bb3"), 1e-6)
        assertEquals(0.0, PitchMath.parseNoteName("不是音名"), 1e-9)
    }

    @Test
    fun `低八度记录应定位为音级正确但差一个八度`() {
        val a = SongDashuCoach.analyze(record("C4", 130.8128, 0.0))
        assertEquals(-1, a.octaveOffset)
        assertEquals(0.0, a.cents, 1e-3)
        assertTrue(a.headline.contains("八度"))
        assertTrue(a.tips.any { it.contains("八度") })
    }

    @Test
    fun `偏高记录应给出偏高方向与放松喉咙的建议`() {
        val a = SongDashuCoach.analyze(record("C4", freqAtCents(20.0), 20.0))
        assertEquals("偏高", a.direction)
        assertEquals("轻微偏差", a.severity)
        assertTrue(a.headline.contains("偏高"))
        assertTrue(a.tips.any { it.contains("放松") })
    }

    @Test
    fun `偏低记录应给出偏低方向与气息支撑的建议`() {
        val a = SongDashuCoach.analyze(record("C4", freqAtCents(-30.0), -30.0))
        assertEquals("偏低", a.direction)
        assertTrue(a.headline.contains("偏低"))
        assertTrue(a.tips.any { it.contains("气息") })
    }

    @Test
    fun `唱准记录应给出正面反馈且强调耳朵听`() {
        val a = SongDashuCoach.analyze(record("C4", 261.6256, 0.0, "完美"))
        assertEquals("很准", a.severity)
        assertTrue(a.headline.contains("唱对了"))
        assertTrue(a.headline.contains("听得准"))
    }

    @Test
    fun `大偏差应标为差得较多`() {
        val a = SongDashuCoach.analyze(record("C4", freqAtCents(-80.0), -80.0, "偏高/偏低"))
        assertEquals("差得较多", a.severity)
    }

    @Test
    fun `老数据目标音名不可解析时退回已存音分且建议仍可读`() {
        val a = SongDashuCoach.analyze(record("?", 260.0, 12.0))
        assertEquals(12.0, a.cents, 1e-9)
        assertEquals(0.0, a.targetFreq, 1e-9)
        assertTrue(a.tips.isNotEmpty())
    }
}
