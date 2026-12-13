package com.pitchhit.app.vm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SessionSummary 聚合逻辑的单元测试（纯 Kotlin，无需 Android 运行时）。
 *
 * 覆盖：空样本、准确率计算、整体倾向判定、最准/最需练定位、单唱名不误导。
 */
class SessionSummaryTest {

    private fun trial(solfege: String, cents: Double, hit: Boolean = true) =
        SessionTrial(solfege = solfege, cents = cents, hit = hit)

    @Test
    fun `空样本返回 null`() {
        assertNull(SessionSummary.build(emptyList(), score = 0, maxCombo = 0))
    }

    @Test
    fun `全部命中时准确率为 1`() {
        val trials = List(4) { trial("do", 5.0, hit = true) }
        val s = SessionSummary.build(trials, score = 600, maxCombo = 4)!!
        assertEquals(1.0, s.accurateRate, 1e-9)
        assertEquals(4, s.totalJudged)
        assertEquals(4, s.hitCount)
    }

    @Test
    fun `准确率按命中比例计算`() {
        val trials = listOf(
            trial("do", 5.0, hit = true),
            trial("re", 5.0, hit = true),
            trial("mi", 80.0, hit = false),
            trial("fa", 90.0, hit = false),
        )
        val s = SessionSummary.build(trials, score = 300, maxCombo = 2)!!
        assertEquals(0.5, s.accurateRate, 1e-9)
        assertEquals(2, s.hitCount)
    }

    @Test
    fun `平均偏差为绝对值均值`() {
        val trials = listOf(trial("do", 10.0), trial("do", -30.0))
        val s = SessionSummary.build(trials, score = 0, maxCombo = 0)!!
        // (|10| + |-30|) / 2 = 20
        assertEquals(20.0, s.avgAbsCents, 1e-9)
        // 带符号均值 = -10
        assertEquals(-10.0, s.avgSignedCents, 1e-9)
    }

    @Test
    fun `整体偏高与偏低判定`() {
        val high = SessionSummary.build(List(3) { trial("do", 20.0) }, 0, 0)!!
        assertEquals("整体偏高", high.tendencyText)

        val low = SessionSummary.build(List(3) { trial("do", -20.0) }, 0, 0)!!
        assertEquals("整体偏低", low.tendencyText)

        val centered = SessionSummary.build(List(3) { trial("do", 2.0) }, 0, 0)!!
        assertEquals("音高居中", centered.tendencyText)
    }

    @Test
    fun `定位最准与最需练的唱名`() {
        val trials = listOf(
            // do 很准：2 个样本，各 3 音分
            trial("do", 3.0), trial("do", -3.0),
            // re 偏差大：2 个样本，各 40 音分
            trial("re", 40.0), trial("re", -40.0),
        )
        val s = SessionSummary.build(trials, score = 0, maxCombo = 0)!!
        assertEquals("do", s.bestSolfege)
        assertEquals(3.0, s.bestAvgCents, 1e-9)
        assertEquals("re", s.worstSolfege)
        assertEquals(40.0, s.worstAvgCents, 1e-9)
    }

    @Test
    fun `只有单个唱名时不给出最需练结论`() {
        val trials = List(3) { trial("do", 10.0) }
        val s = SessionSummary.build(trials, score = 0, maxCombo = 0)!!
        assertEquals("do", s.bestSolfege)
        assertNull("单唱名无法比较，worstSolfege 应为 null", s.worstSolfege)
    }

    @Test
    fun `样本不足时回退到全部唱名做推荐`() {
        // 两个唱名各只有 1 个样本，低于默认 minSamples=2，
        // 应回退到全部唱名，仍能给出 best/worst。
        val trials = listOf(trial("do", 2.0), trial("re", 50.0))
        val s = SessionSummary.build(trials, score = 0, maxCombo = 0)!!
        assertEquals("do", s.bestSolfege)
        assertEquals("re", s.worstSolfege)
    }

    @Test
    fun `建议文案包含最需练的唱名与方向`() {
        val trials = listOf(
            trial("do", 2.0), trial("do", 2.0),
            trial("re", 40.0), trial("re", 45.0), // 偏低？偏高：正 = 偏高
        )
        val s = SessionSummary.build(trials, score = 0, maxCombo = 0)!!
        val advice = s.adviceText
        assert(advice.contains("re")) { "建议应指向最需练的 re，实际: $advice" }
        assert(advice.contains("偏高")) { "re 平均为正，应提示偏高，实际: $advice" }
    }

    // ---- 问题定位：唱错音 vs 没咬准 ----

    @Test
    fun `两类错误分开计数且阈值正确`() {
        val s = SessionSummary.build(
            trials = listOf(
                SessionTrial("do", 0.0, true),      // 完美
                SessionTrial("do", 20.0, true),     // 没咬准（>5）
                SessionTrial("do", 40.0, false),    // 合格区
                SessionTrial("do", 60.0, false),    // 唱成别的音（>50）
                SessionTrial("do", -200.0, false),  // 唱成别的音
            ),
            score = 0, maxCombo = 0,
        )!!
        assertEquals("|音分| > 50 才算唱成别的音", 2, s.wrongNoteCount)
        assertEquals("5 < |音分| <= 50 才算没咬准", 2, s.outOfTuneCount)
    }

    @Test
    fun `一半以上唱成别的音时给出听标准音的建议`() {
        val s = SessionSummary.build(
            trials = listOf(
                SessionTrial("do", 200.0, false),
                SessionTrial("re", 180.0, false),
                SessionTrial("mi", 220.0, false),
                SessionTrial("mi", 0.0, true),
            ),
            score = 0, maxCombo = 0,
        )!!
        assertTrue("应指出典型问题是唱成了别的音，实际：${s.patternText}", s.patternText.contains("别的音"))
        assertTrue("应建议先听标准音，实际：${s.patternText}", s.patternText.contains("标准音"))
        assertTrue("应带出次数，实际：${s.patternText}", s.patternText.contains("3/4"))
    }

    @Test
    fun `一半以上没咬准时给发声动作建议`() {
        val s = SessionSummary.build(
            trials = listOf(
                SessionTrial("do", 30.0, false),
                SessionTrial("do", -40.0, false),
                SessionTrial("do", 20.0, false),
                SessionTrial("do", 300.0, false),
            ),
            score = 0, maxCombo = 0,
        )!!
        assertTrue("应指出是没咬准而不是选错音，实际：${s.patternText}", s.patternText.contains("没咬准"))
        assertTrue("应给发声动作，实际：${s.patternText}", s.patternText.contains("起音"))
    }

    @Test
    fun `偶发唱错音不夸大成一局的主要问题`() {
        val s = SessionSummary.build(
            trials = listOf(
                SessionTrial("do", 2.0, true),
                SessionTrial("do", 3.0, true),
                SessionTrial("do", 1.0, true),
                SessionTrial("do", 150.0, false),
            ),
            score = 0, maxCombo = 0,
        )!!
        assertEquals(1, s.wrongNoteCount)
        assertTrue("不该把偶发失误说成最典型问题，实际：${s.patternText}", s.patternText.contains("大部分音都对"))
    }

    @Test
    fun `全部咬准时给肯定`() {
        val s = SessionSummary.build(
            trials = List(4) { SessionTrial("do", 0.0, true) },
            score = 0, maxCombo = 0,
        )!!
        assertEquals(0, s.wrongNoteCount)
        assertEquals(0, s.outOfTuneCount)
        assertTrue("应给出肯定，实际：${s.patternText}", s.patternText.contains("继续保持"))
    }
}
