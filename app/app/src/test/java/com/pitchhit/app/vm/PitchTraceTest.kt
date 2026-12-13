package com.pitchhit.app.vm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

/**
 * 指针稳定性 + 判定鲁棒性的**量化自测标准**。
 *
 * 用户两次追问「你有自测标准吗」「浮动找不准自己的音」。光靠人工看仪表不算标准，
 * 这里用可复现的合成人声把两件事变成可断言的数字：
 *   1. 光箭逐帧位移有没有上界（不抖）；
 *   2. 有颤音的正常演唱是否**一定**能出判定（不漏判）。
 *
 * 合成信号的三个成分对应真实歌手的三个特征：
 *   - 偏置（bias）：系统性偏高/偏低；
 *   - 颤音（vibrato）：幅度 ±20~25 音分、周期 4~5 帧（约 5Hz）；
 *   - 抖动（noise）：逐帧随机误差。
 */
class PitchTraceTest {

    /** 确定性伪随机（LCG），避免不同 JDK 的 Random 序列差异导致断言飘。 */
    private class Lcg(seed: Long = 20261213L) {
        private var s = seed
        fun next(): Double {
            s = s * 6364136223846793005L + 1442695040888963407L
            return ((s ushr 11).toDouble() / (1L shl 53).toDouble()) * 2.0 - 1.0
        }
    }

    /** 合成一段带颤音与抖动的人声音分曲线。 */
    private fun vibratoTrace(
        frames: Int,
        bias: Double = 0.0,
        vibrato: Double = 20.0,
        noise: Double = 4.0,
        periodFrames: Double = 4.0,
    ): List<Double> {
        val rnd = Lcg()
        return (0 until frames).map { i ->
            bias + vibrato * sin(2 * PI * i / periodFrames) + noise * rnd.next()
        }
    }

    private fun centsToFreq(targetFreq: Double, cents: Double): Double =
        targetFreq * 2.0.pow(cents / 1200.0)

    private fun maxStep(xs: List<Double>): Double =
        xs.zipWithNext { a, b -> abs(b - a) }.maxOrNull() ?: 0.0

    // ---- 1. 显示平滑：位移必须有上界，且不能把偏差抹平 ----

    @Test
    fun `单帧错误读数不会让光箭瞬移`() {
        // 稳定唱在 +5，中间夹两帧偶发的倍频互串（±40）
        val raw = mutableListOf(5.0, 5.0, 5.0, 45.0, 5.0, 5.0, -35.0, 5.0, 5.0, 5.0)

        val smoother = CentsSmoother()
        val shown = raw.map { smoother.push(it) }

        val rawStep = maxStep(raw)
        val shownStep = maxStep(shown)

        assertTrue("构造的信号本身确实有瞬移（原始跳 $rawStep 音分）", rawStep > 30.0)
        assertTrue("光箭不应跟着瞬移，实际最大位移 $shownStep", shownStep < 15.0)
    }

    @Test
    fun `声音真的变化时光箭一帧内跟上，不拖手`() {
        // 前 4 帧低 30 音分，随后稳定在 +30 音分（用户把声音推上去）
        val raw = listOf(-30.0, -30.0, -30.0, -30.0, 30.0, 30.0, 30.0, 30.0)

        val smoother = CentsSmoother()
        val shown = raw.map { smoother.push(it) }

        assertTrue("推上去的当帧可以略滞后，实际 ${shown[4]}", shown[4] <= 30.0)
        assertEquals("下一次读数（≈93ms）必须完全跟上，否则就没法靠它找音", 30.0, shown[5], 1e-9)
        assertEquals("之后应稳稳停在新的位置", 30.0, shown[7], 1e-9)
    }

    @Test
    fun `平滑之后仍能如实反映系统性偏差`() {
        // 平坦的合成音：稳定偏高 40 音分，必须看得见
        val biased = vibratoTrace(frames = 12, bias = 40.0, vibrato = 0.0, noise = 2.0)

        val smoother = CentsSmoother()
        val shown = biased.map { smoother.push(it) }

        val tail = shown.drop(3).average()
        assertTrue("稳定偏高 40 音分应显示为偏高，实际平均 $tail", tail > 35.0)
    }

    // ---- 2. 判定鲁棒性：颤音不该吃战绩 ----

    @Test
    fun `完美与音准之间互跳时，按细分等级会永远判不出来`() {
        val target = PitchMath.standardFrequency(0, "do", 4)

        // ±20 音分颤音、周期 4 帧：读音在 完美(≤5) 与 音准(5~25) 之间逐帧互跳
        val grades = vibratoTrace(frames = 12, vibrato = 20.0, noise = 0.0).mapNotNull { c ->
            PitchMath.evaluate(centsToFreq(target, c), target)?.gradeIndex
        }
        assertTrue("合成信号应跨越 完美/音准 两个档位，实际 $grades", grades.toSet().size >= 2)

        // 旧行为：把细分等级直接喂状态机
        val fine = JudgeStateMachine<Int>(
            requiredFrames = JudgeStateMachine.DEFAULT_REQUIRED_FRAMES,
            isSilent = { it >= 4 },
        )
        var fineTriggers = 0
        grades.forEach { if (fine.tick(it).shouldJudge) fineTriggers++ }
        assertEquals("细分等级逐帧互跳时计数每次清零，应判不出来（这是要修的 bug）", 0, fineTriggers)
    }

    @Test
    fun `同一段颤音按粗粒度桶喂入能正常判定，且一口气只判一次`() {
        val target = PitchMath.standardFrequency(0, "do", 4)

        val buckets = vibratoTrace(frames = 12, vibrato = 20.0, noise = 0.0).mapNotNull { c ->
            PitchMath.evaluate(centsToFreq(target, c), target)?.gradeIndex
        }.map { JudgementBucket.ofGradeIndex(it) }
        assertTrue("这段信号应全部落在「命中」桶，实际 $buckets", buckets.all { it == JudgementBucket.HIT })

        val judge = JudgeStateMachine<JudgementBucket>(
            requiredFrames = JudgeStateMachine.DEFAULT_REQUIRED_FRAMES,
            isSilent = { it == JudgementBucket.SILENT },
        )
        var triggers = 0
        buckets.forEach { if (judge.tick(it).shouldJudge) triggers++ }

        assertEquals("连续命中应恰好判定一次（不得一口气刷多次分）", 1, triggers)
    }

    @Test
    fun `真的唱跑了不会被判成命中`() {
        val target = PitchMath.standardFrequency(0, "do", 4)

        // 偏高 80 音分：跨出命中带，必须判脱靶
        val buckets = vibratoTrace(frames = 6, bias = 80.0, vibrato = 6.0, noise = 2.0).mapNotNull { c ->
            PitchMath.evaluate(centsToFreq(target, c), target)?.gradeIndex
        }.map { JudgementBucket.ofGradeIndex(it) }

        assertTrue("偏高 80 音分应落入脱靶桶，实际 $buckets", buckets.all { it == JudgementBucket.MISS })
    }

    // ---- 3. 桶映射契约 ----

    @Test
    fun `等级下标到判定桶的映射覆盖全部取值`() {
        assertEquals(JudgementBucket.HIT, JudgementBucket.ofGradeIndex(0))   // 完美
        assertEquals(JudgementBucket.HIT, JudgementBucket.ofGradeIndex(1))   // 音准
        assertEquals(JudgementBucket.CLOSE, JudgementBucket.ofGradeIndex(2)) // 合格
        assertEquals(JudgementBucket.MISS, JudgementBucket.ofGradeIndex(3))  // 偏高/偏低
        assertEquals(JudgementBucket.SILENT, JudgementBucket.ofGradeIndex(4))
        assertEquals(JudgementBucket.SILENT, JudgementBucket.ofGradeIndex(-1))
        assertEquals(JudgementBucket.SILENT, JudgementBucket.ofGradeIndex(99))
    }
}
