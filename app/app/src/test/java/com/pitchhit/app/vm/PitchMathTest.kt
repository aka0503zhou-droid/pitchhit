package com.pitchhit.app.vm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 音高数学纯函数测试：十二平均律基准值、移动 do、音名往返、音分符号、八度折叠边界。
 */
class PitchMathTest {

    @Test
    fun `七声基准值（C 调 4 八度）`() {
        assertEquals(261.626, PitchMath.standardFrequency(0, "do", 4), 0.01)
        assertEquals(293.665, PitchMath.standardFrequency(0, "re", 4), 0.01)
        assertEquals(329.628, PitchMath.standardFrequency(0, "mi", 4), 0.01)
        assertEquals(349.228, PitchMath.standardFrequency(0, "fa", 4), 0.01)
        assertEquals(391.995, PitchMath.standardFrequency(0, "so", 4), 0.01)
        assertEquals(440.000, PitchMath.standardFrequency(0, "la", 4), 0.01)
        assertEquals(493.883, PitchMath.standardFrequency(0, "si", 4), 0.01)
    }

    @Test
    fun `移动 do：G 调 do 等于 G4 392Hz`() {
        assertEquals(391.995, PitchMath.standardFrequency(7, "do", 4), 0.01)
        // G 调 si 跨八度到 F#5
        assertEquals(739.989, PitchMath.standardFrequency(7, "si", 4), 0.05)
    }

    @Test
    fun `非法唱名返回 0`() {
        assertEquals(0.0, PitchMath.standardFrequency(0, "xx", 4), 0.0)
    }

    @Test
    fun `音名往返一致`() {
        for (idx in 0 until 12) {
            for (oct in 2..5) {
                val f = PitchMath.frequencyOf(idx, oct)
                val (i, o, c) = PitchMath.noteOf(f)
                assertEquals("半音索引", idx, i)
                assertEquals("八度", oct, o)
                assertEquals("音分偏差", 0.0, c, 1e-6)
            }
        }
    }

    @Test
    fun `A4 音名与音分`() {
        val (idx, oct, cents) = PitchMath.noteOf(440.0)
        assertEquals(9, idx)
        assertEquals(4, oct)
        assertEquals(0.0, cents, 1e-9)
        assertEquals("A4", PitchMath.formatNoteName(idx, oct))
    }

    @Test
    fun `音分符号：高于为正、低于为负`() {
        assertEquals(1200.0, PitchMath.cents(880.0, 440.0), 1e-9)
        assertEquals(-1200.0, PitchMath.cents(220.0, 440.0), 1e-9)
        assertEquals(0.0, PitchMath.cents(440.0, 440.0), 1e-9)
        // 非法输入返回 0，不抛异常
        assertEquals(0.0, PitchMath.cents(0.0, 440.0), 0.0)
        assertEquals(0.0, PitchMath.cents(440.0, -1.0), 0.0)
    }

    @Test
    fun `八度折叠：恰好一半与两倍`() {
        val t = 261.6256
        val half = PitchMath.foldToOctave(t / 2, t)
        assertEquals(t, half.foldedFreq, 1e-6)
        assertEquals(-1, half.octaveOffset)

        val double = PitchMath.foldToOctave(t * 2, t)
        assertEquals(t, double.foldedFreq, 1e-6)
        assertEquals(1, double.octaveOffset)

        val same = PitchMath.foldToOctave(t, t)
        assertEquals(0, same.octaveOffset)
        assertEquals(t, same.foldedFreq, 1e-6)
    }

    @Test
    fun `八度折叠：非法频率原样返回且不崩溃`() {
        val r1 = PitchMath.foldToOctave(0.0, 440.0)
        assertEquals(0, r1.octaveOffset)
        assertEquals(0.0, r1.foldedFreq, 0.0)

        val r2 = PitchMath.foldToOctave(-100.0, 440.0)
        assertEquals(0, r2.octaveOffset)

        val r3 = PitchMath.foldToOctave(440.0, 0.0)
        assertEquals(0, r3.octaveOffset)
    }

    @Test
    fun `八度折叠后偏差恒不超过 600 音分`() {
        var f = 60.0
        while (f < 1600.0) {
            val folded = PitchMath.foldToOctave(f, 440.0)
            val c = PitchMath.cents(folded.foldedFreq, 440.0)
            assertTrue("f=$f 折叠后音分 $c 超过 ±600", Math.abs(c) <= 600.0001)
            f *= 1.01
        }
    }

    @Test
    fun `八度提示文案`() {
        assertEquals("低 1 个八度", PitchMath.octaveHint(-1))
        assertEquals("低 2 个八度", PitchMath.octaveHint(-2))
        assertEquals("高 1 个八度", PitchMath.octaveHint(1))
        assertNull(PitchMath.octaveHint(0))
    }

    @Test
    fun `等级阈值含浮点容差`() {
        assertEquals(0, PitchMath.gradeOf(0.0))
        assertEquals(0, PitchMath.gradeOf(5.0))
        assertEquals(1, PitchMath.gradeOf(5.01))
        assertEquals(1, PitchMath.gradeOf(25.0))
        assertEquals(2, PitchMath.gradeOf(25.01))
        assertEquals(2, PitchMath.gradeOf(50.0))
        assertEquals(3, PitchMath.gradeOf(50.01))
        assertEquals(0, PitchMath.gradeOf(-5.0))
        assertEquals(3, PitchMath.gradeOf(-600.0))
    }
}
