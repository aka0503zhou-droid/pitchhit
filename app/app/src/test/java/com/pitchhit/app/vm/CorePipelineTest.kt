package com.pitchhit.app.vm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * **核心链路验收测试**：分档判断 → 防抖 → 计分 串起来跑一遍。
 *
 * 前面几个测试各自只验证一环（音高数学、状态机、计分规则），但用户关心的是组合结果：
 * 「唱准 0.6 秒到底出不出结果」「一口气会不会重复刷分」「唱跑调有没有反应」。
 * 这一层用合成人声走完整条链路，把这些问题钉成断言——不依赖 Android、不依赖真机。
 *
 * 时间基准：每个 hop = 93ms（1/2 重叠滑动窗口），默认 6 hop = 558ms ≈ 0.6 秒。
 */
class CorePipelineTest {

    /** C4，目标音 do。 */
    private val target: Double = PitchMath.standardFrequency(0, "do", 4)

    /** 模拟结果：判定次数、累计得分、最后一次保持进度。 */
    private data class Outcome(
        val judgements: Int,
        val gain: Int,
        val hitCount: Int,
        val finalProgress: Float,
        val finalHoldMillis: Int,
    )

    /**
     * 把「每 hop 的音分偏差（null = 静音）」喂完整条链路。
     *
     * 计分取自 [ScoringRule]，与 ViewModel 用的是同一份规则，避免测试里再抄一遍数字。
     */
    private fun simulate(centsPerHop: List<Double?>): Outcome {
        val judge = JudgeStateMachine<JudgementBucket>(
            requiredFrames = JudgeStateMachine.DEFAULT_REQUIRED_FRAMES,
            hopMillis = JudgeStateMachine.HOP_MILLIS,
            isSilent = { it == JudgementBucket.SILENT },
        )
        var judgements = 0
        var gain = 0
        var hits = 0
        var lastTick: JudgeStateMachine.Tick<JudgementBucket>? = null

        for (c in centsPerHop) {
            val tick = if (c == null) {
                judge.tick(JudgementBucket.SILENT)
            } else {
                val freq = target * 2.0.pow(c / 1200.0)
                val eval = PitchMath.evaluate(freq, target)
                    ?: error("合成频率 $freq 应能被评估")
                judge.tick(JudgementBucket.ofGradeIndex(eval.gradeIndex))
            }
            if (tick.shouldJudge) {
                judgements++
                gain += ScoringRule.gainOf(gradeIndexOf(c))
                if (gradeIndexOf(c) <= 1) hits++
            }
            lastTick = tick
        }
        return Outcome(
            judgements = judgements,
            gain = gain,
            hitCount = hits,
            finalProgress = lastTick?.holdProgress ?: 0f,
            finalHoldMillis = lastTick?.holdMillis ?: 0,
        )
    }

    /** 该 hop 的档位下标（null = 静音 → 4）。 */
    private fun gradeIndexOf(c: Double?): Int {
        if (c == null) return 4
        val freq = target * 2.0.pow(c / 1200.0)
        return PitchMath.evaluate(freq, target)?.gradeIndex ?: 4
    }

    // ---- 1. 「唱多久才合适」：0.6 秒必须出结果 ----

    @Test
    fun `唱准六跳约零点六秒恰好判定一次`() {
        val out = simulate(List(6) { 0.0 })

        assertEquals("0.6 秒准音应判定 1 次", 1, out.judgements)
        assertEquals("完美命中得分", ScoringRule.PERFECT_GAIN, out.gain)
        assertEquals(1, out.hitCount)
        assertEquals("进度应走满", 1f, out.finalProgress, 1e-6f)
        assertEquals("保持时长应等于 558ms", 558, out.finalHoldMillis)
    }

    @Test
    fun `只唱五跳不足零点六秒不判定`() {
        val out = simulate(List(5) { 0.0 })

        assertEquals("不足 0.6 秒不应判定", 0, out.judgements)
        assertEquals(0, out.gain)
        assertEquals("进度应停在 5/6", 5f / 6f, out.finalProgress, 1e-6f)
    }

    // ---- 2. 「一口气不会重复刷分」----

    @Test
    fun `唱准一点五秒仍然只判定一次`() {
        val out = simulate(List(16) { 0.0 })

        assertEquals("同一口气只能计一次分", 1, out.judgements)
        assertEquals(ScoringRule.PERFECT_GAIN, out.gain)
    }

    @Test
    fun `有颤音但一直在命中带内也只判定一次`() {
        // ±20 音分颤音，周期 4 跳：读音在完美/音准之间互跳
        val trace = (0 until 10).map { i -> 20.0 * sin(2 * PI * i / 4.0) }
        val out = simulate(trace)

        assertEquals("颤音不应打断保持，也不应重复计分", 1, out.judgements)
        assertTrue("应算命中", out.hitCount == 1)
        assertTrue("得分应为命中档，实际 ${out.gain}", out.gain >= ScoringRule.ON_PITCH_GAIN)
    }

    // ---- 3. 「唱偏了要有明确反应」----

    @Test
    fun `偏四十音分算合格并给合格分`() {
        val out = simulate(List(6) { 40.0 })

        assertEquals(1, out.judgements)
        assertEquals("合格档得分", ScoringRule.CLOSE_GAIN, out.gain)
        assertEquals("合格不算命中（不进连击）", 0, out.hitCount)
    }

    @Test
    fun `唱成另一个音要判脱靶并给出半音诊断`() {
        val out = simulate(List(6) { 200.0 })

        assertEquals(1, out.judgements)
        assertEquals("脱靶不得分", 0, out.gain)
        assertEquals(0, out.hitCount)

        // 与诊断模块联动：必须告诉用户「你唱的是另一个音」，而不是只说「偏高」
        val advice = PitchDiagnosis.advice(
            cents = 200.0,
            octaveOffset = 0,
            targetName = "C4",
            actualName = "D4",
        )
        assertTrue("应指出唱成了另一个音，实际：$advice", advice.contains("另一个音"))
        assertFalse("不应再把问题描述成音分微调", advice.contains("气息收一点"))
    }

    // ---- 4. 换气/中断要重新计时 ----

    @Test
    fun `中途换气一次会清零重计，之后仍能判定`() {
        // 唱 3 跳 → 静音 1 跳 → 再唱 6 跳
        val trace = List(3) { 0.0 } + listOf<Double?>(null) + List(6) { 0.0 }
        val out = simulate(trace)

        assertEquals("静音后重新攒满 6 跳应判定 1 次", 1, out.judgements)
        assertEquals(558, out.finalHoldMillis)
    }

    @Test
    fun `静音期间不产生任何判定`() {
        val out = simulate(List(10) { null })

        assertEquals(0, out.judgements)
        assertEquals(0, out.gain)
        assertEquals(0f, out.finalProgress, 1e-6f)
        assertEquals(0, out.finalHoldMillis)
    }
}
