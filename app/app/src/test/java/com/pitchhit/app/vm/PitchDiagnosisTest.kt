package com.pitchhit.app.vm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 半音级诊断测试。
 *
 * 判定只在 ±5 / ±25 / ±50 音分分档，超过 50 一律「偏高/偏低」。
 * 但用户唱成 re（目标 do）时差了 200 音分，只显示「偏高」永远调不回来——
 * 这一层负责把「音分差」翻译成「你唱的是另一个音」。文案准确性直接影响用户能否自救。
 */
class PitchDiagnosisTest {

    @Test
    fun `不足半个半音时方向仍按音分符号判断`() {
        // 回归：semitones 四舍五入为 0 时，方向不能丢——否则「偏高 20 音分」会说成「偏低」
        val up = PitchDiagnosis.describe(cents = 20.0, octaveOffset = 0)
        assertTrue("偏高 20 音分必须判为偏高", up.sharp)
        assertTrue(
            "文案方向必须一致，实际：${PitchDiagnosis.advice(20.0, 0, "C4", "C4")}",
            PitchDiagnosis.advice(20.0, 0, "C4", "C4").contains("只高"),
        )

        val down = PitchDiagnosis.describe(cents = -20.0, octaveOffset = 0)
        assertFalse("偏低 20 音分必须判为偏低", down.sharp)
        assertTrue(
            "文案方向必须一致，实际：${PitchDiagnosis.advice(-20.0, 0, "C4", "C4")}",
            PitchDiagnosis.advice(-20.0, 0, "C4", "C4").contains("只低"),
        )

        // 低八度一定是「低」，不能因为 total 为负的八度折叠而算成偏高
        assertFalse(PitchDiagnosis.describe(cents = 5.0, octaveOffset = -1).sharp)
        assertTrue(PitchDiagnosis.describe(cents = -5.0, octaveOffset = 1).sharp)
    }

    @Test
    fun `同一个音没咬准时不提半音`() {
        val r = PitchDiagnosis.describe(cents = 20.0, octaveOffset = 0)
        assertEquals(0, r.semitones)
        assertFalse("同一个音不属于「唱错音」", r.isWrongNote)
        assertTrue(
            "应给可执行的微调建议，实际：${PitchDiagnosis.advice(20.0, 0, "C4", "C4")}",
            PitchDiagnosis.advice(20.0, 0, "C4", "C4").contains("只高约 20 音分"),
        )
    }

    @Test
    fun `唱成高一个大二度要指出是另一个音`() {
        val r = PitchDiagnosis.describe(cents = 200.0, octaveOffset = 0)
        assertEquals(2, r.semitones)
        assertEquals("大二度", r.intervalName)
        assertTrue(r.isWrongNote)
        assertEquals("高 2 个半音", r.offsetText)

        val advice = PitchDiagnosis.advice(200.0, 0, "C4", "D4")
        assertTrue("必须点明实唱音名，实际：$advice", advice.contains("D4"))
        assertTrue("必须点明目标音名，实际：$advice", advice.contains("C4"))
        assertTrue("必须给出「唱成另一个音」的判断，实际：$advice", advice.contains("另一个音"))
    }

    @Test
    fun `低八度会被折算成 12 个半音而不是 0`() {
        // 低八度时折叠后的音分≈0，但八度差是 -1
        val r = PitchDiagnosis.describe(cents = 0.0, octaveOffset = -1)
        assertEquals(-12, r.semitones)
        assertEquals("纯八度", r.intervalName)
        assertEquals("低 12 个半音", r.offsetText)
    }

    @Test
    fun `半音以内提示只是相邻键而不是重来`() {
        val advice = PitchDiagnosis.advice(cents = 110.0, octaveOffset = 0, targetName = "C4", actualName = "C#4")
        assertTrue("半音差不该劝用户从头听标准音，实际：$advice", advice.contains("只差一个半音"))
    }

    @Test
    fun `低小三度带符号正确`() {
        val r = PitchDiagnosis.describe(cents = -300.0, octaveOffset = 0)
        assertEquals(-3, r.semitones)
        assertEquals("小三度", r.intervalName)
        assertFalse(r.sharp)
    }

    @Test
    fun `音程名覆盖到八度且越界不崩`() {
        assertEquals("三全音", PitchDiagnosis.describe(600.0, 0).intervalName)
        assertEquals("纯八度", PitchDiagnosis.describe(1200.0, 0).intervalName)
        // 理论上不会出现超过一个八度的折叠结果，但越界不能抛异常
        assertEquals("14 个半音", PitchDiagnosis.describe(1400.0, 0).intervalName)
    }

    @Test
    fun `实唱音名缺失时文案仍然通顺`() {
        val advice = PitchDiagnosis.advice(cents = 250.0, octaveOffset = 0, targetName = "C4", actualName = "--")
        assertTrue("缺音名时应降级成「相邻的音」，实际：$advice", advice.contains("相邻的音"))
        assertFalse("不能出现 -- 这种占位符", advice.contains("--"))
    }

    @Test
    fun `贴靶心时给出肯定而不是继续纠错`() {
        val advice = PitchDiagnosis.advice(3.0, 0, "C4", "C4")
        assertTrue("准了就该肯定，实际：$advice", advice.contains("靶心"))
    }
}
