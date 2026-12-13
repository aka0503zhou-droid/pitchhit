package com.pitchhit.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 标准音播放器回归测试。
 *
 * 覆盖两类真机事故：
 *   1. **历史页播放闪退**：页面销毁 release 后，残留点击投递到已关闭的执行器，
 *      `executor.execute` 抛 RejectedExecutionException 直接杀进程。
 *   2. **指针浮动/找不准音**：播放窗口内的麦克风帧没被丢弃（起音泄漏、尾音串入），
 *      人声指针先跳到标准音再弹回。这里用假时钟精确验证抑制窗口的边界。
 *
 * 通过 [ToneSink] 注入假输出端，避免依赖 AudioTrack（JVM 上不可用）。
 */
class StandardTonePlayerTest {

    /** 记录播放请求的假输出端；可让 playTone 阻塞以模拟「正在出声」。 */
    private class FakeSink(
        private val fail: Boolean = false,
        private val onPlay: (Double) -> Unit = {},
    ) : ToneSink {
        val played = CopyOnWriteArrayList<Double>()

        override var lastError: String? = null
            private set

        override fun playTone(frequency: Double, durationMs: Int, waveform: Waveform): Boolean {
            played.add(frequency)
            onPlay(frequency)
            if (fail) {
                lastError = "模拟播放失败"
                return false
            }
            return true
        }

        override fun stop() {}
    }

    private fun awaitUntil(timeoutMs: Long = 2000, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (cond()) return
            Thread.sleep(5)
        }
        throw AssertionError("等待条件超时（${timeoutMs}ms）")
    }

    // ---- 1. 释放后调用（历史页闪退回归）----

    @Test
    fun `释放后点单音播放不崩溃且上报错误`() {
        val errors = mutableListOf<String>()
        val player = StandardTonePlayer(onError = { errors.add(it) })
        player.release()

        player.playSolfege("do", 0, 4)

        assertTrue("应上报播放器已释放，实际：$errors", errors.any { it.contains("释放") })
    }

    @Test
    fun `释放后点历史对比播放不崩溃且上报错误`() {
        val errors = mutableListOf<String>()
        val player = StandardTonePlayer(onError = { errors.add(it) })
        player.release()

        player.playComparison(261.6, 260.0)

        assertTrue("应上报播放器已释放，实际：$errors", errors.any { it.contains("释放") })
    }

    @Test
    fun `释放后播放关卡序列不崩溃且重复释放安全`() {
        val errors = mutableListOf<String>()
        val player = StandardTonePlayer(onError = { errors.add(it) })
        player.release()
        player.release() // 重复释放不得抛异常

        player.playSolfegeSequence(listOf("do", "re"), 0, 4)

        assertTrue("应上报播放器已释放，实际：$errors", errors.any { it.contains("释放") })
    }

    // ---- 2. 正常提交路径（submit 自我递归的回归）----

    @Test
    fun `正常提交播放不抛异常并解析出标准频率`() {
        val sink = FakeSink()
        val player = StandardTonePlayer(toneGenerator = sink, nowMs = { 0L })

        // 历史 BUG：submit 内部写成自我递归，此处会直接 StackOverflowError
        player.playSolfege("la", 0, 4)

        awaitUntil { sink.played.isNotEmpty() }
        assertEquals("la（C 调第 4 八度）应为 A4=440Hz", 440.0, sink.played.first(), 0.5)
        player.release()
    }

    @Test
    fun `播放失败时上报原因且状态回落`() {
        val errors = mutableListOf<String>()
        val sink = FakeSink(fail = true)
        val player = StandardTonePlayer(
            toneGenerator = sink,
            onError = { errors.add(it) },
            nowMs = { 10_000L },
        )

        player.playSolfege("do", 0, 4)

        awaitUntil { errors.isNotEmpty() }
        assertTrue("应透出播放失败原因，实际：$errors", errors.any { it.contains("模拟播放失败") })
        awaitUntil { !player.isPlaying }
    }

    // ---- 3. 采集抑制窗口（指针浮动回归）----

    @Test
    fun `点击瞬间即抑制采集，不必等后台任务启动`() {
        val gate = CountDownLatch(1)
        val sink = FakeSink(onPlay = { gate.await(2, TimeUnit.SECONDS) })
        val player = StandardTonePlayer(toneGenerator = sink, nowMs = { 5_000L })

        player.playSolfege("do", 0, 4)

        // 关键：执行器可能还没被调度，但采集侧必须已经知道「马上要出声」
        assertTrue("点击后的排队期也必须抑制采集", player.shouldSuppressCapture())
        gate.countDown()
        awaitUntil { !player.isPlaying }
        player.release()
    }

    @Test
    fun `播放结束后仍有尾音冷却，冷却到期才恢复采集`() {
        var now = 5_000L
        val gate = CountDownLatch(1)
        val sink = FakeSink(onPlay = { gate.await(2, TimeUnit.SECONDS) })
        val player = StandardTonePlayer(toneGenerator = sink, nowMs = { now })

        player.playSolfege("do", 0, 4)
        gate.countDown()
        awaitUntil { !player.isPlaying }

        assertTrue("播完瞬间仍在尾音冷却期，必须继续抑制", player.shouldSuppressCapture())
        now += StandardTonePlayer.TAIL_SUPPRESS_MS - 1
        assertTrue("冷却期未满仍应抑制", player.shouldSuppressCapture())
        now += 2
        assertTrue("冷却期结束后应恢复采集", !player.shouldSuppressCapture())
    }

    @Test
    fun `关卡序列整段抑制采集，含音之间的间隔`() {
        var now = 1_000L
        val sink = FakeSink()
        val player = StandardTonePlayer(toneGenerator = sink, nowMs = { now })

        player.playSolfegeSequence(listOf("do", "re", "mi"), 0, 4)
        awaitUntil { sink.played.size == 3 }

        assertTrue("序列播放中不得放行采集", player.shouldSuppressCapture())
        awaitUntil { !player.isPlaying }
        player.release()
    }

    @Test
    fun `停止播放后同样进入尾音冷却`() {
        var now = 2_000L
        val sink = FakeSink()
        val player = StandardTonePlayer(toneGenerator = sink, nowMs = { now })

        player.playSolfege("do", 0, 4)
        awaitUntil { sink.played.isNotEmpty() }
        awaitUntil { !player.isPlaying }

        // 用户切关卡/点别处主动停止：播放器停了，但扬声器余振还在
        now = 10_000L
        player.stop()
        assertTrue("停止后仍有余振，需继续抑制", player.shouldSuppressCapture())

        now = 10_000L + StandardTonePlayer.TAIL_SUPPRESS_MS + 1
        assertTrue("冷却到期应恢复采集", !player.shouldSuppressCapture())
        player.release()
    }
}
