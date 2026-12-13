package com.pitchhit.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 波形层测试：证明「真的会生成声音」。
 *
 * 用户反馈「点试听根本没有音」，除了 AudioTrack 通道问题外，还有一类静默失败是
 * PCM 全零（振幅算错、包络写反、频率为 0）。这些在真机上只能靠耳朵听，
 * 必须用 JVM 测试断言「非静音 + 频率正确 + 不削波」。
 */
class ToneWaveformTest {

    private val sampleRate = 44100

    @Test
    fun `440Hz 正弦非空且存在非零采样`() {
        val pcm = ToneWaveform.generate(440.0, 26460, sampleRate, Waveform.SINE)
        assertEquals(26460, pcm.size)
        assertTrue("PCM 必须含有非零采样，否则播放出来是静音", pcm.any { it.toInt() != 0 })
    }

    @Test
    fun `440Hz 正弦不削波`() {
        val pcm = ToneWaveform.generate(440.0, 26460, sampleRate, Waveform.SINE)
        val peak = pcm.maxOf { abs(it.toInt()) }
        assertTrue("峰值 $peak 超出 Short 范围", peak <= Short.MAX_VALUE.toInt())
        assertTrue("峰值 $peak 过低，可能存在增益 bug", peak > Short.MAX_VALUE / 4)
    }

    @Test
    fun `过零率估算频率误差小于 2%`() {
        // 440Hz / 44100Hz，0.6 秒。
        val pcm = ToneWaveform.generate(440.0, 26460, sampleRate, Waveform.SINE)
        val from = 500
        val to = pcm.size - 500
        var upwardCrossings = 0
        for (i in from + 1 until to) {
            if (pcm[i - 1] < 0 && pcm[i] >= 0) upwardCrossings++
        }
        val seconds = (to - from).toDouble() / sampleRate
        val estimated = upwardCrossings / seconds
        assertTrue(
            "过零率估算 ${estimated}Hz 与 440Hz 偏差超过 2%",
            abs(estimated - 440.0) / 440.0 < 0.02,
        )
    }

    @Test
    fun `首尾淡入淡出生效`() {
        val pcm = ToneWaveform.generate(440.0, 26460, sampleRate, Waveform.SINE)
        assertTrue("首样本应接近 0（淡入），实际 ${pcm[0]}", abs(pcm[0].toInt()) <= 16)
        assertTrue("末样本应接近 0（淡出），实际 ${pcm[pcm.size - 1]}", abs(pcm[pcm.size - 1].toInt()) <= 16)
    }

    @Test
    fun `三角波与方波同样非静音`() {
        for (w in Waveform.values()) {
            val pcm = ToneWaveform.generate(440.0, 4410, sampleRate, w)
            assertEquals("$w 长度", 4410, pcm.size)
            assertTrue("$w 生成的是静音", pcm.any { it.toInt() != 0 })
        }
    }

    @Test
    fun `非法参数返回空数组不崩溃`() {
        assertTrue(ToneWaveform.generate(0.0, 1000, sampleRate, Waveform.SINE).isEmpty())
        assertTrue(ToneWaveform.generate(-440.0, 1000, sampleRate, Waveform.SINE).isEmpty())
        assertTrue(ToneWaveform.generate(440.0, 0, sampleRate, Waveform.SINE).isEmpty())
        assertTrue(ToneWaveform.generate(440.0, -1, sampleRate, Waveform.SINE).isEmpty())
        assertTrue(ToneWaveform.generate(440.0, 1000, 0, Waveform.SINE).isEmpty())
    }

    @Test
    fun `频率翻倍时过零率同步翻倍`() {
        fun estimate(freq: Double): Double {
            val pcm = ToneWaveform.generate(freq, 26460, sampleRate, Waveform.SINE)
            val from = 500
            val to = pcm.size - 500
            var upward = 0
            for (i in from + 1 until to) {
                if (pcm[i - 1] < 0 && pcm[i] >= 0) upward++
            }
            return upward / ((to - from).toDouble() / sampleRate)
        }
        val low = estimate(220.0)
        val high = estimate(440.0)
        assertTrue("220Hz 估算异常：$low", abs(low - 220.0) < 5.0)
        assertTrue("440Hz 估算异常：$high", abs(high - 440.0) < 10.0)
    }
}
