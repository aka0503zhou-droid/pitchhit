package com.pitchhit.app.audio

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.sin

/**
 * PCM 波形生成（纯函数，无 Android 依赖）。
 *
 * 抽离自 [ToneGenerator]，目的有两个：
 *   1. 可被 JVM 单元测试直接验证——「有没有声音」「频率对不对」必须能被自动化断言，
 *      而不是装到手机上靠耳朵听；
 *   2. 让 [ToneGenerator] 只负责 AudioTrack 生命周期，职责单一。
 */
object ToneWaveform {

    /**
     * 生成 16-bit 单声道 PCM 波形。
     *
     * 波形算法：
     *   - 正弦：sin(2πft)；
     *   - 三角：2/π · asin(sin(2πft))；
     *   - 方波：对正弦取符号。
     *
     * 首尾各加约 10ms 线性淡入淡出，避免起止爆音；不同音色使用不同基础幅度，
     * 使三种音色主观响度接近。
     *
     * @param frequency   频率（Hz），<= 0 返回空数组
     * @param sampleCount 采样点数，<= 0 返回空数组
     * @param sampleRate  采样率（Hz）
     */
    fun generate(
        frequency: Double,
        sampleCount: Int,
        sampleRate: Int,
        waveform: Waveform,
    ): ShortArray {
        if (frequency <= 0.0 || sampleCount <= 0 || sampleRate <= 0) return ShortArray(0)
        val out = ShortArray(sampleCount)

        val baseAmp = when (waveform) {
            Waveform.SINE -> 0.8
            Waveform.TRIANGLE -> 0.7
            Waveform.SQUARE -> 0.4
        }

        // 淡入/淡出约 10ms，且不超过总长 1/10
        val fadeSamples = minOf(sampleCount / 10, (sampleRate * 0.01).toInt())

        for (i in 0 until sampleCount) {
            val phase = 2.0 * PI * frequency * i / sampleRate
            val raw = when (waveform) {
                Waveform.SINE -> sin(phase)
                Waveform.TRIANGLE -> 2.0 / PI * asin(sin(phase))
                Waveform.SQUARE -> if (sin(phase) >= 0.0) 1.0 else -1.0
            }

            var envelope = 1.0
            if (fadeSamples > 0) {
                when {
                    i < fadeSamples -> envelope = i.toDouble() / fadeSamples
                    i >= sampleCount - fadeSamples ->
                        envelope = (sampleCount - 1 - i).toDouble() / fadeSamples
                }
            }

            val value = (raw * baseAmp * envelope * Short.MAX_VALUE).toInt()
            out[i] = value.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }
}
