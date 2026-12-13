package com.pitchhit.app.vm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 判定链路回归测试：模拟「人声频率 → 判定结论」。
 *
 * 这一组用例直接锁定用户反馈的「一直都是不准的，完全没办法用」：
 * 目标 do=C4(261.63Hz) 而男声唱 do 实际落在 C3(130.81Hz) 时，
 * 严格八度比较会恒定 -1200 音分（永远「偏低」）。
 * 断言的是与产品代码**同一份实现** [PitchMath.evaluate]，不是测试自己拼的算法。
 */
class PitchChainTest {

    private val C4 = PitchMath.standardFrequency(0, "do", 4)     // 261.6256
    private val C3 = PitchMath.standardFrequency(0, "do", 3)     // 130.8128
    private val C5 = PitchMath.standardFrequency(0, "do", 5)     // 523.2511
    private val A4 = PitchMath.standardFrequency(0, "la", 4)     // 440.0
    private val A3 = PitchMath.standardFrequency(0, "la", 3)     // 220.0

    /** 等级索引：0 完美 / 1 音准 / 2 合格 / 3 偏高偏低。 */
    private fun evaluate(
        userFreq: Double,
        keyRoot: Int = 0,
        solfege: String = "do",
        octave: Int = 4,
    ): PitchMath.Evaluation {
        val target = PitchMath.standardFrequency(keyRoot, solfege, octave)
        return PitchMath.evaluate(userFreq, target)
            ?: throw AssertionError("evaluate 不应返回 null：user=$userFreq target=$target")
    }

    private fun assertGrade(
        expectedGrade: Int,
        userFreq: Double,
        keyRoot: Int = 0,
        solfege: String = "do",
        octave: Int = 4,
    ): PitchMath.Evaluation {
        val e = evaluate(userFreq, keyRoot, solfege, octave)
        assertEquals(
            "频率 ${userFreq}Hz 相对 ${solfege}(${keyRoot}调,${octave} 八度) 的等级",
            expectedGrade,
            e.gradeIndex,
        )
        return e
    }

    // ---------- 核心回归：八度等价 ----------

    @Test
    fun `目标 do=C4 时唱 C3 必须命中且 octaveOffset 为 -1`() {
        // 这是「永远判偏低」的原始 bug：未折叠时 cents = -1200，恒定「偏低」。
        val e = assertGrade(0, C3)
        assertEquals(-1, e.octaveOffset)
        assertEquals("折叠后音分偏差应≈0", 0.0, e.cents, 1e-6)
    }

    @Test
    fun `目标 do=C4 时唱 C5 命中且 octaveOffset 为 +1`() {
        val e = assertGrade(0, C5)
        assertEquals(1, e.octaveOffset)
        assertEquals(0.0, e.cents, 1e-6)
    }

    @Test
    fun `目标 la=A4 时唱 A3 命中`() {
        val e = assertGrade(0, 220.0, solfege = "la", octave = 4)
        assertEquals(-1, e.octaveOffset)
    }

    @Test
    fun `目标 do=C4 时唱 C2 命中且低两个八度`() {
        val e = assertGrade(0, PitchMath.standardFrequency(0, "do", 2))
        assertEquals(-2, e.octaveOffset)
    }

    @Test
    fun `唱错音级 G3 不得命中`() {
        // G3 = 196Hz，相对 C4 差 -500 音分，且折叠后仍是 -500（G 与 C 不是同名音）。
        val e = assertGrade(3, 195.9977)
        assertEquals(0, e.octaveOffset)
        assertEquals(-500.0, e.cents, 0.5)
    }

    @Test
    fun `唱错音级 B3 与 C#4 均不得命中`() {
        assertGrade(3, 246.9417)  // si，-100 音分
        assertGrade(3, 277.1826)  // C#4，+100 音分
    }

    // ---------- 阈值边界 ----------

    private fun freqAtCents(cents: Double, base: Double = C4): Double =
        base * Math.pow(2.0, cents / 1200.0)

    @Test
    fun `边界 +5 音分仍是完美`() {
        assertGrade(0, freqAtCents(5.0))
    }

    @Test
    fun `边界 +5 _ 1 音分进入音准`() {
        assertGrade(1, freqAtCents(5.1))
    }

    @Test
    fun `边界 +25 音分仍算音准`() {
        assertGrade(1, freqAtCents(25.0))
    }

    @Test
    fun `边界 +50 音分仍算合格`() {
        assertGrade(2, freqAtCents(50.0))
    }

    @Test
    fun `边界 +51 音分判偏高偏低`() {
        assertGrade(3, freqAtCents(51.0))
    }

    @Test
    fun `负向边界 -25 与 -50 分别音准与合格`() {
        assertGrade(1, freqAtCents(-25.0))
        assertGrade(2, freqAtCents(-50.0))
        assertGrade(3, freqAtCents(-51.0))
    }

    // ---------- 非法输入 ----------

    @Test
    fun `非法频率不得崩溃也不得命中`() {
        val invalid = listOf(0.0, -1.0, -440.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
        for (f in invalid) {
            val e = PitchMath.evaluate(f, C4)
            assertNull("非法频率 $f 应返回 null（按未检测到音高处理）", e)
        }
    }

    @Test
    fun `非法目标频率不得崩溃也不得命中`() {
        val invalid = listOf(0.0, -261.63, Double.NaN, Double.POSITIVE_INFINITY)
        for (t in invalid) {
            assertNull("非法目标 $t 应返回 null", PitchMath.evaluate(C4, t))
        }
    }

    @Test
    fun `任何输入下命中判定都不会越界`() {
        // 粗扫 60~1200Hz：命中（等级<=1）只能出现在目标音级附近 ±25 音分内。
        var hitCount = 0
        var f = 60.0
        while (f <= 1200.0) {
            val e = PitchMath.evaluate(f, C4)
            if (e != null) {
                if (e.gradeIndex <= 1) {
                    hitCount++
                    assertTrue(
                        "命中时音分应落在 ±25 内：f=$f cents=${e.cents}",
                        Math.abs(e.cents) <= 25.0 + 1e-6,
                    )
                }
                assertTrue("折叠后音分不应超过 600：f=$f cents=${e.cents}", Math.abs(e.cents) <= 600.0001)
            }
            f += 1.0
        }
        assertTrue("扫描区间内应存在命中点", hitCount > 0)
    }

    // ---------- 参数化：多调性 / 多唱名 ----------

    @Test
    fun `表驱动覆盖多调性多唱名的八度等价`() {
        data class Case(
            val name: String,
            val keyRoot: Int,
            val solfege: String,
            val octave: Int,
            val userFreq: Double,
            val expectGrade: Int,
            val expectOffset: Int,
        )

        val cases = listOf(
            Case("C调 do 低八度", 0, "do", 4, C3, 0, -1),
            Case("C调 do 同八度", 0, "do", 4, C4, 0, 0),
            Case("C调 do 高八度", 0, "do", 4, C5, 0, 1),
            Case("C调 la 低八度", 0, "la", 4, A3, 0, -1),
            Case("G调 do(G4=392) 低八度", 7, "do", 4, 196.0, 0, -1),
            Case("G调 so(D5=587) 低八度", 7, "so", 4, 293.66, 0, -1),
            Case("C调 mi 唱成 re", 0, "mi", 4, 293.66, 3, 0),
            Case("C调 do 高了 30 音分", 0, "do", 4, freqAtCents(30.0), 2, 0),
        )

        for (c in cases) {
            val e = evaluate(c.userFreq, c.keyRoot, c.solfege, c.octave)
            assertEquals("${c.name}：等级", c.expectGrade, e.gradeIndex)
            assertEquals("${c.name}：八度差", c.expectOffset, e.octaveOffset)
        }
    }

    @Test
    fun `目标音频率与标准值一致（判定基准不能漂移）`() {
        assertEquals(261.6256, C4, 1e-3)
        assertEquals(440.0, A4, 1e-9)
        assertNotNull(PitchMath.evaluate(C4, C4))
    }
}
