package com.pitchhit.app.vm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 判定防抖状态机单测。
 *
 * 这一层过去没有测试，导致「分数只加一次」「换音后不判定」「静音后进度不归零」
 * 这类问题只能靠真机发现。这里锁定行为契约，也验证 UI 拿到的保持时长数据。
 *
 * 时间基准是 hop（93ms，1/2 重叠滑动窗口），默认 6 个 hop 合计 558ms——
 * 即用户看到的「保持约 0.6 秒」。
 */
class JudgeStateMachineTest {

    private enum class G { PERFECT, OFF, SILENT }

    private fun machine(
        requiredFrames: Int = JudgeStateMachine.DEFAULT_REQUIRED_FRAMES,
        hopMillis: Int = JudgeStateMachine.HOP_MILLIS,
    ) = JudgeStateMachine<G>(requiredFrames, hopMillis) { it == G.SILENT }

    @Test
    fun `默认配置下六个 hop 合计仍是 0_6 秒`() {
        val m = machine()
        assertEquals("默认必须是 558ms，否则引导文案里的 0.6 秒就成了假话", 558, m.requiredMillis)
        assertEquals(6, m.requiredFrames)
        assertEquals(93, m.hopMillis)
    }

    @Test
    fun `连续六个 hop 稳定才触发且进度逐跳递增`() {
        val m = machine()

        val t1 = m.tick(G.PERFECT)
        assertFalse("第 1 跳不应判定", t1.shouldJudge)
        assertEquals(1, t1.holdFrames)
        assertEquals(1f / 6f, t1.holdProgress, 1e-6f)
        assertEquals(93, t1.holdMillis)

        val t2 = m.tick(G.PERFECT)
        assertFalse("第 2 跳不应判定", t2.shouldJudge)
        assertEquals(2, t2.holdFrames)
        assertEquals(2f / 6f, t2.holdProgress, 1e-6f)
        assertEquals(186, t2.holdMillis)

        // 第 3~5 跳仍不判定
        repeat(3) { assertFalse(m.tick(G.PERFECT).shouldJudge) }

        val t6 = m.tick(G.PERFECT)
        assertTrue("第 6 跳应判定", t6.shouldJudge)
        assertTrue(t6.justCompleted)
        assertEquals(1f, t6.holdProgress, 1e-6f)
        assertEquals(558, t6.holdMillis)
    }

    @Test
    fun `触发后继续同结果不重复判定且进度封顶`() {
        val m = machine()
        val results = (1..10).map { m.tick(G.PERFECT) }

        assertEquals("10 跳中只能判定 1 次", 1, results.count { it.shouldJudge })
        assertTrue(results[5].shouldJudge)
        assertEquals(1f, results[9].holdProgress, 1e-6f)
        assertEquals("毫秒不应超过所需时长", 558, results[9].holdMillis)
        assertEquals(10, results[9].holdFrames)
    }

    @Test
    fun `静音帧清零保持进度并解除触发锁`() {
        val m = machine()
        repeat(5) { m.tick(G.PERFECT) }
        val beforeSilence = m.tick(G.PERFECT)
        assertTrue(beforeSilence.shouldJudge)

        val silent = m.tick(G.SILENT)
        assertFalse("静音不应判定", silent.shouldJudge)
        assertEquals(0, silent.holdFrames)
        assertEquals(0f, silent.holdProgress, 1e-6f)
        assertEquals(0, silent.holdMillis)

        repeat(5) { assertFalse(m.tick(G.PERFECT).shouldJudge) }
        assertTrue("静音后重新稳定 6 跳应能再次判定", m.tick(G.PERFECT).shouldJudge)
    }

    @Test
    fun `结果变化后重新计数并可再次触发`() {
        val m = machine()
        repeat(5) { m.tick(G.PERFECT) }
        assertTrue(m.tick(G.PERFECT).shouldJudge)

        // 换到脱靶结果：第 1 跳必须清零重计，第 6 跳才判定
        val off1 = m.tick(G.OFF)
        assertFalse(off1.shouldJudge)
        assertEquals(1, off1.holdFrames)
        repeat(4) { assertFalse(m.tick(G.OFF).shouldJudge) }
        assertTrue(m.tick(G.OFF).shouldJudge)

        // 再换回命中结果：同样必须重新攒满 6 跳
        repeat(5) { assertFalse(m.tick(G.PERFECT).shouldJudge) }
        assertTrue(m.tick(G.PERFECT).shouldJudge)
    }

    @Test
    fun `reset 解除触发锁`() {
        val m = machine()
        repeat(6) { m.tick(G.PERFECT) }
        m.reset()

        repeat(5) { assertFalse(m.tick(G.PERFECT).shouldJudge) }
        assertTrue(m.tick(G.PERFECT).shouldJudge)
    }

    @Test
    fun `自定义所需跳数与 hop 时长`() {
        val m = machine(requiredFrames = 2, hopMillis = 200)
        assertEquals(400, m.requiredMillis)
        assertFalse(m.tick(G.PERFECT).shouldJudge)
        val second = m.tick(G.PERFECT)
        assertTrue(second.shouldJudge)
        assertEquals(0f, m.tick(G.SILENT).holdProgress, 1e-6f) // 静音后进度归零
        assertEquals(400, second.holdMillis)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `非法跳数配置必须快速失败`() {
        machine(requiredFrames = 0)
    }
}
