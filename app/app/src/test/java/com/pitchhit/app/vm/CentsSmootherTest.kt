package com.pitchhit.app.vm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 显示音分处理测试。
 *
 * 这里锁的是**手感契约**，不是「越平滑越好」：
 *   - 单帧尖峰必须被吃掉（否则光箭瞬移，用户说「浮动、找不准音」）；
 *   - 真实变化必须 1~2 帧内跟上（否则用户「控制不了在靶心」，跟不上嘴就没法靠它找音）；
 *   - 持续偏差必须如实显示（不能平滑成「怎么唱都准」）。
 */
class CentsSmootherTest {

    @Test
    fun `首帧直接采用读数`() {
        val s = CentsSmoother()
        assertEquals(12.0, s.push(12.0), 1e-9)
        assertTrue(s.hasReading)
        assertEquals(12.0, s.value!!, 1e-9)
    }

    @Test
    fun `单帧尖峰被中值滤除`() {
        val s = CentsSmoother()
        repeat(3) { s.push(0.0) }
        s.push(45.0) // 偶发的倍频互串/爆音
        val out = s.push(0.0)

        assertTrue("单帧尖峰不应把光箭顶到 45 音分，实际 $out", abs(out) < 5.0)
    }

    @Test
    fun `真实变化一帧内必须跟上，不能拖手`() {
        val s = CentsSmoother()
        repeat(4) { s.push(0.0) }

        // 声音真的推上去了：中值窗口保证 1 帧滞后即到位，不需要用户等
        val firstAfterStep = s.push(30.0)
        val secondAfterStep = s.push(30.0)

        assertTrue("阶跃瞬间还不该跳（那是去尖峰的代价），实际 $firstAfterStep", abs(firstAfterStep) <= 30.0)
        assertEquals("第二帧必须完全跟上，否则光箭会落后于嘴", 30.0, secondAfterStep, 1e-9)
    }

    @Test
    fun `持续偏差会被如实反映`() {
        val s = CentsSmoother()
        var out = 0.0
        repeat(8) { out = s.push(40.0) }
        assertTrue("持续偏高 40 音分必须显示出来，实际 $out", out > 39.0 && out <= 40.5)
    }

    @Test
    fun `重置后回到无读数状态`() {
        val s = CentsSmoother()
        s.push(20.0)
        s.reset()

        assertFalse(s.hasReading)
        assertEquals(20.0, s.push(20.0), 1e-9)
    }

    @Test
    fun `异常读数被裁剪，不污染窗口`() {
        val s = CentsSmoother()
        val out = s.push(9999.0)
        assertEquals(CentsSmoother.CLAMP_CENTS, out, 1e-9)
    }

    @Test
    fun `窗口内混入一次异常后不会连续污染`() {
        val s = CentsSmoother()
        repeat(3) { s.push(2.0) }
        s.push(-90.0) // 一次明显的错误读数
        val after = s.push(2.0)

        assertTrue("异常读数最多影响相邻一帧，实际 $after", abs(after - 2.0) < 4.0)
    }
}
